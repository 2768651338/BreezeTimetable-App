package com.yunshu.time.edu.campus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Guards the actual files packaged in the APK, not hand-written parser fixtures. */
class CampusPackBundledAssetsTest {
    private val bundledRoot: File = listOf(
        File("src/main/assets/edu_ai_dock_campus"),
        File("app/src/main/assets/edu_ai_dock_campus"),
    ).first { it.isDirectory }

    @Test
    fun catalogueAndEveryListedPackAreBundledWithMetadata() {
        val catalogue = CampusPackParser.parseCatalogue(
            File(bundledRoot, "index.json").readText(Charsets.UTF_8),
        )
        assertEquals(CampusPackParser.PROTOCOL_VERSION, catalogue.protocolVersion)
        assertEquals(19, catalogue.packs.size)
        assertEquals(10, catalogue.packs.count { it.category == "school" })
        assertEquals(9, catalogue.packs.count { it.category == "tool" })
        assertEquals(19, catalogue.packs.map { it.id }.toSet().size)
        catalogue.packs.forEach { summary ->
            val file = File(bundledRoot, summary.path)
            assertTrue("${summary.id} must be packaged", file.isFile)
            assertTrue("${summary.id} must have a nonblank name", summary.name.resolve().isNotBlank())
            assertTrue("${summary.id} must carry its version", summary.version.isNotBlank())
            assertTrue("${summary.id} asset is empty", file.length() > 2)
            assertTrue(
                "${summary.id} asset is not a JSON object",
                file.bufferedReader(Charsets.UTF_8).use { it.readLine() }.trimStart().startsWith("{"),
            )
        }
    }
}
