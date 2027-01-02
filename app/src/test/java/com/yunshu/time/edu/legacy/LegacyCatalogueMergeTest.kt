package com.yunshu.time.edu.legacy

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

class LegacyCatalogueMergeTest {
    private fun asset(path: String): File {
        val inModule = File("src/main/assets/$path")
        return if (inModule.isFile) inModule else File("app/src/main/assets/$path")
    }

    @Test
    fun mergeMatchesByIdOrExactNameAndKeepsPrimaryAdaptersAuthoritative() {
        val primary = LegacyProtocol.parseIndex(
            """
            {
              "protocol_version": 2,
              "version_id": "PRIMARY",
              "schools": [
                {
                  "id": "P_B", "name": "乙大学",
                  "adapters": [
                    {
                      "adapter_id": "P_B_1", "adapter_name": "乙校主库适配",
                      "import_url": "https://jw-b.example.edu.cn/primary",
                      "category": 2, "asset_js_path": "resources/PB/primary.js"
                    }
                  ]
                },
                {
                  "id": "P_A", "name": "甲大学",
                  "adapters": [
                    {
                      "adapter_id": "SHARED", "adapter_name": "主库脚本",
                      "import_url": "https://jw-a.example.edu.cn/primary",
                      "category": 2, "asset_js_path": "resources/PA/shared.js"
                    },
                    {
                      "adapter_id": "P_A_1", "adapter_name": "甲校主库适配",
                      "import_url": "https://jw-a.example.edu.cn/other",
                      "category": 2, "asset_js_path": "resources/PA/other.js"
                    }
                  ]
                }
              ]
            }
            """.trimIndent()
        )
        val secondary = LegacyProtocol.parseIndex(
            """
            {
              "protocol_version": 1,
              "version_id": "OLD",
              "schools": [
                {
                  "id": "P_B", "name": "乙大学旧名已变更",
                  "adapters": [
                    {
                      "adapter_id": "P_B_1", "adapter_name": "旧库重复的乙校脚本",
                      "import_url": "https://old-b.example.edu.cn/duplicate",
                      "category": 1, "asset_js_path": "resources/OLD/b-duplicate.js"
                    },
                    {
                      "adapter_id": "O_ID", "adapter_name": "仅按 ID 命中的旧适配",
                      "import_url": "https://old-b.example.edu.cn/id-match",
                      "category": 1, "asset_js_path": "resources/OLD/id.js"
                    }
                  ]
                },
                {
                  "id": "OLD_NAME_A", "name": "甲大学",
                  "adapters": [
                    {
                      "adapter_id": "SHARED", "adapter_name": "旧库冲突脚本",
                      "import_url": "https://old-a.example.edu.cn/shared",
                      "category": 1, "asset_js_path": "resources/OLD/shared.js"
                    },
                    {
                      "adapter_id": "O_NAME_A", "adapter_name": "仅按校名命中的旧适配",
                      "import_url": "https://old-a.example.edu.cn/name-match",
                      "category": 1, "asset_js_path": "resources/OLD/a.js"
                    }
                  ]
                },
                {
                  "id": "OLD_NAME_B", "name": "乙大学",
                  "adapters": [
                    {
                      "adapter_id": "O_NAME_B", "adapter_name": "按校名补充的旧适配",
                      "import_url": "https://old-b.example.edu.cn/name-match",
                      "category": 1, "asset_js_path": "resources/OLD/b.js"
                    }
                  ]
                },
                {
                  "id": "OLD_NEW", "name": "乙大学继续教育学院",
                  "adapters": [
                    {
                      "adapter_id": "O_NEW", "adapter_name": "真正新增的旧适配",
                      "import_url": "https://old-new.example.edu.cn/unique",
                      "category": 1, "asset_js_path": "resources/OLD/new.js"
                    }
                  ]
                },
                {
                  "id": "OLD_DUP_ONLY", "name": "丁职业学院",
                  "adapters": [
                    {
                      "adapter_id": "P_A_1", "adapter_name": "没有新增适配的旧学校",
                      "import_url": "https://old-d.example.edu.cn/only-duplicate",
                      "category": 1, "asset_js_path": "resources/OLD/d.js"
                    }
                  ]
                }
              ]
            }
            """.trimIndent()
        )

        val merged = LegacyProtocol.merge(primary, secondary)

        assertEquals("PRIMARY+OLD", merged.versionId)
        assertEquals(2, merged.protocolVersion)
        assertEquals(listOf("P_B", "P_A", "OLD_NEW"), merged.schools.map { it.id })
        assertEquals(listOf("P_B_1", "O_ID", "O_NAME_B"), merged.schools[0].adapters.map { it.adapterId })
        assertEquals(listOf("SHARED", "P_A_1", "O_NAME_A"), merged.schools[1].adapters.map { it.adapterId })
        assertEquals(listOf("O_NEW"), merged.schools[2].adapters.map { it.adapterId })

        val shared = merged.schools[1].adapters.first { it.adapterId == "SHARED" }
        assertEquals("主库脚本", shared.adapterName)
        assertEquals("https://jw-a.example.edu.cn/primary", shared.importUrl)
        assertEquals(LegacyAdapterSource.SHIGUANG, shared.source)
        assertEquals(LegacyAdapterSource.AI_DOCK, merged.schools[0].adapters.first { it.adapterId == "O_ID" }.source)

        val adapterIds = merged.schools.flatMap { it.adapters }.map { it.adapterId }
        assertEquals(adapterIds.size, adapterIds.toSet().size)
        assertEquals(7, adapterIds.size)
        assertEquals(listOf("P_B_1"), primary.schools[0].adapters.map { it.adapterId })
    }

    @Test
    fun bundledCataloguesMergeTo367SchoolsAnd411GloballyUniqueAdapters() {
        val primary = LegacyProtocol.parseIndex(asset("edu_shiguang/school_index.json").readText())
        val secondary = LegacyProtocol.parseIndex(asset("edu_ai_dock/school_index.json").readText())

        val merged = LegacyProtocol.merge(primary, secondary)
        val adapters = merged.schools.flatMap { it.adapters }

        assertEquals(367, merged.schools.size)
        assertEquals(411, adapters.size)
        assertEquals(411, adapters.map { it.adapterId }.toSet().size)
    }
}
