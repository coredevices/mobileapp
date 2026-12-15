package io.rebble.libpebblecommon.database.entity

import androidx.room.ColumnInfo
import coredev.BlobDatabase
import coredev.GenerateRoomEntity
import coredev.SendDeletions
import io.rebble.libpebblecommon.database.MillisecondInstant
import io.rebble.libpebblecommon.database.asMillisecond
import io.rebble.libpebblecommon.database.dao.BlobDbItem
import io.rebble.libpebblecommon.database.dao.ValueParams
import io.rebble.libpebblecommon.database.entity.ActivityPrefsValue.Companion.asBytes
import io.rebble.libpebblecommon.database.entity.ActivityPrefsValue.Companion.encodeToString
import io.rebble.libpebblecommon.database.entity.BloodOxygenPreferencesValue.Companion.asBytes
import io.rebble.libpebblecommon.database.entity.BloodOxygenPreferencesValue.Companion.encodeToString
import io.rebble.libpebblecommon.database.entity.HeartRatePreferencesValue.Companion.asBytes
import io.rebble.libpebblecommon.database.entity.HeartRatePreferencesValue.Companion.encodeToString
import io.rebble.libpebblecommon.database.entity.HrmPreferencesValue.Companion.asBytes
import io.rebble.libpebblecommon.database.entity.HrmPreferencesValue.Companion.encodeToString
import io.rebble.libpebblecommon.database.entity.UnitsDistanceValue.Companion.asBytes
import io.rebble.libpebblecommon.database.entity.UnitsDistanceValue.Companion.encodeToString
import io.rebble.libpebblecommon.health.HealthSettings
import io.rebble.libpebblecommon.packets.ProtocolCapsFlag
import io.rebble.libpebblecommon.services.FirmwareVersion
import io.rebble.libpebblecommon.structmapper.SBoolean
import io.rebble.libpebblecommon.structmapper.SByte
import io.rebble.libpebblecommon.structmapper.SFixedString
import io.rebble.libpebblecommon.structmapper.SOptional
import io.rebble.libpebblecommon.structmapper.SUByte
import io.rebble.libpebblecommon.structmapper.SUShort
import io.rebble.libpebblecommon.structmapper.StructMappable
import io.rebble.libpebblecommon.structmapper.StructMapper
import io.rebble.libpebblecommon.util.Endian
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.datetime.TimeZone
import kotlinx.datetime.todayIn
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.time.Instant.Companion.DISTANT_PAST
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * This is the legacy database for health settings. WatchPrefEntity was introduced for new watches,
 * which actually contains these keys - but old watches only support this DB ID for health settings,
 * so this is the one we use.
 */
@GenerateRoomEntity(
    primaryKey = "id",
    databaseId = BlobDatabase.HealthParams,
    windowBeforeSecs = -1,
    windowAfterSecs = -1,
    onlyInsertAfter = false,
    sendDeletions = SendDeletions.All,
    manualSync = false,
)
internal data class HealthSettingsEntry(
    val id: String,
    val value: String,
    @ColumnInfo(defaultValue = "0")
    val timestamp: MillisecondInstant = MillisecondInstant(Instant.fromEpochMilliseconds(0)),
) : BlobDbItem {
    override fun key(): UByteArray = SFixedString(
        mapper = StructMapper(),
        initialSize = id.length,
        default = id,
    ).toBytes()

    override fun value(params: ValueParams): UByteArray? {
        if (!params.capabilities.contains(ProtocolCapsFlag.SupportsHealthInsights)) {
            return null
        }
        return when (id) {
            KEY_ACTIVITY_PREFERENCES -> ActivityPrefsValue.fromString(value)?.asBytes()
            KEY_HRM_PREFERENCES -> HrmPreferencesValue.fromString(value)?.asBytes(params.firmwareVersion)
            KEY_UNITS_DISTANCE -> UnitsDistanceValue.fromString(value)?.asBytes()
            KEY_HEART_RATE_PREFERENCES -> HeartRatePreferencesValue.fromString(value)?.asBytes()
            KEY_BLOOD_OXYGEN_PREFERENCES -> BloodOxygenPreferencesValue.fromString(value)?.asBytes()
            else -> null
        }
    }

    override fun recordHashCode(): Int = hashCode()

    override fun timestamp(): Instant = timestamp.instant
}

private const val KEY_ACTIVITY_PREFERENCES = "activityPreferences"
private const val KEY_HRM_PREFERENCES = "hrmPreferences"
private const val KEY_UNITS_DISTANCE = "unitsDistance"
private const val KEY_HEART_RATE_PREFERENCES = "heartRatePreferences"
private const val KEY_BLOOD_OXYGEN_PREFERENCES = "bloodOxygenPreferences"
private val json = Json { ignoreUnknownKeys = true }

// ActivityHRMSettings struct grew in firmware:
//   v4.9.146: added uint8_t measurement_interval (1 → 2 bytes)
//   v4.9.150: added bool activity_tracking_enabled  (2 → 3 bytes)
private val FW_HRM_MEASUREMENT_INTERVAL = fwSentinel(4, 9, 146)
private val FW_HRM_ACTIVITY_TRACKING = fwSentinel(4, 9, 150)
private val FW_HRM_FIVE_MIN = fwSentinel(4, 39, 0)

public fun currentYear(): Int = Clock.System.todayIn(TimeZone.currentSystemDefault()).year

private fun fwSentinel(major: Int, minor: Int, patch: Int) = FirmwareVersion(
    stringVersion = "v$major.$minor.$patch",
    timestamp = DISTANT_PAST,
    major = major,
    minor = minor,
    patch = patch,
    suffix = null,
    gitHash = "",
    isRecovery = false,
    isDualSlot = false,
    isSlot0 = false,
)

internal fun HealthSettingsEntryDao.getWatchSettings(): Flow<HealthSettings> {
    val activityPrefsFlow= getEntryFlow(KEY_ACTIVITY_PREFERENCES).map {
        ActivityPrefsValue.fromString(it?.value) ?: ActivityPrefsValue()
    }
    val unitPrefsFlow = getEntryFlow(KEY_UNITS_DISTANCE).map {
        UnitsDistanceValue.fromString(it?.value) ?: UnitsDistanceValue()
    }
    val hrmPrefsFlow = getEntryFlow(KEY_HRM_PREFERENCES).map {
        HrmPreferencesValue.fromString(it?.value) ?: HrmPreferencesValue()
    }
    val heartRatePrefsFlow = getEntryFlow(KEY_HEART_RATE_PREFERENCES).map {
        HeartRatePreferencesValue.fromString(it?.value) ?: HeartRatePreferencesValue()
    }
    val bloodOxygenPrefsFlow = getEntryFlow(KEY_BLOOD_OXYGEN_PREFERENCES).map {
        BloodOxygenPreferencesValue.fromString(it?.value) ?: BloodOxygenPreferencesValue()
    }
    return combine(
        activityPrefsFlow,
        unitPrefsFlow,
        hrmPrefsFlow,
        heartRatePrefsFlow,
        bloodOxygenPrefsFlow,
    ) { activityPrefs, unitPrefs, hrmPrefs, heartRatePrefs, bloodOxygenPrefs ->
        HealthSettings(
            heightMm = activityPrefs.heightMm,
            weightDag = activityPrefs.weightDag,
            ageYears = activityPrefs.ageYears,
            birthYear = activityPrefs.birthYear,
            gender = activityPrefs.gender,
            trackingEnabled = activityPrefs.trackingEnabled,
            activityInsightsEnabled = activityPrefs.activityInsightsEnabled,
            sleepInsightsEnabled = activityPrefs.sleepInsightsEnabled,
            imperialUnits = unitPrefs.imperialUnits,
            hrmEnabled = hrmPrefs.enabled,
            hrmMeasurementInterval = hrmPrefs.measurementInterval,
            hrmActivityTrackingEnabled = hrmPrefs.activityTrackingEnabled,
            restingHr = heartRatePrefs.restingHr,
            elevatedHr = heartRatePrefs.elevatedHr,
            maxHr = heartRatePrefs.maxHr,
            hrZone1Threshold = heartRatePrefs.zone1Threshold,
            hrZone2Threshold = heartRatePrefs.zone2Threshold,
            hrZone3Threshold = heartRatePrefs.zone3Threshold,
            bloodOxygenEnabled = bloodOxygenPrefs.enabled,
        )
    }
}

/** Writes only the units entry, leaving the other health settings untouched. */
internal suspend fun HealthSettingsEntryDao.setImperialUnits(imperialUnits: Boolean) {
    insertOrReplace(
        HealthSettingsEntry(
            id = KEY_UNITS_DISTANCE,
            value = UnitsDistanceValue(imperialUnits = imperialUnits).encodeToString(),
            timestamp = Clock.System.now().asMillisecond(),
        )
    )
}

internal suspend fun HealthSettingsEntryDao.setWatchSettings(healthSettings: HealthSettings) {
    val now = Clock.System.now().asMillisecond()
    val activityPrefs = ActivityPrefsValue(
        heightMm = healthSettings.heightMm,
        weightDag = healthSettings.weightDag,
        trackingEnabled = healthSettings.trackingEnabled,
        activityInsightsEnabled = healthSettings.activityInsightsEnabled,
        sleepInsightsEnabled = healthSettings.sleepInsightsEnabled,
        ageYears = healthSettings.ageYears,
        birthYear = healthSettings.birthYear,
        gender = healthSettings.gender,
    ).withBirthYear(currentYear())
    insertOrReplace(
        HealthSettingsEntry(
            id = KEY_ACTIVITY_PREFERENCES,
            value = activityPrefs.encodeToString(),
            timestamp = now,
        )
    )
    insertOrReplace(
        HealthSettingsEntry(
            id = KEY_UNITS_DISTANCE,
            value = UnitsDistanceValue(
                imperialUnits = healthSettings.imperialUnits,
            ).encodeToString(),
            timestamp = now,
        )
    )
    insertOrReplace(
        HealthSettingsEntry(
            id = KEY_HRM_PREFERENCES,
            value = HrmPreferencesValue(
                enabled = healthSettings.hrmEnabled,
                measurementInterval = healthSettings.hrmMeasurementInterval,
                activityTrackingEnabled = healthSettings.hrmActivityTrackingEnabled,
            ).encodeToString(),
            timestamp = now,
        )
    )
    insertOrReplace(
        HealthSettingsEntry(
            id = KEY_HEART_RATE_PREFERENCES,
            value = HeartRatePreferencesValue.forAge(
                ageYears = activityPrefs.ageYears,
                restingHr = healthSettings.restingHr,
                elevatedHr = healthSettings.elevatedHr,
            ).encodeToString(),
            timestamp = now,
        )
    )
    insertOrReplace(
        HealthSettingsEntry(
            id = KEY_BLOOD_OXYGEN_PREFERENCES,
            value = BloodOxygenPreferencesValue(
                enabled = healthSettings.bloodOxygenEnabled,
            ).encodeToString(),
            timestamp = now,
        )
    )
}

/** Re-derives the age from the birth year (filling it in if missing), and the heart rate zones from the age. */
internal suspend fun HealthSettingsEntryDao.updateAgeDerivedSettings() {
    val stored = ActivityPrefsValue.fromString(getEntry(KEY_ACTIVITY_PREFERENCES)?.value) ?: return
    val activityPrefs = stored.withBirthYear(currentYear())
    if (activityPrefs != stored) {
        insertOrReplace(
            HealthSettingsEntry(
                id = KEY_ACTIVITY_PREFERENCES,
                value = activityPrefs.encodeToString(),
                timestamp = Clock.System.now().asMillisecond(),
            )
        )
    }
    val current = HeartRatePreferencesValue.fromString(getEntry(KEY_HEART_RATE_PREFERENCES)?.value)
        ?: HeartRatePreferencesValue()
    val derived = HeartRatePreferencesValue.forAge(
        ageYears = activityPrefs.ageYears,
        restingHr = current.restingHr,
        elevatedHr = current.elevatedHr,
    )
    if (derived == current) return
    insertOrReplace(
        HealthSettingsEntry(
            id = KEY_HEART_RATE_PREFERENCES,
            value = derived.encodeToString(),
            timestamp = Clock.System.now().asMillisecond(),
        )
    )
}

@Serializable
internal data class ActivityPrefsValue(
    val heightMm: Short = 1700, // 170cm in mm (default height)
    val weightDag: Short = 7000, // 70kg in decagrams (default weight)
    val trackingEnabled: Boolean = false,
    val activityInsightsEnabled: Boolean = false,
    val sleepInsightsEnabled: Boolean = false,
    val ageYears: Int = 35,
    val birthYear: Int? = null, // Phone-only; the watch only knows ageYears
    val gender: HealthGender = HealthGender.Female,
) {
    /** The watch doesn't know the birth year: keep the stored one unless the watch changed the age. */
    fun withBirthYearFrom(stored: ActivityPrefsValue?): ActivityPrefsValue =
        copy(birthYear = stored?.birthYear?.takeIf { stored.ageYears == ageYears })

    /** Derives age from birth year, or birth year from age if it isn't known yet. */
    fun withBirthYear(currentYear: Int): ActivityPrefsValue = when (birthYear) {
        null -> copy(birthYear = currentYear - ageYears)
        else -> copy(ageYears = currentYear - birthYear)
    }

    companion object {
        fun ActivityPrefsValue.encodeToString(): String = json.encodeToString(this)
        fun fromString(value: String?): ActivityPrefsValue? = value?.let { json.decodeFromString(value) }
        fun ActivityPrefsValue.asBytes(): UByteArray = ActivityPrefsBlobItem(
            heightMm = heightMm.toUShort(),
            weightDag = weightDag.toUShort(),
            trackingEnabled = trackingEnabled,
            activityInsightsEnabled = activityInsightsEnabled,
            sleepInsightsEnabled = sleepInsightsEnabled,
            ageYears = ageYears.toByte(),
            gender = gender.value,
        ).toBytes()
    }
}

@Serializable
internal data class UnitsDistanceValue(
    val imperialUnits: Boolean = false, // false = metric (km/kg), true = imperial (mi/lb)
) {
    companion object {
        fun UnitsDistanceValue.encodeToString(): String = json.encodeToString(this)
        fun fromString(value: String?): UnitsDistanceValue? = value?.let { json.decodeFromString(value) }
        fun UnitsDistanceValue.asBytes(): UByteArray = DistanceUnitsBlobItem(
            imperialUnits = imperialUnits,
        ).toBytes()
    }
}

@Serializable
internal data class HrmPreferencesValue(
    val enabled: Boolean = true,
    val measurementInterval: HRMonitoringInterval = HRMonitoringInterval.TenMin,
    val activityTrackingEnabled: Boolean = false,
) {
    companion object {
        fun HrmPreferencesValue.encodeToString(): String = json.encodeToString(this)
        fun fromString(value: String?): HrmPreferencesValue? = value?.let { json.decodeFromString(value) }

        // ActivityHRMSettings grew over time and the watch rejects writes whose length doesn't
        // match the compiled-in struct size. Cutoffs:
        //   < v4.9.146 → 1 byte (just `enabled`) — legacy Pebble hardware that can't be updated
        //   v4.9.146 to v4.9.149 → 2 bytes (added measurement_interval)
        //   ≥ v4.9.150 → 3 bytes (added activity_tracking_enabled)
        fun HrmPreferencesValue.asBytes(firmwareVersion: FirmwareVersion): UByteArray =
            HrmPreferencesBlobItem(
                enabled = enabled,
                measurementInterval = measurementInterval.value,
                hasMeasurementInterval = firmwareVersion >= FW_HRM_MEASUREMENT_INTERVAL,
                activityTrackingEnabled = activityTrackingEnabled,
                hasActivityTrackingEnabled = firmwareVersion >= FW_HRM_ACTIVITY_TRACKING,
            ).toBytes()
    }
}

@Serializable
internal data class HeartRatePreferencesValue(
    val restingHr: Short = 70,
    val elevatedHr: Short = 100,
    val maxHr: Short = 190, // 220 − default age (30)
    val zone1Threshold: Short = 130, // 50% of HRR
    val zone2Threshold: Short = 154, // 70% of HRR
    val zone3Threshold: Short = 172, // 85% of HRR
) {
    companion object {
        fun HeartRatePreferencesValue.encodeToString(): String = json.encodeToString(this)
        fun fromString(value: String?): HeartRatePreferencesValue? = value?.let { json.decodeFromString(value) }

        /**
         * Max HR is 220 - age and the zones start at 50%, 70% and 85% of the heart rate reserve,
         * as the firmware defaults do for age 30.
         */
        fun forAge(
            ageYears: Int,
            restingHr: Short = 70,
            elevatedHr: Short = 100,
        ): HeartRatePreferencesValue {
            val maxHr = (220 - ageYears.coerceIn(1, 120)).coerceAtLeast(elevatedHr.toInt())
            val reserve = (maxHr - restingHr).coerceAtLeast(0)
            fun threshold(percent: Int) = (restingHr + (reserve * percent + 50) / 100).toShort()
            return HeartRatePreferencesValue(
                restingHr = restingHr,
                elevatedHr = elevatedHr,
                maxHr = maxHr.toShort(),
                zone1Threshold = threshold(50),
                zone2Threshold = threshold(70),
                zone3Threshold = threshold(85),
            )
        }

        fun HeartRatePreferencesValue.asBytes(): UByteArray = HeartRatePreferencesBlobItem(
            restingHr = restingHr.toUByte(),
            elevatedHr = elevatedHr.toUByte(),
            maxHr = maxHr.toUByte(),
            zone1Threshold = zone1Threshold.toUByte(),
            zone2Threshold = zone2Threshold.toUByte(),
            zone3Threshold = zone3Threshold.toUByte(),
        ).toBytes()
    }
}

/**
 * Blood oxygen (SpO2) monitoring preference. Defaults to OFF — the watch gates SpO2 on this
 * synced setting, so nothing is produced until it's enabled. Single byte: 0x01 enabled, 0x00
 * disabled. The measurement interval is watch-local and not phone-settable.
 */
@Serializable
internal data class BloodOxygenPreferencesValue(
    val enabled: Boolean = false,
) {
    companion object {
        fun BloodOxygenPreferencesValue.encodeToString(): String = json.encodeToString(this)
        fun fromString(value: String?): BloodOxygenPreferencesValue? = value?.let { json.decodeFromString(value) }
        fun BloodOxygenPreferencesValue.asBytes(): UByteArray = BloodOxygenPreferencesBlobItem(
            enabled = enabled,
        ).toBytes()
    }
}

internal class BloodOxygenPreferencesBlobItem(
    enabled: Boolean,
) : StructMappable(endianness = Endian.Little) {
    val enabled = SByte(m, if (enabled) 0x01 else 0x00)
}

internal class ActivityPrefsBlobItem(
    heightMm: UShort,
    weightDag: UShort,
    trackingEnabled: Boolean,
    activityInsightsEnabled: Boolean,
    sleepInsightsEnabled: Boolean,
    ageYears: Byte,
    gender: Byte,
) : StructMappable(endianness = Endian.Little) {
    val heightMm: SUShort = SUShort(m, heightMm, endianness = Endian.Little)
    val weightDag: SUShort = SUShort(m, weightDag, endianness = Endian.Little)
    val trackingEnabled: SByte = SByte(m, if (trackingEnabled) 0x01 else 0x00)
    val activityInsightsEnabled: SByte = SByte(m, if (activityInsightsEnabled) 0x01 else 0x00)
    val sleepInsightsEnabled: SByte = SByte(m, if (sleepInsightsEnabled) 0x01 else 0x00)
    val ageYears: SByte = SByte(m, ageYears)
    val gender: SByte = SByte(m, gender)
}

internal class DistanceUnitsBlobItem(
    imperialUnits: Boolean,
) : StructMappable(endianness = Endian.Little) {
    val imperialUnits: SByte = SByte(m, if (imperialUnits) 0x01 else 0x00)
}

internal class HrmPreferencesBlobItem(
    enabled: Boolean,
    measurementInterval: Byte,
    hasMeasurementInterval: Boolean,
    activityTrackingEnabled: Boolean,
    hasActivityTrackingEnabled: Boolean,
) : StructMappable(endianness = Endian.Little) {
    val enabled: SByte = SByte(m, if (enabled) 0x01 else 0x00)
    val measurementInterval: SOptional<Byte> = SOptional(m, SByte(StructMapper(), measurementInterval), hasMeasurementInterval)
    val activityTrackingEnabled: SOptional<Boolean> = SOptional(m, SBoolean(StructMapper(), activityTrackingEnabled), hasActivityTrackingEnabled)
}

internal class HeartRatePreferencesBlobItem(
    restingHr: UByte,
    elevatedHr: UByte,
    maxHr: UByte,
    zone1Threshold: UByte,
    zone2Threshold: UByte,
    zone3Threshold: UByte,
) : StructMappable(endianness = Endian.Little) {
    val restingHr: SUByte = SUByte(m, restingHr)
    val elevatedHr: SUByte = SUByte(m, elevatedHr)
    val maxHr: SUByte = SUByte(m, maxHr)
    val zone1Threshold: SUByte = SUByte(m, zone1Threshold)
    val zone2Threshold: SUByte = SUByte(m, zone2Threshold)
    val zone3Threshold: SUByte = SUByte(m, zone3Threshold)
}

public enum class HealthGender(
    internal val value: Byte,
) {
    Female(0),
    Male(1),
    Other(2),
    ;

    public companion object {
        internal fun fromInt(value: Byte): HealthGender = entries.first { it.value == value }
    }
}

public enum class HRMonitoringInterval(public val value: Byte) {
    FiveMin(4),
    TenMin(0),
    ThirtyMin(1),
    OneHour(2),
    Disabled(3),
    ;

    public fun isSupportedBy(firmwareVersion: FirmwareVersion): Boolean =
        this != FiveMin || firmwareVersion >= FW_HRM_FIVE_MIN

    public companion object {
        internal fun fromInt(value: Byte): HRMonitoringInterval = entries.firstOrNull { it.value == value } ?: TenMin
    }
}
