package io.rebble.libpebblecommon.database.entity

import co.touchlab.kermit.Logger
import coredev.BlobDatabase
import coredev.GenerateRoomEntity
import coredev.SendDeletions
import io.rebble.libpebblecommon.database.dao.BlobDbItem
import io.rebble.libpebblecommon.database.dao.ValueParams
import io.rebble.libpebblecommon.packets.ProtocolCapsFlag
import io.rebble.libpebblecommon.structmapper.SBytes
import io.rebble.libpebblecommon.structmapper.SBoolean
import io.rebble.libpebblecommon.structmapper.SFixedList
import io.rebble.libpebblecommon.structmapper.SLongString
import io.rebble.libpebblecommon.structmapper.SShort
import io.rebble.libpebblecommon.structmapper.SUByte
import io.rebble.libpebblecommon.structmapper.SUInt
import io.rebble.libpebblecommon.structmapper.SUShort
import io.rebble.libpebblecommon.structmapper.SUUID
import io.rebble.libpebblecommon.structmapper.StructMappable
import io.rebble.libpebblecommon.structmapper.StructMapper
import io.rebble.libpebblecommon.util.Endian
import io.rebble.libpebblecommon.weather.WeatherDailyForecast
import io.rebble.libpebblecommon.weather.WeatherHourlyForecast
import io.rebble.libpebblecommon.weather.WeatherType
import kotlin.math.roundToInt
import kotlin.uuid.Uuid

@GenerateRoomEntity(
    primaryKey = "key",
    databaseId = BlobDatabase.Weather,
    windowBeforeSecs = -1,
    windowAfterSecs = -1,
    onlyInsertAfter = false,
    sendDeletions = SendDeletions.All,
    manualSync = false,
)
public data class WeatherAppEntry(
    val key: Uuid,
    val currentTemp: Short,
    val currentWeatherType: Byte,
    val todayHighTemp: Short,
    val todayLowTemp: Short,
    val tomorrowWeatherType: Byte,
    val tomorrowHighTemp: Short,
    val tomorrowLowTemp: Short,
    val lastUpdateTimeUtcSecs: Long,
    val isCurrentLocation: Boolean,
    val locationName: String,
    val forecastShort: String,
    // v4-only extras (nullable so the Room column auto-migrates for existing rows).
    // Only emitted when the watch advertises SupportsWeatherDbV4; missing values
    // are encoded as the firmware's documented "unknown" sentinels.
    val todayFeelsLikeTemp: Short? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val dailyForecast: List<WeatherDailyForecast>? = null,
    val todayUvIndexX10: Short? = null,
    val todayPrecipProbability: Short? = null,
    val todayWindSpeed: Int? = null,
    val todayWindDirection: Int? = null,
    val todayHourly: List<WeatherHourlyForecast>? = null,
    val locationUtcOffsetMin: Int? = null,
    val tomorrowHourly: List<WeatherHourlyForecast>? = null,
) : BlobDbItem {
    override fun key(): UByteArray = SUUID(StructMapper(), key).toBytes()

    override fun value(params: ValueParams): UByteArray? {
        if (!params.capabilities.contains(ProtocolCapsFlag.SupportsWeatherApp)) {
            return null
        }
        if (params.capabilities.contains(ProtocolCapsFlag.SupportsWeatherDbV4)) {
            Logger.v { "using weather v4" }
            return v4Record(
                sizedRecords = ProtocolCapsFlag.SupportsWeatherDbSizedRecords in params.capabilities,
            ).toBytes()
        }
        return WeatherAppBlobRecord(
            currentTemp = currentTemp,
            currentWeatherType = currentWeatherType.toUByte(),
            todayHighTemp = todayHighTemp,
            todayLowTemp = todayLowTemp,
            tomorrowWeatherType = tomorrowWeatherType.toUByte(),
            tomorrowHighTemp = tomorrowHighTemp,
            tomorrowLowTemp = tomorrowLowTemp,
            lastUpdateTimeUtc = lastUpdateTimeUtcSecs.toUInt(),
            isCurrentLocation = isCurrentLocation,
            locationName = locationName,
            forecastShort = forecastShort,
        ).toBytes()
    }

    internal fun v4Record(sizedRecords: Boolean = false): WeatherAppBlobRecordV4 {
        val daily = (dailyForecast ?: emptyList()).take(WEATHER_DB_MAX_FORECAST_DAYS)
        val hourly = (todayHourly ?: emptyList()).take(WEATHER_DB_HOURLY_COUNT)
        val tomorrowHours = (tomorrowHourly ?: emptyList()).take(WEATHER_DB_HOURLY_COUNT)
        return WeatherAppBlobRecordV4(
            currentTemp = currentTemp,
            currentWeatherType = currentWeatherType.toUByte(),
            todayHighTemp = todayHighTemp,
            todayLowTemp = todayLowTemp,
            tomorrowWeatherType = tomorrowWeatherType.toUByte(),
            tomorrowHighTemp = tomorrowHighTemp,
            tomorrowLowTemp = tomorrowLowTemp,
            lastUpdateTimeUtc = lastUpdateTimeUtcSecs.toUInt(),
            isCurrentLocation = isCurrentLocation,
            todayFeelsLikeTemp = todayFeelsLikeTemp ?: WEATHER_V4_TEMP_UNKNOWN,
            todayUvIndexX10 = todayUvIndexX10 ?: WEATHER_V4_UV_UNKNOWN,
            todayPrecipProbability = todayPrecipProbability ?: WEATHER_V4_PRECIP_UNKNOWN,
            todayWindSpeed = todayWindSpeed?.toUShort() ?: WEATHER_V4_WIND_SPEED_UNKNOWN,
            todayWindDirection = todayWindDirection?.toUShort() ?: WEATHER_V4_WIND_DIR_UNKNOWN,
            latitudeE2 = latitude.toCoordE2(),
            longitudeE2 = longitude.toCoordE2(),
            numDaily = daily.size.toUByte(),
            daily = daily,
            todayHourlyCount = hourly.size.toUByte(),
            todayHourlyWeatherType = hourly.hourlyTypes(),
            todayHourlyTemp = hourly.hourlyTemps(),
            todayHourlyUvX10 = UByteArray(WEATHER_DB_HOURLY_COUNT) { i ->
                hourly.getOrNull(i)?.uvIndexX10?.toInt().toMetricByte()
            },
            locationUtcOffsetMin = locationUtcOffsetMin?.toShort() ?: WEATHER_V4_UTC_OFFSET_UNKNOWN,
            todayWindDirDeg = todayWindDirection?.toShort() ?: WEATHER_V4_WIND_DIR_DEG_UNKNOWN,
            tomorrowHourlyCount = tomorrowHours.size.toUByte(),
            tomorrowHourlyWeatherType = tomorrowHours.hourlyTypes(),
            tomorrowHourlyTemp = tomorrowHours.hourlyTemps(),
            minorVersion = if (sizedRecords) WEATHER_DB_SIZED_MINOR_VERSION else WEATHER_DB_MINOR_VERSION,
            todayHourlyPrecipProbability = hourly.hourlyPrecipProbability(),
            tomorrowHourlyPrecipProbability = tomorrowHours.hourlyPrecipProbability(),
            todayHourlyPrecipMmX10 = hourly.hourlyPrecipMmX10(),
            tomorrowHourlyPrecipMmX10 = tomorrowHours.hourlyPrecipMmX10(),
            locationName = locationName,
            forecastShort = forecastShort,
        )
    }

    override fun recordHashCode(): Int = hashCode()
}

private fun List<WeatherHourlyForecast>.hourlyTypes(): UByteArray =
    UByteArray(WEATHER_DB_HOURLY_COUNT) { i ->
        getOrNull(i)?.weatherType?.code?.toUByte() ?: WeatherType.Unknown.code.toUByte()
    }

private fun List<WeatherHourlyForecast>.hourlyTemps(): ByteArray =
    ByteArray(WEATHER_DB_HOURLY_COUNT) { i -> getOrNull(i)?.temp ?: 0 }

private fun List<WeatherHourlyForecast>.hourlyPrecipProbability(): UByteArray =
    UByteArray(WEATHER_DB_HOURLY_COUNT) { i ->
        getOrNull(i)?.precipProbability?.takeIf { it in 0..100 }?.toUByte() ?: WEATHER_V4_BYTE_UNKNOWN
    }

private fun List<WeatherHourlyForecast>.hourlyPrecipMmX10(): UByteArray =
    UByteArray(WEATHER_DB_HOURLY_COUNT) { i ->
        getOrNull(i)?.precipMm?.takeIf { it >= 0 }?.let { (it * 10).roundToInt().coerceAtMost(254).toUByte() }
            ?: WEATHER_V4_BYTE_UNKNOWN
    }

private fun Double?.toCoordE2(): Short =
    this?.let { (it * 100).roundToInt().coerceIn(Short.MIN_VALUE + 1, Short.MAX_VALUE.toInt()).toShort() }
        ?: WEATHER_V4_COORD_UNKNOWN

private fun serializedWeatherStringsLength(locationName: String, forecastShort: String): UShort =
    (
        locationName.encodeToByteArray().size + UShort.SIZE_BYTES +
            forecastShort.encodeToByteArray().size + UShort.SIZE_BYTES
    ).toUShort()

internal class WeatherAppBlobRecord(
    version: UByte = 3u,
    currentTemp: Short,
    currentWeatherType: UByte,
    todayHighTemp: Short,
    todayLowTemp: Short,
    tomorrowWeatherType: UByte,
    tomorrowHighTemp: Short,
    tomorrowLowTemp: Short,
    lastUpdateTimeUtc: UInt,
    isCurrentLocation: Boolean,
    locationName: String,
    forecastShort: String,
) : StructMappable(endianness = Endian.Little) {
    val version: SUByte = SUByte(m, version)
    val currentTemp: SShort = SShort(m, currentTemp, endianness = Endian.Little)
    val currentWeatherType: SUByte = SUByte(m, currentWeatherType)
    val todayHighTemp: SShort = SShort(m, todayHighTemp, endianness = Endian.Little)
    val todayLowTemp: SShort = SShort(m, todayLowTemp, endianness = Endian.Little)
    val tomorrowWeatherType: SUByte = SUByte(m, tomorrowWeatherType)
    val tomorrowHighTemp: SShort = SShort(m, tomorrowHighTemp, endianness = Endian.Little)
    val tomorrowLowTemp: SShort = SShort(m, tomorrowLowTemp, endianness = Endian.Little)
    val lastUpdateTimeUtc: SUInt = SUInt(m, lastUpdateTimeUtc, endianness = Endian.Little)
    val isCurrentLocation: SBoolean = SBoolean(m, isCurrentLocation)
    val allStringsLength: SUShort = SUShort(m, serializedWeatherStringsLength(locationName, forecastShort), endianness = Endian.Little)
    val locationName: SLongString = SLongString(m, locationName, endianness = Endian.Little)
    val forecastShort: SLongString = SLongString(m, forecastShort, endianness = Endian.Little)
}

// v4 record sizing + "unknown" sentinels — must match weather_db.h.
internal const val WEATHER_DB_MAX_FORECAST_DAYS = 7
internal const val WEATHER_DB_HOURLY_COUNT = 24
internal const val WEATHER_DB_MINOR_VERSION: UByte = 5u
/** Needs [ProtocolCapsFlag.SupportsWeatherDbSizedRecords]. */
internal const val WEATHER_DB_SIZED_MINOR_VERSION: UByte = 6u
internal const val WEATHER_DB_V4_6_FIXED_SIZE: UShort = 348u
internal val WEATHER_V4_TEMP_UNKNOWN: Short = Short.MAX_VALUE          // 32767
internal val WEATHER_V4_UV_UNKNOWN: Short = -1
internal val WEATHER_V4_PRECIP_UNKNOWN: Short = -1
internal val WEATHER_V4_WIND_SPEED_UNKNOWN: UShort = 0u
internal val WEATHER_V4_WIND_DIR_UNKNOWN: UShort = 0xFFFFu
internal val WEATHER_V4_COORD_UNKNOWN: Short = Short.MIN_VALUE         // -32768
internal val WEATHER_V4_UTC_OFFSET_UNKNOWN: Short = Short.MIN_VALUE    // -32768
internal val WEATHER_V4_DAILY_METRIC_UNKNOWN: UByte = 0xFFu
internal val WEATHER_V4_BYTE_UNKNOWN: UByte = 0xFFu
internal val WEATHER_V4_USHORT_UNKNOWN: UShort = 0xFFFFu
internal val WEATHER_V4_WIND_DIR_DEG_UNKNOWN: Short = -1

/** One 5-byte daily forecast entry: int16 high, int16 low, uint8 weather type (255 == unknown). */
private class WeatherDailyForecastStruct(
    highTemp: Short,
    lowTemp: Short,
    weatherType: UByte,
) : StructMappable(endianness = Endian.Little) {
    val highTemp = SShort(m, highTemp, endianness = Endian.Little)
    val lowTemp = SShort(m, lowTemp, endianness = Endian.Little)
    val weatherType = SUByte(m, weatherType)
}

/** One 3-byte per-day metrics entry (v4 minor 1+), parallel to daily[]. 255 == unknown. */
private class WeatherDailyMetricsStruct(
    precipProbability: UByte,
    windSpeed: UByte,
    uvIndexX10: UByte,
) : StructMappable(endianness = Endian.Little) {
    val precipProbability = SUByte(m, precipProbability)
    val windSpeed = SUByte(m, windSpeed)
    val uvIndexX10 = SUByte(m, uvIndexX10)
}

/** Packs [WEATHER_DB_MAX_FORECAST_DAYS] little-endian int16s for the parallel per-day arrays. */
private fun dailyShortsLe(days: List<WeatherDailyForecast>, unknown: Short, value: (WeatherDailyForecast) -> Short?): UByteArray {
    val out = UByteArray(WEATHER_DB_MAX_FORECAST_DAYS * 2)
    repeat(WEATHER_DB_MAX_FORECAST_DAYS) { i ->
        val v = (days.getOrNull(i)?.let(value) ?: unknown).toInt()
        out[i * 2] = (v and 0xFF).toUByte()
        out[i * 2 + 1] = ((v shr 8) and 0xFF).toUByte()
    }
    return out
}

/** 0-255 metric byte, or the unknown sentinel when absent/out of range. */
private fun Int?.toMetricByte(): UByte =
    this?.takeIf { it in 0..254 }?.toUByte() ?: WEATHER_V4_DAILY_METRIC_UNKNOWN

private fun Int?.toUnknownableByte(): UByte =
    this?.takeIf { it in 0..254 }?.toUByte() ?: WEATHER_V4_BYTE_UNKNOWN

/** Clamps to the firmware's documented 65534 ceiling; 0xFFFF stays reserved for "unknown". */
private fun Int?.toClampedUShort(): UShort =
    this?.takeIf { it >= 0 }?.coerceAtMost(65534)?.toUShort() ?: WEATHER_V4_USHORT_UNKNOWN

/**
 * v4 weather BlobDB record, minor version 5 or 6. Layout is the v3 fixed prefix (identical offsets),
 * then the v4 fixed fields, then the trailing pstring16s — exactly as the firmware reads it. See
 * weather_db.h. The fixed block is 250 bytes (348 for minor 6); the watch rejects a minor >= 1 record any shorter,
 * so every field is always emitted (unknown ones as sentinels). The phone only sends this when
 * the watch advertises
 * [ProtocolCapsFlag.SupportsWeatherDbV4]; otherwise it keeps writing [WeatherAppBlobRecord] (v3).
 *
 * From minor 6 the record states its fixed size, so later minors may append fields without firmware
 * knowing them; minor 5 firmware rejects anything newer.
 */
internal class WeatherAppBlobRecordV4(
    currentTemp: Short,
    currentWeatherType: UByte,
    todayHighTemp: Short,
    todayLowTemp: Short,
    tomorrowWeatherType: UByte,
    tomorrowHighTemp: Short,
    tomorrowLowTemp: Short,
    lastUpdateTimeUtc: UInt,
    isCurrentLocation: Boolean,
    todayFeelsLikeTemp: Short,
    todayUvIndexX10: Short,
    todayPrecipProbability: Short,
    todayWindSpeed: UShort,
    todayWindDirection: UShort,
    latitudeE2: Short,
    longitudeE2: Short,
    numDaily: UByte,
    daily: List<WeatherDailyForecast>,
    todayHourlyCount: UByte,
    todayHourlyWeatherType: UByteArray,
    todayHourlyTemp: ByteArray,
    locationUtcOffsetMin: Short,
    todayWindDirDeg: Short,
    todayHourlyUvX10: UByteArray,
    tomorrowHourlyCount: UByte,
    tomorrowHourlyWeatherType: UByteArray,
    tomorrowHourlyTemp: ByteArray,
    minorVersion: UByte,
    todayHourlyPrecipProbability: UByteArray,
    tomorrowHourlyPrecipProbability: UByteArray,
    todayHourlyPrecipMmX10: UByteArray,
    tomorrowHourlyPrecipMmX10: UByteArray,
    locationName: String,
    forecastShort: String,
) : StructMappable(endianness = Endian.Little) {
    // --- v3-compatible fixed prefix (identical offsets to the v3 record) ---
    val version: SUByte = SUByte(m, 4u)
    val currentTemp: SShort = SShort(m, currentTemp, endianness = Endian.Little)
    val currentWeatherType: SUByte = SUByte(m, currentWeatherType)
    val todayHighTemp: SShort = SShort(m, todayHighTemp, endianness = Endian.Little)
    val todayLowTemp: SShort = SShort(m, todayLowTemp, endianness = Endian.Little)
    val tomorrowWeatherType: SUByte = SUByte(m, tomorrowWeatherType)
    val tomorrowHighTemp: SShort = SShort(m, tomorrowHighTemp, endianness = Endian.Little)
    val tomorrowLowTemp: SShort = SShort(m, tomorrowLowTemp, endianness = Endian.Little)
    val lastUpdateTimeUtc: SUInt = SUInt(m, lastUpdateTimeUtc, endianness = Endian.Little)
    val isCurrentLocation: SBoolean = SBoolean(m, isCurrentLocation)

    // --- v4 additions (fixed-size, appended before the trailing strings) ---
    val minorVersion: SUByte = SUByte(m, minorVersion)
    val todayFeelsLikeTemp: SShort = SShort(m, todayFeelsLikeTemp, endianness = Endian.Little)
    val todayUvIndexX10: SShort = SShort(m, todayUvIndexX10, endianness = Endian.Little)
    val todayPrecipProbability: SShort = SShort(m, todayPrecipProbability, endianness = Endian.Little)
    val todayWindSpeed: SUShort = SUShort(m, todayWindSpeed, endianness = Endian.Little)
    val todayWindDirection: SUShort = SUShort(m, todayWindDirection, endianness = Endian.Little)
    val latitudeE2: SShort = SShort(m, latitudeE2, endianness = Endian.Little)
    val longitudeE2: SShort = SShort(m, longitudeE2, endianness = Endian.Little)
    val numDaily: SUByte = SUByte(m, numDaily)
    private val daily = SFixedList(
        m,
        WEATHER_DB_MAX_FORECAST_DAYS,
        List(WEATHER_DB_MAX_FORECAST_DAYS) { i ->
            val day = daily.getOrNull(i)
            if (day == null) {
                WeatherDailyForecastStruct(WEATHER_V4_TEMP_UNKNOWN, WEATHER_V4_TEMP_UNKNOWN, WeatherType.Unknown.code.toUByte())
            } else {
                WeatherDailyForecastStruct(day.highTemp, day.lowTemp, day.weatherType.code.toUByte())
            }
        },
    ) { WeatherDailyForecastStruct(0, 0, 0u) }
    val todayHourlyCount: SUByte = SUByte(m, todayHourlyCount)
    val todayHourlyWeatherType: SBytes = SBytes(m, WEATHER_DB_HOURLY_COUNT, todayHourlyWeatherType, endianness = Endian.Unspecified)
    val todayHourlyTemp: SBytes = SBytes(m, WEATHER_DB_HOURLY_COUNT, todayHourlyTemp.toUByteArray(), endianness = Endian.Unspecified)

    // --- v4 minor 1 additions ---
    val locationUtcOffsetMin: SShort = SShort(m, locationUtcOffsetMin, endianness = Endian.Little)
    private val dailyMetrics = SFixedList(
        m,
        WEATHER_DB_MAX_FORECAST_DAYS,
        List(WEATHER_DB_MAX_FORECAST_DAYS) { i ->
            val day = daily.getOrNull(i)
            WeatherDailyMetricsStruct(
                precipProbability = day?.precipProbability?.toInt().toMetricByte(),
                windSpeed = day?.windSpeedMph.toMetricByte(),
                uvIndexX10 = day?.uvIndexX10?.toInt().toMetricByte(),
            )
        },
    ) { WeatherDailyMetricsStruct(0u, 0u, 0u) }

    // --- v4 minor 2 additions ---
    // Today's warning-line readings, taken from day 0 of the forecast.
    val todayWmoCode: SUByte = SUByte(m, daily.firstOrNull()?.wmoCode.toUnknownableByte())
    val todayHumidityPct: SUByte = SUByte(m, daily.firstOrNull()?.humidityPct.toUnknownableByte())
    val todayVisibilityM: SUShort = SUShort(m, daily.firstOrNull()?.visibilityM.toClampedUShort(), endianness = Endian.Little)
    val todayPrecipSumMm: SUShort = SUShort(m, daily.firstOrNull()?.precipSumMm.toClampedUShort(), endianness = Endian.Little)
    val dailyFeelsLike: SBytes = SBytes(
        m,
        WEATHER_DB_MAX_FORECAST_DAYS * 2,
        dailyShortsLe(daily, WEATHER_V4_TEMP_UNKNOWN) { it.feelsLikeTemp },
        endianness = Endian.Unspecified,
    )

    // --- v4 minor 3 additions ---
    val todayWindDirDeg: SShort = SShort(m, todayWindDirDeg, endianness = Endian.Little)
    val dailyWindDirDeg: SBytes = SBytes(
        m,
        WEATHER_DB_MAX_FORECAST_DAYS * 2,
        dailyShortsLe(daily, WEATHER_V4_WIND_DIR_DEG_UNKNOWN) { it.windDirectionDeg?.toShort() },
        endianness = Endian.Unspecified,
    )

    // --- v4 minor 4 additions ---
    // UV x10 per hour 0-23 (255 unknown): the watch's current-hour reading.
    val todayHourlyUvX10: SBytes = SBytes(m, WEATHER_DB_HOURLY_COUNT, todayHourlyUvX10, endianness = Endian.Unspecified)

    // --- v4 minor 5 additions ---
    // Tomorrow's hourly series, mirroring today's, for the clock dial's after-midnight hours.
    val tomorrowHourlyCount: SUByte = SUByte(m, tomorrowHourlyCount)
    val tomorrowHourlyWeatherType: SBytes = SBytes(m, WEATHER_DB_HOURLY_COUNT, tomorrowHourlyWeatherType, endianness = Endian.Unspecified)
    val tomorrowHourlyTemp: SBytes = SBytes(m, WEATHER_DB_HOURLY_COUNT, tomorrowHourlyTemp.toUByteArray(), endianness = Endian.Unspecified)

    // --- v4 minor 6 additions ---
    private val sized = minorVersion >= WEATHER_DB_SIZED_MINOR_VERSION
    val fixedSize: SUShort? = if (sized) SUShort(m, WEATHER_DB_V4_6_FIXED_SIZE, endianness = Endian.Little) else null
    val todayHourlyPrecipProbability: SBytes? =
        if (sized) SBytes(m, WEATHER_DB_HOURLY_COUNT, todayHourlyPrecipProbability, endianness = Endian.Unspecified) else null
    val tomorrowHourlyPrecipProbability: SBytes? =
        if (sized) SBytes(m, WEATHER_DB_HOURLY_COUNT, tomorrowHourlyPrecipProbability, endianness = Endian.Unspecified) else null
    val todayHourlyPrecipMmX10: SBytes? =
        if (sized) SBytes(m, WEATHER_DB_HOURLY_COUNT, todayHourlyPrecipMmX10, endianness = Endian.Unspecified) else null
    val tomorrowHourlyPrecipMmX10: SBytes? =
        if (sized) SBytes(m, WEATHER_DB_HOURLY_COUNT, tomorrowHourlyPrecipMmX10, endianness = Endian.Unspecified) else null

    // --- variable-length trailing strings (MUST stay last) ---
    val allStringsLength: SUShort = SUShort(m, serializedWeatherStringsLength(locationName, forecastShort), endianness = Endian.Little)
    val locationName: SLongString = SLongString(m, locationName, endianness = Endian.Little)
    val forecastShort: SLongString = SLongString(m, forecastShort, endianness = Endian.Little)
}
