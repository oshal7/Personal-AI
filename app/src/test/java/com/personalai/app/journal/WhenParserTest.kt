package com.personalai.app.journal

import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WhenParserTest {

    /** A Tuesday. */
    private val now = LocalDateTime.of(2026, 12, 22, 14, 30)

    private fun check(phrase: String, expected: String?) =
        assertEquals(phrase, expected?.let(LocalDateTime::parse), WhenParser.parse(phrase, now))

    @Test
    fun `relative days`() {
        check("tomorrow", "2026-12-23T09:00")
        check("tomorrow 5 pm", "2026-12-23T17:00")
        check("Tomorrow at 10:30 am", "2026-12-23T10:30")
        check("day after tomorrow", "2026-12-24T09:00")
        check("tomorrow evening", "2026-12-23T18:00")
        check("today at 6", "2026-12-22T18:00")
        check("tonight", "2026-12-22T20:00")
        check("next week", "2026-12-29T09:00")
    }

    @Test
    fun `offsets`() {
        check("in 20 minutes", "2026-12-22T14:50")
        check("in two hours", "2026-12-22T16:30")
        check("two hours from now", "2026-12-22T16:30")
        check("after 3 days", "2026-12-25T09:00")
        check("in a week at 11 am", "2026-12-29T11:00")
    }

    @Test
    fun `weekdays are always in the future`() {
        check("Friday morning", "2026-12-25T09:00")
        check("on Sunday at 7", "2026-12-27T19:00")
        check("next Tuesday", "2026-12-29T09:00")
        check("weekend", "2026-12-26T09:00")
    }

    @Test
    fun `calendar dates roll into next year`() {
        check("5 January", "2027-01-05T09:00")
        check("Jan 5th at 4 pm", "2027-01-05T16:00")
        check("31st of December, 11:45 pm", "2026-12-31T23:45")
        check("2026-12-28 18:15", "2026-12-28T18:15")
    }

    @Test
    fun `a time alone means its next occurrence`() {
        check("5 pm", "2026-12-22T17:00")
        check("at 9 am", "2026-12-23T09:00")
        check("9 o'clock at night", "2026-12-22T21:00")
        check("12 am", "2026-12-23T00:00")
    }

    @Test
    fun `spoken half hours`() {
        check("tomorrow at 5:30", "2026-12-23T17:30")
        check("tomorrow morning 6:30", "2026-12-23T06:30")
        check("tomorrow 05:30", "2026-12-23T05:30")
    }

    @Test
    fun `Hindi and Hinglish`() {
        check("कल सुबह 10 बजे", "2026-12-23T10:00")
        check("परसों शाम", "2026-12-24T18:00")
        check("दो घंटे बाद", "2026-12-22T16:30")
        check("डेढ़ घंटे बाद", "2026-12-22T16:00")
        check("शुक्रवार को साढ़े पाँच बजे", "2026-12-25T17:30")
        check("कल पौने नौ बजे", "2026-12-23T08:45")
        check("५ जनवरी", "2027-01-05T09:00")
        check("अगले हफ्ते", "2026-12-29T09:00")
        check("Friday को", "2026-12-25T09:00")
        check("kal shaam 6 baje", "2026-12-23T18:00")
        check("aaj raat 9 baje", "2026-12-22T21:00")
    }

    @Test
    fun `Thai`() {
        check("พรุ่งนี้ 9 โมงเช้า", "2026-12-23T09:00")
        check("พรุ่งนี้เก้าโมงเช้า", "2026-12-23T09:00")
        check("วันนี้ 5 โมงเย็น", "2026-12-22T17:00")
        check("มะรืนนี้บ่าย 2 โมง", "2026-12-24T14:00")
        check("บ่ายสามโมงครึ่ง", "2026-12-22T15:30")
        check("คืนนี้ 2 ทุ่ม", "2026-12-22T20:00")
        check("พรุ่งนี้ตีห้า", "2026-12-23T05:00")
        check("พรุ่งนี้เที่ยง", "2026-12-23T12:00")
        check("อีก 20 นาที", "2026-12-22T14:50")
        check("อีกสองชั่วโมง", "2026-12-22T16:30")
        check("วันศุกร์ 10 โมง", "2026-12-25T10:00")
        check("วันที่ 5 มกราคม", "2027-01-05T09:00")
        check("อาทิตย์หน้า", "2026-12-29T09:00")
        check("เตือนฉันพรุ่งนี้ 9 โมงเช้าให้ไปสนามบิน", "2026-12-23T09:00")
    }

    @Test
    fun `an amount of time alone counts from now`() = check("20 minutes", "2026-12-22T14:50")

    @Test
    fun `tells sentences with a time from those without`() {
        for (text in listOf("Call mom on Sunday", "Turn off the oven in 20 minutes", "Pay rent on 1 January", "बैंक जाना परसों शाम को")) {
            assertTrue(text, WhenParser.mentionsWhen(text))
        }
        for (text in listOf("Buy sun cream", "Read the March report", "Marry the plan with the budget")) {
            assertFalse(text, WhenParser.mentionsWhen(text))
        }
    }

    @Test
    fun `phrases without a usable time are rejected`() {
        for (phrase in listOf("", "soon", "when I get home", "sometime", "31 February")) {
            assertNull(phrase, WhenParser.parse(phrase, now))
        }
    }
}
