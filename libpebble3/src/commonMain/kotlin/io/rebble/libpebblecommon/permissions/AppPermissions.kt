package io.rebble.libpebblecommon.permissions

import io.rebble.libpebblecommon.WatchConfig
import io.rebble.libpebblecommon.WatchConfigFlow
import io.rebble.libpebblecommon.database.dao.LockerAppPermissionDao
import io.rebble.libpebblecommon.database.dao.LockerEntryRealDao
import io.rebble.libpebblecommon.database.entity.LockerAppPermission
import io.rebble.libpebblecommon.database.entity.PermissionDeclaration
import io.rebble.libpebblecommon.database.entity.LockerEntry
import io.rebble.libpebblecommon.di.LibPebbleCoroutineScope
import io.rebble.libpebblecommon.packets.blobdb.WatchPermission
import io.rebble.libpebblecommon.plugin.PluginNetworkPolicy
import io.rebble.libpebblecommon.plugin.PluginPermissions
import kotlin.time.Duration
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.uuid.Uuid

@Serializable
public enum class PermissionPolicy {
    /** Asks for everything except reads by an app that can't send data off the phone. */
    AskIfExfiltrating,
    /** Asks for everything. */
    AlwaysAsk,
    /** Grants requests automatically, except dangerous ones. */
    NeverAsk,
}

public data class PermissionSubject internal constructor(
    val appUuid: Uuid,
    val legacy: Boolean,
    val hasAndroidCompanion: Boolean = false,
    val hasCompanionApp: Boolean = false,
    /** See [isLegacyForHealth]. */
    val legacyForHealth: Boolean = legacy,
)

public enum class PermissionStatus {
    Granted,
    Denied,
    /** Undecided, and the policy allows it. */
    AllowedAutomatically,
    /** Undecided, and the policy needs the user to answer. */
    Waiting,
}

public data class AppPermissionStatus internal constructor(
    val appUuid: Uuid,
    val permission: String,
    val status: PermissionStatus,
    val lastUsedAtMs: Long? = null,
    /** From the app's manifest. */
    val reason: String? = null,
    /** Null when the app doesn't say which permissions are required. */
    val required: Boolean? = null,
    /** See [LockerAppPermission.askedAtMs]. */
    val askedAtMs: Long? = null,
)

public enum class PermissionDecision {
    Granted,
    Denied,
    NeedsApproval,
}

internal interface InstalledApps {
    fun subjectsOf(appUuids: Set<Uuid>): Flow<Map<Uuid, PermissionSubject>>
    fun pluginPermissions(): Flow<Map<String, PluginDefinedPermission>>
    suspend fun syncWatchPermissions(permissions: Map<Uuid, Int>) {}
}

internal class LockerInstalledApps(private val lockerEntryDao: LockerEntryRealDao) : InstalledApps {
    override fun subjectsOf(appUuids: Set<Uuid>): Flow<Map<Uuid, PermissionSubject>> = lockerEntryDao.getEntriesFlow(appUuids.toList())
        .map { entries -> entries.associate { it.id to it.permissionSubject() } }

    override fun pluginPermissions(): Flow<Map<String, PluginDefinedPermission>> = lockerEntryDao.getPluginEntriesFlow().map(::pluginDefinedPermissions)

    override suspend fun syncWatchPermissions(permissions: Map<Uuid, Int>): Unit = lockerEntryDao.syncWatchPermissions(permissions)
}

private fun LockerEntry.permissionSubject() = PermissionSubject(
    appUuid = id,
    legacy = isLegacy(manifestVersion),
    hasAndroidCompanion = androidCompanion != null,
    hasCompanionApp = androidCompanion != null || iosCompanion != null,
    legacyForHealth = isLegacyForHealth(platforms.map { it.sdkVersion }),
)

public interface AppPermissionsApi {
    /**
     * Undecided permissions the policy needs the user to answer, that the app has asked for
     * ([LockerAppPermission.askedAtMs]), from apps running now (see [RunningApps]).
     */
    public fun activePermissionRequests(): Flow<List<LockerAppPermission>>
    public val appsWithPendingPermissionRequests: StateFlow<Set<Uuid>>
    public suspend fun setPermissionDecisions(appUuid: Uuid, decisions: Map<String, Boolean>)
    /** Hides [permissions] from the locker's request cards while leaving them undecided. */
    public suspend fun markPermissionRequestsSeen(appUuid: Uuid, permissions: Collection<String>)
    public fun pluginPermissions(): Flow<Map<String, PluginDefinedPermission>>
    /** Every decision the user has made, for every app. */
    public fun permissionDecisions(): Flow<List<LockerAppPermission>>
}

@Serializable
public data class PermissionDecisionRecord(val granted: Boolean, val decidedAtMs: Long)

/** Undecided rows are decided by the policy on every check, so policy changes apply immediately. */
internal class AppPermissions internal constructor(
    private val dao: LockerAppPermissionDao,
    private val installed: InstalledApps,
    private val watchConfig: WatchConfigFlow,
    private val clock: Clock,
    private val runningApps: RunningApps,
    private val scope: LibPebbleCoroutineScope,
) : AppPermissionsApi {
    fun init() {
        // Locker.sideloadApp carries these over: the watch won't reload the binary on a permissions-only change.
        localWatchPermissions().onEach { installed.syncWatchPermissions(it) }.launchIn(scope)
    }

    suspend fun subjectOf(appUuid: Uuid): PermissionSubject? = installed.subjectsOf(setOf(appUuid)).first()[appUuid]

    suspend fun check(subject: PermissionSubject, permission: String): PermissionDecision {
        val config = watchConfig.value
        val rows = dao.getByAppUuid(subject.appUuid)
        val decision = decidePermission(permission, subject, rows, config, pluginDefinitionsFor(rows, permission))
        if (decision == PermissionDecision.Granted) {
            rows.coveringRow(permission)?.let { markUsed(it) }
        }
        return decision
    }

    /** The domains (each covering its subdomains) [appUuid] may reach; null if it may reach any host. */
    suspend fun grantedDomains(appUuid: Uuid): List<String>? {
        val config = watchConfig.value
        val subject = subjectOf(appUuid) ?: return emptyList()
        val rows = dao.getByAppUuid(appUuid)
        fun granted(permission: String) =
            decidePermission(permission, subject, rows, config, emptyMap()) == PermissionDecision.Granted
        if (subject.legacy) return if (granted(PluginPermissions.GLOBAL_INTERNET)) null else emptyList()
        if (granted(PluginPermissions.INTERNET)) return null
        return rows.mapNotNull { domainOf(it.permission) }.filter { isHostname(it) && granted(internetKey(it)) }
    }

    /**
     * The key traffic to each of [urls] counts under: the declared or granted domain covering its
     * host, whether or not permissions are enforced. Missing for a URL that can't be requested.
     */
    suspend fun usageKeys(appUuid: Uuid, urls: Collection<String>): Map<String, UsageKey> {
        val scoped = urls.mapNotNull { url -> PluginNetworkPolicy.permissionFor(url)?.let { url to it } }.toMap()
        if (scoped.isEmpty()) return emptyMap()
        val subject = subjectOf(appUuid)
        if (subject?.legacy == true) return scoped.mapValues { UsageKey(PluginPermissions.GLOBAL_INTERNET, declared = true) }
        val rows = if (subject == null) emptyList() else dao.getByAppUuid(appUuid)
        return scoped.mapValues { (_, key) ->
            if (domainOf(key) == null) return@mapValues UsageKey(key, declared = true)
            val row = rows.coveringRow(key)?.takeIf { domainOf(it.permission) != null }
            UsageKey(row?.permission ?: key, declared = row?.declared == true)
        }
    }

    /** As [check], but records the use. [wait] waits for the user's answer: never from a blocking callback. */
    suspend fun request(subject: PermissionSubject, permission: String, wait: Boolean = false): PermissionDecision {
        val config = watchConfig.value
        val rows = dao.getByAppUuid(subject.appUuid)
        val pluginDefined = pluginDefinitionsFor(rows, permission)
        val decision = decidePermission(permission, subject, rows, config, pluginDefined)
        recordUse(subject.appUuid, rows, permission, decision)
        return if (wait && decision == PermissionDecision.NeedsApproval) {
            awaitAnswer(subject, permission, pluginDefined)
        } else {
            decision
        }
    }

    private suspend fun recordUse(
        appUuid: Uuid,
        rows: List<LockerAppPermission>,
        permission: String,
        decision: PermissionDecision,
    ) {
        if (decision == PermissionDecision.Denied) return
        val granted = decision == PermissionDecision.Granted
        val row = rows.coveringRow(permission)
        val now = clock.now().toEpochMilliseconds()
        if (row == null) {
            val declaredBy = rows.associateBy { it.permission }.declaringRow(permission)
            val newRow = LockerAppPermission(
                appUuid,
                permission,
                granted = null,
                requestedAtMs = now,
                lastUsedAtMs = if (granted) now else null,
                askedAtMs = if (granted) null else now,
                reason = declaredBy?.reason,
                required = declaredBy?.required,
            )
            dao.insertIfAbsent(listOf(newRow))
        } else if (granted) {
            markUsed(row)
        } else if (row.askedAtMs == null) {
            dao.markAsked(appUuid, listOf(row.permission), now)
        }
    }

    private suspend fun awaitAnswer(
        subject: PermissionSubject,
        permission: String,
        pluginDefined: Map<String, PluginDefinedPermission>,
    ): PermissionDecision = withTimeoutOrNull(ANSWER_TIMEOUT) {
        dao.flowByAppUuid(subject.appUuid)
            .map { decidePermission(permission, subject, it, watchConfig.value, pluginDefined) }
            .first { it != PermissionDecision.NeedsApproval }
    } ?: PermissionDecision.NeedsApproval

    /** What using [permission] would get [appUuid] now, without counting as a use. */
    suspend fun query(appUuid: Uuid, permission: String): PermissionDecision {
        val subject = subjectOf(appUuid) ?: return PermissionDecision.Denied
        // A legacy app's network access is all one permission.
        val key = if (subject.legacy && permissionOf(permission) in LEGACY_NETWORK) PluginPermissions.GLOBAL_INTERNET else permission
        val rows = dao.getByAppUuid(appUuid)
        return decidePermission(key, subject, rows, watchConfig.value, pluginDefinitionsFor(rows, key))
    }

    suspend fun request(appUuid: Uuid, permission: String, wait: Boolean = false): PermissionDecision =
        subjectOf(appUuid)?.let { request(it, permission, wait) } ?: PermissionDecision.Denied

    suspend fun check(appUuid: Uuid, permission: String): PermissionDecision =
        subjectOf(appUuid)?.let { check(it, permission) } ?: PermissionDecision.Denied

    /** What the app declared under [permission] (`Notifications/<package>`), else [permission] itself. */
    suspend fun callerKeys(appUuid: Uuid, permission: String): List<String> {
        if (permissionOf(permission) != permission) return listOf(permission)
        return dao.getByAppUuid(appUuid).map { it.permission }.filter { permissionOf(it) == permission }
            .ifEmpty { listOf(permission) }
    }

    suspend fun requestAll(
        subject: PermissionSubject,
        permissions: Collection<String>,
        wait: Boolean = false,
    ): Map<String, PermissionDecision> = coroutineScope {
        permissions.map { permission -> async { permission to request(subject, permission, wait) } }
            .awaitAll()
            .toMap()
            .filterValues { it != PermissionDecision.Granted }
    }

    fun grantedKeys(subject: PermissionSubject, permissions: Collection<String>): Flow<Set<String>> =
        combine(dao.flowByAppUuid(subject.appUuid), watchConfig.flow, installed.pluginPermissions()) { rows, config, defined ->
            permissions.filter {
                decidePermission(it, subject, rows, config.watchConfig, defined) == PermissionDecision.Granted
            }.toSet()
        }.distinctUntilChanged()

    /** [WatchPermission] bits for each app that has asked for a permission the watch enforces. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun localWatchPermissions(): Flow<Map<Uuid, Int>> =
        combine(dao.allFlow(), watchConfig.flow, installed.pluginPermissions()) { rows, config, defined ->
            Triple(rows, config.watchConfig, defined)
        }.flatMapLatest { (rows, config, defined) ->
            val appRows = rows.groupBy { it.appUuid }
                .filterValues { permissions -> permissions.any { it.permission in WATCH_ENFORCED } }
            installed.subjectsOf(appRows.keys).map { subjects ->
                subjects.filterKeys { it in appRows }.values.associate { subject ->
                    val rowsOfApp = appRows.getValue(subject.appUuid)
                    fun granted(permission: String) =
                        decidePermission(permission, subject, rowsOfApp, config, defined) == PermissionDecision.Granted
                    var bits = 0
                    if (granted(PluginPermissions.WATCH_MICROPHONE)) bits = bits or WatchPermission.MICROPHONE
                    if (rowsOfApp.any { it.permission == PluginPermissions.BLUETOOTH } && granted(PluginPermissions.BLUETOOTH)) {
                        bits = bits or WatchPermission.BLUETOOTH
                    }
                    // Only apps that asked for Health are restricted: others may predate it.
                    if (rowsOfApp.any { it.permission == PluginPermissions.HEALTH }) {
                        bits = bits or WatchPermission.HEALTH_ENFORCED
                        if (granted(PluginPermissions.HEALTH)) bits = bits or WatchPermission.HEALTH_GRANTED
                    }
                    subject.appUuid to bits
                }.filterValues { it != 0 }
            }
        }

    /** A version that declares its permissions loses what a legacy version was given implicitly. */
    suspend fun recordRequested(appUuid: Uuid, requested: RequestedPermissions) {
        val all = requested.all
        if (requested.declared != null) {
            val undeclared = legacyRequested(hasPkjs = true, hasAndroidCompanion = true) + PluginPermissions.HEALTH - all.toSet()
            dao.deleteByAppUuidAndPermissions(appUuid, undeclared)
        }
        val declared = requested.declared
        val describesRequired = declared?.describesRequired() == true
        // An optional one isn't asked about until the app uses it.
        val asked = if (describesRequired) all.filter { declared?.isRequired(it) == true } else all
        recordRequested(appUuid, all, asked)
        dao.replaceDeclarations(appUuid, all.mapNotNull { key ->
            val declaration = declared?.declarationOf(key) ?: return@mapNotNull null
            key to PermissionDeclaration(declaration.reason, if (describesRequired) declaration.required == true else null)
        }.toMap())
    }

    suspend fun recordRequested(appUuid: Uuid, permissions: Collection<String>, asked: Collection<String> = permissions) {
        val now = clock.now().toEpochMilliseconds()
        dao.insertIfAbsent(permissions.map { key ->
            LockerAppPermission(appUuid, key, granted = null, requestedAtMs = now, askedAtMs = if (key in asked) now else null)
        })
        // An update can make one required.
        if (asked.isNotEmpty()) dao.markAsked(appUuid, asked.toList(), now)
    }

    /** Lists [permission] for the user to allow, without asking. */
    suspend fun recordDenied(appUuid: Uuid, permission: String) {
        val now = clock.now().toEpochMilliseconds()
        dao.insertIfAbsent(listOf(LockerAppPermission(appUuid, permission, granted = false, requestedAtMs = now, decidedAtMs = now)))
    }

    /** A null decision records that the user saw the permission without deciding. */
    suspend fun setDecisions(appUuid: Uuid, decisions: Map<String, Boolean?>) {
        val now = clock.now().toEpochMilliseconds()
        val existing = dao.getByAppUuid(appUuid).associateBy { it.permission }
        dao.insertOrReplaceAll(
            decisions.map { (permission, granted) ->
                val declaredBy = existing.declaringRow(permission)
                LockerAppPermission(
                    appUuid = appUuid,
                    permission = permission,
                    granted = granted,
                    requestedAtMs = existing[permission]?.requestedAtMs ?: now,
                    decidedAtMs = granted?.let { now },
                    lastUsedAtMs = existing[permission]?.lastUsedAtMs,
                    seenAtMs = now,
                    askedAtMs = existing[permission]?.askedAtMs,
                    reason = declaredBy?.reason,
                    required = declaredBy?.required,
                )
            }
        )
    }

    suspend fun toReview(appUuid: Uuid, requested: RequestedPermissions): List<String> =
        reviewDecisions(appUuid, requested)
            .filter { it.value == PermissionDecision.NeedsApproval }
            .keys.toList()

    /** A legacy app's are implied, not declared, so it has none to show. */
    suspend fun automaticallyGranted(appUuid: Uuid, requested: RequestedPermissions): List<String> {
        if (requested.declared == null) return emptyList()
        val decided = dao.getByAppUuid(appUuid).filter { it.granted != null }.map { it.permission }.toSet()
        return reviewDecisions(appUuid, requested)
            .filter { (key, decision) -> decision == PermissionDecision.Granted && key !in decided }
            .keys.toList()
    }

    /** What the policy would decide for each requested key, as if the app were installed. */
    private suspend fun reviewDecisions(appUuid: Uuid, requested: RequestedPermissions): Map<String, PermissionDecision> {
        val existing = dao.getByAppUuid(appUuid)
        val rows = existing + (requested.all - existing.map { it.permission }.toSet())
            .map { LockerAppPermission(appUuid, it, granted = null, requestedAtMs = 0) }
        val subject = requested.subject(appUuid)
        val pluginDefined = pluginDefinitionsFor(rows, *requested.all.toTypedArray())
        return requested.all
            .filterNot { isUnneededInvokeAction(it, pluginDefined) }
            .associateWith { decidePermission(it, subject, rows, watchConfig.value, pluginDefined) }
    }

    /** Only asked of callers while the plugin can exfiltrate (see `ActionDispatcher`). */
    private suspend fun isUnneededInvokeAction(key: String, pluginDefined: Map<String, PluginDefinedPermission>): Boolean {
        val plugin = pluginDefined[key]?.pluginUuid ?: return false
        return key == invokeActionKey(plugin) && !canExfiltrate(plugin)
    }

    /** [appUuid]'s permissions, or every installed app's if null. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun statuses(appUuid: Uuid?): Flow<List<AppPermissionStatus>> =
        combine(appUuid?.let(dao::flowByAppUuid) ?: dao.allFlow(), watchConfig.flow, installed.pluginPermissions(), ::Triple)
            .flatMapLatest { (rows, config, defined) ->
                installed.subjectsOf(rows.map { it.appUuid }.toSet() + listOfNotNull(appUuid)).map { subjects ->
                    rows.groupBy { it.appUuid }
                        .filterKeys { appUuid != null || it in subjects }
                        .flatMap { (app, appRows) -> permissionStatuses(subjects[app], appRows, config.watchConfig, defined) }
                }
            }

    @OptIn(ExperimentalCoroutinesApi::class)
    private val waiting: Flow<List<LockerAppPermission>> by lazy {
        combine(dao.allFlow(), watchConfig.flow, installed.pluginPermissions(), ::Triple)
            .flatMapLatest { (rows, config, defined) ->
                installed.subjectsOf(rows.map { it.appUuid }.toSet())
                    .map { subjects -> waitingRows(rows, subjects, config.watchConfig, defined) }
            }
            .shareIn(scope, SharingStarted.WhileSubscribed(), replay = 1)
    }

    internal fun pendingPermissionRequests(): Flow<List<LockerAppPermission>> = waiting

    override fun activePermissionRequests(): Flow<List<LockerAppPermission>> =
        combine(waiting, runningApps.running) { pending, running ->
            pending.filter { it.appUuid in running && it.askedAtMs != null }
        }

    override val appsWithPendingPermissionRequests: StateFlow<Set<Uuid>> by lazy {
        waiting
            .map { pending -> pending.map { it.appUuid }.toSet() }
            .stateIn(scope, SharingStarted.WhileSubscribed(), emptySet())
    }

    override suspend fun setPermissionDecisions(appUuid: Uuid, decisions: Map<String, Boolean>): Unit =
        setDecisions(appUuid, decisions)

    override suspend fun markPermissionRequestsSeen(appUuid: Uuid, permissions: Collection<String>): Unit =
        dao.markSeen(appUuid, permissions.toList(), clock.now().toEpochMilliseconds())

    override fun pluginPermissions(): Flow<Map<String, PluginDefinedPermission>> = installed.pluginPermissions()

    override fun permissionDecisions(): Flow<List<LockerAppPermission>> =
        dao.allFlow().map { rows -> rows.filter { it.granted != null } }

    /** Takes each of [decisions] that is newer than the one held for [appUuid], e.g. from another device. */
    suspend fun mergePermissionDecisions(appUuid: Uuid, decisions: Map<String, PermissionDecisionRecord>) {
        val existing = dao.getByAppUuid(appUuid).associateBy { it.permission }
        val newer = decisions.filter { (key, record) ->
            val held = existing[key]
            held?.granted == null || (held.decidedAtMs ?: 0) < record.decidedAtMs
        }
        if (newer.isEmpty()) return
        dao.insertOrReplaceAll(newer.map { (key, record) ->
            val held = existing[key]
            val declaredBy = existing.declaringRow(key)
            LockerAppPermission(
                appUuid = appUuid,
                permission = key,
                granted = record.granted,
                requestedAtMs = held?.requestedAtMs ?: record.decidedAtMs,
                decidedAtMs = record.decidedAtMs,
                lastUsedAtMs = held?.lastUsedAtMs,
                seenAtMs = held?.seenAtMs ?: record.decidedAtMs,
                askedAtMs = held?.askedAtMs,
                reason = declaredBy?.reason,
                required = declaredBy?.required,
            )
        })
    }

    suspend fun canExfiltrate(appUuid: Uuid): Boolean {
        val subject = subjectOf(appUuid) ?: return false
        val config = watchConfig.value
        val rows = dao.getByAppUuid(appUuid).filterNot { config.disables(it.permission) }
        return isExfiltrating(subject, rows, pluginDefinitionsFor(rows))
    }

    private suspend fun pluginDefinitionsFor(
        rows: List<LockerAppPermission>,
        vararg keys: String,
    ): Map<String, PluginDefinedPermission> =
        if ((rows.map { it.permission } + keys).all { PermissionRegistry[permissionOf(it)] != null }) {
            emptyMap()
        } else {
            installed.pluginPermissions().first()
        }

    /** Throttled: called on every request. */
    private suspend fun markUsed(row: LockerAppPermission) {
        val now = clock.now().toEpochMilliseconds()
        if (row.lastUsedAtMs != null && now - row.lastUsedAtMs < USED_RESOLUTION.inWholeMilliseconds) return
        dao.markUsed(row.appUuid, row.permission, now)
    }

    companion object {
        val ANSWER_TIMEOUT: Duration = 10.seconds
        private val USED_RESOLUTION = 1.minutes
    }
}

internal fun refusalMessage(appName: String, refused: Map<String, PermissionDecision>): String {
    val (pending, denied) = refused.keys.sorted().partition { refused[it] == PermissionDecision.NeedsApproval }
    return listOfNotNull(
        denied.takeIf { it.isNotEmpty() }?.let { "$appName was not allowed ${it.joinToString()}" },
        pending.takeIf { it.isNotEmpty() }?.let { "$appName is waiting for approval of ${it.joinToString()}" },
    ).joinToString("; ")
}

private val LEGACY_NETWORK = setOf(PluginPermissions.INTERNET, PluginPermissions.LOCAL_NETWORK)

private val WATCH_ENFORCED = setOf(PluginPermissions.WATCH_MICROPHONE, PluginPermissions.HEALTH, PluginPermissions.BLUETOOTH)

/** As `Pebble.permissions.query` reports it, after the browser's PermissionState. */
internal fun PermissionDecision.queryState(): String = when (this) {
    PermissionDecision.Granted -> "granted"
    PermissionDecision.Denied -> "denied"
    PermissionDecision.NeedsApproval -> "prompt"
}

internal fun permissionStatuses(
    subject: PermissionSubject?,
    rows: List<LockerAppPermission>,
    config: WatchConfig,
    pluginDefined: Map<String, PluginDefinedPermission>,
): List<AppPermissionStatus> = rows.filterNot { config.disables(it.permission) }.mapNotNull { row ->
    val status = when {
        rows.deniesBareFilePermissionOf(row.permission) -> PermissionStatus.Denied
        row.granted == true -> PermissionStatus.Granted
        row.granted == false -> PermissionStatus.Denied
        subject == null -> return@mapNotNull null
        else -> when (decidePermission(row.permission, subject, rows, config, pluginDefined)) {
            PermissionDecision.Granted -> PermissionStatus.AllowedAutomatically
            PermissionDecision.NeedsApproval -> PermissionStatus.Waiting
            PermissionDecision.Denied -> return@mapNotNull null
        }
    }
    AppPermissionStatus(
        row.appUuid,
        row.permission,
        status,
        row.lastUsedAtMs,
        reason = row.reason,
        required = row.required,
        askedAtMs = row.askedAtMs,
    )
}

/** The row holding [key]'s declaration: its own, else (for a picked file) its bare permission's. */
private fun Map<String, LockerAppPermission>.declaringRow(key: String): LockerAppPermission? =
    get(key)?.takeIf { it.reason != null || it.required != null } ?: get(permissionOf(key))

internal fun waitingRows(
    rows: List<LockerAppPermission>,
    subjects: Map<Uuid, PermissionSubject>,
    config: WatchConfig,
    pluginDefined: Map<String, PluginDefinedPermission>,
): List<LockerAppPermission> = rows.groupBy { it.appUuid }
    .flatMap { (appUuid, appRows) ->
        val subject = subjects[appUuid] ?: return@flatMap emptyList()
        appRows.filter {
            it.granted == null &&
                decidePermission(it.permission, subject, appRows, config, pluginDefined) == PermissionDecision.NeedsApproval
        }
    }
    .sortedBy { it.requestedAtMs }

internal fun decidePermission(
    permission: String,
    subject: PermissionSubject,
    rows: List<LockerAppPermission>,
    config: WatchConfig,
    pluginDefined: Map<String, PluginDefinedPermission>,
): PermissionDecision {
    if (config.disables(permission)) return PermissionDecision.Denied
    val rows = rows.filterNot { config.disables(it.permission) }
    val decision = decideAsking(permission, subject, rows, config, pluginDefined)
    return if (
        decision == PermissionDecision.NeedsApproval &&
        config.permissionPolicy == PermissionPolicy.NeverAsk &&
        permissionKind(permission, pluginDefined) != PermissionKind.Dangerous
    ) {
        PermissionDecision.Granted
    } else {
        decision
    }
}

private fun decideAsking(
    permission: String,
    subject: PermissionSubject,
    rows: List<LockerAppPermission>,
    config: WatchConfig,
    pluginDefined: Map<String, PluginDefinedPermission>,
): PermissionDecision {
    val kind = permissionKind(permission, pluginDefined) ?: return PermissionDecision.Denied
    if (rows.deniesBareFilePermissionOf(permission)) return PermissionDecision.Denied
    rows.decisionOf(permission)?.let { return if (it) PermissionDecision.Granted else PermissionDecision.Denied }
    // A file is only ever granted by the user picking it; no policy hands one out.
    if (fileScopeOf(permission) != null) return PermissionDecision.Denied
    // An app that declares its permissions gets domain-scoped networking, never global.
    if (permission == PluginPermissions.GLOBAL_INTERNET && !subject.legacy) return PermissionDecision.Denied
    if (subject.legacy && !config.askLegacyAppsForPermissions && isLegacyImplicit(permission, subject.hasAndroidCompanion)) {
        return PermissionDecision.Granted
    }
    if (permission == PluginPermissions.HEALTH && subject.legacyForHealth && !config.askLegacyAppsForPermissions) {
        return PermissionDecision.Granted
    }
    if (kind != PermissionKind.Read) return PermissionDecision.NeedsApproval
    return when (config.permissionPolicy) {
        PermissionPolicy.AlwaysAsk, PermissionPolicy.NeverAsk -> PermissionDecision.NeedsApproval
        PermissionPolicy.AskIfExfiltrating ->
            if (isExfiltrating(subject, rows, pluginDefined)) PermissionDecision.NeedsApproval else PermissionDecision.Granted
    }
}

/** Has a companion app, or an exfiltrating permission that isn't denied. */
internal fun isExfiltrating(
    subject: PermissionSubject,
    rows: List<LockerAppPermission>,
    pluginDefined: Map<String, PluginDefinedPermission>,
): Boolean =
    subject.hasCompanionApp ||
        rows.any { permissionKind(it.permission, pluginDefined) == PermissionKind.Exfiltrating && it.granted != false }

/** While Legacy PebbleKit is switched off, it's never granted or listed. */
private fun WatchConfig.disables(permission: String) =
    permission == PluginPermissions.LEGACY_PEBBLEKIT && !enableLegacyPebbleKit

public fun permissionKind(key: String, pluginDefined: Map<String, PluginDefinedPermission>): PermissionKind? =
    PermissionRegistry[permissionOf(key)]?.kind ?: pluginDefined[key]?.kind

private fun List<LockerAppPermission>.coveringRow(key: String): LockerAppPermission? =
    coveringKeys(key).firstNotNullOfOrNull { covering -> firstOrNull { it.permission == covering } }

/**
 * The key's own decision, else a covering one. Denying `WriteFiles` only denies a `ReadFiles` the
 * app never asked for on its own: a declared, undecided `ReadFiles` stays its own choice, so the
 * user can allow reading while refusing writing.
 */
private fun List<LockerAppPermission>.decisionOf(key: String): Boolean? {
    val decision = coveringKeys(key).firstNotNullOfOrNull { covering -> firstOrNull { it.permission == covering }?.granted }
    val ownChoice = permissionOf(key) == PluginPermissions.READ_FILES && any { it.permission == key && it.granted == null }
    return if (decision == false && ownChoice) null else decision
}

/** A picked entry is only as allowed as the bare `ReadFiles` / `WriteFiles` it was picked under. */
internal fun List<LockerAppPermission>.deniesBareFilePermissionOf(key: String): Boolean =
    fileScopeOf(key) != null && decisionOf(permissionOf(key)) == false
