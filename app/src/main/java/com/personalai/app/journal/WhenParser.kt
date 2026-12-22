package com.personalai.app.journal

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.Month
import java.time.temporal.TemporalAdjusters

/**
 * Turns the time phrase the model copied out of a recording ("tomorrow 5 pm", "Friday morning",
 * "in 2 hours", "कल सुबह 10 बजे") into a date. Small models are poor at calendar arithmetic, so they only repeat
 * the phrase and the arithmetic happens here, relative to when the recording was made.
 */
object WhenParser {
    private val DEFAULT_TIME = LocalTime.of(9, 0)

    private val isoDate = Regex("""\b(20\d{2})-(\d{1,2})-(\d{1,2})""")
    private const val AMOUNT = """(\d+|an?|one|two|three|four|five|six|seven|eight|nine|ten)\s*(min|hour|hr|day|week|month)"""
    private val relative = Regex("""\b(?:in|after)\s+$AMOUNT""")
    private val relativeLater = Regex("""\b$AMOUNT[a-z]*\s+(?:from now|later)""")
    private val amountOnly = Regex("""$AMOUNT[a-z]*""")
    private val dayWord = Regex("""\b(?:today|tonight|tomorrow|(?:mon|tues|wednes|thurs|fri|satur|sun)day|next (?:week|month)|this (?:morning|afternoon|evening|weekend))\b""")
    private val monthNames = Month.entries.associateBy { it.name.lowercase().take(3) }
    private const val MONTH = """(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*"""
    private val dayMonth = Regex("""\b(\d{1,2})(?:st|nd|rd|th)?\s+(?:of\s+)?$MONTH\b(?:,?\s+(20\d{2}))?""")
    private val monthDay = Regex("""\b$MONTH\s+(\d{1,2})(?:st|nd|rd|th)?\b(?![:.]\d)(?:,?\s+(20\d{2}))?""")
    private val clockWithHalf = Regex("""\b(\d{1,2})(?:[:.](\d{2}))?\s*(am|pm|a\.m|p\.m)\b""")
    private val clock24 = Regex("""(?<![\d-])(\d{1,2}):(\d{2})(?!\d)""")
    private val bareHour = Regex("""\bat\s+(\d{1,2})\b(?!\s*(?:st|nd|rd|th|[:.]\d))|\b(\d{1,2})\s*o'?clock""")

    private val numberWords = mapOf(
        "a" to 1L, "an" to 1L, "one" to 1L, "two" to 2L, "three" to 3L, "four" to 4L,
        "five" to 5L, "six" to 6L, "seven" to 7L, "eight" to 8L, "nine" to 9L, "ten" to 10L,
    )

    /** Whether the text names a time of day such as "9 am" or "17:30", not only a day. */
    fun hasClockTime(text: String): Boolean =
        toEnglish(text).let { clockWithHalf.containsMatchIn(it) || clock24.containsMatchIn(it) || "o'clock" in it }

    /** Whether the text says when something happens, by time, day or date. */
    fun mentionsWhen(text: String): Boolean = hasClockTime(text) || toEnglish(text).let { english ->
        listOf(relative, relativeLater, isoDate, dayMonth, monthDay, dayWord).any { it.containsMatchIn(english) }
    }

    private fun toEnglish(text: String): String = HindiTime.toEnglish(ThaiTime.toEnglish(text))

    /** Returns null when the phrase has no usable date or time. The result may be in the past. */
    fun parse(phrase: String, now: LocalDateTime): LocalDateTime? {
        val text = toEnglish(phrase.trim())
        if (text.isEmpty()) return null

        val time = timeIn(text)
        (relative.find(text) ?: relativeLater.find(text) ?: amountOnly.matchEntire(text))?.let { match ->
            val amount = match.groupValues[1].let { numberWords[it] ?: it.toLongOrNull() } ?: return null
            return when (match.groupValues[2]) {
                "min" -> now.plusMinutes(amount)
                "hour", "hr" -> now.plusHours(amount)
                "week" -> now.plusWeeks(amount).with(time ?: DEFAULT_TIME)
                "month" -> now.plusMonths(amount).with(time ?: DEFAULT_TIME)
                else -> now.plusDays(amount).with(time ?: DEFAULT_TIME)
            }.withSecond(0).withNano(0)
        }

        val date = dateIn(text, now.toLocalDate())
        return when {
            date != null -> date.atTime(time ?: DEFAULT_TIME)
            // "at 5 pm" on its own means the next time it's 5 pm.
            time != null -> now.toLocalDate().atTime(time).let { if (it.isAfter(now)) it else it.plusDays(1) }
            else -> null
        }
    }

    private fun dateIn(text: String, today: LocalDate): LocalDate? {
        isoDate.find(text)?.let { m -> return date(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt()) }
        dayMonth.find(text)?.let { m -> return calendarDate(m.groupValues[1], m.groupValues[2], m.groupValues[3], today) }
        monthDay.find(text)?.let { m -> return calendarDate(m.groupValues[2], m.groupValues[1], m.groupValues[3], today) }
        return when {
            "day after tomorrow" in text -> today.plusDays(2)
            "tomorrow" in text -> today.plusDays(1)
            listOf("today", "tonight", "this morning", "this afternoon", "this evening").any { it in text } -> today
            "next week" in text -> today.plusWeeks(1)
            "next month" in text -> today.plusMonths(1)
            "weekend" in text -> today.with(TemporalAdjusters.nextOrSame(DayOfWeek.SATURDAY))
            else -> DayOfWeek.entries
                .firstOrNull { day -> Regex("""\b${day.name.lowercase().take(3)}(?:${day.name.lowercase().drop(3)}|s|rs|nes|urs)?\b""").containsMatchIn(text) }
                ?.let { today.with(TemporalAdjusters.next(it)) }
        }
    }

    private fun calendarDate(day: String, month: String, year: String, today: LocalDate): LocalDate? {
        val monthValue = monthNames.getValue(month).value
        if (year.isNotEmpty()) return date(year.toInt(), monthValue, day.toInt())
        // Without a year, "5 January" said in December means the coming January.
        val thisYear = date(today.year, monthValue, day.toInt()) ?: return null
        return if (thisYear.isBefore(today)) thisYear.plusYears(1) else thisYear
    }

    private fun date(year: Int, month: Int, day: Int): LocalDate? = runCatching { LocalDate.of(year, month, day) }.getOrNull()

    private fun timeIn(text: String): LocalTime? {
        clockWithHalf.find(text)?.let { m ->
            val hour = m.groupValues[1].toInt()
            if (hour in 1..12) {
                val pm = m.groupValues[3].startsWith("p")
                return time(hour % 12 + if (pm) 12 else 0, m.groupValues[2].ifEmpty { "0" }.toInt())
            }
        }
        clock24.find(text)?.let { m ->
            val hour = m.groupValues[1]
            // "05:30" is a 24-hour time; "5:30" is how someone says it.
            val isSpoken = !hour.startsWith("0")
            return time(if (isSpoken) spokenHour(hour.toInt(), text) else hour.toInt(), m.groupValues[2].toInt())
        }
        bareHour.find(text)?.let { m -> return time(spokenHour((m.groupValues[1] + m.groupValues[2]).toInt(), text), 0) }
        return when {
            "morning" in text -> DEFAULT_TIME
            "noon" in text && "afternoon" !in text -> LocalTime.NOON
            "afternoon" in text -> LocalTime.of(15, 0)
            "evening" in text -> LocalTime.of(18, 0)
            "night" in text -> LocalTime.of(20, 0)
            else -> null
        }
    }

    /** "At 5" nearly always means the afternoon; "at 9" the morning unless evening is mentioned. */
    private fun spokenHour(hour: Int, text: String): Int {
        val isLate = listOf("afternoon", "evening", "tonight", "night").any { it in text }
        val isPm = hour in 1..11 && (isLate || (hour in 1..7 && "morning" !in text))
        return if (isPm) hour + 12 else hour
    }

    private fun time(hour: Int, minute: Int): LocalTime? = runCatching { LocalTime.of(hour, minute) }.getOrNull()
}
