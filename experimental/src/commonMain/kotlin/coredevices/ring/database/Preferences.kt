package coredevices.ring.database

import com.russhwolf.settings.Settings
import coredevices.libindex.database.BasePreferences
import coredevices.ring.agent.DefaultCaptureType
import coredevices.ring.agent.builtin_servlets.messaging.ApprovedBeeperContact
import coredevices.ring.agent.integrations.providers.BuiltInIntegrationProviders
import coredevices.ring.agent.integrations.providers.LegacyProviderIds
import coredevices.ring.data.NoteShortcutType
import coredevices.ring.util.IndexVendorHacks
import coredevices.util.models.CactusSTTMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

interface Preferences: BasePreferences {
    val useCactusTranscription: StateFlow<Boolean>
    val cactusMode: CactusSTTMode
    val ringPairedOld: StateFlow<Boolean>
    val musicControlMode: StateFlow<MusicControlMode>
    val debugDetailsEnabled: StateFlow<Boolean>
    val approvedBeeperContacts: StateFlow<List<ApprovedBeeperContact>>
    val beeperMessageAnyone: StateFlow<Boolean>
    val secondaryMode: StateFlow<SecondaryMode>
    /** Ids of [coredevices.ring.agent.integrations.providers.IntegrationProvider]s; resolve them
     *  through `IntegrationProviderRepository`, which also handles a selection that no longer exists. */
    val reminderProviderId: StateFlow<String>
    /** Follows [reminderProviderId] until lists are given a provider of their own. */
    val listProviderId: StateFlow<String>
    val noteProviderId: StateFlow<String>
    val noteShortcut: StateFlow<NoteShortcutType>
    val autoDismissActionNotifications: StateFlow<Boolean>
    /** Whether the online agent has the user confirm tool calls that don't look like what they asked for. */
    val actionValidationEnabled: StateFlow<Boolean>
    val backupEnabled: StateFlow<Boolean>
    /** Whether the user has connected the Phone Calendar integration (Accounts → Add integration).
     *  The calendar tool stays unavailable until this is enabled AND calendar permission is granted. */
    val phoneCalendarEnabled: StateFlow<Boolean>
    val useEncryption: StateFlow<Boolean>
    val encryptionKeyFingerprint: StateFlow<String?>
    val lastWipedRing: StateFlow<String?>
    /** Cached count of recordings in cloud, captured at the end of every
     *  manual sync.
     */
    val lastBackupCount: StateFlow<Int?>
    /** One-shot: onboarding already auto-defaulted STT to the platform engine, don't do it again. */
    val platformSttDefaulted: Boolean
    /** Android only: always false on iOS, where setting it throws. */
    val usePendingIntentScan: StateFlow<Boolean>

    suspend fun setUseCactusTranscription(useCactus: Boolean)
    fun setCactusMode(mode: CactusSTTMode)
    fun setMusicControlMode(mode: MusicControlMode)
    fun setDebugDetailsEnabled(enabled: Boolean)
    suspend fun setApprovedBeeperContacts(contacts: List<ApprovedBeeperContact>?)
    fun setBeeperMessageAnyone(enabled: Boolean)
    fun setSecondaryMode(mode: SecondaryMode)
    fun setReminderProviderId(id: String)
    fun setListProviderId(id: String)
    fun setNoteProviderId(id: String)
    fun setNoteShortcut(shortcut: NoteShortcutType)
    fun setAutoDismissActionNotifications(enabled: Boolean)
    fun setActionValidationEnabled(enabled: Boolean)
    fun setBackupEnabled(enabled: Boolean)
    fun setPhoneCalendarEnabled(enabled: Boolean)
    fun setUseEncryption(enabled: Boolean)
    fun setEncryptionKeyFingerprint(fingerprint: String?)
    fun setLastWipedRing(id: String?)
    fun setLastBackupCount(count: Int?)
    fun setPlatformSttDefaulted()
    fun setUsePendingIntentScan(enabled: Boolean)
    val defaultDestinationAsked: Set<String>
    fun markDefaultDestinationAsked(providerId: String)
    val defaultCaptureType: StateFlow<DefaultCaptureType>
    fun setDefaultCaptureType(type: DefaultCaptureType)
    val targetCalendar: StateFlow<Int?>
    fun setTargetCalendar(calendarId: Int?)
}

private const val LIST_PROVIDER_ID_KEY = "list_provider_id"

class PreferencesImpl(private val settings: Settings): Preferences {

    private val _useCactusTranscription = MutableStateFlow(settings.getBoolean("use_cactus_transcription", true))
    override val useCactusTranscription = _useCactusTranscription.asStateFlow()
    override val cactusMode get() = CactusSTTMode.fromId(settings.getInt("cactus_mode", 0))
    private val _ringPaired = MutableStateFlow(
        try {
            settings.getStringOrNull("ring_paired")
        } catch (e: Exception) {
            null
        }
    )
    override val ringPaired = _ringPaired.asStateFlow()
    private val _ringPairedName = MutableStateFlow(
        try {
            settings.getStringOrNull("ring_paired_name")
        } catch (e: Exception) {
            null
        }
    )
    override val ringPairedName = _ringPairedName.asStateFlow()
    private val _ringPairedNickname = MutableStateFlow(settings.getStringOrNull("ring_paired_nickname"))
    override val ringPairedNickname = _ringPairedNickname.asStateFlow()
    private val _ringPairedFirmware = MutableStateFlow(settings.getStringOrNull("ring_paired_firmware"))
    override val ringPairedFirmware = _ringPairedFirmware.asStateFlow()
    private val _ringPairedSerial = MutableStateFlow(settings.getStringOrNull("ring_paired_serial"))
    override val ringPairedSerial = _ringPairedSerial.asStateFlow()
    private val _ringPairingKeyHash = MutableStateFlow(settings.getIntOrNull("ring_pairing_key_hash"))
    override val ringPairingKeyHash = _ringPairingKeyHash.asStateFlow()
    override val ringPairedOld = MutableStateFlow(
        try {
            settings.getBoolean("ring_paired", false)
        } catch (e: Exception) {
            false
        }
    ).asStateFlow()
    private val _musicControlMode = MutableStateFlow(MusicControlMode.fromId(settings.getInt("music_control_mode", MusicControlMode.DoubleClick.id)))
    override val musicControlMode = _musicControlMode.asStateFlow()
    private val _lastSyncIndex = MutableStateFlow(
        settings.getIntOrNull("last_sync_index")
    )
    override val lastSyncIndex = _lastSyncIndex.asStateFlow()
    private val _debugDetailsEnabled = MutableStateFlow(settings.getBoolean("debug_details_enabled", false))
    override val debugDetailsEnabled = _debugDetailsEnabled.asStateFlow()
    private val _approvedBeeperContacts = MutableStateFlow(
        settings.getStringOrNull("approved_beeper_contacts")?.let { raw ->
            try {
                Json.decodeFromString<List<ApprovedBeeperContact>>(raw)
            } catch (_: Exception) {
                // Migrate from old format (plain list of roomId strings)
                try {
                    Json.decodeFromString<List<String>>(raw).map {
                        ApprovedBeeperContact(roomId = it, name = "")
                    }
                } catch (_: Exception) { emptyList() }
            }
        } ?: emptyList()
    )
    override val approvedBeeperContacts = _approvedBeeperContacts.asStateFlow()
    private val _beeperMessageAnyone = MutableStateFlow(settings.getBoolean("beeper_message_anyone", false))
    override val beeperMessageAnyone = _beeperMessageAnyone.asStateFlow()
    private val _secondaryMode = MutableStateFlow(
        SecondaryMode.fromId(settings.getInt("ring_secondary_mode", SecondaryMode.Search.id))
    )
    override val secondaryMode = _secondaryMode.asStateFlow()
    private val _reminderProviderId = MutableStateFlow(
        settings.getStringOrNull("reminder_provider_id")
            ?: settings.getIntOrNull("reminder_provider")?.let(LegacyProviderIds::reminderProviderId)
            ?: BuiltInIntegrationProviders.Index.id
    )
    override val reminderProviderId = _reminderProviderId.asStateFlow()
    private val _listProviderId = MutableStateFlow(
        settings.getStringOrNull(LIST_PROVIDER_ID_KEY) ?: _reminderProviderId.value
    )
    override val listProviderId = _listProviderId.asStateFlow()
    private val _noteProviderId = MutableStateFlow(
        settings.getStringOrNull("note_provider_id")
            ?: settings.getIntOrNull("note_provider")?.let(LegacyProviderIds::noteProviderId)
            ?: BuiltInIntegrationProviders.Index.id
    )
    override val noteProviderId = _noteProviderId.asStateFlow()
    private val _noteShortcut = MutableStateFlow<NoteShortcutType>(settings.getStringOrNull("note_shortcut")
        ?.let { LegacyProviderIds.migrate(Json.decodeFromString(it)) } ?: NoteShortcutType.SendToMe)
    override val noteShortcut: StateFlow<NoteShortcutType> = _noteShortcut.asStateFlow()
    private val _autoDismissActionNotifications = MutableStateFlow(settings.getBoolean("auto_dismiss_action_notifications", true))
    override val autoDismissActionNotifications = _autoDismissActionNotifications.asStateFlow()
    private val _actionValidationEnabled = MutableStateFlow(settings.getBoolean("action_validation_enabled", true))
    override val actionValidationEnabled = _actionValidationEnabled.asStateFlow()
    private val _backupEnabled = MutableStateFlow(settings.getBoolean("backup_enabled", true))
    override val backupEnabled = _backupEnabled.asStateFlow()
    private val _phoneCalendarEnabled = MutableStateFlow(settings.getBoolean("phone_calendar_enabled", false))
    override val phoneCalendarEnabled = _phoneCalendarEnabled.asStateFlow()
    private val _useEncryption = MutableStateFlow(settings.getBoolean("use_encryption", false))
    override val useEncryption = _useEncryption.asStateFlow()
    private val _encryptionKeyFingerprint = MutableStateFlow(settings.getStringOrNull("encryption_key_fingerprint"))
    override val encryptionKeyFingerprint = _encryptionKeyFingerprint.asStateFlow()
    private val _lastWipedRing = MutableStateFlow(settings.getStringOrNull("last_wiped_ring"))
    override val lastWipedRing = _lastWipedRing.asStateFlow()
    private val _lastBackupCount = MutableStateFlow(
        if (settings.hasKey("last_backup_count")) settings.getInt("last_backup_count", 0) else null
    )
    override val lastBackupCount = _lastBackupCount.asStateFlow()
    override val platformSttDefaulted: Boolean
        get() = settings.getBoolean("platform_stt_defaulted", false)
    private val _usePendingIntentScan = MutableStateFlow(
        pendingIntentScanSupported && settings.getBoolean("use_pending_intent_scan_2", true)
    )
    override val usePendingIntentScan = _usePendingIntentScan.asStateFlow()
    private val _scanByPairedAddress = MutableStateFlow(settings.getBoolean("scan_by_paired_address", IndexVendorHacks.getScanByPairedAddressDefault()))
    override val scanByPairedAddress = _scanByPairedAddress.asStateFlow()

    override suspend fun setUseCactusTranscription(useCactus: Boolean) {
        withContext(Dispatchers.IO) {
            settings.putBoolean("use_cactus_transcription", useCactus)
            _useCactusTranscription.value = useCactus
        }
    }

    override fun setCactusMode(mode: CactusSTTMode) {
        settings.putInt("cactus_mode", mode.id)
    }

    override fun setRingPaired(id: String?) {
        id?.let {
            settings.putString("ring_paired", id)
        } ?: settings.remove("ring_paired")
        _ringPaired.value = id
    }

    override fun setRingPairedName(name: String?) {
        name?.let {
            settings.putString("ring_paired_name", it)
        } ?: settings.remove("ring_paired_name")
        _ringPairedName.value = name
    }

    override fun setRingPairedNickname(nickname: String?) {
        nickname?.let {
            settings.putString("ring_paired_nickname", it)
        } ?: settings.remove("ring_paired_nickname")
        _ringPairedNickname.value = nickname
    }

    override fun setRingPairedFirmware(firmware: String?) {
        firmware?.let {
            settings.putString("ring_paired_firmware", it)
        } ?: settings.remove("ring_paired_firmware")
        _ringPairedFirmware.value = firmware
    }

    override fun setRingPairedSerial(serial: String?) {
        serial?.let {
            settings.putString("ring_paired_serial", it)
        } ?: settings.remove("ring_paired_serial")
        _ringPairedSerial.value = serial
    }

    override fun setRingPairingKeyHash(hash: Int?) {
        hash?.let {
            settings.putInt("ring_pairing_key_hash", it)
        } ?: settings.remove("ring_pairing_key_hash")
        _ringPairingKeyHash.value = hash
    }

    override fun setMusicControlMode(mode: MusicControlMode) {
        settings.putInt("music_control_mode", mode.id)
        _musicControlMode.value = mode
    }

    override suspend fun setLastSyncIndex(index: Int?) {
        _lastSyncIndex.value = index
        withContext(Dispatchers.IO) {
            if (index != null) {
                settings.putInt("last_sync_index", index)
            } else {
                settings.remove("last_sync_index")
            }
        }
    }

    override fun setDebugDetailsEnabled(enabled: Boolean) {
        settings.putBoolean("debug_details_enabled", enabled)
        _debugDetailsEnabled.value = enabled
    }

    override suspend fun setApprovedBeeperContacts(contacts: List<ApprovedBeeperContact>?) {
        withContext(Dispatchers.IO) {
            if (contacts != null) {
                val json = Json.encodeToString(contacts)
                settings.putString("approved_beeper_contacts", json)
            } else {
                settings.remove("approved_beeper_contacts")
            }
            _approvedBeeperContacts.value = contacts ?: emptyList()
        }
    }

    override fun setBeeperMessageAnyone(enabled: Boolean) {
        settings.putBoolean("beeper_message_anyone", enabled)
        _beeperMessageAnyone.value = enabled
    }

    override fun setSecondaryMode(mode: SecondaryMode) {
        settings.putInt("ring_secondary_mode", mode.id)
        _secondaryMode.value = mode
    }

    override fun setReminderProviderId(id: String) {
        settings.putString("reminder_provider_id", id)
        _reminderProviderId.value = id
        if (!settings.hasKey(LIST_PROVIDER_ID_KEY)) _listProviderId.value = id
    }

    override fun setListProviderId(id: String) {
        settings.putString(LIST_PROVIDER_ID_KEY, id)
        _listProviderId.value = id
    }

    override fun setNoteProviderId(id: String) {
        settings.putString("note_provider_id", id)
        _noteProviderId.value = id
    }

    override fun setNoteShortcut(shortcut: NoteShortcutType) {
        val json = Json.encodeToString(shortcut)
        settings.putString("note_shortcut", json)
        _noteShortcut.value = shortcut
    }

    override fun setAutoDismissActionNotifications(enabled: Boolean) {
        settings.putBoolean("auto_dismiss_action_notifications", enabled)
        _autoDismissActionNotifications.value = enabled
    }

    override fun setActionValidationEnabled(enabled: Boolean) {
        settings.putBoolean("action_validation_enabled", enabled)
        _actionValidationEnabled.value = enabled
    }

    override fun setBackupEnabled(enabled: Boolean) {
        settings.putBoolean("backup_enabled", enabled)
        _backupEnabled.value = enabled
    }

    override fun setPhoneCalendarEnabled(enabled: Boolean) {
        settings.putBoolean("phone_calendar_enabled", enabled)
        _phoneCalendarEnabled.value = enabled
    }

    override fun setUseEncryption(enabled: Boolean) {
        settings.putBoolean("use_encryption", enabled)
        _useEncryption.value = enabled
    }

    override fun setEncryptionKeyFingerprint(fingerprint: String?) {
        if (fingerprint != null) {
            settings.putString("encryption_key_fingerprint", fingerprint)
        } else {
            settings.remove("encryption_key_fingerprint")
        }
        _encryptionKeyFingerprint.value = fingerprint
    }

    override fun setLastWipedRing(id: String?) {
        if (id != null) {
            settings.putString("last_wiped_ring", id)
        } else {
            settings.remove("last_wiped_ring")
        }
        _lastWipedRing.value = id
    }

    override fun setLastBackupCount(count: Int?) {
        if (count != null) {
            settings.putInt("last_backup_count", count)
        } else {
            settings.remove("last_backup_count")
        }
        _lastBackupCount.value = count
    }

    override fun setPlatformSttDefaulted() {
        settings.putBoolean("platform_stt_defaulted", true)
    }

    override val defaultDestinationAsked: Set<String>
        get() = settings.getStringOrNull("default_destination_asked")
            ?.let { runCatching { Json.decodeFromString<Set<String>>(it) }.getOrNull() }
            .orEmpty()

    override fun markDefaultDestinationAsked(providerId: String) {
        settings.putString("default_destination_asked", Json.encodeToString(defaultDestinationAsked + providerId))
    }

    override fun setUsePendingIntentScan(enabled: Boolean) {
        if (!pendingIntentScanSupported) {
            throw UnsupportedOperationException("PendingIntent scanning is Android only")
        }
        settings.putBoolean("use_pending_intent_scan_2", enabled)
        _usePendingIntentScan.value = enabled
    }

    override fun setScanByPairedAddress(enabled: Boolean) {
        settings.putBoolean("scan_by_paired_address", enabled)
        _scanByPairedAddress.value = enabled
    }

    private val _defaultCaptureType = MutableStateFlow(
        DefaultCaptureType.fromId(
            settings.getInt("default_capture_type", DefaultCaptureType.Note.id)
        )
    )
    override val defaultCaptureType = _defaultCaptureType.asStateFlow()

    override fun setDefaultCaptureType(type: DefaultCaptureType) {
        settings.putInt("default_capture_type", type.id)
        _defaultCaptureType.value = type
    }

    private val _targetCalendar = MutableStateFlow(
        settings.getIntOrNull("target_calendar")
    )
    override val targetCalendar: StateFlow<Int?> = _targetCalendar.asStateFlow()

    override fun setTargetCalendar(calendarId: Int?) {
        calendarId?.let {
            settings.putInt("target_calendar", calendarId)
        } ?: settings.remove("target_calendar")

        _targetCalendar.value = calendarId
    }
}

internal expect val pendingIntentScanSupported: Boolean

enum class MusicControlMode(val id: Int) {
    Disabled(0),
    SingleClick(1),
    DoubleClick(2);

    companion object {
        fun fromId(id: Int): MusicControlMode {
            return entries.firstOrNull { it.id == id } ?: Disabled
        }
    }
}

enum class SecondaryMode(val id: Int) {
    Disabled(0),
    Search(1),
    /** No longer selectable; only ever read back to migrate to a gesture route. */
    IndexWebhook(2),
    McpSandbox(3);

    companion object {
        fun fromId(id: Int): SecondaryMode {
            return entries.firstOrNull { it.id == id } ?: Disabled
        }
    }
}