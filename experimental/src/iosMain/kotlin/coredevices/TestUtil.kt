package coredevices

import cocoapods.FirebaseCore.FIRConfiguration
import cocoapods.FirebaseCore.FIRLoggerLevelDebug
import coredevices.firestore.PebbleUser
import coredevices.firestore.User
import coredevices.firestore.UsersDao
import coredevices.mcp.client.McpSession
import coredevices.ring.agent.BuiltinServletRepository
import coredevices.ring.data.NoteShortcutType
import coredevices.ring.database.MusicControlMode
import coredevices.ring.agent.builtin_servlets.messaging.ApprovedBeeperContact
import coredevices.ring.database.Preferences
import coredevices.ring.database.SecondaryMode
import coredevices.ring.firestoreModule
import coredevices.ring.mcpModule
import coredevices.util.Platform
import coredevices.ring.agent.DefaultCaptureType
import coredevices.util.models.CactusSTTMode
import dev.gitlive.firebase.Firebase
import dev.gitlive.firebase.auth.FirebaseAuthException
import dev.gitlive.firebase.auth.auth
import dev.gitlive.firebase.initialize
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import kotlinx.cinterop.toKString
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.koin.core.context.startKoin
import org.koin.dsl.bind
import org.koin.dsl.module
import org.koin.mp.KoinPlatform
import platform.posix.getenv

object TestUtil {
    private val loginDefer = CompletableDeferred<Unit>()
    private suspend fun initAuth() {
        FIRConfiguration.sharedInstance.setLoggerLevel(FIRLoggerLevelDebug)
        val token = getenv("TESTS_FB_CUSTOM_TOKEN")?.toKString() ?: error("TESTS_FB_CUSTOM_TOKEN env var not set")
        try {
            Firebase.auth.signInWithCustomToken(token).user ?: error("Couldn't sign in")
            loginDefer.complete(Unit)
        } catch (e: Exception) {
            loginDefer.completeExceptionally(e)
        }
    }

    @Throws(IllegalStateException::class, FirebaseAuthException::class)
    suspend fun waitForAuth() {
        loginDefer.await()
    }


    suspend fun initTestApp() {
        val koin = startKoin {
            allowOverride(true)
            modules(
                module {
                    factory {
                        HttpClient().engine
                    } bind HttpClientEngine::class
                },
                firestoreModule,
                experimentalModule,
                mcpModule,
                module {
                    single { PreferencesTestImpl } bind Preferences::class
                    single {
                        object : Platform {
                            override val name: String
                                get() = "iOS"

                            override val deviceModelName: String
                                get() = "Test Device"

                            override suspend fun openUrl(url: String) {

                            }

                            override suspend fun runWithBgTask(
                                name: String,
                                task: suspend () -> Unit
                            ) {
                                task()
                            }
                        }
                    } bind Platform::class
                    single { UsersDaoTestImpl } bind UsersDao::class
                }
            )
        }
        Firebase.initialize(null)
        initAuth()
    }

    fun getTestableMcpSession(): McpSession {
        val koin = KoinPlatform.getKoin()
        val builtinMcpRepository: BuiltinServletRepository = koin.get()
        val scope = CoroutineScope(Dispatchers.Default)
        val mcpIntegrations = builtinMcpRepository.getAllServlets().mapNotNull {
            builtinMcpRepository.resolveName(it.name)
        }
        return McpSession(
            integrations = mcpIntegrations,
            scope = scope
        )
    }
}

private object PreferencesTestImpl: Preferences {
    override val useCactusTranscription: StateFlow<Boolean>
        get() = TODO("Not yet implemented")
    override val cactusMode: CactusSTTMode
        get() = TODO("Not yet implemented")
    override val ringPaired: StateFlow<String?>
        get() = TODO("Not yet implemented")
    override val ringPairedName: StateFlow<String?>
        get() = TODO("Not yet implemented")
    override val ringPairedNickname: StateFlow<String?>
        get() = TODO("Not yet implemented")
    override val ringPairedFirmware: StateFlow<String?>
        get() = TODO("Not yet implemented")
    override val ringPairedSerial: StateFlow<String?>
        get() = TODO("Not yet implemented")
    override val ringPairingKeyHash: StateFlow<Int?>
        get() = TODO("Not yet implemented")
    override val ringPairedOld: StateFlow<Boolean>
        get() = TODO("Not yet implemented")
    override val musicControlMode: StateFlow<MusicControlMode>
        get() = TODO("Not yet implemented")
    override val lastSyncIndex: StateFlow<Int?>
        get() = TODO("Not yet implemented")
    override val debugDetailsEnabled: StateFlow<Boolean>
        get() = TODO("Not yet implemented")
    override val approvedBeeperContacts: StateFlow<List<ApprovedBeeperContact>>
        get() = TODO("Not yet implemented")
    override val beeperMessageAnyone: StateFlow<Boolean>
        get() = TODO("Not yet implemented")
    override val secondaryMode: StateFlow<SecondaryMode>
        get() = TODO("Not yet implemented")
    override val reminderProviderId: StateFlow<String>
        get() = TODO("Not yet implemented")
    override val listProviderId: StateFlow<String>
        get() = TODO("Not yet implemented")
    override val noteProviderId: StateFlow<String>
        get() = TODO("Not yet implemented")
    override val noteShortcut: StateFlow<NoteShortcutType>
        get() = TODO("Not yet implemented")
    override val autoDismissActionNotifications: StateFlow<Boolean>
        get() = MutableStateFlow(true)
    override val actionValidationEnabled: StateFlow<Boolean>
        get() = MutableStateFlow(true)
    override val backupEnabled: StateFlow<Boolean>
        get() = MutableStateFlow(true)
    override val phoneCalendarEnabled: StateFlow<Boolean>
        get() = MutableStateFlow(false)
    override val useEncryption: StateFlow<Boolean>
        get() = MutableStateFlow(false)
    override val encryptionKeyFingerprint: StateFlow<String?>
        get() = MutableStateFlow(null)
    override val lastWipedRing: StateFlow<String?>
        get() = MutableStateFlow(null)
    override val lastBackupCount: StateFlow<Int?>
        get() = MutableStateFlow(null)
    override val platformSttDefaulted: Boolean = false
    override val usePendingIntentScan: StateFlow<Boolean>
        get() = MutableStateFlow(false)
    override val scanByPairedAddress: StateFlow<Boolean>
        get() = MutableStateFlow(false)
    override val defaultDestinationAsked: Set<String> = emptySet()

    override fun markDefaultDestinationAsked(providerId: String) {
        TODO("Not yet implemented")
    }

    override fun setUsePendingIntentScan(enabled: Boolean) {
        TODO("Not yet implemented")
    }

    override fun setScanByPairedAddress(enabled: Boolean) {
        TODO("Not yet implemented")
    }

    override suspend fun setUseCactusTranscription(useCactus: Boolean) {
        TODO("Not yet implemented")
    }

    override fun setCactusMode(mode: CactusSTTMode) {
        TODO("Not yet implemented")
    }

    override fun setRingPaired(id: String?) {
        TODO("Not yet implemented")
    }

    override fun setRingPairedName(name: String?) {
        TODO("Not yet implemented")
    }

    override fun setRingPairedNickname(nickname: String?) {
        TODO("Not yet implemented")
    }

    override fun setRingPairedFirmware(firmware: String?) {
        TODO("Not yet implemented")
    }

    override fun setRingPairedSerial(serial: String?) {
        TODO("Not yet implemented")
    }

    override fun setRingPairingKeyHash(hash: Int?) {
        TODO("Not yet implemented")
    }

    override fun setMusicControlMode(mode: MusicControlMode) {
        TODO("Not yet implemented")
    }

    override suspend fun setLastSyncIndex(index: Int?) {
        TODO("Not yet implemented")
    }

    override fun setDebugDetailsEnabled(enabled: Boolean) {
        TODO("Not yet implemented")
    }

    override suspend fun setApprovedBeeperContacts(contacts: List<ApprovedBeeperContact>?) {
        TODO("Not yet implemented")
    }

    override fun setBeeperMessageAnyone(enabled: Boolean) {
        TODO("Not yet implemented")
    }

    override fun setSecondaryMode(mode: SecondaryMode) {
        TODO("Not yet implemented")
    }

    override fun setReminderProviderId(id: String) {
        TODO("Not yet implemented")
    }

    override fun setListProviderId(id: String) {
        TODO("Not yet implemented")
    }

    override fun setNoteProviderId(id: String) {
        TODO("Not yet implemented")
    }

    override fun setNoteShortcut(shortcut: NoteShortcutType) {
        TODO("Not yet implemented")
    }

    override fun setAutoDismissActionNotifications(enabled: Boolean) {}

    override fun setActionValidationEnabled(enabled: Boolean) {}

    override fun setBackupEnabled(enabled: Boolean) {}
    override fun setPhoneCalendarEnabled(enabled: Boolean) {}
    override fun setUseEncryption(enabled: Boolean) {}
    override fun setEncryptionKeyFingerprint(fingerprint: String?) {}
    override fun setLastWipedRing(id: String?) {}
    override fun setLastBackupCount(count: Int?) {}
    override fun setPlatformSttDefaulted() {}
    override val defaultCaptureType: StateFlow<DefaultCaptureType> =
        MutableStateFlow(DefaultCaptureType.Note)
    override fun setDefaultCaptureType(type: DefaultCaptureType) {}
    override val targetCalendar: StateFlow<Int?> = MutableStateFlow(null)
    override fun setTargetCalendar(calendarId: Int?) {}
}

private object UsersDaoTestImpl: UsersDao {
    override val user: Flow<PebbleUser?> = MutableStateFlow(PebbleUser(false, User()))
    override val loginEvents: Flow<PebbleUser>
        get() = TODO("Not yet implemented")

    override suspend fun updateTodoBlockId(todoBlockId: String) {
    }

    override suspend fun initUserDevToken(rebbleUserToken: String?) {
    }

    override suspend fun updateLastConnectedWatch(serial: String) {
    }

    override suspend fun updateRingLifetimeCollectionCount(
        serial: String,
        count: Int
    ) {
    }

    override suspend fun updateRingBatteryVoltage(
        serial: String,
        voltageMilliV: Int
    ) {
    }

    override suspend fun signOut() {
        TODO("Not yet implemented")
    }

    override fun init() {
        TODO("Not yet implemented")
    }
}