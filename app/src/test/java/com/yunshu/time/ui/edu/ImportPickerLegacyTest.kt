package com.yunshu.time.ui.edu

import com.yunshu.time.edu.legacy.LegacyAdapterSource
import com.yunshu.time.edu.legacy.LegacyCatalogueOrigin
import com.yunshu.time.edu.legacy.LegacyCatalogueSnapshot
import com.yunshu.time.edu.legacy.LegacyProtocol
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImportPickerLegacyTest {
    private fun asset(path: String): File {
        val inModule = File("src/main/assets/$path")
        return if (inModule.isFile) inModule else File("app/src/main/assets/$path")
    }

    @Test
    fun bundledLegacyAdaptersJoinTheirMatchingTabsWithHonestAvailability() {
        val primary = LegacyProtocol.parseIndex(asset("edu_shiguang/school_index.json").readText())
        val secondary = LegacyProtocol.parseIndex(asset("edu_ai_dock/school_index.json").readText())
        val merged = LegacyProtocol.merge(primary, secondary)
        val snapshot = LegacyCatalogueSnapshot(index = merged, origin = LegacyCatalogueOrigin.BUNDLED)
        // Plain test key: production uses the ICU pinyin ordering in this file's
        // default argument. The tab/category mapping does not depend on it.
        val sortKey: (String) -> String = { it.lowercase() }

        val schools = legacyPickerEntries(snapshot, ImportPickerTab.SCHOOLS, sortKey)
        val tools = legacyPickerEntries(snapshot, ImportPickerTab.TOOLS, sortKey)
        val rows = schools + tools

        assertEquals(367, merged.schools.size)
        assertEquals(403, schools.size)
        assertEquals(8, tools.size)
        assertEquals(411, rows.size)
        assertEquals(411, rows.map { it.key }.toSet().size)
        assertTrue(schools.all { it.adapter.category != 1 })
        assertTrue(schools.all { it.available })
        assertTrue(tools.all { it.adapter.category == 1 })
        assertTrue(rows.any { it.adapter.source == LegacyAdapterSource.SHIGUANG && it.badge == "拾光主库" })
        assertTrue(rows.any { it.adapter.source == LegacyAdapterSource.AI_DOCK && it.badge == "AI 旧版" })

        val wakeUp = tools.first { it.adapter.adapterId == "WakeUp" }
        assertEquals("通用工具与服务", wakeUp.school.name)
        assertEquals("拾光主库", wakeUp.badge)
        assertTrue(wakeUp.available)
        assertTrue(wakeUp.searchText.contains("wakeup"))
        assertTrue(wakeUp.searchText.contains("分享口令"))

        val componentDemo = tools.first { it.adapter.adapterId == "GENERAL_TOOL_01" }
        assertTrue(componentDemo.subtitle.startsWith("通用工具与服务 · "))
        assertFalse(componentDemo.available)
        assertEquals("未绑定入口", componentDemo.badge)

        val missingCodeDemo = tools.first { it.adapter.adapterId == "GENERAL_TOOL_02" }
        assertFalse(missingCodeDemo.available)
        assertEquals("缺少脚本", missingCodeDemo.badge)

        val unavailable = rows.filterNot { it.available }
        assertEquals(6, unavailable.size)
        assertTrue(unavailable.all { it.adapter.category == 1 })
    }

    @Test
    fun legacyEntriesCarrySearchFieldsAndAreEmptyWhenTheCatalogueIsUnavailable() {
        val primary = LegacyProtocol.parseIndex(asset("edu_shiguang/school_index.json").readText())
        val tournament = primary.schools.first { school -> school.adapters.any { it.category != 1 } }
        val adapter = tournament.adapters.first { it.category != 1 }
        val snapshot = LegacyCatalogueSnapshot(
            index = primary.copy(schools = listOf(tournament.copy(adapters = listOf(adapter)))),
            origin = LegacyCatalogueOrigin.BUNDLED,
        )

        val row = legacyPickerEntries(snapshot, ImportPickerTab.SCHOOLS) { it }.single()

        assertEquals(adapter.adapterName, row.name)
        assertEquals(tournament.name, row.selection.school.name)
        assertEquals(adapter, row.selection.adapter)
        assertTrue(row.searchText.contains(tournament.name.lowercase()))
        assertTrue(row.searchText.contains(adapter.adapterId.lowercase()))
        assertTrue(row.searchText.contains(adapter.maintainer.lowercase()))
        assertTrue(legacyPickerEntries(null, ImportPickerTab.SCHOOLS) { it }.isEmpty())
        assertTrue(legacyPickerEntries(null, ImportPickerTab.TOOLS) { it }.isEmpty())
    }
}
