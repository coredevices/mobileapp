package coredevices.util.storage

import io.rebble.libpebblecommon.connection.AppContext
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSCachesDirectory
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileSize
import platform.Foundation.NSFileType
import platform.Foundation.NSFileTypeDirectory
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSUserDomainMask

actual fun AppContext.appStorageBreakdown(): List<StorageUsage> {
    val fm = NSFileManager.defaultManager
    fun systemDir(directory: ULong): String? =
        NSSearchPathForDirectoriesInDomains(directory, NSUserDomainMask, true).firstOrNull() as String?

    fun whole(label: String, path: String) = StorageUsage(label, directorySize(fm, path))
    fun split(label: String, path: String): StorageUsage {
        val parts = (fm.contentsOfDirectoryAtPath(path, null) as? List<*>).orEmpty().filterIsInstance<String>()
            .map { StorageUsage(it, directorySize(fm, "$path/$it")) }
        return StorageUsage(label, parts.sumOf { it.bytes }, parts)
    }

    return buildList {
        systemDir(NSDocumentDirectory)?.let { add(whole("Documents", it)) }
        systemDir(NSCachesDirectory)?.let { add(split("Caches", it)) }
        systemDir(NSApplicationSupportDirectory)?.let { add(whole("Application Support", it)) }
        add(split("tmp", NSTemporaryDirectory()))
    }
}

private fun directorySize(fm: NSFileManager, path: String): Long {
    if (!fm.fileExistsAtPath(path)) return 0L
    val ownAttrs = fm.attributesOfItemAtPath(path, null)
    if (ownAttrs?.get(NSFileType) != NSFileTypeDirectory) return (ownAttrs?.get(NSFileSize) as? Long) ?: 0L
    val enumerator = fm.enumeratorAtPath(path) ?: return 0L
    var total = 0L
    while (true) {
        val name = enumerator.nextObject() as? String ?: break
        val attrs = fm.attributesOfItemAtPath("$path/$name", null)
        total += (attrs?.get(NSFileSize) as? Long) ?: 0L
    }
    return total
}
