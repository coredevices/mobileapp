package io.rebble.libpebblecommon.permissions

import io.rebble.libpebblecommon.plugin.PluginPermission
import io.rebble.libpebblecommon.plugin.PluginPermissions
import io.rebble.libpebblecommon.plugin.SourceInstance
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.uuid.Uuid

@Serializable
public enum class PermissionKind {
    /** Reads the user's data. */
    @SerialName("read") Read,
    /** Takes an action that could change user data. */
    @SerialName("write") Write,
    /** Lets data leave the phone. */
    @SerialName("exfiltrating") Exfiltrating,
    /** So sensitive that every mode asks, even Never. */
    @SerialName("dangerous") Dangerous,
}

internal data class PermissionDefinition(
    val name: String,
    val kind: PermissionKind,
    /** Set when the permission can be held for some instances only: the property naming them. */
    val scopeProperty: String? = null,
)

internal object PermissionRegistry {
    val all: List<PermissionDefinition> = listOf(
        PermissionDefinition(PluginPermissions.INTERNET, PermissionKind.Exfiltrating),
        PermissionDefinition(PluginPermissions.LOCAL_NETWORK, PermissionKind.Exfiltrating),
        PermissionDefinition(PluginPermissions.GLOBAL_INTERNET, PermissionKind.Exfiltrating),
        PermissionDefinition(PluginPermissions.LOCATION, PermissionKind.Read),
        PermissionDefinition(PluginPermissions.WATCH_MICROPHONE, PermissionKind.Read),
        PermissionDefinition(PluginPermissions.HEALTH, PermissionKind.Read),
        // Accessories may be locks or cars, not only sensors.
        PermissionDefinition(PluginPermissions.BLUETOOTH, PermissionKind.Write),
        PermissionDefinition(PluginPermissions.NOTIFICATIONS, PermissionKind.Dangerous, SourceInstance.PROPERTY_PACKAGE),
        PermissionDefinition(PluginPermissions.CALENDAR, PermissionKind.Read),
        PermissionDefinition(PluginPermissions.CONTACTS, PermissionKind.Read),
        PermissionDefinition(PluginPermissions.TIMELINE, PermissionKind.Write),
        PermissionDefinition(PluginPermissions.SHOW_NOTIFICATIONS, PermissionKind.Write),
        PermissionDefinition(PluginPermissions.READ_WATCH_SETTINGS, PermissionKind.Read),
        PermissionDefinition(PluginPermissions.WRITE_WATCH_SETTINGS, PermissionKind.Write),
        PermissionDefinition(PluginPermissions.READ_MUSIC, PermissionKind.Read),
        PermissionDefinition(PluginPermissions.CONTROL_MUSIC, PermissionKind.Write),
        PermissionDefinition(PluginPermissions.READ_APPS, PermissionKind.Read),
        PermissionDefinition(PluginPermissions.LAUNCH_APPS, PermissionKind.Write),
        PermissionDefinition(PluginPermissions.FIND_MY_PHONE, PermissionKind.Write),
        PermissionDefinition(PluginPermissions.SET_INDEX_ALARMS, PermissionKind.Write),
        PermissionDefinition(PluginPermissions.SEND_MESSAGES_BEEPER, PermissionKind.Exfiltrating),
        PermissionDefinition(PluginPermissions.WRITE_INDEX_NOTES, PermissionKind.Write),
        PermissionDefinition(PluginPermissions.WRITE_INDEX_REMINDERS, PermissionKind.Write),
        PermissionDefinition(PluginPermissions.READ_FILES, PermissionKind.Read),
        PermissionDefinition(PluginPermissions.WRITE_FILES, PermissionKind.Write),
        PermissionDefinition(PluginPermissions.LEGACY_PEBBLEKIT, PermissionKind.Exfiltrating),
        PermissionDefinition(PluginPermissions.PEBBLEKIT_2, PermissionKind.Exfiltrating),
    )

    private val byName = all.associateBy { it.name }

    operator fun get(name: String): PermissionDefinition? = byName[name]
}

public fun isLegacy(manifestVersion: Int): Boolean = manifestVersion < 2

/** The first SDK that refuses to build an app using health without declaring `Health`. */
private const val HEALTH_PERMISSION_SDK_MAJOR = 5
private const val HEALTH_PERMISSION_SDK_MINOR = 113
private val SDK_VERSION = Regex("(\\d+)\\.(\\d+)")

/**
 * Built before the SDK checked health use, from each platform's binary SDK version ("5.112"). Health
 * is enforced for these only while `askLegacyAppsForPermissions` is on.
 */
public fun isLegacyForHealth(sdkVersions: Collection<String>): Boolean = sdkVersions.all { version ->
    val (major, minor) = SDK_VERSION.find(version)?.destructured ?: return@all true
    major.toInt() < HEALTH_PERMISSION_SDK_MAJOR ||
        (major.toInt() == HEALTH_PERMISSION_SDK_MAJOR && minor.toInt() < HEALTH_PERMISSION_SDK_MINOR)
}

private val LEGACY_PKJS = listOf(
    PluginPermissions.GLOBAL_INTERNET,
    PluginPermissions.LOCATION,
    PluginPermissions.TIMELINE,
    PluginPermissions.SHOW_NOTIFICATIONS,
)

/** What a legacy app keeps without asking, unless `askLegacyAppsForPermissions` is on. */
internal fun isLegacyImplicit(key: String, hasAndroidCompanion: Boolean): Boolean =
    key in LEGACY_PKJS || permissionOf(key) == PluginPermissions.PEBBLEKIT_2 ||
        (key == PluginPermissions.LEGACY_PEBBLEKIT && hasAndroidCompanion)

internal fun legacyRequested(hasPkjs: Boolean, hasAndroidCompanion: Boolean): List<String> = buildList {
    if (hasPkjs) addAll(LEGACY_PKJS)
    if (hasAndroidCompanion) add(PluginPermissions.LEGACY_PEBBLEKIT)
}

/** Keys are a name, `Internet/<domain>`, `PebbleKit2/<package>` or `ReadFiles/<path or uri>`. */
public fun permissionOf(key: String): String = key.substringBefore('/')

internal fun argumentOf(key: String): String? = key.substringAfter('/', "").ifEmpty { null }

public fun domainOf(key: String): String? = argumentOf(key)?.takeIf { permissionOf(key) == PluginPermissions.INTERNET }

public fun packageOf(key: String): String? = argumentOf(key)?.takeIf {
    permissionOf(key) == PluginPermissions.PEBBLEKIT_2 || permissionOf(key) == PluginPermissions.NOTIFICATIONS
}

/** The path (iOS) or uri (Android) of a file permission's entry. */
public fun fileScopeOf(key: String): String? =
    argumentOf(key)?.takeIf { permissionOf(key) == PluginPermissions.READ_FILES || permissionOf(key) == PluginPermissions.WRITE_FILES }

internal fun internetKey(domain: String): String = "${PluginPermissions.INTERNET}/$domain"

public fun readFilesKey(scope: String): String = "${PluginPermissions.READ_FILES}/$scope"

internal fun writeFilesKey(scope: String): String = "${PluginPermissions.WRITE_FILES}/$scope"

internal fun pebbleKit2Key(packageName: String): String = "${PluginPermissions.PEBBLEKIT_2}/$packageName"

internal fun notificationsKey(packageName: String): String = "${PluginPermissions.NOTIFICATIONS}/$packageName"

internal fun PluginPermission.keys(): List<String> {
    if (plugin != null) return listOfNotNull(Uuid.parseOrNull(plugin)?.let { pluginPermissionKey(it, name) })
    // A manifest only ever gets the bare file permission; entries come from the user's picks.
    if (fileScopeOf(name) != null) return listOf(permissionOf(name))
    val packages = parameters[PluginPermissions.PARAM_PACKAGES]?.takeIf { name == PluginPermissions.NOTIFICATIONS }
    if (!packages.isNullOrEmpty()) return packages.map(::notificationsKey)
    val domains = parameters[PluginPermissions.PARAM_DOMAINS]?.takeIf { name == PluginPermissions.INTERNET }
    if (domains.isNullOrEmpty()) return listOf(name)
    return domains.map { it.lowercase().removePrefix(".").trimEnd('.') }.filter(::isHostname).map(::internetKey)
}

/** The developer said which permissions the app needs; otherwise none are treated as required. */
public fun List<PluginPermission>.describesRequired(): Boolean = any { it.required != null }

/** Only once the developer has said which are required (see [describesRequired]). */
public fun List<PluginPermission>.isRequired(key: String): Boolean = describesRequired() && declarationOf(key)?.required == true

/** The declaration [key] was granted under: its own entry, else a bare permission's (a file scope's `ReadFiles`). */
public fun List<PluginPermission>.declarationOf(key: String): PluginPermission? =
    firstOrNull { key in it.keys() } ?: firstOrNull { it.plugin == null && it.name == permissionOf(key) }

private val HOSTNAME = Regex("[a-z0-9-]+(\\.[a-z0-9-]+)*")

/** Domains end up in CSPs and content-blocker patterns, so nothing but a plain hostname. */
internal fun isHostname(domain: String): Boolean = HOSTNAME.matches(domain)

/** Most specific first. A `WriteFiles` decision covers the matching `ReadFiles` when it has none of its own. */
internal fun coveringKeys(key: String): List<String> {
    if (permissionOf(key) == PluginPermissions.NOTIFICATIONS && key != PluginPermissions.NOTIFICATIONS) {
        return listOf(key, PluginPermissions.NOTIFICATIONS)
    }
    if (permissionOf(key) == PluginPermissions.READ_FILES) {
        return listOf(key, fileScopeOf(key)?.let(::writeFilesKey) ?: PluginPermissions.WRITE_FILES)
    }
    val domain = domainOf(key) ?: return listOf(key)
    val labels = domain.split('.')
    return labels.indices.map { internetKey(labels.drop(it).joinToString(".")) } + permissionOf(key)
}
