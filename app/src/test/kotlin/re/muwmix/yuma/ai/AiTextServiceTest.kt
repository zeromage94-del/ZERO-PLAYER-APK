package re.muwmix.yuma.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class AiTextServiceTest {
    @Test
    fun `html 200 captive portal body in parseChatContent throws AiServiceException instead of JSONException`() {
        val html = "<!DOCTYPE html><html><body><h1>Captive Portal Login</h1></body></html>"
        try {
            AiTextService.parseChatContent(html, AiProvider.OPENROUTER)
            fail("Expected AiServiceException for HTML body")
        } catch (e: AiServiceException) {
            assertEquals(502, e.status)
            assertTrue(e.isTransient)
        }
    }

    @Test
    fun `html 200 body in parseFreeChatModels and parseGeminiChatModels throws AiServiceException`() {
        val html = "<html><body>Proxy Gateway</body></html>"

        try {
            AiTextService.parseFreeChatModels(html)
            fail("Expected AiServiceException for OpenRouter HTML model list")
        } catch (e: AiServiceException) {
            assertEquals(502, e.status)
        }

        try {
            AiTextService.parseGeminiChatModels(html)
            fail("Expected AiServiceException for Gemini HTML model list")
        } catch (e: AiServiceException) {
            assertEquals(502, e.status)
        }
    }
}
