package com.halo.app.ui.screens.kids

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

internal enum class KidsCardTopic { ANIMALS, COUNTING, NATURE, DINOSAURS }
private val builtInTopics = KidsCardTopic.entries.filterNot { it == KidsCardTopic.DINOSAURS }.toSet()

internal data class GrownUpCard(val id: String, val title: String, val text: String, val source: String)
internal enum class KidsAdventureStop { LEARN, MAKE, FIND, TELL }
internal enum class KidsAgeBand(val label: String, val target: Int, val choices: Int, private val stopCount: Int) {
    EARLY("4–6", 72, 2, 2), PRIMARY("7–9", 56, 3, 3), OLDER("10–12", 48, 3, 4);
    val stops get() = KidsAdventureStop.entries.take(stopCount)
}
internal data class KidsAdventurePage(
    val day: LocalDate, val topic: KidsCardTopic, val done: Set<KidsAdventureStop>,
    val age: KidsAgeBand = KidsAgeBand.PRIMARY, val drawing: String = "",
    val stem: KidsStemMission? = null, val observation: String = "",
) {
    val complete get() = done.containsAll(age.stops)
}

internal data class KidsCardShelfState(
    val topics: Set<KidsCardTopic> = builtInTopics,
    val favorites: Set<String> = emptySet(),
    val approvedAnswers: List<GrownUpCard> = emptyList(),
    val adventures: List<KidsAdventurePage> = emptyList(),
    val age: KidsAgeBand = KidsAgeBand.PRIMARY,
    val dinosaurRequest: Boolean = false,
)

internal fun KidsCardShelfState.adventureFor(day: LocalDate): KidsAdventurePage? =
    adventures.firstOrNull { it.day == day && it.stem?.hasGeneratedLesson == true && it.topic in topics }

/** Family-managed local shelf. Legacy favorites still inform recommendations. */
internal class KidsCardShelf(context: Context) {
    private val disk = context.applicationContext.getSharedPreferences("halo_kids_cards_v1", Context.MODE_PRIVATE)
    private val writes = Mutex()
    private val mutable = MutableStateFlow<KidsCardShelfState?>(null)
    val state = mutable.asStateFlow()

    suspend fun load(): Unit = withContext(Dispatchers.IO) {
        writes.withLock { if (mutable.value == null) mutable.value = read() }
    }

    suspend fun startStemMission(day: LocalDate, age: KidsAgeBand, mission: KidsStemMission, verify: () -> Unit) = update(verify) { current ->
        check(day == LocalDate.now() && age == current.age && mission.activity.topic in current.topics &&
            mission.validFor(age) && mission.hasGeneratedLesson)
        check(current.adventures.none { it.day == day && it.stem?.hasGeneratedLesson == true })
        val page = KidsAdventurePage(day, mission.activity.topic, emptySet(), age, stem = mission)
        current.copy(adventures = current.adventures + page)
    }

    suspend fun finishAdventureStop(day: LocalDate, topic: KidsCardTopic, stop: KidsAdventureStop,
        stemAnswer: Int? = null, observation: String = "", checkAuthority: () -> Unit) = update(checkAuthority) { current ->
            val adventure = requireNotNull(current.adventureFor(day))
            val mission = requireNotNull(adventure.stem)
            check(adventure.topic == topic && !adventure.complete && stop in adventure.age.stops)
            check(stop == adventure.age.stops.firstOrNull { it !in adventure.done })
            if (stop == KidsAdventureStop.LEARN) check(stemAnswer == mission.answer)
            if (stop == KidsAdventureStop.FIND) check(observation.isNotBlank())
            val changed = adventure.copy(done = adventure.done + stop,
                observation = if (stop == KidsAdventureStop.FIND) observation.trim().take(240) else adventure.observation)
            current.copy(adventures = current.adventures.map { if (it == adventure) changed else it })
        }

    suspend fun setTopic(topic: KidsCardTopic, enabled: Boolean, verify: () -> Unit = {}) = update(verify) {
        check(topic != KidsCardTopic.DINOSAURS || !enabled || topic in it.topics)
        it.copy(topics = if (enabled) it.topics + topic else it.topics - topic)
    }

    suspend fun setAge(age: KidsAgeBand, verify: () -> Unit) = update(verify) { it.copy(age = age) }
    suspend fun requestDinosaurs(verify: () -> Unit) = update(verify) {
        check(KidsCardTopic.DINOSAURS !in it.topics)
        it.copy(dinosaurRequest = true)
    }

    suspend fun decideDinosaurs(allow: Boolean, verify: () -> Unit) = update(verify) {
        check(it.dinosaurRequest)
        it.copy(dinosaurRequest = false, topics = if (allow) it.topics + KidsCardTopic.DINOSAURS else it.topics)
    }

    suspend fun removeApproved(id: String) = update { current ->
        current.copy(approvedAnswers = current.approvedAnswers.filterNot { it.id == id })
    }

    suspend fun approveAnswer(id: String, title: String, text: String, source: String, verify: () -> Unit) = update(verify) { current ->
        val card = GrownUpCard(id.take(300), title.take(80), text.take(300), source.take(240))
        check(card.title.isNotBlank() && card.text.isNotBlank() && card.source.isNotBlank())
        current.copy(approvedAnswers = (current.approvedAnswers.filterNot { it.id == card.id } + card).takeLast(24))
    }

    private suspend fun update(verify: () -> Unit = {}, change: (KidsCardShelfState) -> KidsCardShelfState) = withContext(Dispatchers.IO) {
        writes.withLock {
            val changed = change(mutable.value ?: read())
            val answers = JSONArray()
            changed.approvedAnswers.forEach { card ->
                answers.put(JSONObject().put("id", card.id).put("title", card.title).put("text", card.text).put("source", card.source))
            }
            val adventures = JSONArray(changed.adventures.map { page ->
                JSONObject().put("day", page.day.toString()).put("topic", page.topic.name)
                    .put("done", JSONArray(page.done.map(KidsAdventureStop::name)))
                    .put("age", page.age.name).put("drawing", page.drawing).put("stem", page.stem?.encode())
                    .put("observation", page.observation)
            })
            verify()
            check(disk.edit().putStringSet("topics", changed.topics.map { it.name }.toSet())
                .putStringSet("favorites", changed.favorites).putString("approved", answers.toString())
                .putString("adventures", adventures.toString()).putString("age", changed.age.name)
                .putBoolean("dinosaurRequest", changed.dinosaurRequest).commit())
            mutable.value = changed
        }
    }

    private fun read(): KidsCardShelfState {
        val topicNames = disk.getStringSet("topics", null)
        val topics = if (topicNames == null) builtInTopics else KidsCardTopic.entries.filter { it.name in topicNames }.toSet()
        val answers = runCatching { JSONArray(disk.getString("approved", "[]")) }.getOrElse { JSONArray() }
        val approved = (0 until minOf(answers.length(), 24)).mapNotNull { index ->
            answers.optJSONObject(index)?.let { GrownUpCard(it.optString("id").take(300), it.optString("title").take(80),
                it.optString("text").take(300), it.optString("source").take(240)) }
        }.filter { it.id.isNotBlank() && it.title.isNotBlank() && it.text.isNotBlank() && it.source.isNotBlank() }
        val adventures = runCatching { JSONArray(disk.getString("adventures", "[]")) }.getOrElse { JSONArray() }
        val pages = (0 until adventures.length()).mapNotNull { index ->
            val row = adventures.optJSONObject(index) ?: return@mapNotNull null
            val day = runCatching { LocalDate.parse(row.optString("day")) }.getOrNull() ?: return@mapNotNull null
            val topic = KidsCardTopic.entries.firstOrNull { it.name == row.optString("topic") } ?: return@mapNotNull null
            val done = row.optJSONArray("done") ?: return@mapNotNull null
            val names = (0 until minOf(done.length(), KidsAdventureStop.entries.size)).map { done.optString(it) }.toSet()
            val age = KidsAgeBand.entries.firstOrNull { it.name == row.optString("age") } ?: KidsAgeBand.PRIMARY
            val drawing = row.optString("drawing").takeIf { it.length <= 48_020 }.orEmpty()
            val stem = KidsStemMission.decode(row.optJSONObject("stem"), age)?.takeIf { it.activity.topic == topic }
            KidsAdventurePage(day, topic, age.stops.filter { it.name in names }.toSet(), age, drawing,
                stem, row.optString("observation").take(240).takeIf { stem != null }.orEmpty())
        }.distinctBy { it.day to it.stem?.hasGeneratedLesson }
        val age = KidsAgeBand.entries.firstOrNull { it.name == disk.getString("age", null) } ?: KidsAgeBand.PRIMARY
        return KidsCardShelfState(topics, disk.getStringSet("favorites", emptySet()).orEmpty().toSet(), approved, pages,
            age, disk.getBoolean("dinosaurRequest", false))
    }
}
