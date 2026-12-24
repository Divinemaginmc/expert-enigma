package com.wangzan101.vexia_zovex.core.model.oauth

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** OauthUrls 的注释Speak userinfo 一律Refuse;只写了Password", "没写User名时也不能例外。 */
class OauthUrlsUserinfoTest {
    private val hosts = setOf("auth.x.ai")

    @Test fun passwordOnlyUserInfoIsRejected() {
        assertFalse(OauthUrls.allowed("https://:secret@auth.x.ai/token", hosts))
        assertFalse(OauthUrls.allowed("https://user:@auth.x.ai/token", hosts))
        assertFalse(OauthUrls.allowed("https://user:pw@auth.x.ai/token", hosts))
    }

    @Test fun aPlainHttpsUrlOnAnAllowedHostStillPasses() {
        assertTrue(OauthUrls.allowed("https://auth.x.ai/oauth2/token", hosts))
        assertFalse(OauthUrls.allowed("http://auth.x.ai/oauth2/token", hosts))
        assertFalse(OauthUrls.allowed("https://evil.example/token", hosts))
    }
}
