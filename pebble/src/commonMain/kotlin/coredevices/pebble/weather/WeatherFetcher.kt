package coredevices.pebble.weather

import androidx.compose.ui.text.intl.Locale
import co.touchlab.kermit.Logger
import com.russhwolf.settings.Settings
import coredevices.database.WeatherLocationDao
import coredevices.database.WeatherLocationEntity
import coredevices.pebble.services.PebbleWebServices
import coredevices.util.CoreConfigFlow
import coredevices.util.WeatherUnit
import coredevices.util.deviceDefaultWeatherUnit
import dev.jordond.compass.Place
import dev.jordond.compass.geocoder.Geocoder
import dev.jordond.compass.geocoder.GeocoderResult
import io.rebble.libpebblecommon.SystemAppIDs.WEATHER_APP_UUID
import io.rebble.libpebblecommon.connection.LibPebble
import io.rebble.libpebblecommon.database.dao.WatchPreference
import io.rebble.libpebblecommon.database.entity.BoolWatchPref
import io.rebble.libpebblecommon.database.entity.EnumWatchPref
import io.rebble.libpebblecommon.database.entity.NumberWatchPref
import io.rebble.libpebblecommon.database.entity.TemperatureUnits
import io.rebble.libpebblecommon.database.entity.WatchPref
import io.rebble.libpebblecommon.database.entity.WindUnits
import io.rebble.libpebblecommon.database.entity.buildTimelinePin
import io.rebble.libpebblecommon.packets.blobdb.TimelineActionType
import io.rebble.libpebblecommon.packets.blobdb.TimelineAttribute
import io.rebble.libpebblecommon.packets.blobdb.TimelineIcon
import io.rebble.libpebblecommon.packets.blobdb.TimelineItemLayout
import io.rebble.libpebblecommon.plugin.PluginCaller
import io.rebble.libpebblecommon.plugin.PluginMetadata
import io.rebble.libpebblecommon.plugin.PluginRegistry
import io.rebble.libpebblecommon.plugin.SourceUpdate
import io.rebble.libpebblecommon.util.GeolocationPositionResult
import io.rebble.libpebblecommon.util.SystemGeolocation
import io.rebble.libpebblecommon.weather.WeatherDailyForecast
import io.rebble.libpebblecommon.weather.WeatherHourlyForecast
import io.rebble.libpebblecommon.weather.WeatherLocationData
import io.rebble.libpebblecommon.weather.WeatherType
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.TimeZone
import kotlinx.datetime.offsetAt
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlin.uuid.Uuid

data class LocationWithData(
    val location: WeatherLocationEntity,
    val data: WeatherResponse?,
)

private val logger = Logger.withTag("WeatherFetcher")

class WeatherFetcher(
    private val systemGeolocation: SystemGeolocation,
    private val coreConfigFlow: CoreConfigFlow,
    private val pebbleWebServices: PebbleWebServices,
    private val libPebble: LibPebble,
    private val clock: Clock,
    private val settings: Settings,
    private val weatherLocationDao: WeatherLocationDao,
    private val geocoder: Geocoder,
) {
    companion object {
        private const val SETTINGS_KEY_HAS_DONE_ONE_SYNC = "has_done_one_weather_sync"
        private const val SETTINGS_KEY_MIGRATED_UNITS = "migrated_weather_units_to_watch_pref"
        private const val SETTINGS_KEY_MIGRATED_UK_TEMPERATURE = "migrated_uk_weather_units_to_temperature_pref"
        private val PLUGIN_READ_TIMEOUT = 45.seconds
    }

    private val mutex = Mutex()

    suspend fun init() {
        migrateUnitsToWatchPref()
        migrateUkUnitsToTemperaturePref()
        GlobalScope.launch {
            libPebble.weatherInFahrenheit().distinctUntilChanged().drop(1).collect {
                try {
                    fetchWeather(this)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logger.e(e) { "Refetching weather after a units change failed" }
                }
            }
        }
        fetchIfNotFetchedYet()
    }

    /**
     * Weather units are now the watch's imperial/metric pref. Seed it once from whatever the
     * phone was using, so the two sides agree and nobody's units change under them. Wind
     * follows that pref on its own; only the UK needs saying out loud.
     */
    private suspend fun migrateUnitsToWatchPref() {
        if (settings.getBoolean(SETTINGS_KEY_MIGRATED_UNITS, false)) return
        val previous = previousWeatherUnits()
        libPebble.updateImperialUnits(previous == WeatherUnit.Imperial || previous == WeatherUnit.UkHybrid)
        if (previous == WeatherUnit.UkHybrid) {
            libPebble.setWatchPref(WatchPreference(EnumWatchPref.WindSpeed, WindUnits.Mph))
        }
        settings.putBoolean(SETTINGS_KEY_MIGRATED_UNITS, true)
    }

    private fun migrateUkUnitsToTemperaturePref() {
        if (settings.getBoolean(SETTINGS_KEY_MIGRATED_UK_TEMPERATURE, false)) return
        if (previousWeatherUnits() == WeatherUnit.UkHybrid) {
            libPebble.setWatchPref(WatchPreference(EnumWatchPref.Temperature, TemperatureUnits.Celsius))
        }
        settings.putBoolean(SETTINGS_KEY_MIGRATED_UK_TEMPERATURE, true)
    }

    private fun previousWeatherUnits(): WeatherUnit = coreConfigFlow.value.weatherUnits ?: deviceDefaultWeatherUnit()

    suspend fun fetchIfNotFetchedYet() {
        // One-off sync on first launch after this ships
        mutex.withLock {
            if (settings.getBoolean(SETTINGS_KEY_HAS_DONE_ONE_SYNC, false)) {
                return
            }
        }
        fetchWeather(GlobalScope)
    }

    suspend fun fetchWeather(scope: CoroutineScope): Unit = mutex.withLock {
        val weatherEnabled = coreConfigFlow.value.fetchWeather
        val pinsEnabled = coreConfigFlow.value.weatherPinsV2
        val units = weatherUnit(libPebble.weatherInFahrenheit().first())
        if (!pinsEnabled || !weatherEnabled) {
            Day.entries.forEach {
                libPebble.delete(it.dayUuid)
                libPebble.delete(it.nightUuid)
            }
        }
        if (!weatherEnabled) {
            libPebble.updateWeatherData(emptyList())
            return
        }
        val locations = getLocationsAndUpdateCurrentLocation()
        val locale = Locale.current.toLanguageTag()
        val fromPlugin = weatherProvider()?.let { pluginWeather(it, units) }.orEmpty()
        val fetchedData = locations.map { location ->
            scope.async {
                val lat = location.latitude
                val lon = location.longitude
                val response = fromPlugin[location.key] ?: if (lat == null || lon == null) {
                    null
                } else {
                    pebbleWebServices.getWeather(lat, lon, units, locale)
                }
                LocationWithData(location, response)
            }
        }.awaitAll()
        val weatherAppData = fetchedData.map { location ->
            weatherAppData(location, units)
                ?: WeatherLocationData.WeatherLocationDataFailed(location.location.key)
        }
        if (pinsEnabled) {
            createTimelinePins(fetchedData)
        }
        updateBacklightColorSchedule(fetchedData)
        libPebble.updateWeatherData(weatherAppData)
        if (weatherAppData.filterIsInstance<WeatherLocationData.WeatherLocationDataPopulated>().isNotEmpty()) {
            settings.putBoolean(SETTINGS_KEY_HAS_DONE_ONE_SYNC, true)
        }
    }

    /** The weather plugin the user chose for `weather/location`; not the built-in one, which serves what this fetches. */
    private fun weatherProvider(): PluginMetadata? {
        val key = PluginRegistry.sourceKey(WeatherPlugin.CATEGORY, WeatherPlugin.ITEM_LOCATION)
        val chosen = libPebble.preferredSourcePlugins.value[key] ?: return null
        if (chosen == WeatherPlugin.BUILT_IN_WEATHER_UUID) return null
        return libPebble.getAllPlugins().firstOrNull {
            it.pluginUuid == chosen && it.serves(WeatherPlugin.CATEGORY, WeatherPlugin.ITEM_LOCATION)
        }
    }

    /** [plugin]'s weather for each location it has, keyed like the user's locations; the backend fills in the rest. */
    private suspend fun pluginWeather(plugin: PluginMetadata, units: WeatherUnit): Map<Uuid, WeatherResponse> {
        val update = libPebble.read(PluginCaller.Host(), plugin, WeatherPlugin.CATEGORY, WeatherPlugin.ITEM_LOCATION, timeout = PLUGIN_READ_TIMEOUT)
        if (update !is SourceUpdate.Data) {
            logger.w { "Weather from ${plugin.name} failed (${(update as SourceUpdate.Error).code}); using the backend" }
            return emptyMap()
        }
        val now = clock.now()
        val phoneOffsetMin = TimeZone.currentSystemDefault().offsetAt(now).totalSeconds / 60
        return update.envelope.instances.mapNotNull { instance ->
            val key = Uuid.parseOrNull(instance.instanceId) ?: return@mapNotNull null
            val response = pluginWeatherResponse(instance, units, now, phoneOffsetMin)
            if (response == null) logger.w { "${plugin.name} lacks what the watch needs for ${instance.instanceId}" }
            response?.let { key to it }
        }.toMap()
    }

    private suspend fun getLocationsAndUpdateCurrentLocation(): List<WeatherLocationEntity> {
        val locations = weatherLocationDao.getAllLocations()
        val currentLocationRecord = locations.firstOrNull { it.currentLocation }
        if (currentLocationRecord == null) {
            return locations
        }
        val geolocation = systemGeolocation.getCurrentPosition(maximumAge = 30.minutes)
        return when (geolocation) {
            is GeolocationPositionResult.Error -> {
                logger.i { "Couldn't get location: ${geolocation.message}" }
                locations
            }
            is GeolocationPositionResult.Success -> {
                val updatedName = geocoder.reverse(
                    latitude = geolocation.latitude,
                    longitude = geolocation.longitude,
                ).usefulName() ?: currentLocationRecord.name
                val updatedRecord = currentLocationRecord.copy(
                    latitude = geolocation.latitude,
                    longitude = geolocation.longitude,
                    name = updatedName,
                )
                weatherLocationDao.upsert(updatedRecord)
                locations.map {
                    if (it.currentLocation) updatedRecord else it
                }
            }
        }
    }

    data class PinData(
        val location: WeatherLocationEntity,
        val forecast: DailyForecast?,
    )

    private fun createTimelinePins(weather: List<LocationWithData>) {
        val today = weather.map { PinData(it.location, it.data?.fcstdaily7?.data?.forecasts?.getOrNull(0)) }
        val tomorrow = weather.map { PinData(it.location, it.data?.fcstdaily7?.data?.forecasts?.getOrNull(1)) }
        val dayAfterTomorrow = weather.map { PinData(it.location, it.data?.fcstdaily7?.data?.forecasts?.getOrNull(2)) }
        createTimelinePins(today, Day.Today)
        createTimelinePins(tomorrow, Day.Tomorrow)
        createTimelinePins(dayAfterTomorrow, Day.DayAfterTomorrow)
    }

    private suspend fun updateBacklightColorSchedule(fetchedData: List<LocationWithData>) {
        if (!coreConfigFlow.value.backlightColorAutoSunriseSunset) return
        val prefs = libPebble.watchPrefs.first()
        fun bool(pref: BoolWatchPref) =
            prefs.firstOrNull { it.pref == pref }?.let { pref.castParent(it).valueOrDefault() }
                ?: pref.defaultValue
        if (!bool(BoolWatchPref.BacklightColorDayNightEnabled)) return
        // Sunrise/sunset are the current location's local wall-clock time, which only matches the
        // watch's clock when it follows the phone's timezone. Leave manual-timezone watches alone.
        if (bool(BoolWatchPref.TimezoneSourceIsManual)) {
            logger.i { "Not syncing backlight sunrise/sunset: watch timezone is manual" }
            return
        }

        val today = fetchedData.firstOrNull { it.location.currentLocation }
            ?.data?.fcstdaily7?.data?.forecasts?.firstOrNull() ?: return
        val timeZone = TimeZone.currentSystemDefault()
        val (sunrise, sunset) = runCatching {
            today.sunrise.minuteOfDay(timeZone) to today.sunset.minuteOfDay(timeZone)
        }.getOrNull() ?: return
        if (sunrise == sunset) return

        libPebble.setWatchPref(WatchPreference(NumberWatchPref.BacklightColorSunriseMinute, sunrise.toLong()))
        libPebble.setWatchPref(WatchPreference(NumberWatchPref.BacklightColorSunsetMinute, sunset.toLong()))
    }

    private fun weatherAppData(locationWithData: LocationWithData, units: WeatherUnit): WeatherLocationData? {
        val weather = locationWithData.data ?: return null
        val location = locationWithData.location
        val current = weather.conditions.data.observation
        val currentTemps = current.tempsFor(units)
        if (currentTemps == null) {
            logger.w { "Couldn't find temps for units: $units" }
            return null
        }
        val tomorrow = weather.fcstdaily7.data.forecasts.getOrNull(1)
        if (tomorrow == null || tomorrow.day == null) {
            logger.w { "Couldn't find forcast for tomorrow" }
            return null
        }
        val today = weather.fcstdaily7.data.forecasts.firstOrNull()
        // v4-only extras; ignored by v3 firmware. Daily uses the day icon, falling back to
        // the night icon once the day forecast has dropped off (e.g. late evening). Day 0 takes
        // wind and feels-like from the current observation, which the watch expects to match the
        // today_* fields; later days use the backend's per-day forecast.
        val daily = weather.fcstdaily7.data.forecasts.mapIndexed { index, forecast ->
            val isToday = index == 0
            WeatherDailyForecast(
                highTemp = forecast.maxTemp?.toShort() ?: TEMP_NO_VALUE,
                lowTemp = forecast.minTemp.toShort(),
                weatherType = (forecast.day?.iconCode ?: forecast.night.iconCode).toWeatherType(),
                precipProbability = forecast.pop?.toShort(),
                windSpeedMph = (if (isToday) current.windSpeed else forecast.windSpeed).toMph(units),
                uvIndexX10 = forecast.uvIndex?.let { (it * 10).roundToInt().toShort() },
                feelsLikeTemp = (if (isToday) currentTemps.feelsLike else forecast.feelsLike)?.toShort(),
                windDirectionDeg = if (isToday) current.windDirection else forecast.windDirection,
                wmoCode = forecast.wmoCode,
                humidityPct = forecast.humidityPct,
                visibilityM = forecast.visibilityM,
                precipSumMm = forecast.precipMm?.roundToInt(),
                sunriseUtcSecs = runCatching { forecast.sunrise.epochSeconds }.getOrNull(),
                sunsetUtcSecs = runCatching { forecast.sunset.epochSeconds }.getOrNull(),
            )
        }
        // The series starts at the location's local midnight, so hours 24+ are tomorrow.
        val hours = weather.fcsthourly?.data?.hours.orEmpty()
        val hourly = hours.take(HOURS_PER_DAY).map { it.toHourlyForecast() }
        val tomorrowHourly = hours.drop(HOURS_PER_DAY).take(HOURS_PER_DAY).map { it.toHourlyForecast() }
        return WeatherLocationData.WeatherLocationDataPopulated(
            key = location.key,
            currentTemp = currentTemps.temp.toShort(),
            currentWeatherType = current.iconCode.toWeatherType(),
            todayHighTemp = currentTemps.max24Hour.toShort(),
            todayLowTemp = currentTemps.min24Hour.toShort(),
            tomorrowWeatherType = tomorrow.day.iconCode.toWeatherType(),
            tomorrowHighTemp = tomorrow.maxTemp?.toShort() ?: TEMP_NO_VALUE,
            tomorrowLowTemp = tomorrow.minTemp.toShort(),
            lastUpdateTimeUtcSecs = clock.now().epochSeconds,
            isCurrentLocation = location.currentLocation,
            locationName = location.name,
            forecastShort = current.phrase32Char,
            todayFeelsLikeTemp = currentTemps.feelsLike.toShort(),
            latitude = location.latitude,
            longitude = location.longitude,
            dailyForecast = daily,
            todayUvIndexX10 = today?.uvIndex?.let { (it * 10).roundToInt().toShort() },
            todayPrecipProbability = today?.pop?.toShort(),
            todayWindSpeed = current.windSpeed.toMph(units),
            todayWindDirection = current.windDirection,
            todayHourly = hourly,
            locationUtcOffsetMin = today?.sunriseRaw?.utcOffsetMinutes(),
            tomorrowHourly = tomorrowHourly,
        )
    }

    private fun createTimelinePins(dailyForecast: List<PinData>, day: Day) {
        // Primary location not populated - don't update pins
        val primaryLocation = dailyForecast.firstOrNull()
        val primaryForecast = primaryLocation?.forecast
        if (primaryForecast == null) {
            libPebble.delete(day.dayUuid)
            libPebble.delete(day.nightUuid)
            return
        }
        if (primaryForecast.day != null) {
            val otherLocationsDay = dailyForecast.drop(1).mapNotNull {
                val dayForecast = it.forecast?.day
                if (dayForecast == null) {
                    null
                } else {
                    "${it.location.name}\n${dayForecast.temp}/${it.forecast.night.temp}, ${dayForecast.phrase12Char}"
                }
            }.ifEmpty { null }?.joinToString("\n—\n")
            createTimelinePin(
                title = "Sunrise",
                kind = WeatherPinKind.Sunrise,
                subtitle = "${primaryForecast.day.temp}°/${primaryForecast.night.temp}°",
                dayOrNight = primaryForecast.day,
                timestamp = primaryForecast.sunrise,
                uuid = day.dayUuid,
                location = primaryLocation.location.name,
                otherLocationsString = otherLocationsDay,
            )
        } else {
            libPebble.delete(day.dayUuid)
        }

        val dayTempString = primaryForecast.day?.temp ?: "-"
        val otherLocationsNight = dailyForecast.drop(1).mapNotNull {
            val nightForecast = it.forecast?.night
            val otherDayTempString = it.forecast?.day?.temp ?: "-"
            if (nightForecast == null) {
                null
            } else {
                "${it.location.name}\n$otherDayTempString/${it.forecast.night.temp}, ${nightForecast.phrase12Char}"
            }
        }.ifEmpty { null }?.joinToString("\n—\n")
        createTimelinePin(
            title = "Sunset",
            kind = WeatherPinKind.Sunset,
            subtitle = "$dayTempString/${primaryForecast.night.temp}°",
            dayOrNight = primaryForecast.night,
            timestamp = primaryForecast.sunset,
            uuid = day.nightUuid,
            location = primaryLocation.location.name,
            otherLocationsString = otherLocationsNight,
        )
    }

    private fun createTimelinePin(
        uuid: Uuid,
        title: String,
        kind: WeatherPinKind,
        subtitle: String,
        dayOrNight: DailyDayNight,
        timestamp: Instant,
        location: String,
        otherLocationsString: String?,
    ) {
        val pin = buildTimelinePin(
            parentId = WEATHER_APP_UUID,
            timestamp = timestamp,
        ) {
            itemID = uuid
            duration = Duration.ZERO
            layout = TimelineItemLayout.WeatherPin
            attributes {
                title { title }
                subtitle { subtitle }
                body { dayOrNight.narrative }
                tinyIcon { dayOrNight.iconCode.toWeatherType().toWeatherIcon() }
                largeIcon { dayOrNight.iconCode.toWeatherType().toWeatherIcon() }
                lastUpdated { clock.now() }
                location { location }
                otherLocationsString?.let {
                    headings { listOf(" ") }
                    paragraphs { listOf(it) }
                }
                uByte(TimelineAttribute.WeatherPinKind) { kind.value }
            }
            actions {
                action(TimelineActionType.OpenWatchapp) {
                    attributes { title { "More" } }
                }
            }
        }
        libPebble.insertOrReplace(pin)
    }
}

fun GeocoderResult<Place>.usefulName(): String? {
    val place = getOrNull()?.firstOrNull()
    return place?.usefulName()
}

private val PLUS_CODE = Regex("^[23456789CFGHJMPQRVWX]{2,8}\\+", RegexOption.IGNORE_CASE)

fun Place.usefulName(): String? {
//    logger.v { "usefulName: name=$name street=$street isoCountryCode=$isoCountryCode country=$country " +
//            "postalCode=$postalCode administrativeArea=$administrativeArea subAdministrativeArea=$subAdministrativeArea " +
//            "locality=$locality subLocality=$subLocality thoroughfare=$thoroughfare subThoroughfare=$subThoroughfare" }
    return locality
        ?: subAdministrativeArea
        ?: administrativeArea
        ?: street?.takeUnless { PLUS_CODE.containsMatchIn(it) }
}

internal enum class WeatherPinKind(val value: UByte) {
    Sunrise(1u),
    Sunset(2u),
}

enum class Day(
    val dayUuid: Uuid,
    val nightUuid: Uuid,
) {
    Today(TodayDayUuid, TodayNightUuid),
    Tomorrow(TomorrowDayUuid, TomorrowNightUuid),
    DayAfterTomorrow(DayAfterTomorrowDayUuid, DayAfterTomorrowNightUuid),
}

private val TodayDayUuid = Uuid.parse("b0beeaa7-a6cf-46c6-8bc4-2700ed3fa952")
private val TodayNightUuid = Uuid.parse("ef6abfda-5312-4649-a10a-427235059479")
private val TomorrowDayUuid = Uuid.parse("2834d0c8-85bc-45bd-b2b7-d0f026098d28")
private val TomorrowNightUuid = Uuid.parse("2f363ad4-bc5d-455a-a445-4e00ec07417e")
private val DayAfterTomorrowDayUuid = Uuid.parse("3233984e-2dc9-4469-8a9a-46f91d81b7fc")
private val DayAfterTomorrowNightUuid = Uuid.parse("fd97c081-9970-436b-aa87-9c55232bce35")
internal const val TEMP_NO_VALUE = Short.MAX_VALUE
private const val HOURS_PER_DAY = 24

internal fun HourlyForecast.toHourlyForecast() = WeatherHourlyForecast(
    weatherType = iconCode.toWeatherType(),
    temp = (temp ?: 0).coerceIn(Byte.MIN_VALUE.toInt(), Byte.MAX_VALUE.toInt()).toByte(),
    uvIndexX10 = uvIndex?.let { (it * 10).roundToInt().toShort() },
    precipProbability = pop,
    precipMm = precipMm,
)

//object Iso8601InstantSerializer : KSerializer<Instant> {
//    override val descriptor = PrimitiveSerialDescriptor("Instant", PrimitiveKind.STRING)
//
//    override fun serialize(encoder: Encoder, value: Instant) {
//        encoder.encodeString(value.toString())
//    }
//
//    override fun deserialize(decoder: Decoder): Instant {
//        val string = decoder.decodeString()
//        // The API returns a non-standard ISO-8601 date string.
//        // The timezone offset is missing a colon.
//        // Examples: 2025-12-01T13:37:16+0000 and 2025-12-01T14:17:58-0800
//        // We need to insert the colon to make it parseable by Instant.
//        // i.e. 2025-12-01T13:37:16+00:00
//        val sanitized = string.substring(0, string.length - 2) + ":" + string.substring(string.length - 2)
//        return Instant.parse(sanitized)
//    }
//}

fun Int.toWeatherType(): WeatherType = when (this) {
    in 0..4 -> WeatherType.HeavyRain
    in 5..8 -> WeatherType.LightSnow
    9 -> WeatherType.LightRain
    10 -> WeatherType.LightSnow
    11 -> WeatherType.LightRain
    12 -> WeatherType.HeavyRain
    in 13..14 -> WeatherType.LightSnow
    in 15..17 -> WeatherType.HeavySnow
    18 -> WeatherType.LightSnow
    in 19..22 -> WeatherType.CloudyDay
    in 23..25 -> WeatherType.Generic
    in 26..28 -> WeatherType.CloudyDay
    in 29..30 -> WeatherType.PartlyCloudy
    in 31..34 -> WeatherType.Sun
    35 -> WeatherType.LightSnow
    36 -> WeatherType.Sun
    in 37..40 -> WeatherType.HeavyRain
    in 41..43 -> WeatherType.HeavySnow
    44 -> WeatherType.Generic
    45 -> WeatherType.LightRain
    46 -> WeatherType.LightSnow
    47 -> WeatherType.HeavyRain
    else -> WeatherType.Generic
}

fun WeatherType.toWeatherIcon(): TimelineIcon = when (this) {
    WeatherType.PartlyCloudy -> TimelineIcon.PartlyCloudy
    WeatherType.CloudyDay -> TimelineIcon.CloudyDay
    WeatherType.LightSnow -> TimelineIcon.LightSnow
    WeatherType.LightRain -> TimelineIcon.LightRain
    WeatherType.HeavyRain -> TimelineIcon.HeavyRain
    WeatherType.HeavySnow -> TimelineIcon.HeavySnow
    WeatherType.Generic -> TimelineIcon.TimelineWeather
    WeatherType.Sun -> TimelineIcon.TimelineSun
    WeatherType.RainAndSnow -> TimelineIcon.RainingAndSnowing
    WeatherType.Unknown -> TimelineIcon.TimelineWeather
}

@Serializable
data class WeatherResponse(
    val fcstdaily7: DailyForecasts,
    val conditions: Conditions,
    // v4-only; older backend responses omit it.
    val fcsthourly: HourlyForecasts? = null,
)

@Serializable
data class DailyForecasts(
    val data: DailyForecastData
)

@Serializable
data class Conditions(
    val data: ConditionsData,
)

@Serializable
data class ConditionsData(
    val observation: ConditionsObservation,
)

@Serializable
data class ConditionsObservation(
    val metric: ConditionTemps? = null,
    val imperial: ConditionTemps? = null,
    @SerialName("uk_hybrid")
    val ukHybrid: ConditionTemps? = null,
    @SerialName("phrase_12char")
    val phrase12Char: String,
    @SerialName("phrase_22char")
    val phrase22Char: String,
    @SerialName("phrase_32char")
    val phrase32Char: String,
    @SerialName("icon_code")
    val iconCode: Int,
    val obs_time: Long,
    // v4-only extras. Wind speed is in the requested unit (mph/kmh); direction in degrees.
    @SerialName("wspd")
    val windSpeed: Int? = null,
    @SerialName("wdir")
    val windDirection: Int? = null,
)

fun ConditionsObservation.tempsFor(units: WeatherUnit): ConditionTemps? = when (units) {
    WeatherUnit.Metric -> metric
    WeatherUnit.Imperial -> imperial
    WeatherUnit.UkHybrid -> ukHybrid
}

@Serializable
data class ConditionTemps(
    @SerialName("feels_like")
    val feelsLike: Int,
    val temp: Int,
    @SerialName("temp_max_24hour")
    val max24Hour: Int,
    @SerialName("temp_min_24hour")
    val min24Hour: Int,
)

@Serializable
data class DailyForecastData(
    val forecasts: List<DailyForecast>
)

@Serializable
data class DailyForecast(
//    @Serializable(with = Iso8601InstantSerializer::class)
//    val sunrise: Instant,
    @SerialName("sunrise")
    val sunriseRaw: String,
//    @Serializable(with = Iso8601InstantSerializer::class)
//    val sunset: Instant,
    @SerialName("sunset")
    val sunsetRaw: String,
    val day: DailyDayNight? = null,
    val night: DailyDayNight,
    @SerialName("max_temp")
    val maxTemp: Int?,
    @SerialName("min_temp")
    val minTemp: Int,
    val dow: String,
    // v4-only extras. uv_index is a plain index (e.g. 5.4); pop is precip probability %.
    @SerialName("uv_index")
    val uvIndex: Double? = null,
    val pop: Int? = null,
    // Per-day extras. Wind speed and feels-like are in the requested display unit;
    // visibility is always metres and precipitation always mm.
    @SerialName("wmo_code")
    val wmoCode: Int? = null,
    @SerialName("feels_like")
    val feelsLike: Int? = null,
    @SerialName("wspd")
    val windSpeed: Int? = null,
    @SerialName("wdir")
    val windDirection: Int? = null,
    @SerialName("rh")
    val humidityPct: Int? = null,
    @SerialName("vis_m")
    val visibilityM: Int? = null,
    @SerialName("precip_mm")
    val precipMm: Double? = null,
)

private fun String.asInstantFromIso8601(): Instant {
    val sanitized = substring(0, length - 2) + ":" + substring(length - 2)
    return Instant.parse(sanitized)
}

/** Wall-clock minute-of-day (0..1439) of this instant in [timeZone]. */
internal fun Instant.minuteOfDay(timeZone: TimeZone): Int =
    toLocalDateTime(timeZone).time.let { it.hour * 60 + it.minute }

/** Minutes east of UTC from an ISO-8601 timestamp ending in a colon-less offset (e.g. `-0700`). */
internal fun String.utcOffsetMinutes(): Int? {
    if (length < 5) return null
    val sign = when (this[length - 5]) {
        '+' -> 1
        '-' -> -1
        else -> return null
    }
    val hours = substring(length - 4, length - 2).toIntOrNull() ?: return null
    val minutes = substring(length - 2).toIntOrNull() ?: return null
    return sign * (hours * 60 + minutes)
}

internal fun List<WatchPreference<*>>.valueOf(pref: WatchPref<*>) = firstOrNull { it.pref == pref }?.valueOrDefault()

internal fun List<WatchPreference<*>>.fahrenheitFor(imperialUnits: Boolean): Boolean =
    (valueOf(EnumWatchPref.Temperature) as? TemperatureUnits ?: TemperatureUnits.FromDistance).isFahrenheit(imperialUnits)

internal fun List<WatchPreference<*>>.windUnitsFor(imperialUnits: Boolean): WindUnits =
    (valueOf(EnumWatchPref.WindSpeed) as? WindUnits ?: WindUnits.FromDistance).resolved(imperialUnits)

fun LibPebble.weatherInFahrenheit(): Flow<Boolean> =
    combine(healthSettings, watchPrefs) { health, prefs -> prefs.fahrenheitFor(health.imperialUnits) }

fun LibPebble.windUnits(): Flow<WindUnits> =
    combine(healthSettings, watchPrefs) { health, prefs -> prefs.windUnitsFor(health.imperialUnits) }

internal fun weatherUnit(fahrenheit: Boolean): WeatherUnit =
    if (fahrenheit) WeatherUnit.Imperial else WeatherUnit.Metric

/** The watch is sent wind in mph whatever the units, and converts for display itself. */
internal fun Int?.toMph(units: WeatherUnit): Int? = when {
    this == null -> null
    units == WeatherUnit.Metric -> (this * 0.621371).roundToInt()
    else -> this
}


val DailyForecast.sunrise: Instant
    get() = sunriseRaw.asInstantFromIso8601()
val DailyForecast.sunset: Instant
    get() = sunsetRaw.asInstantFromIso8601()

@Serializable
data class DailyDayNight(
    val narrative: String,
    val temp: Int,
    @SerialName("icon_code")
    val iconCode: Int,
    @SerialName("phrase_12char")
    val phrase12Char: String,
    @SerialName("phrase_22char")
    val phrase22Char: String,
    @SerialName("phrase_32char")
    val phrase32Char: String,
)

@Serializable
data class HourlyForecasts(
    val data: HourlyForecastData,
)

@Serializable
data class HourlyForecastData(
    val hours: List<HourlyForecast>,
)

@Serializable
data class HourlyForecast(
    @SerialName("icon_code")
    val iconCode: Int,
    val temp: Int? = null,
    // Plain index (e.g. 5.4) for this hour; the daily uv_index is the day's peak.
    @SerialName("uv_index")
    val uvIndex: Double? = null,
    val pop: Int? = null,
    @SerialName("precip_mm")
    val precipMm: Double? = null,
)
