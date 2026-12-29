package coredevices.util

import PlatformUiContext
import coredevices.util.clock.NativeAlarmKitBridge
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionRecordPermissionGranted
import platform.CoreBluetooth.CBCentralManager
import platform.CoreBluetooth.CBCentralManagerDelegateProtocol
import platform.CoreBluetooth.CBManager
import platform.CoreBluetooth.CBManagerAuthorizationAllowedAlways
import platform.CoreBluetooth.CBManagerStatePoweredOn
import platform.CoreLocation.CLLocationManager
import platform.CoreLocation.CLLocationManagerDelegateProtocol
import platform.CoreLocation.kCLAuthorizationStatusAuthorizedAlways
import platform.CoreLocation.kCLAuthorizationStatusAuthorizedWhenInUse
import platform.CoreLocation.kCLAuthorizationStatusNotDetermined
import platform.EventKit.EKAuthorizationStatusAuthorized
import platform.EventKit.EKEntityType
import platform.EventKit.EKEventStore
import platform.Foundation.NSError
import platform.Speech.SFSpeechRecognizer
import platform.Speech.SFSpeechRecognizerAuthorizationStatus
import platform.UIKit.UIDevice
import platform.UserNotifications.UNAuthorizationOptionAlert
import platform.UserNotifications.UNAuthorizationStatusAuthorized
import platform.UserNotifications.UNNotificationSettings
import platform.UserNotifications.UNUserNotificationCenter
import platform.darwin.NSObject
import kotlin.coroutines.resume

internal fun hasSpeechRecognitionAuthorization(): Boolean =
    SFSpeechRecognizer.authorizationStatus() == SFSpeechRecognizerAuthorizationStatus.SFSpeechRecognizerAuthorizationStatusAuthorized

class IosPermissionRequester(
    requiredPermissions: RequiredPermissions,
    appResumed: AppResumed,
) : PermissionRequester(requiredPermissions, appResumed) {
    override suspend fun requestPlatformPermission(
        permission: Permission,
        uiContext: PlatformUiContext
    ): PermissionResult {
        return when (permission) {
            Permission.Location -> requestLocationPermission()
            Permission.BackgroundLocation -> requestBackgroundLocationPermission()
            Permission.PostNotifications -> requestNotificationPermission()
            Permission.Bluetooth -> requestBluetoothPermission()
            Permission.ReadCallLog -> throw IllegalStateException("ReadCallLog permission not needed on iOS")
            Permission.Calendar -> requestCalendarPermission()
            Permission.Contacts -> throw IllegalStateException("Contacts permission not needed on iOS")
            Permission.SendSms -> throw IllegalStateException("SendSms permission not needed on iOS")
            Permission.ReadSms -> throw IllegalStateException("ReadSms permission not needed on iOS")
            Permission.ReadPhoneState -> throw IllegalStateException("ReadPhoneState permission not needed on iOS")
            Permission.ReadNotifications -> throw IllegalStateException("ReadNotifications permission not needed on iOS")
            Permission.RecordAudio -> requestAudioRecordPermission()
            Permission.SpeechRecognizer -> requestSpeechRecognitionPermission()
            Permission.ExternalStorage -> throw IllegalStateException("ExternalStorage permission not needed on iOS")
            Permission.SetAlarms -> throw IllegalStateException("SetAlarms permission not needed on iOS")
            Permission.BatteryOptimization -> throw IllegalStateException("BatteryOptimization permission not needed on iOS")
            Permission.Beeper -> throw IllegalStateException("Beeper permission not needed on iOS")
            Permission.Reminders -> requestRemindersPermission()
            Permission.AlarmKit -> requestAlarmKitPermission()
        }
    }

    override suspend fun hasPermission(permission: Permission): Boolean = when (permission) {
        Permission.Location -> hasLocationPermission()
        Permission.BackgroundLocation -> hasBackgroundLocationPermission()
        Permission.PostNotifications -> hasNotificationPermission()
        Permission.Bluetooth -> hasBluetoothPermission()
        Permission.ReadCallLog -> throw IllegalStateException("ReadCallLog permission not needed on iOS")
        Permission.Calendar -> hasCalendarPermission()
        Permission.Contacts -> throw IllegalStateException("Contacts permission not needed on iOS")
        Permission.SendSms -> throw IllegalStateException("SendSms permission not needed on iOS")
        Permission.ReadSms -> throw IllegalStateException("ReadSms permission not needed on iOS")
        Permission.ReadPhoneState -> throw IllegalStateException("ReadPhoneState permission not needed on iOS")
        Permission.ReadNotifications -> throw IllegalStateException("ReadNotifications permission not needed on iOS")
        Permission.RecordAudio -> hasAudioRecordPermission()
        Permission.SpeechRecognizer -> hasSpeechRecognitionPermission()
        Permission.ExternalStorage -> throw IllegalStateException("ExternalStorage permission not needed on iOS")
        Permission.SetAlarms -> throw IllegalStateException("SetAlarms permission not needed on iOS")
        Permission.BatteryOptimization -> throw IllegalStateException("BatteryOptimization permission not needed on iOS")
        Permission.Beeper -> throw IllegalStateException("Beeper permission not needed on iOS")
        Permission.Reminders -> hasRemindersPermission()
        Permission.AlarmKit -> hasAlarmKitPermission()
    }

    override fun openPermissionsScreen(uiContext: PlatformUiContext) {
        // no-op
    }

    // iOS 17+ has a propagation lag where authorizationStatusForEntityType() keeps
    // returning the old status for many seconds after requestFullAccessTo* fires its
    // completion with granted=true. Cache the grant in-process so refreshPermissions()
    // doesn't flip the permission back to "missing" mid-session.
    private var remindersGrantedThisSession = false
    private var calendarGrantedThisSession = false

    private fun hasRemindersPermission(): Boolean = remindersGrantedThisSession ||
        EKEventStore.authorizationStatusForEntityType(
            EKEntityType.EKEntityTypeReminder
        ) == EKAuthorizationStatusAuthorized

    private suspend fun requestRemindersPermission(): PermissionResult {
        if (hasRemindersPermission()) return PermissionResult.Granted

        return suspendCancellableCoroutine { continuation ->
            val es = EKEventStore()
            val majorVersion =
                UIDevice.currentDevice.systemVersion.split(".").firstOrNull()?.toIntOrNull() ?: 0
            val completionHandler = { granted: Boolean, error: NSError? ->
                val result = if (granted) {
                    remindersGrantedThisSession = true
                    PermissionResult.Granted
                } else {
                    logger.e { "Error getting iOS reminders access: $error" }
                    PermissionResult.Rejected
                }
                continuation.resumeIfActive(result, "requestRemindersPermission")
            }
            if (majorVersion >= 17) {
                es.requestFullAccessToRemindersWithCompletion(completionHandler)
            } else {
                es.requestAccessToEntityType(EKEntityType.EKEntityTypeReminder, completionHandler)
            }
        }
    }

    private fun hasCalendarPermission(): Boolean = calendarGrantedThisSession ||
        EKEventStore.authorizationStatusForEntityType(
            EKEntityType.EKEntityTypeEvent
        ) == EKAuthorizationStatusAuthorized

    private suspend fun requestCalendarPermission(): PermissionResult {
        if (hasCalendarPermission()) return PermissionResult.Granted
        return suspendCancellableCoroutine { continuation ->
            val es = EKEventStore()
            val majorVersion =
                UIDevice.currentDevice.systemVersion.split(".").firstOrNull()?.toIntOrNull() ?: 0

            val completionHandler = { granted: Boolean, error: NSError? ->
                val result = if (granted) {
                    calendarGrantedThisSession = true
                    PermissionResult.Granted
                } else {
                    logger.e { "Error getting iOS calendar access: $error" }
                    PermissionResult.Rejected
                }
                continuation.resumeIfActive(result, "requestCalendarPermission")
            }

            if (majorVersion >= 17) {
                es.requestFullAccessToEventsWithCompletion(completionHandler)
            } else {
                es.requestAccessToEntityType(EKEntityType.EKEntityTypeEvent, completionHandler)
            }
        }
    }

    private fun hasAlarmKitPermission(): Boolean {
        val state = NativeAlarmKitBridge.authorizationState
            ?: throw IllegalStateException("AlarmKit requires iOS 26")
        return state() == NativeAlarmKitBridge.AuthorizationState.AUTHORIZED
    }

    private suspend fun requestAlarmKitPermission(): PermissionResult {
        val request = NativeAlarmKitBridge.requestAuthorization
            ?: throw IllegalStateException("AlarmKit requires iOS 26")
        return suspendCancellableCoroutine { continuation ->
            request { granted -> continuation.resumeIfActive(granted.asPermissionResult(), "requestAlarmKitPermission") }
        }
    }

    private suspend fun hasNotificationPermission(): Boolean =
        suspendCancellableCoroutine { continuation ->
            val nc = UNUserNotificationCenter.currentNotificationCenter()
            nc.getNotificationSettingsWithCompletionHandler { settings: UNNotificationSettings? ->
                continuation.resumeIfActive(
                    settings?.authorizationStatus == UNAuthorizationStatusAuthorized,
                    "hasNotificationPermission"
                )
            }
        }

    private suspend fun requestNotificationPermission(): PermissionResult =
        suspendCancellableCoroutine { continuation ->
            val completionHandler = { granted: Boolean, error: NSError? ->
                logger.d { "requestNotificationPermission granted = $granted error = $error" }
                if (granted) {
                    continuation.resumeIfActive(
                        PermissionResult.Granted,
                        "requestNotificationPermission"
                    )
                } else {
                    continuation.resumeIfActive(
                        PermissionResult.Rejected,
                        "requestNotificationPermission"
                    )
                }
            }
            UNUserNotificationCenter.currentNotificationCenter().requestAuthorizationWithOptions(
                UNAuthorizationOptionAlert, completionHandler
            )
        }

    private fun hasAudioRecordPermission(): Boolean =
        AVAudioSession.sharedInstance().recordPermission() == AVAudioSessionRecordPermissionGranted

    private suspend fun requestAudioRecordPermission(): PermissionResult =
        suspendCancellableCoroutine { continuation ->
            AVAudioSession.sharedInstance().requestRecordPermission {
                continuation.resumeIfActive(it.asPermissionResult(), "requestAudioRecordPermission")
            }
        }

    private fun hasSpeechRecognitionPermission(): Boolean = hasSpeechRecognitionAuthorization()

    private suspend fun requestSpeechRecognitionPermission(): PermissionResult =
        suspendCancellableCoroutine { continuation ->
            SFSpeechRecognizer.requestAuthorization {
                continuation.resumeIfActive(
                    (it == SFSpeechRecognizerAuthorizationStatus.SFSpeechRecognizerAuthorizationStatusAuthorized).asPermissionResult(),
                    "requestSpeechRecognitionPermission",
                )
            }
        }

    private fun hasBluetoothPermission(): Boolean {
        val state = CBManager.authorization
        return state == CBManagerAuthorizationAllowedAlways
    }

    // These managers and their delegates are only weakly referenced by the system, so they must be
    // held here for as long as the request is outstanding, or the callback never arrives.
    private var bluetoothManager: CBCentralManager? = null
    private var bluetoothDelegate: CBCentralManagerDelegateProtocol? = null
    private var locationManager: CLLocationManager? = null
    private var locationDelegate: CLLocationManagerDelegateProtocol? = null

    private suspend fun requestBluetoothPermission(): PermissionResult {
        val state = suspendCancellableCoroutine { continuation ->
            bluetoothDelegate = object : NSObject(), CBCentralManagerDelegateProtocol {
                override fun centralManagerDidUpdateState(central: CBCentralManager) {
                    continuation.resumeIfActive(central.state, "requestBluetoothPermission")
                }
            }
            bluetoothManager = CBCentralManager(bluetoothDelegate, null)
        }
        return (state == CBManagerStatePoweredOn).asPermissionResult()
    }

    private val locationManagerForCheckingStatus by lazy {
        CLLocationManager()
    }

    private fun hasLocationPermission(): Boolean {
        val status = locationManagerForCheckingStatus.authorizationStatus
        return status == kCLAuthorizationStatusAuthorizedAlways || status == kCLAuthorizationStatusAuthorizedWhenInUse
    }

    private suspend fun requestLocationPermission(): PermissionResult {
        val result = suspendCancellableCoroutine { continuation ->
            val manager = CLLocationManager().also { locationManager = it }
            var firstCallback = true
            locationDelegate = object : NSObject(), CLLocationManagerDelegateProtocol {
                override fun locationManagerDidChangeAuthorization(manager: CLLocationManager) {
                    val status = manager.authorizationStatus
                    logger.v { "locationManagerDidChangeAuthorization (location): $status firstCallback=$firstCallback" }
                    if (firstCallback && status == kCLAuthorizationStatusNotDetermined) {
                        firstCallback = false
                        // it gives us this for some reason - don't get stuck
                        return
                    }
                    continuation.resumeIfActive(status, "requestLocationPermission")
                }
            }
            manager.delegate = locationDelegate
            manager.requestWhenInUseAuthorization()
        }
        return (result == kCLAuthorizationStatusAuthorizedAlways || result == kCLAuthorizationStatusAuthorizedWhenInUse).asPermissionResult()
    }

    private fun hasBackgroundLocationPermission(): Boolean {
        return locationManagerForCheckingStatus.authorizationStatus == kCLAuthorizationStatusAuthorizedAlways
    }

    private suspend fun requestBackgroundLocationPermission(): PermissionResult {
        val manager = CLLocationManager()
        val initialStatus = manager.authorizationStatus
        if (initialStatus != kCLAuthorizationStatusAuthorizedWhenInUse) {
            return PermissionResult.Rejected
        }
        if (initialStatus == kCLAuthorizationStatusAuthorizedAlways) {
            return PermissionResult.Granted
        }
        manager.requestAlwaysAuthorization()
        // If the user rejects this, there is no callback to the delegate (because the state didn't
        // change), so we would hang here infinitely if waitin for that. Instead, check again after
        // the app resumes.
        appResumed.appResumed.first()
        val finalStatus = manager.authorizationStatus
        logger.v { "requestBackgroundLocationPermission: finalStatus=$finalStatus" }
        return (finalStatus == kCLAuthorizationStatusAuthorizedAlways).asPermissionResult()
    }

    private fun <T> CancellableContinuation<T>.resumeIfActive(value: T, description: String) {
        if (isActive) {
            resume(value)
        } else {
            logger.w { "Continuation already resumed: $description" }
        }
    }
}
