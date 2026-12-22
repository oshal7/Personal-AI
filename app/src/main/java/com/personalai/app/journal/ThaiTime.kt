package com.personalai.app.journal

/**
 * Rewrites Thai time words as English ones: "พรุ่งนี้ 9 โมงเช้า" becomes "tomorrow 9 am". Thai has no
 * spaces between words, so parts of the text are replaced, longest words first.
 */
internal object ThaiTime {
    private val thai = Regex("""[\u0E00-\u0E7F]""")

    private val numbers = listOf(
        "สิบสอง" to 12, "สิบเอ็ด" to 11, "หนึ่ง" to 1, "สอง" to 2, "สาม" to 3, "สี่" to 4, "ห้า" to 5,
        "หก" to 6, "เจ็ด" to 7, "แปด" to 8, "เก้า" to 9, "สิบ" to 10,
    )
    private const val UNIT = "(?=\\s*(?:โมง|ทุ่ม|นาที|ชั่วโมง|วัน|สัปดาห์|อาทิตย์|เดือน|นาฬิกา))"
    private const val HOUR = """(\d{1,2})"""

    /** The Thai day is told in four parts, each with its own way of counting the hours. */
    private val clock: List<Pair<Regex, (Int) -> Int>> = listOf(
        Regex("""ตี\s*$HOUR(\s*ครึ่ง)?""") to { hour -> hour },
        Regex("""$HOUR\s*ทุ่ม(\s*ครึ่ง)?""") to { hour -> if (hour <= 5) hour + 18 else hour + 12 },
        Regex("""บ่าย\s*(?:โมง|$HOUR(?:\s*โมง)?)(\s*ครึ่ง)?""") to { hour -> hour + 12 },
        Regex("""$HOUR\s*โมง(\s*ครึ่ง)?\s*เย็น""") to { hour -> hour + 12 },
        Regex("""$HOUR\s*โมง(\s*ครึ่ง)?(?:\s*เช้า)?""") to { hour -> hour },
        Regex("""$HOUR\s*นาฬิกา(\s*ครึ่ง)?""") to { hour -> hour },
    )

    private val words = listOf(
        "เที่ยงคืน" to "23:59", "เที่ยง" to "noon",
        "มะรืนนี้" to "day after tomorrow", "มะรืน" to "day after tomorrow", "พรุ่งนี้" to "tomorrow",
        "วันนี้" to "today", "คืนนี้" to "tonight", "เย็นนี้" to "this evening", "บ่ายนี้" to "this afternoon", "เช้านี้" to "this morning",
        "สัปดาห์หน้า" to "next week", "อาทิตย์หน้า" to "next week", "เดือนหน้า" to "next month",
        "สุดสัปดาห์" to "weekend", "เสาร์อาทิตย์" to "weekend",
        "วันจันทร์" to "monday", "วันอังคาร" to "tuesday", "วันพุธ" to "wednesday", "วันพฤหัสบดี" to "thursday",
        "วันพฤหัส" to "thursday", "วันศุกร์" to "friday", "วันเสาร์" to "saturday", "วันอาทิตย์" to "sunday",
        "มกราคม" to "january", "กุมภาพันธ์" to "february", "มีนาคม" to "march", "เมษายน" to "april",
        "พฤษภาคม" to "may", "มิถุนายน" to "june", "กรกฎาคม" to "july", "สิงหาคม" to "august",
        "กันยายน" to "september", "ตุลาคม" to "october", "พฤศจิกายน" to "november", "ธันวาคม" to "december",
        "อีก" to "in", "นาที" to "minutes", "ชั่วโมง" to "hours", "สัปดาห์" to "weeks", "อาทิตย์" to "weeks", "เดือน" to "months",
        "วันที่" to "", "วัน" to "days",
        "เช้า" to "morning", "บ่าย" to "afternoon", "เย็น" to "evening", "กลางคืน" to "night",
    )

    fun toEnglish(text: String): String {
        if (!thai.containsMatchIn(text)) return text
        var result = text.map { if (it in '๐'..'๙') '0' + (it - '๐') else it }.joinToString("")
        for ((word, number) in numbers) {
            result = result.replace(Regex("$word$UNIT|(?<=ตี)\\s*$word|(?<=บ่าย)\\s*$word"), " $number")
        }
        for ((pattern, toHour24) in clock) {
            result = pattern.replace(result) { match ->
                val hour = toHour24(match.groupValues[1].toIntOrNull() ?: 1) % 24
                val minute = if (match.groupValues[2].isEmpty()) "00" else "30"
                // Written with am or pm, so it isn't guessed again from the hour alone.
                " ${if (hour % 12 == 0) 12 else hour % 12}:$minute ${if (hour < 12) "am" else "pm"} "
            }
        }
        for ((word, english) in words) result = result.replace(word, " $english ")
        return result.replace(Regex("""\s+"""), " ").trim()
    }
}
