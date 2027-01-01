package coredevices.pebble.ui

import io.rebble.libpebblecommon.packets.blobdb.TimelineIcon
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class IconSearchTest {
    @Test
    fun blankQueryReturnsAllVisibleIconsInOrder() {
        val expected = TimelineIcon.entries.filter { it.hasTinyVariant }
        assertEquals(expected, filterTimelineIcons(""))
        assertEquals(expected, filterTimelineIcons("   "))
        assertTrue(filterTimelineIcons("").none { !it.hasTinyVariant })
    }

    @Test
    fun sportSynonymReturnsSportsIconsWithNameMatchFirst() {
        val results = filterTimelineIcons("sport")
        assertEquals(TimelineIcon.TimelineSports, results.first())
        assertTrue(TimelineIcon.SoccerGame in results)
        assertTrue(TimelineIcon.Basketball in results)
        assertTrue(TimelineIcon.HockeyGame in results)
        assertTrue(TimelineIcon.AmericanFootball in results)
        assertTrue(TimelineIcon.CricketGame in results)
        assertTrue(TimelineIcon.TimelineBaseball in results)
        assertTrue(TimelineIcon.Activity in results)
        assertTrue(TimelineIcon.ReachedFitnessGoal in results)
        assertFalse(TimelineIcon.GenericEmail in results)
    }

    @Test
    fun spacesMatchUnderscoreIconNames() {
        val results = filterTimelineIcons("american football")
        assertEquals(listOf(TimelineIcon.AmericanFootball), results)

        val underscoreResults = filterTimelineIcons("AMERICAN_FOOTBALL")
        assertEquals(listOf(TimelineIcon.AmericanFootball), underscoreResults)
    }

    @Test
    fun multiWordQueryCombinesNameAndSynonyms() {
        val results = filterTimelineIcons("sport ball")
        assertTrue(TimelineIcon.Basketball in results)
        assertTrue(TimelineIcon.TimelineBaseball in results)
        assertTrue(TimelineIcon.SoccerGame in results)

        val rainWeather = filterTimelineIcons("rain weather")
        assertTrue(TimelineIcon.LightRain in rainWeather)
        assertTrue(TimelineIcon.HeavyRain in rainWeather)
        assertTrue(TimelineIcon.RainingAndSnowing in rainWeather)
        assertFalse(TimelineIcon.TimelineSun in rainWeather)
    }

    @Test
    fun specificWeatherSearchDoesNotPullUnrelatedWeatherIcons() {
        val rainResults = filterTimelineIcons("rain")
        assertTrue(TimelineIcon.LightRain in rainResults)
        assertTrue(TimelineIcon.HeavyRain in rainResults)
        assertTrue(TimelineIcon.RainingAndSnowing in rainResults)
        assertFalse(TimelineIcon.TimelineSun in rainResults)
        assertFalse(TimelineIcon.HeavySnow in rainResults)
    }

    @Test
    fun localizedKeywordsMatchWithDiacriticFoldingAndKeepEnglishFallback() {
        val spanishKeywords = mapOf(
            IconCategory.Sports to "deporte, deportes, pelota, partido",
            IconCategory.Weather to "clima, pronóstico, tiempo",
        )

        val spanishSport = filterTimelineIcons("deporte", spanishKeywords)
        assertTrue(TimelineIcon.TimelineSports in spanishSport)
        assertTrue(TimelineIcon.SoccerGame in spanishSport)
        assertTrue(TimelineIcon.Basketball in spanishSport)

        val unaccentedForecast = filterTimelineIcons("pronostico", spanishKeywords)
        assertTrue(TimelineIcon.TimelineWeather in unaccentedForecast)
        assertTrue(TimelineIcon.LightRain in unaccentedForecast)
        assertTrue(TimelineIcon.TimelineSun in unaccentedForecast)

        val accentedForecast = filterTimelineIcons("pronóstico", spanishKeywords)
        assertEquals(unaccentedForecast, accentedForecast)

        val englishFallback = filterTimelineIcons("sport", spanishKeywords)
        assertEquals(TimelineIcon.TimelineSports, englishFallback.first())
        assertTrue(TimelineIcon.SoccerGame in englishFallback)
    }

    @Test
    fun extraKeywordsMatchSpecificIcons() {
        assertTrue(TimelineIcon.SoccerGame in filterTimelineIcons("football"))
        assertTrue(TimelineIcon.NotificationTwitter in filterTimelineIcons("tweet"))
        assertTrue(TimelineIcon.ResultDeleted in filterTimelineIcons("trash"))
        assertTrue(TimelineIcon.GenericConfirmation in filterTimelineIcons("check"))
        assertTrue(TimelineIcon.ScheduledFlight in filterTimelineIcons("airplane"))
    }

    @Test
    fun excludesIconsWithoutTinyVariantEvenWhenMatchingKeywords() {
        val results = filterTimelineIcons("mute")
        assertTrue(results.none { !it.hasTinyVariant })
    }

    @Test
    fun synonymsDoNotMatchMidWordSubstrings() {
        val sportsResults = filterTimelineIcons("sports")
        assertFalse(TimelineIcon.NotificationDiscord in sportsResults)
        assertFalse(TimelineIcon.NotificationSteam in sportsResults)
        assertFalse(TimelineIcon.NotificationTwitch in sportsResults)

        val esportsResults = filterTimelineIcons("esports")
        assertTrue(TimelineIcon.NotificationDiscord in esportsResults)
        assertTrue(TimelineIcon.NotificationSteam in esportsResults)

        val eatResults = filterTimelineIcons("eat")
        assertTrue(TimelineIcon.DinnerReservation in eatResults)
        assertFalse(TimelineIcon.TimelineWeather in eatResults)

        val iceResults = filterTimelineIcons("ice")
        assertTrue(TimelineIcon.LightSnow in iceResults)
        assertFalse(TimelineIcon.NotificationSlack in iceResults)

        val pinResults = filterTimelineIcons("pin")
        assertTrue(TimelineIcon.Location in pinResults)
        assertFalse(TimelineIcon.PayBill in pinResults)
    }

    @Test
    fun normalizeSearchTextHandlesSeparatorsAndDiacritics() {
        assertEquals("american football", normalizeSearchText("  AMERICAN_FOOTBALL  "))
        assertEquals("pronostico futbol", normalizeSearchText("Pronóstico-Fútbol"))
        assertEquals("strasse", normalizeSearchText("Straße"))
    }
}
