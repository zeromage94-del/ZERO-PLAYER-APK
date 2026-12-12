package moe.rukamori.archivetune.download

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RangeSegmentValidatorTest {
    private val total = 10_000_000L

    @Test
    fun `206 with exact Content-Range is accepted`() {
        assertTrue(RangeSegmentValidator.isValidPartialSegment(206, "bytes 5000000-9999999/10000000", 5_000_000, 9_999_999, total))
    }

    @Test
    fun `resumed segment starting mid range is accepted`() {
        assertTrue(RangeSegmentValidator.isValidPartialSegment(206, "bytes 5123456-9999999/10000000", 5_123_456, 9_999_999, total))
    }

    @Test
    fun `HTTP 200 is never accepted in parallel mode`() {
        assertFalse(RangeSegmentValidator.isValidPartialSegment(200, null, 5_000_000, 9_999_999, total))
        assertFalse(RangeSegmentValidator.isValidPartialSegment(200, "bytes 5000000-9999999/10000000", 5_000_000, 9_999_999, total))
    }

    @Test
    fun `206 without Content-Range is rejected`() {
        assertFalse(RangeSegmentValidator.isValidPartialSegment(206, null, 5_000_000, 9_999_999, total))
        assertFalse(RangeSegmentValidator.isValidPartialSegment(206, "", 5_000_000, 9_999_999, total))
    }

    @Test
    fun `206 starting at another byte is rejected`() {
        assertFalse(RangeSegmentValidator.isValidPartialSegment(206, "bytes 0-9999999/10000000", 5_000_000, 9_999_999, total))
    }

    @Test
    fun `206 past the segment end or with another total is rejected`() {
        assertFalse(RangeSegmentValidator.isValidPartialSegment(206, "bytes 5000000-10000000/10000001", 5_000_000, 9_999_999, total))
        assertFalse(RangeSegmentValidator.isValidPartialSegment(206, "bytes 5000000-9999999/20000000", 5_000_000, 9_999_999, total))
        assertFalse(RangeSegmentValidator.isValidPartialSegment(206, "bytes 5000000-9999999/*", 5_000_000, 9_999_999, total))
    }
}
