package com.yunshu.time.edu.campus

import java.net.SocketTimeoutException
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class CampusPackEndpointPolicyTest {
    @Test
    fun defaultsUseUpstreamGiteeMirrorBeforeGithubFallback() {
        val endpoints = CampusPackRepository.DEFAULT_CATALOGUE_URLS
        assertEquals(
            listOf(
                "https://gitee.com/com_haooz_account/edu-ai-dock/raw/main/campus-packs/index.json",
                "https://raw.githubusercontent.com/HaoZai000/edu-ai-dock/main/campus-packs/index.json",
            ),
            endpoints,
        )
        assertTrue(endpoints.all { CampusPackUrlPolicy.validateStructural(it) != null })
        assertTrue(CampusPackEndpointPolicy.endpoints(endpoints + endpoints[1]) == endpoints)
    }

    @Test
    fun lastWorkingSourceIsPreferredWithoutDroppingFallback() {
        val endpoints = CampusPackRepository.DEFAULT_CATALOGUE_URLS
        val github = CampusPackRepository.DEFAULT_CATALOGUE_URL
        assertEquals(listOf(github, endpoints[0]), CampusPackEndpointPolicy.ordered(endpoints, github))
        assertEquals(endpoints, CampusPackEndpointPolicy.ordered(endpoints, "https://other.example/index.json"))
        assertEquals(endpoints, CampusPackEndpointPolicy.ordered(endpoints, null))
    }

    @Test
    fun cacheKeyStaysBoundToCanonicalGithubCatalogue() {
        val endpoints = CampusPackRepository.DEFAULT_CATALOGUE_URLS
        val canonical = CampusPackEndpointPolicy.cacheKey(endpoints)
        assertEquals(canonical, CampusPackEndpointPolicy.cacheKey(endpoints.reversed()))
        assertNotEquals(canonical, CampusPackEndpointPolicy.cacheKey(listOf("https://example.com/index.json")))
        assertTrue(runCatching { CampusPackEndpointPolicy.endpoints(emptyList()) }.exceptionOrNull() is IllegalArgumentException)
    }

    @Test
    fun transportTimeoutIsNotShownAsTheFailureMessage() {
        val timeout = SocketTimeoutException("timeout")
        val failure = CampusPackEndpointPolicy.unavailable("目录", timeout)
        assertEquals("在线功能包目录暂时不可用，请检查网络后重试", failure.message)
        assertFalse(failure.message.orEmpty().contains("timeout", ignoreCase = true))
        assertSame(timeout, failure.cause)
        assertEquals("请稍后重试", CampusPackEndpointPolicy.userMessage(timeout, "请稍后重试"))
        assertEquals("在线功能包目录暂时不可用，请检查网络后重试", CampusPackEndpointPolicy.userMessage(failure, "请稍后重试"))
    }

    @Test
    fun onlyGiteeAssetCdnRedirectIsAllowedAcrossHosts() {
        val signedAsset = "https://raw.giteeusercontent.com/com_haooz_account/edu-ai-dock/raw/main/campus-packs/index.json?signature=test".toHttpUrl()
        assertTrue(CampusPackEndpointPolicy.redirectAllowed("gitee.com", signedAsset))
        assertTrue(CampusPackEndpointPolicy.redirectAllowed("raw.githubusercontent.com", "https://raw.githubusercontent.com/HaoZai000/edu-ai-dock/main/campus-packs/index.json".toHttpUrl()))
        assertFalse(CampusPackEndpointPolicy.redirectAllowed("gitee.com", "https://raw.giteeusercontent.com.evil.example/index.json".toHttpUrl()))
        assertFalse(CampusPackEndpointPolicy.redirectAllowed("gitee.com", "https://example.com/index.json".toHttpUrl()))
        assertFalse(CampusPackEndpointPolicy.redirectAllowed("gitee.com.evil.example", signedAsset))
        assertFalse(CampusPackEndpointPolicy.redirectAllowed("raw.githubusercontent.com", signedAsset))
        assertFalse(CampusPackEndpointPolicy.redirectAllowed("gitee.com", "http://raw.giteeusercontent.com/index.json".toHttpUrl()))
        assertFalse(CampusPackEndpointPolicy.redirectAllowed("gitee.com", "https://raw.giteeusercontent.com:8443/index.json".toHttpUrl()))
    }
}
