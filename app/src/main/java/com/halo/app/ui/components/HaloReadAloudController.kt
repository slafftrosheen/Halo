package com.halo.app.ui.components

import com.halo.app.audio.HaloSpeechOutputCoordinator
import com.halo.app.audio.verifiedSpeechRange
import com.halo.sdk.provider.SpeechParagraphs
import com.halo.sdk.runtime.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.util.UUID

data class ReadAloudState(
    val id: String,
    val sections: List<String>,
    val providerId: String,
    val cloudApproved: Boolean,
    val language: String?,
    val index: Int = 0,
    val preparing: Boolean = false,
    val playing: Boolean = false,
    val speed: Double = 1.0,
    val range: IntRange? = null,
    val notice: String? = null,
    val limited: Boolean = false,
    val remoteProvenance: com.halo.sdk.provider.RemoteDispatchProvenance? = null,
    val sessionToken: String = UUID.randomUUID().toString(),
) {
    val current: String get() = sections.getOrNull(index).orEmpty()
}

/** Reading transport only: synthesis, audio focus and output routing stay in the canonical coordinator. */
class HaloReadAloudController(
    private val bus: EventBus,
    private val output: HaloSpeechOutputCoordinator,
    private val startSpeaker: () -> Unit,
    private val selectedProvider: () -> String,
    providerChanges: Flow<String>,
    private val scope: CoroutineScope,
    private val context: android.content.Context,
    private val storage: Storage,
) {
    private val mutable = MutableStateFlow<ReadAloudState?>(null)
    private var sentenceAllowed: suspend () -> Boolean = { true }
    val state = mutable.asStateFlow()
    private val rate = MutableStateFlow(storage.getString("read_aloud_speed")?.toDoubleOrNull()
        ?.takeIf { it in listOf(.75, 1.0, 1.25, 1.5) } ?: 1.0)
    val speedPreference = rate.asStateFlow()
    private val follow = MutableStateFlow(storage.getBoolean("read_aloud_follow_words", false))
    val followWords = follow.asStateFlow()
    private val autoRead = MutableStateFlow(storage.getBoolean("read_aloud_auto_answers", false))
    val autoReadAnswers = autoRead.asStateFlow()
    private val preferenceError = MutableStateFlow<String?>(null)
    val preferenceNotice = preferenceError.asStateFlow()
    private val preferenceLock = Any()
    fun setFollowWordsExpected(value: Boolean, expected: Boolean) = synchronized(preferenceLock) {
        check(follow.value == expected) { "Follow-words preference changed" }; setFollowWords(value)
    }
    fun setAutoReadAnswersExpected(value: Boolean, expected: Boolean) = synchronized(preferenceLock) {
        check(autoRead.value == expected) { "Automatic reading preference changed" }; setAutoReadAnswers(value)
    }
    fun setFollowWords(value: Boolean) = synchronized(preferenceLock) {
        try { storage.putBoolean("read_aloud_follow_words", value); follow.value = value; preferenceError.value = null }
        catch (_: Exception) { preferenceError.value = "Could not save your change. Try again." }
    }
    fun setAutoReadAnswers(value: Boolean) = synchronized(preferenceLock) {
        try { storage.putBoolean("read_aloud_auto_answers", value); autoRead.value = value; preferenceError.value = null }
        catch (_: Exception) { preferenceError.value = "Could not save your change. Try again." }
    }
    private var transaction: String? = null
    private var publishing: Job? = null
    private val pendingStarts = ReadAloudStartRequests()
    private var acceptedStop = VoiceFieldCancellation.epoch.value
    private var media: android.media.session.MediaSession? = null

    init {
        scope.launch(Dispatchers.Main.immediate) { state.collect { current ->
            if (current == null || current.notice in setOf("Finished reading", "Finished reading the first part")) {
                media?.release(); media = null
                com.halo.app.audio.HaloAudioForegroundService.readingSession(null)
            } else {
                val session = media ?: android.media.session.MediaSession(context, "halo read aloud").apply {
                    setCallback(object : android.media.session.MediaSession.Callback() {
                        override fun onPlay() { if (state.value?.let { !it.playing && !it.preparing } == true) toggle() }
                        override fun onPause() { if (state.value?.let { it.playing || it.preparing } == true) toggle() }
                        override fun onStop() { stop() }
                        override fun onSkipToNext() { sentence(1) }
                        override fun onSkipToPrevious() { sentence(-1) }
                    }, android.os.Handler(android.os.Looper.getMainLooper()))
                    setMetadata(android.media.MediaMetadata.Builder().putString(
                        android.media.MediaMetadata.METADATA_KEY_TITLE, "halo · Read aloud").build())
                    isActive = true
                }.also {
                    media = it
                    com.halo.app.audio.HaloAudioForegroundService.readingSession(it.sessionToken)
                }
                val status = when {
                    current.preparing -> android.media.session.PlaybackState.STATE_BUFFERING
                    current.playing -> android.media.session.PlaybackState.STATE_PLAYING
                    else -> android.media.session.PlaybackState.STATE_PAUSED
                }
                session.setPlaybackState(android.media.session.PlaybackState.Builder()
                    .setActions(android.media.session.PlaybackState.ACTION_PLAY or android.media.session.PlaybackState.ACTION_PAUSE or
                        android.media.session.PlaybackState.ACTION_PLAY_PAUSE or android.media.session.PlaybackState.ACTION_STOP or
                        android.media.session.PlaybackState.ACTION_SKIP_TO_NEXT or android.media.session.PlaybackState.ACTION_SKIP_TO_PREVIOUS)
                    .setState(status, android.media.session.PlaybackState.PLAYBACK_POSITION_UNKNOWN, current.speed.toFloat()).build())
            }
        } }
        scope.launch(Dispatchers.Main.immediate) { bus.events().collect { event ->
            val current = state.value ?: return@collect
            val id = when (event) {
                is TtsStarted -> event.transactionId
                is TtsRangeStarted -> event.transactionId
                is TtsCompleted -> event.transactionId
                is TtsCancelled -> event.transactionId
                is TtsFailed -> event.transactionId
                else -> return@collect
            }
            if (id != transaction) {
                if (event is TtsStarted && output.ownsTransaction(id)) clearReading()
                return@collect
            }
            when (event) {
                is TtsStarted -> if (output.ownsTransaction(id))
                    mutable.value = current.copy(preparing = false, playing = true)
                is TtsRangeStarted -> if (current.playing) {
                    val range = verifiedSpeechRange(current.current, event.start, event.end)
                    if (range != null) mutable.value = current.copy(range = range)
                }
                is TtsCompleted -> {
                    transaction = null
                    if (current.index < current.sections.lastIndex) {
                        mutable.value = current.copy(index = current.index + 1, range = null, playing = false)
                        speak()
                    } else mutable.value = current.copy(playing = false, preparing = false, range = null,
                        notice = if (current.limited) "Finished reading the first part" else "Finished reading")
                }
                is TtsCancelled -> { transaction = null; mutable.value = null }
                is TtsFailed -> {
                    transaction = null
                    mutable.value = current.copy(preparing = false, playing = false, range = null,
                        notice = "Reading aloud is unavailable with the current voice settings.")
                }
                else -> Unit
            }
        } }
        scope.launch(Dispatchers.Main.immediate) { providerChanges.distinctUntilChanged().collect { provider ->
            val current = state.value ?: return@collect
            if (provider != current.providerId) {
                cancelAudio()
                mutable.value = current.copy(preparing = false, playing = false, range = null,
                    notice = "Voice provider changed. Please choose Read aloud again.")
            }
        } }
        scope.launch(Dispatchers.Main.immediate) { VoiceFieldCancellation.epoch.collect { epoch ->
            if (epoch != acceptedStop) clearReading()
        } }
    }

    fun start(id: String, text: String, providerId: String, cloudApproved: Boolean, language: String?,
        remoteProvenance: com.halo.sdk.provider.RemoteDispatchProvenance? = null,
        beforeSentence: suspend () -> Boolean = { true }): String {
        val sessionToken = UUID.randomUUID().toString()
        val boundedText = text.take(120_000)
        if (boundedText.isBlank()) return sessionToken
        val request = pendingStarts.enqueue(sessionToken, VoiceFieldCancellation.epoch.value)
        scope.launch(Dispatchers.Main.immediate) {
            if (!pendingStarts.admit(request, VoiceFieldCancellation.epoch.value)) return@launch
            val parts = SpeechParagraphs.sections(boundedText).take(400).toList()
            if (parts.isEmpty()) return@launch
            acceptedStop = request.voiceEpoch
            cancelAudio()
            sentenceAllowed = beforeSentence
            mutable.value = ReadAloudState(id, parts.map { it.text }, providerId, cloudApproved, language, speed = rate.value,
                limited = (parts.lastOrNull()?.end ?: 0) < text.trimEnd().length, remoteProvenance = remoteProvenance, sessionToken = sessionToken)
            speak()
        }
        return sessionToken
    }
    fun stop() {
        pendingStarts.cancelAll()
        scope.launch(Dispatchers.Main.immediate) { clearReading() }
    }

    /** Clear preparation before the caller stops shared Android playback. */
    suspend fun stopAndAwait() = withContext(Dispatchers.Main.immediate) {
        pendingStarts.cancelAll()
        clearReading()
    }

    /** Ownership is checked on the same dispatcher as cancellation, including a replay of the same document. */
    fun stopSession(expectedToken: String) {
        pendingStarts.cancel(expectedToken)
        scope.launch(Dispatchers.Main.immediate) {
            if (mutable.value?.sessionToken == expectedToken) clearReading()
        }
    }
    fun toggle() = toggleSession(null)
    fun toggleSession(token: String?) { scope.launch(Dispatchers.Main.immediate) {
        val current = state.value ?: return@launch
        if (token != null && current.sessionToken != token) return@launch
        if (current.playing || current.preparing) {
            cancelAudio()
            mutable.value = current.copy(playing = false, preparing = false, range = null)
        } else speak() // Resume restarts the current section; no simulated sample-accurate seek.
    } }
    fun sentence(delta: Int) = sentenceSession(null, delta)
    fun sentenceSession(token: String?, delta: Int) { scope.launch(Dispatchers.Main.immediate) {
        val current = state.value ?: return@launch
        if (token != null && current.sessionToken != token) return@launch
        val play = current.playing || current.preparing
        cancelAudio()
        mutable.value = current.copy(index = (current.index + delta).coerceIn(0, current.sections.lastIndex),
            playing = false, preparing = false, range = null, notice = null)
        if (play) speak()
    } }
    /** Preference-only path; semantic configuration never starts/restarts audio playback. */
    fun setSpeedPreferencePersisted(value: Double, expected: Double? = null) = synchronized(preferenceLock) {
        check(expected == null || rate.value == expected) { "Reading speed preference changed" }
        require(value in listOf(0.75, 1.0, 1.25, 1.5))
        storage.putString("read_aloud_speed", value.toString())
        rate.value = value
        preferenceError.value = null
    }
    fun speed(value: Double) = speedSession(null, value)
    fun speedSession(token: String?, value: Double) { scope.launch(Dispatchers.Main.immediate) {
        if (token != null && state.value?.sessionToken != token) return@launch
        if (value !in listOf(0.75, 1.0, 1.25, 1.5)) return@launch
        try { setSpeedPreferencePersisted(value) }
        catch (_: Exception) { preferenceError.value = "Could not save your change. Try again."; return@launch }
        val current = state.value ?: return@launch
        val play = current.playing || current.preparing
        cancelAudio()
        mutable.value = current.copy(speed = value, preparing = false, playing = false, range = null)
        if (play) speak()
    } }
    private fun clearReading() {
        cancelAudio()
        mutable.value = null
    }

    private fun cancelAudio() {
        publishing?.cancel(); publishing = null
        val old = transaction; transaction = null
        old?.let(output::cancelScopedTransaction)
    }
    private fun speak() {
        val current = state.value ?: return
        if (selectedProvider() != current.providerId) {
            mutable.value = current.copy(preparing = false, playing = false,
                notice = "Voice provider changed. Please choose Read aloud again.")
            return
        }
        val tx = "read:${current.id}:${UUID.randomUUID()}"
        val checkSentence = sentenceAllowed
        transaction = tx
        mutable.value = current.copy(preparing = true, playing = false, range = null, notice = null)
        publishing = scope.launch(Dispatchers.Main.immediate) {
            try {
                val permitted = withContext(Dispatchers.IO) { checkSentence() }
                ensureActive()
                if (transaction != tx || state.value?.sessionToken != current.sessionToken ||
                    acceptedStop != VoiceFieldCancellation.epoch.value) return@launch
                if (!permitted) {
                    transaction = null
                    mutable.value = current.copy(preparing = false, playing = false, range = null,
                        notice = "The available content changed. Choose Read aloud again.")
                    return@launch
                }
                startSpeaker()
                ensureActive()
                if (transaction != tx || state.value?.sessionToken != current.sessionToken ||
                    acceptedStop != VoiceFieldCancellation.epoch.value) return@launch
                bus.publish(TtsRequested(text = current.current, transactionId = tx,
                    target = SpeechOutputTarget.HostDefault, fallback = SpeechOutputFallback.DISALLOW_PHONE,
                    language = current.language, speechRate = current.speed,
                    requiredProviderId = current.providerId, localOnly = !current.cloudApproved,
                    remoteDataCategories = current.remoteProvenance?.categories?.map { it.name }?.toSet(),
                    remoteDispatchRevision = current.remoteProvenance?.revision))
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) {
                if (transaction == tx) {
                    transaction = null
                    mutable.value = state.value?.copy(preparing = false, playing = false,
                        notice = "Reading aloud is unavailable with the current voice settings.")
                }
            }
        }
    }
}
