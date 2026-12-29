package coredevices.pebble.services

import androidx.compose.ui.text.intl.Locale
import co.touchlab.kermit.Logger
import com.russhwolf.settings.Settings
import coredevices.pebble.firmware.isCoreDevice
import coredevices.util.sha256
import io.ktor.client.HttpClient
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.isSuccess
import io.ktor.utils.io.readRemaining
import io.rebble.libpebblecommon.connection.AppContext
import io.rebble.libpebblecommon.connection.ConnectedPebbleDevice
import io.rebble.libpebblecommon.connection.PebbleDevice
import io.rebble.libpebblecommon.connection.PebbleIdentifier
import io.rebble.libpebblecommon.connection.endpointmanager.FirmwareUpdater.FirmwareUpdateStatus
import io.rebble.libpebblecommon.connection.endpointmanager.InstalledLanguagePack
import io.rebble.libpebblecommon.connection.endpointmanager.LanguagePackInstallState
import io.rebble.libpebblecommon.locker.getLockerPBWCacheDirectory
import io.rebble.libpebblecommon.metadata.WatchHardwarePlatform
import io.rebble.libpebblecommon.packets.ProtocolCapsFlag
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.IO
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readByteArray
import kotlinx.serialization.json.Json
import coreapp.pebble.generated.resources.Res
import coreapp.pebble.generated.resources.langpack_group_community
import coreapp.pebble.generated.resources.langpack_group_font_packs
import coreapp.pebble.generated.resources.langpack_group_translations
import org.jetbrains.compose.resources.StringResource

class LanguagePackRepository(
    private val json: Json,
    private val httpClient: HttpClient,
    private val settings: Settings,
    private val appContext: AppContext,
) {
    private val logger = Logger.withTag("LanguagePackRepository")

    private val manifestJson = Json(json) { ignoreUnknownKeys = true }
    private val _manifest = MutableStateFlow<LanguageManifest?>(null)
    /** Null until [init] has loaded a persisted manifest, or one has been fetched. */
    internal val manifest: StateFlow<LanguageManifest?> = _manifest.asStateFlow()
    private val publishedPacks get() = manifest.value?.languages.orEmpty()
    private val legacyPacks get() = manifest.value?.legacyLanguages.orEmpty().map { it.asLanguagePack() }

    /** Loads the persisted manifest, fetching one if none has been persisted yet. */
    suspend fun init() {
        val persisted = withContext(Dispatchers.IO) {
            settings.getStringOrNull(MANIFEST_CACHE_KEY)?.let {
                runCatching { decodeLanguageManifest(manifestJson, it) }.getOrNull()
            }
        }
        _manifest.compareAndSet(null, persisted)
        if (manifest.value == null) syncManifest()
    }

    /** Returns false if the manifest couldn't be fetched; the persisted one is kept. */
    suspend fun syncManifest(): Boolean = withContext(Dispatchers.IO) {
        try {
            val text = withTimeoutOrNull(10.seconds) {
                downloadBytes(LANGUAGE_MANIFEST_URL, 1_048_576).decodeToString()
            }
            if (text == null) {
                logger.w { "Timed out fetching language manifest" }
                return@withContext false
            }
            val fetched = decodeLanguageManifest(manifestJson, text)
            settings.putString(MANIFEST_CACHE_KEY, text)
            _manifest.value = fetched
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.w(e) { "Failed to fetch language manifest" }
            false
        }
    }

    internal fun languagePacksForWatch(manifest: LanguageManifest, watch: ConnectedPebbleDevice) =
        selectLanguagePacks(manifest.legacyLanguages.map { it.asLanguagePack() }, manifest.languages,
            watch.watchInfo.platform, Locale.current.toLanguageTag())

    private val autoUpdateLock = Mutex()
    private val autoUpdateAttempts = mutableSetOf<String>()

    /** Checks each watch once per connection. */
    suspend fun autoUpdate(watches: Flow<List<PebbleDevice>>): Unit = coroutineScope {
        val jobs = mutableMapOf<PebbleIdentifier, Job>()
        watches.collect { devices ->
            val connected = devices.filterIsInstance<ConnectedPebbleDevice>().associateBy { it.identifier }
            (jobs.keys - connected.keys).forEach { jobs.remove(it)?.cancel() }
            connected.values.filter { it.identifier !in jobs }.forEach { watch ->
                jobs[watch.identifier] = launch {
                    // Lets a firmware update start first: they can't share PutBytes.
                    delay(3.minutes)
                    val current = watches.first().firstOrNull { it.identifier == watch.identifier }
                    if (current is ConnectedPebbleDevice) autoUpdate(current, watches)
                }
            }
        }
    }

    private suspend fun autoUpdate(watch: ConnectedPebbleDevice, watches: Flow<List<PebbleDevice>>) {
        if (watch.firmwareUpdateState !is FirmwareUpdateStatus.NotInProgress) return
        val manifest = manifest.filterNotNull().first()
        val available = languagePacksForWatch(manifest, watch)
        // Once per pack per process, so a version mismatch between manifest and pack can't reinstall on every connection.
        fun updateFor(locale: String, version: Int) = languagePackUpdate(available, manifest.legacyLanguages, locale, version)
            ?.takeIf { autoUpdateAttempts.add("${watch.identifier.asString}:${it.id}") }
        try {
            autoUpdateLock.withLock {
                if (ProtocolCapsFlag.SupportsMultipleLanguagePacks !in watch.watchInfo.capabilities) {
                    val installed = watch.installedLanguagePack ?: return
                    val update = updateFor(installed.isoLocal, installed.version) ?: return
                    logger.i { "Auto-updating ${installed.isoLocal} v${installed.version} to v${update.version}" }
                    watch.installLanguagePack(prepareDownload(update), update.displayName())
                    return
                }
                for (pack in watch.listLanguagePacks().filter { it.hasTranslation }) {
                    val update = updateFor(pack.locale, pack.version) ?: continue
                    logger.i { "Auto-updating ${pack.locale} v${pack.version} to v${update.version}" }
                    val path = prepareDownload(update)
                    // The watch adds a same-locale pack to a new slot.
                    if (!watch.removeLanguagePack(pack)) {
                        logger.w { "Couldn't remove ${pack.locale} to update it" }
                        continue
                    }
                    watch.installLanguagePack(path, update.displayName(), activate = pack.isActive)
                    val stillConnected = withTimeoutOrNull(5.minutes) {
                        watches.map { devices ->
                            devices.firstOrNull { it.identifier == watch.identifier } as? ConnectedPebbleDevice
                        }.dropWhile { it?.languagePackInstallState is LanguagePackInstallState.Idle }
                            .first { it == null || it.languagePackInstallState is LanguagePackInstallState.Idle }
                    }
                    if (stillConnected == null) return
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.w(e) { "Language pack auto-update failed" }
        }
    }

    suspend fun prepareDownload(pack: LanguagePack): Path = withContext(Dispatchers.IO) {
        withTimeout(30.seconds) {
            val bytes = downloadBytes(pack.file, pack.size)
            pack.verify(bytes)
            val directory = getLockerPBWCacheDirectory(appContext)
            SystemFileSystem.createDirectories(directory)
            val path = Path(directory, "language.pbl")
            SystemFileSystem.sink(path).buffered().use { it.write(bytes) }
            path
        }
    }

    private suspend fun downloadBytes(url: String, maxSize: Long): ByteArray =
        httpClient.prepareGet(url).execute { response ->
            check(response.status.isSuccess()) { "Language download failed" }
            val bytes = response.bodyAsChannel().readRemaining(maxSize + 1).readByteArray()
            require(bytes.size.toLong() <= maxSize) { "Language download exceeds expected size" }
            bytes
        }

    /**
     * Friendly display name for a language pack read back from the watch, which only reports the
     * raw ISO locale + version.
     */
    fun displayNameForInstalled(installed: InstalledLanguagePack): String {
        // The watch reports no source identifier, so never infer update status from its version.
        val locale = canonicalLocale(installed.isoLocal)
        val legacy = legacyPacks.filter { canonicalLocale(it.isoLocal) == locale }
        val pack = publishedPacks.firstOrNull { canonicalLocale(it.locale) == locale }?.asLanguagePack()
            ?: legacy.firstOrNull { it.version == installed.version }
            ?: legacy.firstOrNull()
        return pack?.let { "${it.localName} (${it.name}) v${installed.version}" }
            ?: "${installed.isoLocal} (v${installed.version})"
    }
}

/**
 * Only to a published pack, which replaces a known legacy pack even with a lower version.
 * Any other higher version is a custom pack.
 */
internal fun languagePackUpdate(
    available: List<LanguagePack>,
    legacy: List<LegacyLanguagePack>,
    locale: String,
    version: Int,
): LanguagePack? {
    val canonical = canonicalLocale(locale)
    val update = available.firstOrNull { canonicalLocale(it.isoLocal) == canonical }
        ?.takeIf { it.published != null && it.version != version } ?: return null
    val isLegacy = legacy.any { canonicalLocale(it.locale) == canonical && it.version == version }
    return update.takeIf { version < it.version || isLegacy }
}

internal fun WatchHardwarePlatform.languagePackPlatform(): WatchHardwarePlatform = when {
    isCoreDevice() -> WatchHardwarePlatform.PEBBLE_SILK
    else -> this
}

data class LanguagePack(
    val isoLocal: String,
    val file: String,
    val hardware: String?,
    val localName: String,
    val name: String,
    val version: Int,
    val id: String,
    val sha256: String,
    val size: Long,
    val published: PublishedLanguagePack? = null,
) {
    internal fun verify(bytes: ByteArray) {
        require(bytes.size.toLong() == size && sha256(bytes).toHexString() == sha256) {
            "Language pack verification failed. Please try again."
        }
    }
}

fun LanguagePack.description(): String = when {
    isEnglishFontPack(isoLocal) -> "English with additional fonts"
    published != null -> published.completionLabel()
    else -> "From the Rebble archive"
}

enum class LanguagePackGroup(val title: StringResource) {
    Translations(Res.string.langpack_group_translations),
    FontPacks(Res.string.langpack_group_font_packs),
    Community(Res.string.langpack_group_community),
}

/** Built-in English makes the archived en_US pack redundant. */
internal fun groupLanguagePacks(packs: List<LanguagePack>): List<Pair<LanguagePackGroup, List<LanguagePack>>> {
    val grouped = packs.filter { canonicalLocale(it.isoLocal) != "en_us" }.groupBy {
        when {
            isEnglishFontPack(it.isoLocal) -> LanguagePackGroup.FontPacks
            it.published != null -> LanguagePackGroup.Translations
            else -> LanguagePackGroup.Community
        }
    }
    return LanguagePackGroup.entries.mapNotNull { group -> grouped[group]?.let { group to it } }
}

fun LanguagePack.canContribute() = published != null && !isEnglishFontPack(isoLocal)

fun LanguagePack.displayName() = published?.let {
    "$localName ($name) · ${it.updatedAt.take(10)}"
} ?: "$localName ($name) v$version"
