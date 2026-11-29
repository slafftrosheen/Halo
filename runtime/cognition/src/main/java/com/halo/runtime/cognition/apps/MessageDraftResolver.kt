package com.halo.runtime.cognition.apps

import com.halo.cognition.language.AppCommandParser
import com.halo.cognition.language.NativeMessageIntent
import java.time.Instant

sealed interface MessageRecipientResolution {
    data class Found(val recipient: String) : MessageRecipientResolution
    data class Choices(val names: List<String>) : MessageRecipientResolution
    data object Missing : MessageRecipientResolution
}

sealed interface MessageDraftResolution {
    data class Ready(val intent: NativeMessageIntent) : MessageDraftResolution
    data class NeedsChoice(val prompt: String) : MessageDraftResolution
    data class Missing(val prompt: String) : MessageDraftResolution
}

/** The draft and candidate list are short-lived memory, scoped to the originating conversation. */
class MessageDraftResolver(private val resolve: suspend (String) -> MessageRecipientResolution,
    private val now: () -> Instant = Instant::now,
    private val resolveChoice: suspend (String) -> MessageRecipientResolution = resolve) {
    private data class Pending(val draft: NativeMessageIntent, val conversationId: String?,
        val choices: List<String>, val expires: Instant)

    private var pending: Pending? = null
    private var generation = 0L

    suspend fun prepare(intent: NativeMessageIntent, conversationId: String? = null): MessageDraftResolution {
        val lookup = synchronized(this) {
            pending = null
            ++generation
        }
        if (intent.channel == "email") return MessageDraftResolution.Ready(intent)
        val result = resolve(intent.recipient)
        return synchronized(this) {
            if (lookup != generation) return cancelled()
            when (result) {
                is MessageRecipientResolution.Found -> MessageDraftResolution.Ready(intent.copy(recipient = result.recipient))
                is MessageRecipientResolution.Choices -> {
                    val names = result.names.filter { it.isNotBlank() }.distinctBy { it.lowercase() }
                        .take(AppCommandParser.maxContactChoices)
                    if (names.isEmpty()) return missingContact()
                    if (names.size == 1) return MessageDraftResolution.Missing(
                        "More than one phone number matches that name. Please provide the exact number."
                    )
                    pending = Pending(intent, conversationId, names, now().plusSeconds(120))
                    MessageDraftResolution.NeedsChoice("Which contact? " +
                        names.mapIndexed { index, name -> "${index + 1}. ${name.take(100)}" }.joinToString("\n"))
                }
                MessageRecipientResolution.Missing -> missingContact()
            }
        }
    }

    @Synchronized fun matchesNamedChoice(text: String, conversationId: String?): Boolean {
        val current = pending?.takeIf { it.conversationId == conversationId } ?: return false
        if (hasExpired(current)) return false
        val name = AppCommandParser.contactChoiceName(text) ?: return false
        return current.choices.any { it.take(100).equals(name, ignoreCase = true) }
    }

    suspend fun choose(text: String, conversationId: String? = null): MessageDraftResolution? {
        val ordinal = AppCommandParser.contactChoiceOrdinal(text)
        val name = AppCommandParser.contactChoiceName(text)
        if (ordinal == null && name == null && !AppCommandParser.isOtherContactChoice(text)) return null

        val (current, selected, lookup) = synchronized(this) {
            val current = pending?.takeIf { it.conversationId == conversationId } ?: return null
            if (hasExpired(current)) return MessageDraftResolution.Missing("That draft expired. Please compose it again.")
            val selected = if (ordinal != null) current.choices.getOrNull(ordinal - 1)
                else current.choices.singleOrNull { it.take(100).equals(name, ignoreCase = true) }
            if (selected == null) return MessageDraftResolution.Missing("Please choose a listed contact by name or number.")
            pending = null
            Triple(current, selected, ++generation)
        }
        val result = resolveChoice(selected)
        return synchronized(this) {
            if (lookup != generation) return cancelled()
            if (!now().isBefore(current.expires)) return MessageDraftResolution.Missing("That draft expired. Please compose it again.")
            if (result is MessageRecipientResolution.Found)
                MessageDraftResolution.Ready(current.draft.copy(recipient = result.recipient))
            else MessageDraftResolution.Missing("Please compose the message again with an exact phone number.")
        }
    }

    private fun hasExpired(current: Pending): Boolean {
        if (now().isBefore(current.expires)) return false
        pending = null
        return true
    }

    @Synchronized fun clear() {
        pending = null
        generation++
    }

    private fun missingContact() = MessageDraftResolution.Missing("Please provide an exact contact or phone number.")
    private fun cancelled() = MessageDraftResolution.Missing("That draft is no longer active.")
}
