package coredevices.util.storage

import kotlin.test.Test
import kotlin.test.assertEquals

class AppStorageTest {
    @Test
    fun partsBeyondLimitAreFoldedIntoOthers() {
        val parts = (1..12).map { StorageUsage("p$it", it * 1024L) } + StorageUsage("empty", 0)
        val summary = formatStorageSummary(listOf(StorageUsage("cache", parts.sumOf { it.bytes }, parts)))

        assertEquals(
            listOf(
                "Storage usage:",
                "  cache: 78.0 KB",
                "    p12: 12.0 KB", "    p11: 11.0 KB", "    p10: 10.0 KB", "    p9: 9.0 KB", "    p8: 8.0 KB",
                "    p7: 7.0 KB", "    p6: 6.0 KB", "    p5: 5.0 KB", "    p4: 4.0 KB", "    p3: 3.0 KB",
                "    others (2): 3.0 KB",
                "  total: 78.0 KB",
            ),
            summary.trim().lines(),
        )
    }
}
