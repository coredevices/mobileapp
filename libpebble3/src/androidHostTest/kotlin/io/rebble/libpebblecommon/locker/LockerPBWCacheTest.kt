package io.rebble.libpebblecommon.locker

import android.content.ContextWrapper
import io.rebble.libpebblecommon.connection.AppContext
import io.rebble.libpebblecommon.database.dao.LockerEntryRealDao
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid
import kotlinx.coroutines.runBlocking

class LockerPBWCacheTest {
    private class TestContext(private val root: File) : ContextWrapper(null) {
        override fun getFilesDir() = File(root, "files").apply { mkdirs() }
        override fun getCacheDir() = File(root, "cache").apply { mkdirs() }
    }

    private class TestCache(context: AppContext) : LockerPBWCache(context) {
        override suspend fun handleCacheMiss(appId: Uuid, version: String, locker: Locker) = null
    }

    private fun racePbwDeletes(second: suspend (TestCache, List<LockerEntryRealDao.DbAppBasicProperties>) -> Unit) {
        val pool = Executors.newFixedThreadPool(2)
        try {
            repeat(30) {
                val root = Files.createTempDirectory("pbw").toFile()
                try {
                    val cache = TestCache(AppContext(TestContext(root)))
                    val pbwDir = File(root, "files/pbw")
                    val entries = (1..300).map { n ->
                        val id = Uuid.fromLongs(n.toLong(), n.toLong())
                        File(pbwDir, "${id}_1.0.pbw").writeBytes(ByteArray(16))
                        File(pbwDir, "pkjs").apply { mkdirs() }.resolve("$id.js").writeBytes(ByteArray(16))
                        LockerEntryRealDao.DbAppBasicProperties(id, "t", "watchface", "d", n, true, null, false, false)
                    }
                    val barrier = CyclicBarrier(2)
                    listOf<suspend () -> Unit>(
                        { cache.cleanupCache(entries, storageLimitBytes = 0) },
                        { second(cache, entries) },
                    ).map { job ->
                        pool.submit { barrier.await(); runBlocking { job() } }
                    }.forEach { it.get(30, TimeUnit.SECONDS) }
                    assertEquals(0, pbwDir.listFiles { f -> f.isFile }!!.size)
                } finally {
                    root.deleteRecursively()
                }
            }
        } finally {
            pool.shutdown()
        }
    }

    @Test
    fun `concurrent cleanups don't delete the same file twice`() =
        racePbwDeletes { cache, entries -> cache.cleanupCache(entries, storageLimitBytes = 0) }

    @Test
    fun `deleteApp during a cleanup doesn't delete the same file twice`() =
        racePbwDeletes { cache, entries -> entries.forEach { cache.deleteApp(it.id) } }

    @Test
    fun `clearPKJSFileForApp during a cleanup doesn't delete the same file twice`() =
        racePbwDeletes { cache, entries -> entries.forEach { cache.clearPKJSFileForApp(it.id) } }
}
