package io.rebble.libpebblecommon.database

import androidx.room.Room
import androidx.room.RoomDatabase
import co.touchlab.kermit.Logger
import io.rebble.libpebblecommon.connection.AppContext
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSURL
import platform.Foundation.NSURLIsExcludedFromBackupKey
import platform.Foundation.NSUserDomainMask

internal actual fun databasePath(ctx: AppContext): String = documentDirectory() + "/$DATABASE_FILENAME"

internal actual fun getDatabaseBuilder(ctx: AppContext): RoomDatabase.Builder<Database> {
    val dbFilePath = databasePath(ctx)
    excludeFromBackup(dbFilePath)
    return Room.databaseBuilder<Database>(
        name = dbFilePath,
    )
}

private fun excludeFromBackup(dbFilePath: String) {
    val fileManager = NSFileManager.defaultManager
    // Only a file which exists can be excluded. SQLite treats an empty one as a new database.
    if (!fileManager.fileExistsAtPath(dbFilePath)) fileManager.createFileAtPath(dbFilePath, contents = null, attributes = null)
    listOf(dbFilePath, "$dbFilePath-wal", "$dbFilePath-shm").filter { fileManager.fileExistsAtPath(it) }.forEach {
        val excluded = NSURL.fileURLWithPath(it).setResourceValue(true, forKey = NSURLIsExcludedFromBackupKey, error = null)
        if (!excluded) Logger.withTag("Database").e { "Couldn't exclude ${it.substringAfterLast('/')} from backups" }
    }
}

private fun documentDirectory(): String {
    val documentDirectory = NSFileManager.defaultManager.URLForDirectory(
        directory = NSDocumentDirectory,
        inDomain = NSUserDomainMask,
        appropriateForURL = null,
        create = false,
        error = null,
    )
    return requireNotNull(documentDirectory?.path)
}