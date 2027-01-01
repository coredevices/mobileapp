package coredevices.pebble.ui

import androidx.compose.runtime.Composable
import coreapp.pebble.generated.resources.Res
import coreapp.pebble.generated.resources.icon_keywords_calendar
import coreapp.pebble.generated.resources.icon_keywords_calls
import coreapp.pebble.generated.resources.icon_keywords_email
import coreapp.pebble.generated.resources.icon_keywords_finance
import coreapp.pebble.generated.resources.icon_keywords_food
import coreapp.pebble.generated.resources.icon_keywords_gaming
import coreapp.pebble.generated.resources.icon_keywords_health
import coreapp.pebble.generated.resources.icon_keywords_media
import coreapp.pebble.generated.resources.icon_keywords_messaging
import coreapp.pebble.generated.resources.icon_keywords_news
import coreapp.pebble.generated.resources.icon_keywords_photos
import coreapp.pebble.generated.resources.icon_keywords_social
import coreapp.pebble.generated.resources.icon_keywords_sports
import coreapp.pebble.generated.resources.icon_keywords_system
import coreapp.pebble.generated.resources.icon_keywords_travel
import coreapp.pebble.generated.resources.icon_keywords_weather
import coreapp.pebble.generated.resources.icon_keywords_work
import io.rebble.libpebblecommon.packets.blobdb.TimelineIcon
import io.rebble.libpebblecommon.packets.blobdb.TimelineIcon.Companion.key
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

internal enum class IconCategory(
    val keywordsRes: StringResource,
    val englishFallback: String,
) {
    Sports(
        Res.string.icon_keywords_sports,
        "sport, sports, game, ball, match, team, athletics, workout, exercise",
    ),
    Weather(
        Res.string.icon_keywords_weather,
        "weather, forecast, climate, sky, temperature, nature, outdoor",
    ),
    Messaging(
        Res.string.icon_keywords_messaging,
        "chat, message, messaging, text, dm, conversation, talk, im",
    ),
    Email(
        Res.string.icon_keywords_email,
        "email, mail, inbox, letter, message",
    ),
    Social(
        Res.string.icon_keywords_social,
        "social, feed, post, network, friends, follow, community",
    ),
    Calls(
        Res.string.icon_keywords_calls,
        "call, phone, voice, ring, dial, video call, meeting",
    ),
    Calendar(
        Res.string.icon_keywords_calendar,
        "calendar, event, schedule, appointment, reminder, time, date",
    ),
    Travel(
        Res.string.icon_keywords_travel,
        "travel, trip, vacation, journey, transport, transit, commute, navigation",
    ),
    Food(
        Res.string.icon_keywords_food,
        "food, meal, eat, dining, restaurant, drink, kitchen",
    ),
    Health(
        Res.string.icon_keywords_health,
        "health, fitness, medical, wellness, body, care",
    ),
    Finance(
        Res.string.icon_keywords_finance,
        "money, finance, bank, payment, commerce, shopping, store, buy",
    ),
    Media(
        Res.string.icon_keywords_media,
        "media, entertainment, audio, video, stream, watch, listen, play",
    ),
    Gaming(
        Res.string.icon_keywords_gaming,
        "game, gaming, play, video game, stream, esports",
    ),
    Photos(
        Res.string.icon_keywords_photos,
        "photo, photos, picture, image, camera, gallery, album",
    ),
    Work(
        Res.string.icon_keywords_work,
        "work, office, business, job, meeting, team, productivity, professional",
    ),
    System(
        Res.string.icon_keywords_system,
        "system, settings, config, alert, notification, status, utility, tool",
    ),
    News(
        Res.string.icon_keywords_news,
        "news, article, headline, press, alert, update, announcement, info",
    ),
}

private val iconCategories: Map<TimelineIcon, Set<IconCategory>> = mapOf(
    TimelineIcon.NotificationReminder to setOf(IconCategory.Calendar),
    TimelineIcon.HockeyGame to setOf(IconCategory.Sports),
    TimelineIcon.PayBill to setOf(IconCategory.Finance),
    TimelineIcon.NotificationLinkedIn to setOf(IconCategory.Social, IconCategory.Work),
    TimelineIcon.NotificationGoogleInbox to setOf(IconCategory.Email),
    TimelineIcon.GenericQuestion to setOf(IconCategory.System),
    TimelineIcon.NotificationFlag to setOf(IconCategory.System, IconCategory.News),
    TimelineIcon.GenericSms to setOf(IconCategory.Messaging),
    TimelineIcon.TvShow to setOf(IconCategory.Media),
    TimelineIcon.Basketball to setOf(IconCategory.Sports),
    TimelineIcon.GenericWarning to setOf(IconCategory.System, IconCategory.News),
    TimelineIcon.LightRain to setOf(IconCategory.Weather),
    TimelineIcon.NotificationFacebook to setOf(IconCategory.Social),
    TimelineIcon.IncomingPhoneCall to setOf(IconCategory.Calls),
    TimelineIcon.NotificationGoogleMessenger to setOf(IconCategory.Messaging),
    TimelineIcon.NotificationTelegram to setOf(IconCategory.Messaging),
    TimelineIcon.NotificationFacetime to setOf(IconCategory.Calls),
    TimelineIcon.NotificationOutlook to setOf(IconCategory.Email, IconCategory.Work),
    TimelineIcon.AudioCassette to setOf(IconCategory.Media),
    TimelineIcon.Sunset to setOf(IconCategory.Weather),
    TimelineIcon.NotificationTwitter to setOf(IconCategory.Social, IconCategory.News),
    TimelineIcon.Sunrise to setOf(IconCategory.Weather),
    TimelineIcon.HeavyRain to setOf(IconCategory.Weather),
    TimelineIcon.NotificationMailbox to setOf(IconCategory.Email),
    TimelineIcon.AmericanFootball to setOf(IconCategory.Sports),
    TimelineIcon.CarRental to setOf(IconCategory.Travel),
    TimelineIcon.CricketGame to setOf(IconCategory.Sports),
    TimelineIcon.NotificationWeChat to setOf(IconCategory.Messaging),
    TimelineIcon.NotificationGeneric to setOf(IconCategory.System, IconCategory.News),
    TimelineIcon.NotificationSkype to setOf(IconCategory.Messaging, IconCategory.Calls),
    TimelineIcon.CloudyDay to setOf(IconCategory.Weather),
    TimelineIcon.NotificationLine to setOf(IconCategory.Messaging),
    TimelineIcon.HotelReservation to setOf(IconCategory.Travel),
    TimelineIcon.NotificationFacebookMessenger to setOf(IconCategory.Messaging),
    TimelineIcon.NotificationLighthouse to setOf(IconCategory.Travel, IconCategory.System),
    TimelineIcon.TimelineEmptyCalendar to setOf(IconCategory.Calendar),
    TimelineIcon.NotificationIosPhotos to setOf(IconCategory.Photos),
    TimelineIcon.ResultDeleted to setOf(IconCategory.System),
    TimelineIcon.NotificationGmail to setOf(IconCategory.Email),
    TimelineIcon.TimelineMissedCall to setOf(IconCategory.Calls),
    TimelineIcon.Sleep to setOf(IconCategory.Health),
    TimelineIcon.NotificationAmazon to setOf(IconCategory.Finance),
    TimelineIcon.ScheduledFlight to setOf(IconCategory.Travel),
    TimelineIcon.Settings to setOf(IconCategory.System),
    TimelineIcon.PartlyCloudy to setOf(IconCategory.Weather),
    TimelineIcon.StocksEvent to setOf(IconCategory.Finance),
    TimelineIcon.NotificationGoogleMaps to setOf(IconCategory.Travel),
    TimelineIcon.NotificationYahooMail to setOf(IconCategory.Email),
    TimelineIcon.BirthdayEvent to setOf(IconCategory.Calendar, IconCategory.Food),
    TimelineIcon.GenericEmail to setOf(IconCategory.Email),
    TimelineIcon.ResultDismissed to setOf(IconCategory.System),
    TimelineIcon.NotificationGooglePhotos to setOf(IconCategory.Photos),
    TimelineIcon.TideIsHigh to setOf(IconCategory.Weather),
    TimelineIcon.NotificationViber to setOf(IconCategory.Messaging, IconCategory.Calls),
    TimelineIcon.LightSnow to setOf(IconCategory.Weather),
    TimelineIcon.NewsEvent to setOf(IconCategory.News, IconCategory.Work),
    TimelineIcon.GenericConfirmation to setOf(IconCategory.System),
    TimelineIcon.TimelineSports to setOf(IconCategory.Sports),
    TimelineIcon.NotificationSlack to setOf(IconCategory.Messaging, IconCategory.Work),
    TimelineIcon.Activity to setOf(IconCategory.Sports, IconCategory.Health),
    TimelineIcon.NotificationHipChat to setOf(IconCategory.Messaging, IconCategory.Work),
    TimelineIcon.NotificationInstagram to setOf(IconCategory.Social, IconCategory.Photos),
    TimelineIcon.TimelineBaseball to setOf(IconCategory.Sports),
    TimelineIcon.ReachedFitnessGoal to setOf(IconCategory.Sports, IconCategory.Health),
    TimelineIcon.DaySeparator to setOf(IconCategory.Calendar),
    TimelineIcon.TimelineCalendar to setOf(IconCategory.Calendar),
    TimelineIcon.RainingAndSnowing to setOf(IconCategory.Weather),
    TimelineIcon.RadioShow to setOf(IconCategory.Media),
    TimelineIcon.DismissedPhoneCall to setOf(IconCategory.Calls),
    TimelineIcon.MusicEvent to setOf(IconCategory.Media),
    TimelineIcon.NotificationSnapchat to setOf(IconCategory.Messaging, IconCategory.Social, IconCategory.Photos),
    TimelineIcon.NotificationBlackberryMessenger to setOf(IconCategory.Messaging),
    TimelineIcon.NotificationWhatsapp to setOf(IconCategory.Messaging, IconCategory.Calls),
    TimelineIcon.Location to setOf(IconCategory.Travel),
    TimelineIcon.SoccerGame to setOf(IconCategory.Sports),
    TimelineIcon.ResultFailed to setOf(IconCategory.System),
    TimelineIcon.ScheduledEvent to setOf(IconCategory.Calendar, IconCategory.Work),
    TimelineIcon.TimelineWeather to setOf(IconCategory.Weather),
    TimelineIcon.TimelineSun to setOf(IconCategory.Weather),
    TimelineIcon.NotificationGoogleHangouts to setOf(IconCategory.Messaging),
    TimelineIcon.DuringPhoneCall to setOf(IconCategory.Calls),
    TimelineIcon.NotificationKik to setOf(IconCategory.Messaging),
    TimelineIcon.MovieEvent to setOf(IconCategory.Media),
    TimelineIcon.GlucoseMonitor to setOf(IconCategory.Health),
    TimelineIcon.ResultSent to setOf(IconCategory.System),
    TimelineIcon.AlarmClock to setOf(IconCategory.Calendar),
    TimelineIcon.HeavySnow to setOf(IconCategory.Weather),
    TimelineIcon.DinnerReservation to setOf(IconCategory.Food),
    TimelineIcon.NotificationKakaoTalk to setOf(IconCategory.Messaging),
    TimelineIcon.NotificationBeeper to setOf(IconCategory.Messaging),
    TimelineIcon.NotificationDiscord to setOf(IconCategory.Messaging, IconCategory.Gaming),
    TimelineIcon.NotificationBluesky to setOf(IconCategory.Social, IconCategory.News),
    TimelineIcon.NotificationDuolingo to setOf(IconCategory.Work),
    TimelineIcon.NotificationElement to setOf(IconCategory.Messaging),
    TimelineIcon.NotificationGoogleChat to setOf(IconCategory.Messaging, IconCategory.Work),
    TimelineIcon.NotificationGoogleTasks to setOf(IconCategory.Calendar, IconCategory.Work),
    TimelineIcon.NotificationHomeAssistant to setOf(IconCategory.System),
    TimelineIcon.NotificationSteam to setOf(IconCategory.Gaming),
    TimelineIcon.NotificationTeams to setOf(IconCategory.Messaging, IconCategory.Calls, IconCategory.Work),
    TimelineIcon.NotificationThreads to setOf(IconCategory.Social, IconCategory.News),
    TimelineIcon.NotificationUnifiProtect to setOf(IconCategory.Photos, IconCategory.System),
    TimelineIcon.NotificationZoom to setOf(IconCategory.Calls, IconCategory.Calendar, IconCategory.Work),
    TimelineIcon.NotificationEbay to setOf(IconCategory.Finance),
    TimelineIcon.NotificationYoutube to setOf(IconCategory.Social, IconCategory.Media),
    TimelineIcon.NotificationSignal to setOf(IconCategory.Messaging),
    TimelineIcon.NotificationTwitch to setOf(IconCategory.Social, IconCategory.Media, IconCategory.Gaming),
)

private val iconExtraKeywords: Map<TimelineIcon, List<String>> = mapOf(
    TimelineIcon.SoccerGame to listOf("football", "futbol"),
    TimelineIcon.AmericanFootball to listOf("nfl"),
    TimelineIcon.Basketball to listOf("nba", "hoops"),
    TimelineIcon.TimelineBaseball to listOf("mlb"),
    TimelineIcon.HockeyGame to listOf("nhl"),
    TimelineIcon.Activity to listOf("steps", "walk", "run"),
    TimelineIcon.ReachedFitnessGoal to listOf("trophy", "award", "medal", "goal"),
    TimelineIcon.Sleep to listOf("bed", "night", "rest", "nap"),
    TimelineIcon.GlucoseMonitor to listOf("diabetes", "blood", "sugar", "insulin"),
    TimelineIcon.LightRain to listOf("drizzle", "shower", "wet"),
    TimelineIcon.HeavyRain to listOf("storm", "downpour", "wet"),
    TimelineIcon.RainingAndSnowing to listOf("sleet", "storm", "winter", "cold"),
    TimelineIcon.LightSnow to listOf("winter", "cold", "ice"),
    TimelineIcon.HeavySnow to listOf("blizzard", "winter", "cold", "ice"),
    TimelineIcon.CloudyDay to listOf("overcast"),
    TimelineIcon.PartlyCloudy to listOf("overcast"),
    TimelineIcon.TimelineSun to listOf("sunny", "bright", "daylight"),
    TimelineIcon.Sunrise to listOf("morning", "dawn"),
    TimelineIcon.Sunset to listOf("evening", "dusk"),
    TimelineIcon.TideIsHigh to listOf("ocean", "sea", "wave", "beach", "water"),
    TimelineIcon.ScheduledFlight to listOf("plane", "airplane", "airport", "fly"),
    TimelineIcon.HotelReservation to listOf("stay", "lodging", "room", "accommodation"),
    TimelineIcon.CarRental to listOf("drive", "vehicle", "auto", "road"),
    TimelineIcon.Location to listOf("map", "directions", "gps", "pin", "place"),
    TimelineIcon.NotificationGoogleMaps to listOf("directions", "gps", "pin", "place"),
    TimelineIcon.AlarmClock to listOf("wake", "timer", "clock"),
    TimelineIcon.BirthdayEvent to listOf("cake", "party", "celebration"),
    TimelineIcon.NotificationGoogleTasks to listOf("todo", "checklist"),
    TimelineIcon.PayBill to listOf("invoice", "receipt", "expense"),
    TimelineIcon.StocksEvent to listOf("market", "invest", "trading", "chart"),
    TimelineIcon.NotificationAmazon to listOf("order", "delivery", "package", "shop"),
    TimelineIcon.NotificationEbay to listOf("auction", "order", "delivery", "package", "shop"),
    TimelineIcon.MusicEvent to listOf("song", "concert", "band", "sound"),
    TimelineIcon.AudioCassette to listOf("music", "tape", "sound", "recording"),
    TimelineIcon.RadioShow to listOf("music", "podcast", "broadcast"),
    TimelineIcon.MovieEvent to listOf("film", "cinema", "theater"),
    TimelineIcon.TvShow to listOf("television", "series", "episode"),
    TimelineIcon.NotificationTwitter to listOf("x", "tweet"),
    TimelineIcon.NotificationBluesky to listOf("bsky"),
    TimelineIcon.NotificationElement to listOf("matrix"),
    TimelineIcon.NotificationBlackberryMessenger to listOf("bbm"),
    TimelineIcon.NotificationDuolingo to listOf("study", "learn", "language", "education", "school", "owl"),
    TimelineIcon.NotificationHomeAssistant to listOf("home", "smart home", "house", "iot", "automation"),
    TimelineIcon.NotificationUnifiProtect to listOf("security", "cctv", "doorbell", "home"),
    TimelineIcon.Settings to listOf("gear", "preferences", "options"),
    TimelineIcon.NotificationGeneric to listOf("bell"),
    TimelineIcon.GenericWarning to listOf("caution", "danger"),
    TimelineIcon.GenericQuestion to listOf("help", "faq", "info"),
    TimelineIcon.GenericConfirmation to listOf("check", "ok", "done", "success", "yes"),
    TimelineIcon.ResultDeleted to listOf("trash", "remove", "delete"),
    TimelineIcon.ResultDismissed to listOf("close", "cancel"),
    TimelineIcon.ResultFailed to listOf("error", "fail"),
    TimelineIcon.ResultSent to listOf("send", "deliver"),
)

@Composable
internal fun rememberLocalizedIconCategoryKeywords(): Map<IconCategory, String> {
    val result = LinkedHashMap<IconCategory, String>(IconCategory.entries.size)
    for (category in IconCategory.entries) {
        result[category] = stringResource(category.keywordsRes)
    }
    return result
}

internal fun filterTimelineIcons(
    query: String,
    localizedCategoryKeywords: Map<IconCategory, String> = emptyMap(),
    icons: List<TimelineIcon> = TimelineIcon.entries,
): List<TimelineIcon> {
    val visibleIcons = icons.filter { it.hasTinyVariant }
    val tokens = tokenizeSearchQuery(query)
    if (tokens.isEmpty()) return visibleIcons

    val categoryKeywordsCache = IconCategory.entries.associateWith { category ->
        buildList {
            addAll(parseKeywordList(category.englishFallback))
            localizedCategoryKeywords[category]?.let { addAll(parseKeywordList(it)) }
        }
    }

    val nameMatches = mutableListOf<TimelineIcon>()
    val synonymMatches = mutableListOf<TimelineIcon>()

    for (icon in visibleIcons) {
        val normalizedKey = normalizeSearchText(icon.key())
        if (tokens.all { token -> matchesWordPrefix(normalizedKey, token) }) {
            nameMatches.add(icon)
            continue
        }

        val keywords = buildList {
            for (category in iconCategories[icon].orEmpty()) {
                addAll(categoryKeywordsCache[category].orEmpty())
            }
            for (extra in iconExtraKeywords[icon].orEmpty()) {
                val normalized = normalizeSearchText(extra)
                if (normalized.isNotEmpty()) add(normalized)
            }
        }

        val matchesAllTokens = tokens.all { token ->
            matchesWordPrefix(normalizedKey, token) || keywords.any { kw -> matchesWordPrefix(kw, token) }
        }
        if (matchesAllTokens) {
            synonymMatches.add(icon)
        }
    }

    return nameMatches + synonymMatches
}

private fun matchesWordPrefix(text: String, token: String): Boolean =
    text.startsWith(token) || text.contains(" $token")

private fun parseKeywordList(raw: String): List<String> =
    raw.split(',')
        .map { normalizeSearchText(it) }
        .filter { it.isNotEmpty() }

private fun tokenizeSearchQuery(query: String): List<String> =
    normalizeSearchText(query)
        .split(' ')
        .filter { it.isNotEmpty() }

internal fun normalizeSearchText(text: String): String {
    val sb = StringBuilder(text.length)
    var lastWasSpace = true
    for (rawChar in text.lowercase()) {
        val folded = foldLatinDiacritic(rawChar)
        if (folded == '_' || folded == '-' || folded.isWhitespace()) {
            if (!lastWasSpace) {
                sb.append(' ')
                lastWasSpace = true
            }
        } else if (folded == 'ß') {
            sb.append("ss")
            lastWasSpace = false
        } else {
            sb.append(folded)
            lastWasSpace = false
        }
    }
    if (sb.isNotEmpty() && sb[sb.length - 1] == ' ') {
        sb.deleteAt(sb.length - 1)
    }
    return sb.toString()
}

private fun foldLatinDiacritic(c: Char): Char = when (c) {
    'á', 'à', 'â', 'ä', 'ã', 'å', 'ā', 'ă', 'ą' -> 'a'
    'é', 'è', 'ê', 'ë', 'ē', 'ĕ', 'ė', 'ę', 'ě' -> 'e'
    'í', 'ì', 'î', 'ï', 'ĩ', 'ī', 'ĭ', 'į' -> 'i'
    'ó', 'ò', 'ô', 'ö', 'õ', 'ø', 'ō', 'ŏ', 'ő' -> 'o'
    'ú', 'ù', 'û', 'ü', 'ũ', 'ū', 'ŭ', 'ů', 'ű', 'ų' -> 'u'
    'ñ', 'ń', 'ņ', 'ň' -> 'n'
    'ç', 'ć', 'ĉ', 'ċ', 'č' -> 'c'
    'ý', 'ÿ', 'ŷ' -> 'y'
    'ś', 'ŝ', 'ş', 'š' -> 's'
    'ź', 'ż', 'ž' -> 'z'
    'ŕ', 'ŗ', 'ř' -> 'r'
    'ď', 'đ' -> 'd'
    'ť', 'ţ' -> 't'
    'ĺ', 'ļ', 'ľ', 'ł' -> 'l'
    else -> c
}
