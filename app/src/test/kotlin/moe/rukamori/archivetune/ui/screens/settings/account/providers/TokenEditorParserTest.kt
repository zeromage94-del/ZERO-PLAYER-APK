package moe.rukamori.archivetune.ui.screens.settings.account.providers

import org.junit.Assert.assertEquals
import org.junit.Test

class TokenEditorParserTest {
    @Test
    fun `accepts raw pasted YouTube cookie directly without structured headers`() {
        val raw = "Cookie: SAPISID=abc123; __Secure-3PAPISID=xyz789\nHSID=foo"
        val parsed = parseYouTubeTokenInput(raw)
        assertEquals("SAPISID=abc123; __Secure-3PAPISID=xyz789; HSID=foo", parsed.innerTubeCookie)
    }

    @Test
    fun `accepts full structured token block`() {
        val block = """
            ***INNERTUBE COOKIE*** =SAPISID=abc123; SID=1
            ***VISITOR DATA*** =v123
            ***DATASYNC ID*** =d456
            ***PO TOKEN*** =po789
            ***ACCOUNT NAME*** =Felipe
        """.trimIndent()
        val parsed = parseYouTubeTokenInput(block)
        assertEquals("SAPISID=abc123; SID=1", parsed.innerTubeCookie)
        assertEquals("v123", parsed.visitorData)
        assertEquals("d456", parsed.dataSyncId)
        assertEquals("po789", parsed.poToken)
        assertEquals("Felipe", parsed.accountName)
    }
}
