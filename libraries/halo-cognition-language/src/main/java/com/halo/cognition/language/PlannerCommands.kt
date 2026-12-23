package com.halo.cognition.language

/** Local commands are deliberately bounded. Only the host can resolve a saved target/version. */
data class NativePlannerIntent(
    val action: String,
    val title: String? = null,
    val minutes: Int? = null,
    val tomorrow: Boolean = false,
    val time: java.time.LocalTime? = null,
    val days: Int = 1,
    val window: String = "ANY",
    val option: Int? = null,
) : NativeControlIntent

internal object PlannerCommands {
    private val event = Regex("""(?:schedule|add event|create event) (.{1,200}?) (today|tomorrow) at (.+?) for (\d{1,3}) (minutes?|mins?|hours?)""", RegexOption.IGNORE_CASE)
    private val task = Regex("""(add task|create task|complete task|reopen task|добавь задачу|заверши задачу|pievieno uzdevumu|pabeidz uzdevumu|dodaj zadanie|ukończ zadanie)[: ]+(.{1,200})""", RegexOption.IGNORE_CASE)
    private val timer = Regex("""(pause|resume|stop) (?:my |the )?timer(?: called (.{1,200}))?""", RegexOption.IGNORE_CASE)
    private val free = Regex("""find (?:me )?(\d{1,3}|one|an?|half an) (?:free (minutes?|hours?)|(minutes?|hours?) free)(?: (today|tomorrow|over the next (?:3|7) days))?(?: (?:in the |this )?(morning|afternoon|evening))?""")
    private val book = Regex("""(?:book (?:the )?(?:option |slot )?(one|two|three|first|second|third|[123])(?: option| slot)? for|запланируй вариант ([123]) для|rezervē variantu ([123]) priekš|zarezerwuj opcję ([123]) dla) (.{1,200})""", RegexOption.IGNORE_CASE)
    private val translated = listOf(
        Regex("""найди (\d{1,3}) свободных минут( сегодня| завтра)?( утром| днём| днем| вечером)?"""),
        Regex("""atrodi (\d{1,3}) brīvas minūtes( šodien| rīt)?( no rīta| pēcpusdienā| vakarā)?"""),
        Regex("""znajdź (\d{1,3}) wolnych minut( dziś| jutro)?( rano| po południu| wieczorem)?"""),
    )
    private val snooze = Regex("""snooze (?:my |the )?alarm for (\d{1,3}) minutes?""")

    fun parse(raw: String): NativeControlIntent? {
        if (raw.length > 300 || raw.any(Char::isISOControl)) return null
        val text = raw.trim().replaceFirst(Regex("^please ", RegexOption.IGNORE_CASE), "")
        val command = text.lowercase()
        when (command) {
            "pause countdown", "приостанови таймер", "pauzē taimeri", "wstrzymaj minutnik" -> return NativePlannerIntent("PAUSE")
            "resume countdown", "продолжи таймер", "atsāc taimeri", "wznów minutnik" -> return NativePlannerIntent("RESUME")
            "stop countdown", "останови таймер", "apturi taimeri", "zatrzymaj minutnik" -> return NativePlannerIntent("STOP")
            "dismiss alarm", "dismiss the alarm", "выключи звонящий будильник" -> return NativePlannerIntent("DISMISS")
            "покажи будильники", "rādi modinātājus", "pokaż alarmy" -> return NativeClockIntent("show_alarms")
            "покажи таймеры", "rādi taimerus", "pokaż minutniki" -> return NativeClockIntent("show_timers")
        }
        timer.matchEntire(text)?.let {
            return NativePlannerIntent(it.groupValues[1].uppercase(), it.groups[2]?.value?.trim())
        }
        snooze.matchEntire(command)?.let {
            val minutes = it.groupValues[1].toInt()
            if (minutes in 1..120) return NativePlannerIntent("SNOOZE", minutes = minutes)
            return NativeClarificationIntent("Choose a snooze from 1 to 120 minutes.")
        }
        task.matchEntire(text)?.let {
            val op = when (it.groupValues[1].lowercase()) {
                "complete task", "заверши задачу", "pabeidz uzdevumu", "ukończ zadanie" -> "COMPLETE"
                "reopen task" -> "REOPEN"
                else -> "TASK"
            }
            val title = it.groupValues[2].trim().takeIf(String::isNotBlank) ?: return null
            if (op == "TASK" && Regex("""(?i)\b(today|tomorrow|at \d|due|every|завтра|сегодня)\b""").containsMatchIn(title)) return null
            return NativePlannerIntent(op, title)
        }
        book.matchEntire(text)?.let { match ->
            val choice = (1..4).firstNotNullOf { match.groups[it]?.value }.lowercase()
            val number = when (choice) { "first", "one" -> 1; "second", "two" -> 2; "third", "three" -> 3; else -> choice.toInt() }
            val title = match.groupValues[5].trim().takeIf(String::isNotBlank) ?: return null
            return NativePlannerIntent("BOOK", title = title, option = number)
        }
        free.matchEntire(command)?.let {
            val value = it.groupValues[1]
            val hours = (it.groups[2] ?: it.groups[3])?.value?.startsWith("hour") == true
            val minutes = if (hours && value == "half an") 30 else (value.toIntOrNull() ?: 1) * if (hours) 60 else 1
            if (minutes !in 15..240) return NativeClarificationIntent("Choose a slot from 15 to 240 minutes.")
            val period = it.groupValues[4]
            val days = when (period) {
                "today", "tomorrow" -> 1
                "over the next 3 days" -> 3
                "" -> if (it.groupValues[5].isBlank()) 7 else 1
                else -> 7
            }
            return NativePlannerIntent("FREE", minutes = minutes, tomorrow = period == "tomorrow", days = days,
                window = it.groupValues[5].uppercase().ifEmpty { "ANY" })
        }
        translated.firstNotNullOfOrNull { it.matchEntire(command) }?.let {
            val minutes = it.groupValues[1].toInt().takeIf { n -> n in 15..240 } ?: return null
            val day = it.groupValues[2].trim()
            val window = when (it.groupValues[3].trim()) {
                "утром", "no rīta", "rano" -> "MORNING"
                "днём", "днем", "pēcpusdienā", "po południu" -> "AFTERNOON"
                "вечером", "vakarā", "wieczorem" -> "EVENING"
                else -> "ANY"
            }
            return NativePlannerIntent("FREE", minutes = minutes, tomorrow = day in setOf("завтра","rīt","jutro"),
                days = if (day.isEmpty() && window == "ANY") 7 else 1, window = window)
        }
        event.matchEntire(text)?.let {
            val clock = (TemporalExpressionParser().parse(it.groupValues[3].lowercase()) as? TemporalParseResult.Parsed)?.value as? TemporalValue.TimeOfDay
            val minutes = it.groupValues[4].toInt() * if (it.groupValues[5].startsWith("hour", true)) 60 else 1
            if (clock == null || clock.dayRelation != null || minutes !in 1..720 || it.groupValues[1].isBlank())
                return NativeClarificationIntent("Give a start time and a duration of up to 12 hours.")
            return NativePlannerIntent("EVENT", it.groupValues[1].trim(), minutes, it.groupValues[2].equals("tomorrow", true), clock.time)
        }
        return null
    }
}
