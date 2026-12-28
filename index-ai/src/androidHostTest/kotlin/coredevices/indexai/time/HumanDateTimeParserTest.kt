package coredevices.indexai.time

import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.number
import kotlinx.datetime.toInstant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class HumanDateTimeParserTest {

    // Fixed reference time: Wednesday, January 15, 2025 at 10:30 AM
    private val referenceDateTime = LocalDateTime(2025, 1, 15, 10, 30)
    private val parser = parserAt(referenceDateTime)

    private fun parserAt(reference: LocalDateTime) = HumanDateTimeParser(object : Clock {
        override fun now(): kotlin.time.Instant = reference.toInstant(TimeZone.UTC)
    }, TimeZone.UTC)

    // ===== RELATIVE DURATION TESTS =====

    @Test
    fun testRelativeInMinutes() {
        val result = parser.parse("in 30 minutes")
        assertIs<InterpretedDateTime.Relative>(result)
        assertEquals(30.minutes, result.duration)
    }

    @Test
    fun testRelativeInHours() {
        val result = parser.parse("in 3 hours")
        assertIs<InterpretedDateTime.Relative>(result)
        assertEquals(3.hours, result.duration)
    }

    @Test
    fun testRelativeInDays() {
        val result = parser.parse("in 5 days")
        assertIs<InterpretedDateTime.Relative>(result)
        assertEquals(5.days, result.duration)
    }

    @Test
    fun testRelativeInWeeks() {
        val result = parser.parse("in 2 weeks")
        assertIs<InterpretedDateTime.Relative>(result)
        assertEquals(14.days, result.duration)
    }

    @Test
    fun testRelativeInSeconds() {
        val result = parser.parse("in 45 seconds")
        assertIs<InterpretedDateTime.Relative>(result)
        assertEquals(45.seconds, result.duration)
    }

    @Test
    fun testRelativeSingularUnit() {
        val result = parser.parse("in 1 hour")
        assertIs<InterpretedDateTime.Relative>(result)
        assertEquals(1.hours, result.duration)
    }

    @Test
    fun testRelativeFromNow() {
        val result = parser.parse("3 hours from now")
        assertIs<InterpretedDateTime.Relative>(result)
        assertEquals(3.hours, result.duration)
    }

    @Test
    fun testRelativeMinutesFromNow() {
        val result = parser.parse("45 minutes from now")
        assertIs<InterpretedDateTime.Relative>(result)
        assertEquals(45.minutes, result.duration)
    }

    // ===== HUMAN QUANTIFIER TESTS =====

    @Test
    fun testRelativeAnHour() {
        val result = parser.parse("in an hour")
        assertIs<InterpretedDateTime.Relative>(result)
        assertEquals(1.hours, result.duration)
    }

    @Test
    fun testRelativeADay() {
        val result = parser.parse("in a day")
        assertIs<InterpretedDateTime.Relative>(result)
        assertEquals(1.days, result.duration)
    }

    @Test
    fun testRelativeAMinute() {
        val result = parser.parse("in a minute")
        assertIs<InterpretedDateTime.Relative>(result)
        assertEquals(1.minutes, result.duration)
    }

    @Test
    fun testRelativeOneHour() {
        val result = parser.parse("in one hour")
        assertIs<InterpretedDateTime.Relative>(result)
        assertEquals(1.hours, result.duration)
    }

    @Test
    fun testRelativeCoupleHours() {
        val result = parser.parse("in a couple hours")
        assertIs<InterpretedDateTime.Relative>(result)
        assertEquals(2.hours, result.duration)
    }

    @Test
    fun testRelativeCoupleOfHours() {
        val result = parser.parse("in a couple of hours")
        assertIs<InterpretedDateTime.Relative>(result)
        assertEquals(2.hours, result.duration)
    }

    @Test
    fun testRelativeFewMinutes() {
        val result = parser.parse("in a few minutes")
        assertIs<InterpretedDateTime.Relative>(result)
        assertEquals(3.minutes, result.duration)
    }

    @Test
    fun testRelativeSeveralDays() {
        val result = parser.parse("in several days")
        assertIs<InterpretedDateTime.Relative>(result)
        assertEquals(5.days, result.duration)
    }

    @Test
    fun testRelativeHalfAnHour() {
        val result = parser.parse("in half an hour")
        assertIs<InterpretedDateTime.Relative>(result)
        assertEquals(30.minutes, result.duration)
    }

    @Test
    fun testRelativeHalfADay() {
        val result = parser.parse("in half a day")
        assertIs<InterpretedDateTime.Relative>(result)
        assertEquals(12.hours, result.duration)
    }

    @Test
    fun testRelativeHalfAnHourFromNow() {
        val result = parser.parse("half an hour from now")
        assertIs<InterpretedDateTime.Relative>(result)
        assertEquals(30.minutes, result.duration)
    }

    @Test
    fun testRelativeCoupleMinutesFromNow() {
        val result = parser.parse("a couple minutes from now")
        assertIs<InterpretedDateTime.Relative>(result)
        assertEquals(2.minutes, result.duration)
    }

    @Test
    fun testRelativeFewHoursFromNow() {
        val result = parser.parse("a few hours from now")
        assertIs<InterpretedDateTime.Relative>(result)
        assertEquals(3.hours, result.duration)
    }

    // ===== COMPOUND DURATION TESTS =====

    @Test
    fun testCompoundInHoursAndMinutes() {
        val result = parser.parse("in 1 hour and 10 minutes")
        assertIs<InterpretedDateTime.Relative>(result)
        assertEquals(70.minutes, result.duration)
    }

    @Test
    fun testCompoundInHoursMinutesNoAnd() {
        val result = parser.parse("in 1 hour 10 minutes")
        assertIs<InterpretedDateTime.Relative>(result)
        assertEquals(70.minutes, result.duration)
    }

    @Test
    fun testCompoundWordHoursAndMinutes() {
        val result = parser.parse("in one hour and ten minutes")
        assertIs<InterpretedDateTime.Relative>(result)
        assertEquals(70.minutes, result.duration)
    }

    @Test
    fun testCompoundWordHoursMinutesNoAnd() {
        val result = parser.parse("one hour ten minutes")
        assertIs<InterpretedDateTime.Relative>(result)
        assertEquals(70.minutes, result.duration)
    }

    @Test
    fun testCompoundWordHoursMinutesCommaNoAnd() {
        val result = parser.parse("one hour, ten minutes")
        assertIs<InterpretedDateTime.Relative>(result)
        assertEquals(70.minutes, result.duration)
    }

    @Test
    fun testCompoundTwoHoursThirtyMinutes() {
        val result = parser.parse("in 2 hours and 30 minutes")
        assertIs<InterpretedDateTime.Relative>(result)
        assertEquals(150.minutes, result.duration)
    }

    @Test
    fun testCompoundTwoHoursThirtyMinutesNoAnd() {
        val result = parser.parse("in 2 hours 30 minutes")
        assertIs<InterpretedDateTime.Relative>(result)
        assertEquals(150.minutes, result.duration)
    }

    @Test
    fun testCompoundFromNow() {
        val result = parser.parse("1 hour and 30 minutes from now")
        assertIs<InterpretedDateTime.Relative>(result)
        assertEquals(90.minutes, result.duration)
    }

    @Test
    fun testCompoundFromNowNoAnd() {
        val result = parser.parse("1 hour 30 minutes from now")
        assertIs<InterpretedDateTime.Relative>(result)
        assertEquals(90.minutes, result.duration)
    }

    @Test
    fun testCompoundDayAndHours() {
        val result = parser.parse("in 1 day and 3 hours")
        assertIs<InterpretedDateTime.Relative>(result)
        assertEquals(27.hours, result.duration)
    }

    @Test
    fun testCompoundMinutesAndSeconds() {
        val result = parser.parse("in 45 minutes and 30 seconds")
        assertIs<InterpretedDateTime.Relative>(result)
        assertEquals(45.minutes + 30.seconds, result.duration)
    }

    @Test
    fun testCompoundStandaloneNoIn() {
        val result = parser.parse("1 hour 10 minutes")
        assertIs<InterpretedDateTime.Relative>(result)
        assertEquals(70.minutes, result.duration)
    }

    // ===== WORD NUMBER TESTS =====

    @Test
    fun testRelativeInTwoHours() {
        val result = parser.parse("in two hours")
        assertIs<InterpretedDateTime.Relative>(result)
        assertEquals(2.hours, result.duration)
    }

    @Test
    fun testRelativeInThreeMinutes() {
        val result = parser.parse("in three minutes")
        assertIs<InterpretedDateTime.Relative>(result)
        assertEquals(3.minutes, result.duration)
    }

    @Test
    fun testRelativeInFiveDays() {
        val result = parser.parse("in five days")
        assertIs<InterpretedDateTime.Relative>(result)
        assertEquals(5.days, result.duration)
    }

    @Test
    fun testRelativeInTenMinutes() {
        val result = parser.parse("in ten minutes")
        assertIs<InterpretedDateTime.Relative>(result)
        assertEquals(10.minutes, result.duration)
    }

    @Test
    fun testRelativeInTwelveHours() {
        val result = parser.parse("in twelve hours")
        assertIs<InterpretedDateTime.Relative>(result)
        assertEquals(12.hours, result.duration)
    }

    @Test
    fun testRelativeInTwentyMinutes() {
        val result = parser.parse("in twenty minutes")
        assertIs<InterpretedDateTime.Relative>(result)
        assertEquals(20.minutes, result.duration)
    }

    @Test
    fun testRelativeThreeHoursFromNow() {
        val result = parser.parse("three hours from now")
        assertIs<InterpretedDateTime.Relative>(result)
        assertEquals(3.hours, result.duration)
    }

    @Test
    fun testRelativeStandaloneTwoMinutes() {
        val result = parser.parse("two minutes")
        assertIs<InterpretedDateTime.Relative>(result)
        assertEquals(2.minutes, result.duration)
    }

    @Test
    fun testRelativeInSixMonths() {
        val result = parser.parse("in six months")
        assertIs<InterpretedDateTime.Relative>(result)
        assertEquals(DatePeriod(months = 6), result.period)
    }

    @Test
    fun testRelativeInTwoWeeks() {
        val result = parser.parse("in two weeks")
        assertIs<InterpretedDateTime.Relative>(result)
        assertEquals(14.days, result.duration)
    }

    @Test
    fun testParseFromMessageExtractsWordNumber() {
        val result = parser.parseFromMessage("remind me in two hours to call mom")
        assertIs<InterpretedDateTime.Relative>(result?.dateTime)
        assertEquals(2.hours, (result?.dateTime as InterpretedDateTime.Relative).duration)
        assertEquals("in two hours", result.matchedText.lowercase())
    }

    // ===== STANDALONE DURATION TESTS =====

    @Test
    fun testRelativeStandaloneMinutes() {
        val result = parser.parse("5 minutes")
        assertIs<InterpretedDateTime.Relative>(result)
        assertEquals(5.minutes, result.duration)
    }

    @Test
    fun testRelativeStandaloneHours() {
        val result = parser.parse("2 hours")
        assertIs<InterpretedDateTime.Relative>(result)
        assertEquals(2.hours, result.duration)
    }

    @Test
    fun testRelativeStandaloneSeconds() {
        val result = parser.parse("30 seconds")
        assertIs<InterpretedDateTime.Relative>(result)
        assertEquals(30.seconds, result.duration)
    }

    @Test
    fun testRelativeStandaloneDays() {
        val result = parser.parse("3 days")
        assertIs<InterpretedDateTime.Relative>(result)
        assertEquals(3.days, result.duration)
    }

    @Test
    fun testRelativeStandaloneSingular() {
        val result = parser.parse("1 hour")
        assertIs<InterpretedDateTime.Relative>(result)
        assertEquals(1.hours, result.duration)
    }

    @Test
    fun testRelativeStandaloneAnHour() {
        val result = parser.parse("an hour")
        assertIs<InterpretedDateTime.Relative>(result)
        assertEquals(1.hours, result.duration)
    }

    @Test
    fun testRelativeStandaloneCoupleMinutes() {
        val result = parser.parse("a couple minutes")
        assertIs<InterpretedDateTime.Relative>(result)
        assertEquals(2.minutes, result.duration)
    }

    // ===== RELATIVE MONTH/YEAR TESTS =====

    @Test
    fun testRelativeInMonths() {
        val result = parser.parse("in 6 months")
        assertIs<InterpretedDateTime.Relative>(result)
        assertEquals(DatePeriod(months = 6), result.period)
        assertEquals(Duration.ZERO, result.duration)
    }

    @Test
    fun testRelativeInAMonth() {
        val result = parser.parse("in a month")
        assertIs<InterpretedDateTime.Relative>(result)
        assertEquals(DatePeriod(months = 1), result.period)
    }

    @Test
    fun testRelativeInAYear() {
        val result = parser.parse("in 1 year")
        assertIs<InterpretedDateTime.Relative>(result)
        assertEquals(DatePeriod(years = 1), result.period)
    }

    @Test
    fun testRelativeInYears() {
        val result = parser.parse("in 2 years")
        assertIs<InterpretedDateTime.Relative>(result)
        assertEquals(DatePeriod(years = 2), result.period)
    }

    @Test
    fun testRelativeMonthsFromNow() {
        val result = parser.parse("6 months from now")
        assertIs<InterpretedDateTime.Relative>(result)
        assertEquals(DatePeriod(months = 6), result.period)
    }

    @Test
    fun testRelativeAYearFromNow() {
        val result = parser.parse("a year from now")
        assertIs<InterpretedDateTime.Relative>(result)
        assertEquals(DatePeriod(years = 1), result.period)
    }

    @Test
    fun testRelativeStandaloneMonths() {
        val result = parser.parse("3 months")
        assertIs<InterpretedDateTime.Relative>(result)
        assertEquals(DatePeriod(months = 3), result.period)
    }

    // ===== ABSOLUTE TIME TESTS =====

    @Test
    fun testAbsoluteTimeAt3pm() {
        val result = parser.parse("at 3pm")
        assertIs<InterpretedDateTime.AbsoluteTime>(result)
        assertEquals(LocalTime(15, 0), result.time)
    }

    @Test
    fun testAbsoluteTimeAt3am() {
        val result = parser.parse("at 3am")
        assertIs<InterpretedDateTime.AbsoluteTime>(result)
        assertEquals(LocalTime(3, 0), result.time)
    }

    @Test
    fun testAbsoluteTimeAt12pm() {
        val result = parser.parse("at 12pm")
        assertIs<InterpretedDateTime.AbsoluteTime>(result)
        assertEquals(LocalTime(12, 0), result.time)
    }

    @Test
    fun testAbsoluteTimeAt12am() {
        val result = parser.parse("at 12am")
        assertIs<InterpretedDateTime.AbsoluteTime>(result)
        assertEquals(LocalTime(0, 0), result.time)
    }

    @Test
    fun testAbsoluteTimeWithMinutes() {
        val result = parser.parse("at 3:30pm")
        assertIs<InterpretedDateTime.AbsoluteTime>(result)
        assertEquals(LocalTime(15, 30), result.time)
    }

    @Test
    fun testAbsoluteTime24HourFormat() {
        val result = parser.parse("at 15:00")
        assertIs<InterpretedDateTime.AbsoluteTime>(result)
        assertEquals(LocalTime(15, 0), result.time)
    }

    @Test
    fun testAbsoluteTime24HourFormatWithMinutes() {
        val result = parser.parse("at 08:45")
        assertIs<InterpretedDateTime.AbsoluteTime>(result)
        assertEquals(LocalTime(8, 45), result.time)
    }

    @Test
    fun testAbsoluteTimeWithoutAt() {
        val result = parser.parse("3pm")
        assertIs<InterpretedDateTime.AbsoluteTime>(result)
        assertEquals(LocalTime(15, 0), result.time)
    }

    @Test
    fun testAbsoluteTime24HourWithoutAt() {
        val result = parser.parse("15:00")
        assertIs<InterpretedDateTime.AbsoluteTime>(result)
        assertEquals(LocalTime(15, 0), result.time)
    }

    @Test
    fun testAbsoluteTimeWithSpaceBeforeAmPm() {
        val result = parser.parse("at 3:30 pm")
        assertIs<InterpretedDateTime.AbsoluteTime>(result)
        assertEquals(LocalTime(15, 30), result.time)
    }

    @Test
    fun testGermanReminderTime() {
        val expected = InterpretedDateTime.AbsoluteTime(LocalTime(10, 15))
        val prefix = "Erinnerung "
        for (phrase in listOf("10.15 Uhr", "um 10.15 Uhr", "10:15 Uhr", "um 10:15 Uhr")) {
            assertEquals(expected, parser.parse(phrase))
            val message = "$prefix$phrase - Brötchen einkaufen"
            val reminder = assertNotNull(parser.parseFromMessage(message))
            assertEquals(expected, reminder.dateTime)
            assertEquals(phrase, reminder.matchedText)
            assertEquals(prefix.length until (prefix.length + phrase.length), reminder.range)
        }
    }

    @Test
    fun testGermanTimeBoundaries() {
        assertNull(parser.parse("10.15"))
        assertNull(parser.parseFromMessage("Preis 10.15 Euro"))
        for (separator in listOf(".", ":")) {
            assertEquals(InterpretedDateTime.AbsoluteTime(LocalTime(0, 0)), parser.parse("00${separator}00 Uhr"))
            assertEquals(InterpretedDateTime.AbsoluteTime(LocalTime(23, 59)), parser.parse("23${separator}59 Uhr"))
            for (invalid in listOf("24${separator}00 Uhr", "10${separator}60 Uhr", "10${separator}15 Uhrzeit")) {
                assertNull(parser.parse(invalid), invalid)
                assertNull(parser.parseFromMessage("Erinnerung um $invalid"), invalid)
            }
        }
    }

    @Test
    fun testAbsoluteTimeWithDottedAmPm() {
        val result = parser.parse("at 3:30 p.m.")
        assertIs<InterpretedDateTime.AbsoluteTime>(result)
        assertEquals(LocalTime(15, 30), result.time)
    }

    @Test
    fun testAbsoluteTimeWithDottedAm() {
        val result = parser.parse("at 9 a.m.")
        assertIs<InterpretedDateTime.AbsoluteTime>(result)
        assertEquals(LocalTime(9, 0), result.time)
    }

    @Test
    fun testAbsoluteTimeFlagsExplicitAmPm() {
        val withAm = parser.parse("at 11 a.m.")
        assertIs<InterpretedDateTime.AbsoluteTime>(withAm)
        assertEquals(true, withAm.amPmExplicit)

        val withPm = parser.parse("3pm")
        assertIs<InterpretedDateTime.AbsoluteTime>(withPm)
        assertEquals(true, withPm.amPmExplicit)
    }

    @Test
    fun testAbsoluteTimeFlagsBareNumberAsNotExplicit() {
        val result = parser.parse("at 15:00")
        assertIs<InterpretedDateTime.AbsoluteTime>(result)
        assertEquals(false, result.amPmExplicit)
    }

    @Test
    fun testAbsoluteDateTimeWithDottedPm() {
        val result = parser.parse("tomorrow at 3 p.m.")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 1, 16, 15, 0), result.dateTime)
    }

    @Test
    fun testAbsoluteFuzzyDateTimeMorning() {
        val result = parser.parse("tomorrow morning")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 1, 16, 9, 0), result.dateTime)
    }

    @Test
    fun testAbsoluteFuzzyDateTimeThisMorning() {
        val result = parser.parse("this morning")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 1, 15, 9, 0), result.dateTime)
    }

    @Test
    fun testAbsoluteFuzzyDateTimeEvening() {
        val result = parser.parse("tomorrow evening")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 1, 16, 19, 0), result.dateTime)
    }

    @Test
    fun testAbsoluteFuzzyDateTimeThisEvening() {
        val result = parser.parse("this evening")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 1, 15, 19, 0), result.dateTime)
    }

    @Test
    fun testAbsoluteFuzzyDateTimeAfternoon() {
        val result = parser.parse("tomorrow afternoon")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 1, 16, 14, 0), result.dateTime)
    }

    @Test
    fun testAbsoluteFuzzyDateTimeThisAfternoon() {
        val result = parser.parse("this afternoon")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 1, 15, 14, 0), result.dateTime)
    }

    @Test
    fun testAbsoluteFuzzyDateTimeNight() {
        val result = parser.parse("tomorrow night")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 1, 16, 21, 0), result.dateTime)
    }

    @Test
    fun testExplicitTimeBeatsTimeOfDayWord() {
        val result = parser.parse("tomorrow morning at 7:45 a.m.")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 1, 16, 7, 45), result.dateTime)
    }

    @Test
    fun testExplicitTimeBeforeTimeOfDayWord() {
        val result = parser.parse("at 7:45 tomorrow morning")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 1, 16, 7, 45), result.dateTime)
    }

    @Test
    fun testExplicitBareHourWithEvening() {
        val result = parser.parse("tomorrow evening at 7")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 1, 16, 19, 0), result.dateTime)
    }

    @Test
    fun testExplicitBareHourWithMorning() {
        val result = parser.parse("tomorrow morning at 8")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 1, 16, 8, 0), result.dateTime)
    }

    // ===== NAMED TIME TESTS =====

    @Test
    fun testAbsoluteTimeAtNoon() {
        val result = parser.parse("at noon")
        assertIs<InterpretedDateTime.AbsoluteTime>(result)
        assertEquals(LocalTime(12, 0), result.time)
    }

    @Test
    fun testAbsoluteTimeAtMidnight() {
        val result = parser.parse("at midnight")
        assertIs<InterpretedDateTime.AbsoluteTime>(result)
        assertEquals(LocalTime(0, 0), result.time)
    }

    @Test
    fun testAbsoluteDateTimeDayOfWeekAtNoon() {
        val result = parser.parse("friday at noon")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 1, 17, 12, 0), result.dateTime)
    }

    @Test
    fun testAbsoluteDateTimeDayOfWeekThenMonthDayAtTime() {
        val result = parser.parse("Wednesday, November 4, at 7 pm")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 11, 4, 19, 0), result.dateTime)
    }

    @Test
    fun testAbsoluteDateTimeDayOfWeekThenOrdinalMonthDayAtTime() {
        val result = parser.parse("Wednesday, September 2nd, at 11am")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 9, 2, 11, 0), result.dateTime)
    }

    @Test
    fun testAbsoluteDateTimeTomorrowAtMidnight() {
        val result = parser.parse("tomorrow at midnight")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 1, 16, 0, 0), result.dateTime)
    }

    @Test
    fun testAfternoonIsNotParsedAsNoon() {
        val result = parser.parse("tomorrow afternoon")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 1, 16, 14, 0), result.dateTime)
    }

    @Test
    fun testParseFromMessageDayOfWeekAtNoon() {
        val result = parser.parseFromMessage("lunch with sarah at noon on friday")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result?.dateTime)
        assertEquals(
            LocalDateTime(2025, 1, 17, 12, 0),
            (result?.dateTime as InterpretedDateTime.AbsoluteDateTime).dateTime,
        )
        // normalizeTimeExpressions rewrites "noon" -> "12 pm", so the extracted text is normalized.
        assertEquals("at 12:00 pm on friday", result.matchedText.lowercase())
    }
    
    @Test
    fun testBareTimeBeforeTimeOfDayWord() {
        val result = parser.parse("5:30 this afternoon")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 1, 15, 17, 30), result.dateTime)
    }

    @Test
    fun testBareTimeBeforeTomorrowMorningNotShiftedToPm() {
        val result = parser.parse("7:45 tomorrow morning")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 1, 16, 7, 45), result.dateTime)
    }

    @Test
    fun testBareHourBeforeTimeOfDayWord() {
        val result = parser.parse("5 this evening")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 1, 15, 17, 0), result.dateTime)
    }

    @Test
    fun testBareTimeWithAmPmBeforeTimeOfDayWord() {
        val result = parser.parse("5:30 pm this afternoon")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 1, 15, 17, 30), result.dateTime)
    }

    @Test
    fun testBareTwelveHourTimeBeforeTimeOfDayWordNotShifted() {
        val result = parser.parse("12:30 this afternoon")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 1, 15, 12, 30), result.dateTime)
    }

    @Test
    fun testDayOfWeekMorning() {
        // Reference is Wednesday Jan 15, so next Saturday is Jan 18
        val result = parser.parse("next saturday morning")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 1, 18, 9, 0), result.dateTime)
    }

    @Test
    fun testDayOfWeekMorningWithoutQualifier() {
        val result = parser.parse("saturday morning")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 1, 18, 9, 0), result.dateTime)
    }

    @Test
    fun testDayOfWeekAfternoon() {
        val result = parser.parse("on friday afternoon")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 1, 17, 14, 0), result.dateTime)
    }

    @Test
    fun testDayOfWeekEvening() {
        val result = parser.parse("monday evening")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 1, 20, 19, 0), result.dateTime)
    }

    @Test
    fun testDayOfWeekNight() {
        val result = parser.parse("sunday night")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 1, 19, 21, 0), result.dateTime)
    }

    @Test
    fun testExplicitTimeBeatsDayOfWeekTimeOfDayWord() {
        val result = parser.parse("saturday morning at 10 a.m.")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 1, 18, 10, 0), result.dateTime)
    }

    @Test
    fun testExplicitBareHourWithDayOfWeekEvening() {
        val result = parser.parse("saturday evening at 7")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 1, 18, 19, 0), result.dateTime)
    }

    // ===== ABSOLUTE DATE TESTS =====

    @Test
    fun testAbsoluteDateToday() {
        val result = parser.parse("today")
        assertIs<InterpretedDateTime.AbsoluteDate>(result)
        assertEquals(LocalDate(2025, 1, 15), result.date)
    }

    @Test
    fun testAbsoluteDateTomorrow() {
        val result = parser.parse("tomorrow")
        assertIs<InterpretedDateTime.AbsoluteDate>(result)
        assertEquals(LocalDate(2025, 1, 16), result.date)
    }

    @Test
    fun testAbsoluteDateNextMonday() {
        // Reference is Wednesday Jan 15, so next Monday is Jan 20
        val result = parser.parse("next monday")
        assertIs<InterpretedDateTime.AbsoluteDate>(result)
        assertEquals(LocalDate(2025, 1, 20), result.date)
    }

    @Test
    fun testAbsoluteDateOnFriday() {
        // Reference is Wednesday Jan 15, so Friday is Jan 17
        val result = parser.parse("on friday")
        assertIs<InterpretedDateTime.AbsoluteDate>(result)
        assertEquals(LocalDate(2025, 1, 17), result.date)
    }

    @Test
    fun testAbsoluteDateSameDay() {
        // Reference is Wednesday, asking for Wednesday should go to next week
        val result = parser.parse("wednesday")
        assertIs<InterpretedDateTime.AbsoluteDate>(result)
        assertEquals(LocalDate(2025, 1, 22), result.date)
    }

    @Test
    fun testAbsoluteDateMonthDay() {
        val result = parser.parse("february 14")
        assertIs<InterpretedDateTime.AbsoluteDate>(result)
        assertEquals(LocalDate(2025, 2, 14), result.date)
    }

    @Test
    fun testAbsoluteDateMonthDayWithOrdinal() {
        val result = parser.parse("march 1st")
        assertIs<InterpretedDateTime.AbsoluteDate>(result)
        assertEquals(LocalDate(2025, 3, 1), result.date)
    }

    @Test
    fun testAbsoluteDatePastDateRollsToNextYear() {
        // January 10 is in the past (reference is Jan 15), should roll to 2026
        val result = parser.parse("january 10")
        assertIs<InterpretedDateTime.AbsoluteDate>(result)
        assertEquals(LocalDate(2026, 1, 10), result.date)
    }

    @Test
    fun testAbsoluteDateMonthDayCommaYear() {
        val result = parser.parse("August 24, 2026")
        assertIs<InterpretedDateTime.AbsoluteDate>(result)
        assertEquals(LocalDate(2026, 8, 24), result.date)
    }

    @Test
    fun testAbsoluteDateMonthDayYear() {
        val result = parser.parse("august 24 2026")
        assertIs<InterpretedDateTime.AbsoluteDate>(result)
        assertEquals(LocalDate(2026, 8, 24), result.date)
    }

    @Test
    fun testAbsoluteDateMonthDayOrdinalCommaYear() {
        val result = parser.parse("march 1st, 2026")
        assertIs<InterpretedDateTime.AbsoluteDate>(result)
        assertEquals(LocalDate(2026, 3, 1), result.date)
    }

    @Test
    fun testAbsoluteDateMonthDayWordSingle() {
        val result = parser.parse("august twenty")
        assertIs<InterpretedDateTime.AbsoluteDate>(result)
        assertEquals(LocalDate(2025, 8, 20), result.date)
    }

    @Test
    fun testAbsoluteDateMonthDayWordOnes() {
        val result = parser.parse("march five")
        assertIs<InterpretedDateTime.AbsoluteDate>(result)
        assertEquals(LocalDate(2025, 3, 5), result.date)
    }

    @Test
    fun testAbsoluteDateMonthDayWordCompound() {
        val result = parser.parse("august twenty one")
        assertIs<InterpretedDateTime.AbsoluteDate>(result)
        assertEquals(LocalDate(2025, 8, 21), result.date)
    }

    @Test
    fun testAbsoluteDateMonthDayWordCompoundHyphenated() {
        val result = parser.parse("august twenty-one")
        assertIs<InterpretedDateTime.AbsoluteDate>(result)
        assertEquals(LocalDate(2025, 8, 21), result.date)
    }

    @Test
    fun testAbsoluteDateTimeMonthDayWordAtTime() {
        val result = parser.parse("august twenty at 3pm")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 8, 20, 15, 0), result.dateTime)
    }

    @Test
    fun testAbsoluteDateMonthDayOrdinalWord() {
        val result = parser.parse("december twentieth")
        assertIs<InterpretedDateTime.AbsoluteDate>(result)
        assertEquals(LocalDate(2025, 12, 20), result.date)
    }

    @Test
    fun testAbsoluteDateMonthDayOrdinalWordOnes() {
        val result = parser.parse("march first")
        assertIs<InterpretedDateTime.AbsoluteDate>(result)
        assertEquals(LocalDate(2025, 3, 1), result.date)
    }

    @Test
    fun testAbsoluteDateMonthDayOrdinalWordTeen() {
        val result = parser.parse("june twelfth")
        assertIs<InterpretedDateTime.AbsoluteDate>(result)
        assertEquals(LocalDate(2025, 6, 12), result.date)
    }

    @Test
    fun testAbsoluteDateMonthDayOrdinalWordCompound() {
        val result = parser.parse("august twenty third")
        assertIs<InterpretedDateTime.AbsoluteDate>(result)
        assertEquals(LocalDate(2025, 8, 23), result.date)
    }

    @Test
    fun testAbsoluteDateMonthDayOrdinalWordCompoundHyphenated() {
        val result = parser.parse("december thirty-first")
        assertIs<InterpretedDateTime.AbsoluteDate>(result)
        assertEquals(LocalDate(2025, 12, 31), result.date)
    }

    @Test
    fun testAbsoluteDateMonthDayOrdinalWordWithYear() {
        val result = parser.parse("march first, 2026")
        assertIs<InterpretedDateTime.AbsoluteDate>(result)
        assertEquals(LocalDate(2026, 3, 1), result.date)
    }

    @Test
    fun testAbsoluteDateTimeMonthDayOrdinalWordAtTime() {
        val result = parser.parse("december twentieth at 3pm")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 12, 20, 15, 0), result.dateTime)
    }

    @Test
    fun testAbsoluteDateTimeTimeBeforeMonthDayOrdinalWord() {
        val result = parser.parse("at 7pm on august twenty-first")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 8, 21, 19, 0), result.dateTime)
    }

    @Test
    fun testAbsoluteDateMonthDayOrdinalWordInvalidCompound() {
        assertNull(parser.parse("august twenty twentieth"))
    }

    @Test
    fun testAbsoluteDateWithExplicitYearDoesNotRollForward() {
        // January 10, 2025 is in the past but year is explicit — respect it
        val result = parser.parse("january 10, 2025")
        assertIs<InterpretedDateTime.AbsoluteDate>(result)
        assertEquals(LocalDate(2025, 1, 10), result.date)
    }

    @Test
    fun testAbsoluteDateNumericFormat() {
        val result = parser.parse("2/14")
        assertIs<InterpretedDateTime.AbsoluteDate>(result)
        assertEquals(LocalDate(2025, 2, 14), result.date)
    }

    // ===== WEEKEND TESTS =====

    @Test
    fun testWeekendResolvesToUpcomingSaturday() {
        // Reference is Wednesday Jan 15, 2025, so the upcoming Saturday is Jan 18
        val result = parser.parse("weekend")
        assertIs<InterpretedDateTime.AbsoluteDate>(result)
        assertEquals(LocalDate(2025, 1, 18), result.date)
    }

    @Test
    fun testThisWeekendResolvesToUpcomingSaturday() {
        val result = parser.parse("this weekend")
        assertIs<InterpretedDateTime.AbsoluteDate>(result)
        assertEquals(LocalDate(2025, 1, 18), result.date)
    }

    @Test
    fun testTheWeekendResolvesToUpcomingSaturday() {
        val result = parser.parse("the weekend")
        assertIs<InterpretedDateTime.AbsoluteDate>(result)
        assertEquals(LocalDate(2025, 1, 18), result.date)
    }

    @Test
    fun testNextWeekendResolvesToFollowingSaturday() {
        // Upcoming Saturday is Jan 18, so "next weekend" is the Saturday after, Jan 25
        val result = parser.parse("next weekend")
        assertIs<InterpretedDateTime.AbsoluteDate>(result)
        assertEquals(LocalDate(2025, 1, 25), result.date)
    }

    // ===== BARE DATE DEFAULT TIME TESTS =====

    private fun utc(dateTime: LocalDateTime) = dateTime.toInstant(TimeZone.UTC)

    @Test
    fun testTodayBefore9amResolvesTo9amToday() {
        val now = utc(LocalDateTime(2025, 1, 15, 7, 30))
        val result = InterpretedDateTime.AbsoluteDate(LocalDate(2025, 1, 15))
            .resolveDefaultTime(now, TimeZone.UTC)
        assertEquals(LocalDateTime(2025, 1, 15, 9, 0), result)
    }

    @Test
    fun testTodayAfter9amResolvesToShortlyAfterNow() {
        val now = utc(LocalDateTime(2025, 1, 15, 10, 36))
        val result = InterpretedDateTime.AbsoluteDate(LocalDate(2025, 1, 15))
            .resolveDefaultTime(now, TimeZone.UTC)
        assertEquals(LocalDateTime(2025, 1, 15, 10, 37), result)
    }

    @Test
    fun testTodaySyncedAfter9amResolvesToShortlyAfterNow() {
        // "today" was spoken before 9am, but the recording only reached the phone after 9am.
        val spoken = parserAt(LocalDateTime(2025, 1, 15, 8, 50)).parse("today")
        assertIs<InterpretedDateTime.AbsoluteDate>(spoken)
        val now = utc(LocalDateTime(2025, 1, 15, 9, 30))
        assertEquals(LocalDateTime(2025, 1, 15, 9, 31), spoken.resolveDefaultTime(now, TimeZone.UTC))
    }

    @Test
    fun testTomorrowAfter9amResolvesTo9amTomorrow() {
        val now = utc(LocalDateTime(2025, 1, 15, 10, 36))
        val result = InterpretedDateTime.AbsoluteDate(LocalDate(2025, 1, 16))
            .resolveDefaultTime(now, TimeZone.UTC)
        assertEquals(LocalDateTime(2025, 1, 16, 9, 0), result)
    }

    @Test
    fun testWeekendOnSaturdayBefore9amResolvesToSameDay() {
        // Today is Saturday and the default 9am reminder slot hasn't passed yet, so it stays today.
        val saturdayParser = parserAt(LocalDateTime(2025, 1, 18, 7, 30))
        val result = saturdayParser.parse("this weekend")
        assertIs<InterpretedDateTime.AbsoluteDate>(result)
        assertEquals(LocalDate(2025, 1, 18), result.date)
    }

    @Test
    fun testWeekendOnSaturdayAfter9amResolvesToNextSaturday() {
        // Today is Saturday and the default 9am slot has passed; resolving to today would yield a
        // past 9am the scheduler rejects, so it rolls to the next Saturday (Jan 25).
        val saturdayParser = parserAt(LocalDateTime(2025, 1, 18, 10, 30))
        val result = saturdayParser.parse("this weekend")
        assertIs<InterpretedDateTime.AbsoluteDate>(result)
        assertEquals(LocalDate(2025, 1, 25), result.date)
    }

    @Test
    fun testParseFromMessageExtractsThisWeekend() {
        val result = parser.parseFromMessage("remind me to go back to kings fish house this weekend")
        assertIs<InterpretedDateTime.AbsoluteDate>(result?.dateTime)
        assertEquals(LocalDate(2025, 1, 18), (result?.dateTime as InterpretedDateTime.AbsoluteDate).date)
        assertEquals("this weekend", result.matchedText.lowercase())
    }

    @Test
    fun testParseFromMessageIgnoresLastWeekend() {
        // "last weekend" is in the past — must not be extracted as an upcoming reminder time
        val result = parser.parseFromMessage("I had a great time last weekend with friends")
        assertNull(result)
    }

    @Test
    fun testParseFromMessageIgnoresEveryWeekend() {
        // "every weekend" is recurring, not a single date — must not be extracted
        val result = parser.parseFromMessage("I go hiking every weekend")
        assertNull(result)
    }

    @Test
    fun testParseFromMessageIgnoresThisPastWeekend() {
        // "this past weekend" is in the past — must not be extracted
        val result = parser.parseFromMessage("we went camping this past weekend")
        assertNull(result)
    }

    // ===== NEXT WEEK TESTS =====

    @Test
    fun testNextWeekResolvesToComingMonday() {
        // Reference is Wednesday Jan 15, 2025, so the coming Monday is Jan 20
        val result = parser.parse("next week")
        assertIs<InterpretedDateTime.AbsoluteDate>(result)
        assertEquals(LocalDate(2025, 1, 20), result.date)
    }

    @Test
    fun testNextWeekOnSundayResolvesToTheFollowingDay() {
        val sundayParser = parserAt(LocalDateTime(2025, 1, 19, 10, 30))
        val result = sundayParser.parse("next week")
        assertIs<InterpretedDateTime.AbsoluteDate>(result)
        assertEquals(LocalDate(2025, 1, 20), result.date)
    }

    @Test
    fun testNextWeekOnMondayResolvesToTheMondayAfter() {
        // Today is already Monday, so "next week" means the Monday a week out, not today
        val mondayParser = parserAt(LocalDateTime(2025, 1, 20, 10, 30))
        val result = mondayParser.parse("next week")
        assertIs<InterpretedDateTime.AbsoluteDate>(result)
        assertEquals(LocalDate(2025, 1, 27), result.date)
    }

    @Test
    fun testParseFromMessageExtractsNextWeek() {
        val result = parser.parseFromMessage("remind me to renew my passport next week")
        assertIs<InterpretedDateTime.AbsoluteDate>(result?.dateTime)
        assertEquals(LocalDate(2025, 1, 20), (result?.dateTime as InterpretedDateTime.AbsoluteDate).date)
        assertEquals("next week", result.matchedText.lowercase())
    }

    @Test
    fun testParseFromMessageNextWeekendStillResolvesToSaturday() {
        // "next weekend" must not be shortened to a "next week" match
        val result = parser.parseFromMessage("let's go camping next weekend")
        assertIs<InterpretedDateTime.AbsoluteDate>(result?.dateTime)
        assertEquals(LocalDate(2025, 1, 25), (result?.dateTime as InterpretedDateTime.AbsoluteDate).date)
        assertEquals("next weekend", result.matchedText.lowercase())
    }

    // ===== ABSOLUTE DATETIME TESTS =====

    @Test
    fun testAbsoluteDateTimeTomorrowAt3pm() {
        val result = parser.parse("tomorrow at 3pm")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 1, 16, 15, 0), result.dateTime)
    }

    @Test
    fun testAbsoluteDateTimeTodayAt3pm() {
        val result = parser.parse("today at 3pm")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 1, 15, 15, 0), result.dateTime)
    }

    @Test
    fun testAbsoluteDateTime3pmToday() {
        val result = parser.parse("at 3pm today")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 1, 15, 15, 0), result.dateTime)
    }

    @Test
    fun testAbsoluteDateTime3pmTodayFullTime() {
        val result = parser.parse("3:00PM today")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 1, 15, 15, 0), result.dateTime)
    }

    @Test
    fun testTodayPassedTimeWithoutAmPmIsPm() {
        // Reference clock is 10:30
        for (input in listOf("today at 3:00", "at 3 today", "3:00 today")) {
            val result = parser.parse(input)
            assertIs<InterpretedDateTime.AbsoluteDateTime>(result, input)
            assertEquals(LocalDateTime(2025, 1, 15, 15, 0), result.dateTime, input)
        }
    }

    @Test
    fun testTodayTimeKeptWhenNotPassedOrExplicit() {
        val cases = mapOf(
            "today at 11:00" to LocalDateTime(2025, 1, 15, 11, 0),
            "today at 3am" to LocalDateTime(2025, 1, 15, 3, 0),
            "tomorrow at 3:00" to LocalDateTime(2025, 1, 16, 3, 0),
        )
        for ((input, expected) in cases) {
            val result = parser.parse(input)
            assertIs<InterpretedDateTime.AbsoluteDateTime>(result, input)
            assertEquals(expected, result.dateTime, input)
        }
    }

    @Test
    fun testTodayTimeKeptWhenPmHasAlsoPassed() {
        val result = parserAt(LocalDateTime(2025, 1, 15, 16, 0)).parse("today at 3:00")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 1, 15, 3, 0), result.dateTime)
    }

    @Test
    fun testAbsoluteDateTimeAt3pmTomorrow() {
        val result = parser.parse("at 3pm tomorrow")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 1, 16, 15, 0), result.dateTime)
    }

    @Test
    fun testAbsoluteDateTimeNextMondayAt9am() {
        val result = parser.parse("next monday at 9am")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 1, 20, 9, 0), result.dateTime)
    }

    @Test
    fun testAbsoluteDateTimeOnFridayAt3pm() {
        val result = parser.parse("on friday at 3pm")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 1, 17, 15, 0), result.dateTime)
    }

    @Test
    fun testAbsoluteDateTimeAt3pmNextMonday() {
        val result = parser.parse("at 3pm next monday")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 1, 20, 15, 0), result.dateTime)
    }

    @Test
    fun testAbsoluteDateTimeMonthDayAtTime() {
        val result = parser.parse("february 14 at 7pm")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 2, 14, 19, 0), result.dateTime)
    }

    @Test
    fun testAbsoluteDateTimeAtTimeOnMonthDay() {
        val result = parser.parse("at 7pm on february 14")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 2, 14, 19, 0), result.dateTime)
    }

    @Test
    fun testAbsoluteDateTimeNumericDateAtTime() {
        val result = parser.parse("2/14 at 7pm")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 2, 14, 19, 0), result.dateTime)
    }

    @Test
    fun testAbsoluteDateTimeWithOrdinalSuffix() {
        val result = parser.parse("january 20th at 3:30pm")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 1, 20, 15, 30), result.dateTime)
    }

    // ===== CASE INSENSITIVITY TESTS =====

    @Test
    fun testCaseInsensitiveUppercase() {
        val result = parser.parse("TOMORROW AT 3PM")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 1, 16, 15, 0), result.dateTime)
    }

    @Test
    fun testCaseInsensitiveMixed() {
        val result = parser.parse("Next Monday at 9AM")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 1, 20, 9, 0), result.dateTime)
    }

    // ===== EDGE CASES AND INVALID INPUT =====

    @Test
    fun testInvalidInputReturnsNull() {
        val result = parser.parse("gibberish text")
        assertNull(result)
    }

    @Test
    fun testEmptyStringReturnsNull() {
        val result = parser.parse("")
        assertNull(result)
    }

    @Test
    fun testWhitespaceHandling() {
        val result = parser.parse("  in 3 hours  ")
        assertIs<InterpretedDateTime.Relative>(result)
        assertEquals(3.hours, result.duration)
    }

    // ===== ALL DAYS OF WEEK =====

    @Test
    fun testAllDaysOfWeek() {
        val days = listOf("sunday", "monday", "tuesday", "wednesday", "thursday", "friday", "saturday")
        for (day in days) {
            val result = parser.parse(day)
            assertIs<InterpretedDateTime.AbsoluteDate>(result)
        }
    }

    // ===== ALL MONTHS =====

    @Test
    fun testAllMonths() {
        val months = listOf(
            "january" to 1, "february" to 2, "march" to 3, "april" to 4,
            "may" to 5, "june" to 6, "july" to 7, "august" to 8,
            "september" to 9, "october" to 10, "november" to 11, "december" to 12
        )
        for ((month, num) in months) {
            val result = parser.parse("$month 20")
            assertIs<InterpretedDateTime.AbsoluteDate>(result)
            assertEquals(num, result.date.month.number)
        }
    }

    // ===== parseFromMessage TESTS =====

    @Test
    fun testParseFromMessageExtractsDateTimeFromSentence() {
        val result = parser.parseFromMessage("remind me to buy groceries tomorrow at 3pm")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result?.dateTime)
        assertEquals(LocalDateTime(2025, 1, 16, 15, 0), (result?.dateTime as InterpretedDateTime.AbsoluteDateTime).dateTime)
        assertEquals("tomorrow at 3pm", result.matchedText.lowercase())
    }

    @Test
    fun testParseFromMessageExtractsRelativeDuration() {
        val result = parser.parseFromMessage("ping me again in 30 minutes please")
        assertIs<InterpretedDateTime.Relative>(result?.dateTime)
        assertEquals(30.minutes, (result?.dateTime as InterpretedDateTime.Relative).duration)
        assertEquals("in 30 minutes", result.matchedText.lowercase())
    }

    @Test
    fun testParseFromMessageExtractsFromNow() {
        val result = parser.parseFromMessage("set a timer for 3 hours from now ok?")
        assertIs<InterpretedDateTime.Relative>(result?.dateTime)
        assertEquals(3.hours, (result?.dateTime as InterpretedDateTime.Relative).duration)
        assertEquals("3 hours from now", result.matchedText.lowercase())
    }

    @Test
    fun testParseFromMessageExtractsAbsoluteTime() {
        val result = parser.parseFromMessage("let's meet at 3pm for coffee")
        assertIs<InterpretedDateTime.AbsoluteTime>(result?.dateTime)
        assertEquals(LocalTime(15, 0), (result?.dateTime as InterpretedDateTime.AbsoluteTime).time)
        assertEquals("at 3pm", result.matchedText.lowercase())
    }

    @Test
    fun testParseFromMessageExtractsDayOfWeekWithTime() {
        val result = parser.parseFromMessage("schedule the meeting next monday at 9am")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result?.dateTime)
        assertEquals(LocalDateTime(2025, 1, 20, 9, 0), (result?.dateTime as InterpretedDateTime.AbsoluteDateTime).dateTime)
    }

    @Test
    fun testParseFromMessageExtractsMonthDay() {
        val result = parser.parseFromMessage("the party is on february 14")
        assertIs<InterpretedDateTime.AbsoluteDate>(result?.dateTime)
        assertEquals(LocalDate(2025, 2, 14), (result?.dateTime as InterpretedDateTime.AbsoluteDate).date)
    }

    @Test
    fun testParseFromMessageExtractsMonthDayOrdinalWord() {
        val result = parser.parseFromMessage("remind me on december twentieth to renew my passport")
        assertIs<InterpretedDateTime.AbsoluteDate>(result?.dateTime)
        assertEquals(LocalDate(2025, 12, 20), (result?.dateTime as InterpretedDateTime.AbsoluteDate).date)
        assertEquals("on december twentieth", result.matchedText)
    }

    @Test
    fun testParseFromMessageExtractsMonthDayOrdinalWordWithTime() {
        val result = parser.parseFromMessage("dinner reservation february fourteenth at 7pm")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result?.dateTime)
        assertEquals(LocalDateTime(2025, 2, 14, 19, 0), (result?.dateTime as InterpretedDateTime.AbsoluteDateTime).dateTime)
    }

    @Test
    fun testParseFromMessageExtractsMonthDayWithTime() {
        val result = parser.parseFromMessage("dinner reservation february 14 at 7pm")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result?.dateTime)
        assertEquals(LocalDateTime(2025, 2, 14, 19, 0), (result?.dateTime as InterpretedDateTime.AbsoluteDateTime).dateTime)
    }

    @Test
    fun testParseFromMessageExtractsTomorrow() {
        val result = parser.parseFromMessage("I'll do it tomorrow")
        assertIs<InterpretedDateTime.AbsoluteDate>(result?.dateTime)
        assertEquals(LocalDate(2025, 1, 16), (result?.dateTime as InterpretedDateTime.AbsoluteDate).date)
        assertEquals("tomorrow", result.matchedText.lowercase())
    }

    @Test
    fun testParseFromMessageExtractsHalfAnHour() {
        val result = parser.parseFromMessage("remind me in half an hour to check the oven")
        assertIs<InterpretedDateTime.Relative>(result?.dateTime)
        assertEquals(30.minutes, (result?.dateTime as InterpretedDateTime.Relative).duration)
    }

    @Test
    fun testParseFromMessageNoDateTimeReturnsNull() {
        val result = parser.parseFromMessage("just a regular message with no time info")
        assertNull(result)
    }

    @Test
    fun testParseFromMessageCleanInputStillWorks() {
        val result = parser.parseFromMessage("tomorrow at 3pm")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result?.dateTime)
        assertEquals(LocalDateTime(2025, 1, 16, 15, 0), (result?.dateTime as InterpretedDateTime.AbsoluteDateTime).dateTime)
    }

    @Test
    fun testParseFromMessagePrefersMoreSpecificMatch() {
        // Should match "tomorrow at 3pm" (AbsoluteDateTime) rather than just "tomorrow" (AbsoluteDate) or "3pm" (AbsoluteTime)
        val result = parser.parseFromMessage("don't forget tomorrow at 3pm we have a meeting")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result?.dateTime)
        assertEquals(LocalDateTime(2025, 1, 16, 15, 0), (result?.dateTime as InterpretedDateTime.AbsoluteDateTime).dateTime)
    }

    @Test
    fun testParseFromMessageRangeIsCorrect() {
        val message = "remind me tomorrow at 3pm to call mom"
        val result = parser.parseFromMessage(message)
        assertIs<ParsedDateTimeResult>(result)
        // The matched text should be extractable from the original message using the range
        assertEquals(result.matchedText, message.substring(result.range))
    }

    @Test
    fun testParseFromMessageCaseInsensitive() {
        val result = parser.parseFromMessage("Let's meet TOMORROW AT 3PM for lunch")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result?.dateTime)
        assertEquals(LocalDateTime(2025, 1, 16, 15, 0), (result?.dateTime as InterpretedDateTime.AbsoluteDateTime).dateTime)
    }

    @Test
    fun testParseFromMessageExtractsCoupleHours() {
        val result = parser.parseFromMessage("I'll be there in a couple hours don't worry")
        assertIs<InterpretedDateTime.Relative>(result?.dateTime)
        assertEquals(2.hours, (result?.dateTime as InterpretedDateTime.Relative).duration)
    }

    @Test
    fun testParseFromMessageExtractsDayOfWeek() {
        val result = parser.parseFromMessage("let's reschedule to friday")
        assertIs<InterpretedDateTime.AbsoluteDate>(result?.dateTime)
        assertEquals(LocalDate(2025, 1, 17), (result?.dateTime as InterpretedDateTime.AbsoluteDate).date)
    }

    @Test
    fun testParseFromMessageExtractsMonthDayCommaYear() {
        val result = parser.parseFromMessage("the deadline is August 24, 2026")
        assertIs<InterpretedDateTime.AbsoluteDate>(result?.dateTime)
        assertEquals(LocalDate(2026, 8, 24), (result?.dateTime as InterpretedDateTime.AbsoluteDate).date)
    }

    @Test
    fun testParseFromMessageExtractsMonthsFromNow() {
        val result = parser.parseFromMessage("let's revisit this in 6 months")
        assertIs<InterpretedDateTime.Relative>(result?.dateTime)
        assertEquals(DatePeriod(months = 6), (result?.dateTime as InterpretedDateTime.Relative).period)
    }

    @Test
    fun testParseFromMessageExtractsTomorrowMorning() {
        val result = parser.parseFromMessage("remind me tomorrow morning to stretch")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result?.dateTime)
        assertEquals(LocalDateTime(2025, 1, 16, 9, 0), (result?.dateTime as InterpretedDateTime.AbsoluteDateTime).dateTime)
        assertEquals("tomorrow morning", result.matchedText.lowercase())
    }

    @Test
    fun testParseFromMessageExplicitTimeBeatsTimeOfDayWord() {
        val result = parser.parseFromMessage("remind me tomorrow morning at 7:45 a.m. to grab earbuds")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result?.dateTime)
        assertEquals(LocalDateTime(2025, 1, 16, 7, 45), (result?.dateTime as InterpretedDateTime.AbsoluteDateTime).dateTime)
        assertEquals("tomorrow morning at 7:45 a.m.", result.matchedText.lowercase())
    }

    @Test
    fun testParseFromMessageExplicitBareHourAfterTimeOfDayWord() {
        val result = parser.parseFromMessage("remind me tomorrow morning at 8 to stretch")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result?.dateTime)
        assertEquals(LocalDateTime(2025, 1, 16, 8, 0), (result?.dateTime as InterpretedDateTime.AbsoluteDateTime).dateTime)
        assertEquals("tomorrow morning at 8", result.matchedText.lowercase())
    }

    @Test
    fun testParseFromMessageExplicitBareHourBeforeTimeOfDayWord() {
        val result = parser.parseFromMessage("remind me at 8 tomorrow morning to stretch")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result?.dateTime)
        assertEquals(LocalDateTime(2025, 1, 16, 8, 0), (result?.dateTime as InterpretedDateTime.AbsoluteDateTime).dateTime)
        assertEquals("at 8 tomorrow morning", result.matchedText.lowercase())
    }

    @Test
    fun testParseFromMessageBareTimeBeforeTimeOfDayWord() {
        val result = parser.parseFromMessage("remind me to go to acme 5:30 this afternoon")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result?.dateTime)
        assertEquals(LocalDateTime(2025, 1, 15, 17, 30), (result?.dateTime as InterpretedDateTime.AbsoluteDateTime).dateTime)
        assertEquals("5:30 this afternoon", result.matchedText.lowercase())
    }

    @Test
    fun testParseFromMessageAtTimeWithMinutesBeforeTimeOfDayWord() {
        val result = parser.parseFromMessage("remind me at 5:30 this afternoon to go to acme")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result?.dateTime)
        assertEquals(LocalDateTime(2025, 1, 15, 17, 30), (result?.dateTime as InterpretedDateTime.AbsoluteDateTime).dateTime)
        assertEquals("at 5:30 this afternoon", result.matchedText.lowercase())
    }

    @Test
    fun testParseFromMessageExtractsNextDayOfWeekMorning() {
        val result = parser.parseFromMessage("remind me next saturday morning to look at unemployment")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result?.dateTime)
        assertEquals(LocalDateTime(2025, 1, 18, 9, 0), (result?.dateTime as InterpretedDateTime.AbsoluteDateTime).dateTime)
        assertEquals("next saturday morning", result.matchedText.lowercase())
    }

    @Test
    fun testParseFromMessageExtractsDayOfWeekTimeOfDayWithExplicitTime() {
        val result = parser.parseFromMessage("remind me to call grandpa on saturday morning at 10 a.m.")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result?.dateTime)
        assertEquals(LocalDateTime(2025, 1, 18, 10, 0), (result?.dateTime as InterpretedDateTime.AbsoluteDateTime).dateTime)
        assertEquals("on saturday morning at 10 a.m.", result.matchedText.lowercase())
    }

    @Test
    fun testParseFromMessageExtractsTomorrowEvening() {
        val result = parser.parseFromMessage("let's catch up tomorrow evening after work")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result?.dateTime)
        assertEquals(LocalDateTime(2025, 1, 16, 19, 0), (result?.dateTime as InterpretedDateTime.AbsoluteDateTime).dateTime)
        assertEquals("tomorrow evening", result.matchedText.lowercase())
    }

    @Test
    fun testParseFromMessageExtractsTomorrowAfternoon() {
        val result = parser.parseFromMessage("the meeting is tomorrow afternoon")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result?.dateTime)
        assertEquals(LocalDateTime(2025, 1, 16, 14, 0), (result?.dateTime as InterpretedDateTime.AbsoluteDateTime).dateTime)
        assertEquals("tomorrow afternoon", result.matchedText.lowercase())
    }

    @Test
    fun testParseFromMessageExtractsTomorrowNight() {
        val result = parser.parseFromMessage("dinner is tomorrow night at the restaurant")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result?.dateTime)
        assertEquals(LocalDateTime(2025, 1, 16, 21, 0), (result?.dateTime as InterpretedDateTime.AbsoluteDateTime).dateTime)
        assertEquals("tomorrow night", result.matchedText.lowercase())
    }

    @Test
    fun testParseFromMessageExtractsThisMorning() {
        val result = parser.parseFromMessage("I need to finish this morning before lunch")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result?.dateTime)
        assertEquals(LocalDateTime(2025, 1, 15, 9, 0), (result?.dateTime as InterpretedDateTime.AbsoluteDateTime).dateTime)
        assertEquals("this morning", result.matchedText.lowercase())
    }

    @Test
    fun testParseFromMessageExtractsThisEvening() {
        val result = parser.parseFromMessage("plans for this evening include groceries")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result?.dateTime)
        assertEquals(LocalDateTime(2025, 1, 15, 19, 0), (result?.dateTime as InterpretedDateTime.AbsoluteDateTime).dateTime)
        assertEquals("this evening", result.matchedText.lowercase())
    }

    @Test
    fun testParseFromMessageTimeOfDayRangeIsCorrect() {
        val message = "remind me tomorrow morning to call the dentist"
        val result = parser.parseFromMessage(message)
        assertIs<ParsedDateTimeResult>(result)
        assertEquals(result.matchedText, message.substring(result.range))
    }

    @Test
    fun testParseFromMessageExtractsNumericDate() {
        val result = parser.parseFromMessage("the deadline is 2/14")
        assertIs<InterpretedDateTime.AbsoluteDate>(result?.dateTime)
        assertEquals(LocalDate(2025, 2, 14), (result?.dateTime as InterpretedDateTime.AbsoluteDate).date)
    }

    @Test
    fun testParseFromMessageExtractsTimeWithMinutes() {
        val result = parser.parseFromMessage("meet me at 3:30pm by the office")
        assertIs<InterpretedDateTime.AbsoluteTime>(result?.dateTime)
        assertEquals(LocalTime(15, 30), (result?.dateTime as InterpretedDateTime.AbsoluteTime).time)
    }

    @Test
    fun testParseFromMessageExtractsAtTimeOnDay() {
        val result = parser.parseFromMessage("let's do it at 7pm on february 14")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result?.dateTime)
        assertEquals(LocalDateTime(2025, 2, 14, 19, 0), (result?.dateTime as InterpretedDateTime.AbsoluteDateTime).dateTime)
    }

    @Test
    fun testParseFromMessageNoFalsePositiveOnNumbers() {
        val result = parser.parseFromMessage("I bought 3 apples")
        assertNull(result)
    }

    // ===== TIME STRING BOUNDARY TESTS =====

    @Test
    fun testBareNumberWithoutAmPmReturnsNull() {
        val result = parser.parse("3")
        assertNull(result)
    }

    @Test
    fun testAtBareHourParsesAsAmbiguousTime() {
        // "at 5" is unambiguously a time. The hour is taken as-is (am); the caller resolves it to
        // the next upcoming 5 o'clock using amPmExplicit.
        val result = parser.parse("at 5")
        assertIs<InterpretedDateTime.AbsoluteTime>(result)
        assertEquals(LocalTime(5, 0), result.time)
        assertEquals(false, result.amPmExplicit)
    }

    @Test
    fun testAtBareHour24Hour() {
        // A bare hour above 12 is treated as 24-hour, no am/pm ambiguity.
        val result = parser.parse("at 17")
        assertIs<InterpretedDateTime.AbsoluteTime>(result)
        assertEquals(LocalTime(17, 0), result.time)
    }

    @Test
    fun testAtBareHourOutOfRangeReturnsNull() {
        val result = parser.parse("at 25")
        assertNull(result)
    }

    @Test
    fun testAtBareHourWithUnitIsNotATime() {
        // "at 5 minutes" must not be misread as the time 5:00.
        val result = parser.parse("at 5 minutes")
        assertNull(result)
    }

    @Test
    fun testHourOutOfRange13pm() {
        // 13pm is ambiguous but parser treats the pm as redundant, resulting in 13:00
        val result = parser.parse("at 13pm")
        assertIs<InterpretedDateTime.AbsoluteTime>(result)
        assertEquals(LocalTime(13, 0), result.time)
    }

    @Test
    fun testHourOutOfRange25ColonZero() {
        val result = parser.parse("at 25:00")
        assertNull(result)
    }

    @Test
    fun testMinuteOutOfRange() {
        val result = parser.parse("at 3:60pm")
        assertNull(result)
    }

    @Test
    fun testMidnightWithMinutes() {
        val result = parser.parse("at 12:30am")
        assertIs<InterpretedDateTime.AbsoluteTime>(result)
        assertEquals(LocalTime(0, 30), result.time)
    }

    @Test
    fun testZeroHour24Format() {
        val result = parser.parse("at 0:00")
        assertIs<InterpretedDateTime.AbsoluteTime>(result)
        assertEquals(LocalTime(0, 0), result.time)
    }

    // ===== DATE BOUNDARY TESTS =====

    @Test
    fun testInvalidDayForMonthReturnsNull() {
        val result = parser.parse("february 30")
        assertNull(result)
    }

    @Test
    fun testNumericDateInvalidMonthReturnsNull() {
        val result = parser.parse("13/5")
        assertNull(result)
    }

    @Test
    fun testNumericDateZeroMonthReturnsNull() {
        val result = parser.parse("0/15")
        assertNull(result)
    }

    @Test
    fun testNumericDatePastRollsForward() {
        // Jan 10 is past the Jan 15 reference, should roll to 2026
        val result = parser.parse("1/10")
        assertIs<InterpretedDateTime.AbsoluteDate>(result)
        assertEquals(LocalDate(2026, 1, 10), result.date)
    }

    @Test
    fun testLeapYearFeb29InNonLeapYear() {
        // 2025 is not a leap year, february 29 should return null
        val result = parser.parse("february 29")
        assertNull(result)
    }

    @Test
    fun testLeapYearFeb29InLeapYear() {
        // 2028 is a leap year
        val result = parser.parse("february 29, 2028")
        assertIs<InterpretedDateTime.AbsoluteDate>(result)
        assertEquals(LocalDate(2028, 2, 29), result.date)
    }

    // ===== MISSING PATTERN COVERAGE =====

    @Test
    fun testTodayMorning() {
        val result = parser.parse("today morning")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 1, 15, 9, 0), result.dateTime)
    }

    @Test
    fun testTodayAtTimeWithMinutes() {
        val result = parser.parse("today at 3:30pm")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 1, 15, 15, 30), result.dateTime)
    }

    @Test
    fun testOnMonday() {
        // Reference is Wednesday Jan 15, next Monday is Jan 20
        val result = parser.parse("on monday")
        assertIs<InterpretedDateTime.AbsoluteDate>(result)
        assertEquals(LocalDate(2025, 1, 20), result.date)
    }

    @Test
    fun testBareFriday() {
        // Reference is Wednesday Jan 15, Friday is Jan 17
        val result = parser.parse("friday")
        assertIs<InterpretedDateTime.AbsoluteDate>(result)
        assertEquals(LocalDate(2025, 1, 17), result.date)
    }

    // ===== RELATIVE UNTESTED PATHS =====

    @Test
    fun testRelativeStandaloneAWeek() {
        val result = parser.parse("a week")
        assertIs<InterpretedDateTime.Relative>(result)
        assertEquals(7.days, result.duration)
    }

    @Test
    fun testRelativeInOneWeek() {
        val result = parser.parse("in 1 week")
        assertIs<InterpretedDateTime.Relative>(result)
        assertEquals(7.days, result.duration)
    }

    @Test
    fun testRelativeStandaloneAYear() {
        val result = parser.parse("a year")
        assertIs<InterpretedDateTime.Relative>(result)
        assertEquals(DatePeriod(years = 1), result.period)
    }

    // ===== WORD-SPELLED TIME TESTS =====
    // Parakeet transcribes numbers as words ("eight PM" rather than "8 PM"),
    // so the parser has to normalise those forms before its digit-based regexes can match.

    @Test
    fun testWordTimeBareHourPm() {
        val result = parser.parse("eight pm")
        assertIs<InterpretedDateTime.AbsoluteTime>(result)
        assertEquals(LocalTime(20, 0), result.time)
    }

    @Test
    fun testWordTimeBareHourAm() {
        val result = parser.parse("eleven am")
        assertIs<InterpretedDateTime.AbsoluteTime>(result)
        assertEquals(LocalTime(11, 0), result.time)
    }

    @Test
    fun testWordTimeHourMinuteCompound() {
        val result = parser.parse("seven fifty am")
        assertIs<InterpretedDateTime.AbsoluteTime>(result)
        assertEquals(LocalTime(7, 50), result.time)
    }

    @Test
    fun testWordTimeHourMinuteTeens() {
        val result = parser.parse("eight fifteen pm")
        assertIs<InterpretedDateTime.AbsoluteTime>(result)
        assertEquals(LocalTime(20, 15), result.time)
    }

    @Test
    fun testWordTimeTwoWordMinute() {
        val result = parser.parse("seven forty five am")
        assertIs<InterpretedDateTime.AbsoluteTime>(result)
        assertEquals(LocalTime(7, 45), result.time)
    }

    @Test
    fun testWordTimeNoAmPmDefaults24h() {
        // "eleven thirty" without am/pm → interpreted as 11:30 (24h bare form)
        val result = parser.parse("eleven thirty")
        assertIs<InterpretedDateTime.AbsoluteTime>(result)
        assertEquals(LocalTime(11, 30), result.time)
    }

    @Test
    fun testWordTimeAtHourTomorrow() {
        val result = parser.parse("tomorrow at eight pm")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 1, 16, 20, 0), result.dateTime)
    }

    @Test
    fun testWordTimeCompoundTomorrow() {
        val result = parser.parse("tomorrow at seven fifty am")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 1, 16, 7, 50), result.dateTime)
    }

    @Test
    fun testWordTimeNoon() {
        val result = parser.parse("noon")
        assertIs<InterpretedDateTime.AbsoluteTime>(result)
        assertEquals(LocalTime(12, 0), result.time)
    }

    @Test
    fun testWordTimeMidnight() {
        val result = parser.parse("midnight")
        assertIs<InterpretedDateTime.AbsoluteTime>(result)
        assertEquals(LocalTime(0, 0), result.time)
    }

    @Test
    fun testWordTimeOclock() {
        val result = parser.parse("eight o'clock pm")
        assertIs<InterpretedDateTime.AbsoluteTime>(result)
        assertEquals(LocalTime(20, 0), result.time)
    }

    @Test
    fun testWordTimeHalfPast() {
        val result = parser.parse("half past seven pm")
        assertIs<InterpretedDateTime.AbsoluteTime>(result)
        assertEquals(LocalTime(19, 30), result.time)
    }

    @Test
    fun testWordTimeQuarterPast() {
        val result = parser.parse("quarter past eight am")
        assertIs<InterpretedDateTime.AbsoluteTime>(result)
        assertEquals(LocalTime(8, 15), result.time)
    }

    @Test
    fun testWordTimeQuarterTo() {
        val result = parser.parse("quarter to eight pm")
        assertIs<InterpretedDateTime.AbsoluteTime>(result)
        assertEquals(LocalTime(19, 45), result.time)
    }

    @Test
    fun testWordTimeQuarterToWrapAround() {
        // "quarter to one" = 12:45 (since hour - 1 = 0 → wrap to 12)
        val result = parser.parse("quarter to one pm")
        assertIs<InterpretedDateTime.AbsoluteTime>(result)
        assertEquals(LocalTime(12, 45), result.time)
    }

    @Test
    fun testWordTimeInTheMorning() {
        val result = parser.parse("eight in the morning")
        assertIs<InterpretedDateTime.AbsoluteTime>(result)
        assertEquals(LocalTime(8, 0), result.time)
    }

    @Test
    fun testWordTimeInTheEvening() {
        val result = parser.parse("seven in the evening")
        assertIs<InterpretedDateTime.AbsoluteTime>(result)
        assertEquals(LocalTime(19, 0), result.time)
    }

    @Test
    fun testWordTimeAtNight() {
        val result = parser.parse("eleven at night")
        assertIs<InterpretedDateTime.AbsoluteTime>(result)
        assertEquals(LocalTime(23, 0), result.time)
    }

    // ===== REGRESSION GUARDS =====
    // Ensure the word-number normaliser doesn't break existing duration parsing.

    @Test
    fun testWordTimeDoesNotMangleDurationMinutes() {
        // "fifteen minutes" — "fifteen" is a minute word but only preceded by no hour word,
        // so the compound regex won't fire. Duration path via parseQuantifier still works.
        val result = parser.parse("in fifteen minutes")
        assertIs<InterpretedDateTime.Relative>(result)
        assertEquals(15.minutes, result.duration)
    }

    @Test
    fun testWordTimeDoesNotMangleDurationHours() {
        // "two" has no adjacent time context, so it stays a word and parses as a quantifier
        val result = parser.parse("in two hours")
        assertIs<InterpretedDateTime.Relative>(result)
        assertEquals(2.hours, result.duration)
    }

    @Test
    fun testWordTimeDoesNotMangleThirtyMinutesDuration() {
        val result = parser.parse("thirty minutes")
        assertIs<InterpretedDateTime.Relative>(result)
        assertEquals(30.minutes, result.duration)
    }

    // ===== SPOKEN DIGIT / MIXED TIME TESTS =====
    // STT engines also render spoken times as space-separated digits ("9 15 a.m.")
    // or mixed digit/word forms ("9 fifteen", "nine 15").

    @Test
    fun testDigitSpaceMinutesWithDottedAmPm() {
        val result = parser.parse("9 15 a.m.")
        assertIs<InterpretedDateTime.AbsoluteTime>(result)
        assertEquals(LocalTime(9, 15), result.time)
    }

    @Test
    fun testDigitSpaceMinutesTomorrow() {
        val result = parser.parse("tomorrow at 9 15 a.m.")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 1, 16, 9, 15), result.dateTime)
    }

    @Test
    fun testDigitSpaceMinutesPm() {
        val result = parser.parse("10 30 pm")
        assertIs<InterpretedDateTime.AbsoluteTime>(result)
        assertEquals(LocalTime(22, 30), result.time)
    }

    @Test
    fun testSpelledHourTomorrow() {
        val result = parser.parse("tomorrow at nine am")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 1, 16, 9, 0), result.dateTime)
    }

    @Test
    fun testMixedDigitHourWordMinute() {
        val result = parser.parse("9 fifteen pm")
        assertIs<InterpretedDateTime.AbsoluteTime>(result)
        assertEquals(LocalTime(21, 15), result.time)
    }

    @Test
    fun testMixedWordHourDigitMinute() {
        val result = parser.parse("nine 15 pm")
        assertIs<InterpretedDateTime.AbsoluteTime>(result)
        assertEquals(LocalTime(21, 15), result.time)
    }

    @Test
    fun testOhMinutesWords() {
        val result = parser.parse("nine oh five pm")
        assertIs<InterpretedDateTime.AbsoluteTime>(result)
        assertEquals(LocalTime(21, 5), result.time)
    }

    @Test
    fun testOhMinutesDigits() {
        val result = parser.parse("9 oh 5 am")
        assertIs<InterpretedDateTime.AbsoluteTime>(result)
        assertEquals(LocalTime(9, 5), result.time)
    }

    @Test
    fun testMinuteWordsPastHour() {
        val result = parser.parse("twenty past nine am")
        assertIs<InterpretedDateTime.AbsoluteTime>(result)
        assertEquals(LocalTime(9, 20), result.time)
    }

    @Test
    fun testMinuteWordsToHour() {
        val result = parser.parse("ten to five pm")
        assertIs<InterpretedDateTime.AbsoluteTime>(result)
        assertEquals(LocalTime(16, 50), result.time)
    }

    @Test
    fun testAtDigitSpaceMinutes() {
        val result = parser.parse("at 9 15")
        assertIs<InterpretedDateTime.AbsoluteTime>(result)
        assertEquals(LocalTime(9, 15), result.time)
    }

    @Test
    fun testAtSpelledBareHour() {
        val result = parser.parse("at eight")
        assertIs<InterpretedDateTime.AbsoluteTime>(result)
        assertEquals(LocalTime(8, 0), result.time)
    }

    @Test
    fun testDigitPairWithoutTimeContextNotATime() {
        assertNull(parser.parse("flight 9 15"))
    }

    @Test
    fun testDigitRangePhraseNotRewritten() {
        // "5 to 9 pm" is a range, not "8:55 pm"
        assertNull(parser.parse("5 to 9 pm"))
    }

    @Test
    fun testSpelledDayOfMonthStillParsesAfterHourRewrites() {
        val result = parser.parse("august twenty one at 9 15 am")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 8, 21, 9, 15), result.dateTime)
    }

    @Test
    fun testParseFromMessageExtractsDigitSpaceMinutes() {
        val result = parser.parseFromMessage("remind me tomorrow at 9 15 a.m. to call my car insurance")
        assertNotNull(result)
        // Normalization rewrote the message, so matchedText refers to the normalized text
        assertEquals("tomorrow at 9:15 a.m.", result.matchedText)
        val dateTime = result.dateTime
        assertIs<InterpretedDateTime.AbsoluteDateTime>(dateTime)
        assertEquals(LocalDateTime(2025, 1, 16, 9, 15), dateTime.dateTime)
    }

    @Test
    fun testParseFromMessageExtractsSpokenEveningTime() {
        val result = parser.parseFromMessage("remind me tomorrow at eight pm to take out the trash")
        assertNotNull(result)
        val dateTime = result.dateTime
        assertIs<InterpretedDateTime.AbsoluteDateTime>(dateTime)
        assertEquals(LocalDateTime(2025, 1, 16, 20, 0), dateTime.dateTime)
    }

    @Test
    fun testParseFromMessageDigitPairBeforeUnrelatedWordNotATime() {
        assertNull(parser.parseFromMessage("the plan costs 9 30 a month"))
    }

    @Test
    fun testQuarterToNoon() {
        val result = parser.parse("quarter to noon")
        assertIs<InterpretedDateTime.AbsoluteTime>(result)
        assertEquals(LocalTime(11, 45), result.time)
    }

    @Test
    fun testQuarterToMidnight() {
        val result = parser.parse("quarter to midnight")
        assertIs<InterpretedDateTime.AbsoluteTime>(result)
        assertEquals(LocalTime(23, 45), result.time)
    }

    @Test
    fun testOnesMinutePastHour() {
        val result = parser.parse("five past nine pm")
        assertIs<InterpretedDateTime.AbsoluteTime>(result)
        assertEquals(LocalTime(21, 5), result.time)
    }

    @Test
    fun testWordRangeWithoutAnchorNotATime() {
        assertNull(parser.parse("ten to twelve"))
    }

    @Test
    fun testMinuteInsideLongerWordNotRewritten() {
        assertNull(parser.parse("on behalf of eleven employees"))
    }

    @Test
    fun testMinuteInsideLongerNumberNotRewritten() {
        assertNull(parser.parse("flight 115 past 9"))
    }

    @Test
    fun testTomorrowAtBareDigitHour() {
        val result = parser.parse("tomorrow at 8")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 1, 16, 8, 0), result.dateTime)
    }

    @Test
    fun testTomorrowAtBareWordHour() {
        val result = parser.parse("tomorrow at eight")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 1, 16, 8, 0), result.dateTime)
    }

    @Test
    fun testDayOfWeekAtBareHour() {
        val result = parser.parse("friday at ten")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 1, 17, 10, 0), result.dateTime)
    }
    // ===== "TONIGHT" TESTS =====

    @Test
    fun testTonightAlone() {
        val result = parser.parse("tonight")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 1, 15, 21, 0), result.dateTime)
    }

    @Test
    fun testExplicitTimeBeforeTonight() {
        val result = parser.parse("8 p.m. tonight")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 1, 15, 20, 0), result.dateTime)
    }

    @Test
    fun testAtExplicitTimeBeforeTonight() {
        val result = parser.parse("at 8 p.m. tonight")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 1, 15, 20, 0), result.dateTime)
    }

    @Test
    fun testTonightAtExplicitTime() {
        val result = parser.parse("tonight at 8 p.m.")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 1, 15, 20, 0), result.dateTime)
    }

    @Test
    fun testTonightAtBareHourShiftsToPm() {
        val result = parser.parse("tonight at 8")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 1, 15, 20, 0), result.dateTime)
    }

    @Test
    fun testTonightWithMinutes() {
        val result = parser.parse("tonight at 8:30")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 1, 15, 20, 30), result.dateTime)
    }

    @Test
    fun testLaterTonight() {
        val result = parser.parse("later tonight")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 1, 15, 21, 0), result.dateTime)
    }

    @Test
    fun testTomorrowNightNotTreatedAsTonight() {
        val result = parser.parse("tomorrow night")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result)
        assertEquals(LocalDateTime(2025, 1, 16, 21, 0), result.dateTime)
    }

    @Test
    fun testParseFromMessageExtractsExplicitTimeBeforeTonight() {
        val result = parser.parseFromMessage(
            "remind me to take the sheets off the bed and prepare for the mattress delivery at 8 p.m. tonight"
        )
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result?.dateTime)
        assertEquals(
            LocalDateTime(2025, 1, 15, 20, 0),
            (result?.dateTime as InterpretedDateTime.AbsoluteDateTime).dateTime
        )
        assertEquals("at 8 p.m. tonight", result.matchedText.lowercase())
    }

    @Test
    fun testParseFromMessageExtractsTonightAtBareHour() {
        val result = parser.parseFromMessage("remind me tonight at 8 to take the bins out")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result?.dateTime)
        assertEquals(
            LocalDateTime(2025, 1, 15, 20, 0),
            (result?.dateTime as InterpretedDateTime.AbsoluteDateTime).dateTime
        )
        assertEquals("tonight at 8", result.matchedText.lowercase())
    }

    @Test
    fun testParseFromMessageExtractsBareTonight() {
        val result = parser.parseFromMessage("remind me tonight to take the bins out")
        assertIs<InterpretedDateTime.AbsoluteDateTime>(result?.dateTime)
        assertEquals(
            LocalDateTime(2025, 1, 15, 21, 0),
            (result?.dateTime as InterpretedDateTime.AbsoluteDateTime).dateTime
        )
        assertEquals("tonight", result.matchedText.lowercase())
    }
}