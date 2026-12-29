package io.rebble.libpebblecommon.database

import android.content.Context
import android.content.ContextWrapper
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.Dispatchers

private class TestContext : ContextWrapper(null) {
    override fun getApplicationContext(): Context = this
    override fun getSystemService(name: String): Any? = null
}

/** A real SQLite database. */
internal fun inMemoryDatabase(): Database = Room.inMemoryDatabaseBuilder(TestContext(), Database::class.java)
    .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
    .setDriver(BundledSQLiteDriver())
    .setQueryCoroutineContext(Dispatchers.IO)
    .build()
