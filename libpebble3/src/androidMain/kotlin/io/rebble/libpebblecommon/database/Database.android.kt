package io.rebble.libpebblecommon.database

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase
import io.rebble.libpebblecommon.connection.AppContext

internal actual fun databasePath(ctx: AppContext): String =
    ctx.context.applicationContext.getDatabasePath(DATABASE_FILENAME).absolutePath

internal actual fun getDatabaseBuilder(ctx: AppContext): RoomDatabase.Builder<Database> {
    return Room.databaseBuilder<Database>(
        context = ctx.context.applicationContext,
        name = databasePath(ctx)
    )
}