package com.yunshu.time.data.model

import com.yunshu.time.data.remote.AppEnvironment
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppConfigPolicyTest {
    @Test
    fun remoteConfigOnlyAcceptsPublicNoticesAndReleaseFields() {
        val payload = Json.parseToJsonElement(
            """
            {
              "name":"晚风课表",
              "description":"本机管理课程",
              "logo":"https://untrusted.example/logo.png",
              "website":"https://untrusted.example/",
              "mail":"owner@untrusted.example",
              "aboutSocialLinks":{"x":{"show":"1","url":"https://untrusted.example/"}},
              "aboutPartners":[{"name":"外部服务","url":"https://untrusted.example/"}],
              "integrations":{"sms":{"enabled":"1"}},
              "aboutRecordNumber":"备案号","aboutRecordNumberShow":"1",
              "version":"2.0","versionCode":2000,"versionIntro":"修复说明",
              "androidUrl":"https://downloads.example/app.apk"
            }
            """.trimIndent()
        ).jsonObject

        val config = AppConfig.fromRemote(payload)

        assertEquals(AppEnvironment.WEBSITE, config.website)
        assertTrue(config.logo.isEmpty())
        assertTrue(config.mail.isEmpty())
        assertTrue(config.links.isEmpty())
        assertTrue(config.partners.isEmpty())
        assertTrue(!config.integrations.sms && !config.integrations.mail)
        assertEquals(listOf("备案号"), config.notices)
        assertEquals("2.0", config.release?.version)
        assertEquals(2000, config.release?.versionCode)
        assertEquals("https://downloads.example/app.apk", config.release?.downloadUrl)
    }
}
