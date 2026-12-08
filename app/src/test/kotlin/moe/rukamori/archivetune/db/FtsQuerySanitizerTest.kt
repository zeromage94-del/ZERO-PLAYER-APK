package moe.rukamori.archivetune.db

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FtsQuerySanitizerTest {
    @Test
    fun `sanitizes punctuation and FTS operators into safe prefix query`() {
        assertEquals("tame* impala* loser* 2025*", FtsQuerySanitizer.toFtsPrefixQuery("tame impala - loser (2025)"))
        assertEquals("the* look*", FtsQuerySanitizer.toFtsPrefixQuery("the AND look OR \"\""))
        assertNull(FtsQuerySanitizer.toFtsPrefixQuery("   --- ***  "))
        assertNull(FtsQuerySanitizer.toFtsPrefixQuery("AND OR NOT"))
    }
}
