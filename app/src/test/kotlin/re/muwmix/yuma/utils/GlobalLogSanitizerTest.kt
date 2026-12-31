package re.muwmix.yuma.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GlobalLogSanitizerTest {
    @Test
    fun redactsBearerAndAuthorizationHeaders() {
        val raw = "HTTP 401 Authorization: Bearer eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.secret"
        val sanitized = LogSanitizer.sanitize(raw)
        assertFalse(sanitized.contains("eyJhbGciOi"))
        assertTrue(sanitized.contains("[REDACTED]"))
    }

    @Test
    fun redactsSpotifySpDcAndCookies() {
        val raw = "Cookie: sp_dc=AQD1234567890abcdef; sp_key=xyz987"
        val sanitized = LogSanitizer.sanitize(raw)
        assertFalse(sanitized.contains("AQD1234567890abcdef"))
        assertFalse(sanitized.contains("xyz987"))
        assertTrue(sanitized.contains("[REDACTED]"))
    }

    @Test
    fun redactsQobuzOpenAiAndGenericTokens() {
        val raw = "x-user-auth-token: qobuzSecret123 key=sk-proj-1234567890abcdef password=myPass123 access_token=tok_abc using sk-abcdefghijklmnop1234"
        val sanitized = LogSanitizer.sanitize(raw)
        assertFalse(sanitized.contains("qobuzSecret123"))
        assertFalse(sanitized.contains("sk-proj-1234567890abcdef"))
        assertFalse(sanitized.contains("sk-abcdefghijklmnop1234"))
        assertFalse(sanitized.contains("myPass123"))
        assertFalse(sanitized.contains("tok_abc"))
    }

    @Test
    fun redactsOpenRouterAndGoogleKeysInUrls() {
        val raw = "POST https://x.test/v1/get_transcript?key=AIzaFAKEfake_123-456&prettyPrint=false with sk-or-v1-0123abcdef and bare AIzaOTHERkey0987"
        val sanitized = LogSanitizer.sanitize(raw)
        assertFalse(sanitized.contains("AIza"))
        assertFalse(sanitized.contains("sk-or-v1-0123"))
        assertTrue(sanitized.contains("get_transcript?key=[REDACTED]&prettyPrint=false"))
        assertEquals("Key [REDACTED]", LogSanitizer.sanitize("Key sk-or-v1-ab"))
    }

    @Test
    fun redactsApiKeyHeaderAndSensitiveQueryParams() {
        val raw =
            "X-API-Key: mySecretKey99 GET https://api.jukebox.work/v2/play/1?q=lossless&s=monoTok123 " +
                "https://www.qobuz.com/track/getFileUrl?request_sig=deadbeef&cookies=SAPISID=abc&po_token=pt1&gvs_token=gt2"
        val sanitized = LogSanitizer.sanitize(raw)
        assertFalse(sanitized.contains("mySecretKey99"))
        assertFalse(sanitized.contains("monoTok123"))
        assertFalse(sanitized.contains("deadbeef"))
        assertFalse(sanitized.contains("SAPISID=abc"))
        assertFalse(sanitized.contains("pt1"))
        assertFalse(sanitized.contains("gt2"))
        assertTrue(sanitized.contains("X-API-Key: [REDACTED]"))
        assertTrue(sanitized.contains("&s=[REDACTED]"))
        assertTrue(sanitized.contains("request_sig=[REDACTED]"))
    }

    @Test
    fun truncatesOversizedMessagesAndCapsRetention() {
        val huge = "A".repeat(6000)
        val sanitized = LogSanitizer.sanitize(huge, maxLength = 4000)
        assertTrue(sanitized.endsWith("… [truncated]"))
        assertTrue(sanitized.length < 4050)

        GlobalLog.clear()
        repeat(GlobalLog.MAX_ENTRIES + 50) { i ->
            GlobalLog.append(4, "TestTag", "msg-$i")
        }
        assertEquals(GlobalLog.MAX_ENTRIES, GlobalLog.logs.value.size)
        assertEquals("msg-50", GlobalLog.logs.value.first().message)
        GlobalLog.clear()
    }
}
