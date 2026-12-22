package re.muwmix.yuma.playback

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import re.muwmix.yuma.lyrics.model.LyricsEntry

class BestPartTest {
    /** 100 trechos de 2 s: cai do começo ao fim, com um pico entre 1:20 e 1:36. */
    private val curve =
        Heatmap(2_000, List(100) { i -> (0.6f - i * 0.004f) + if (i in 40..47) 0.35f else 0f })

    private fun line(
        sec: Int,
        text: String,
    ) = LyricsEntry(time = sec * 1_000L, text = text)

    private val chorus = listOf(line(10, "First verse"), line(50, "Sing it out"), line(90, "Second verse"), line(130, "Sing it out"))

    @Test
    fun `the bump wins over the falling start`() {
        val start = BestPart.startMs(curve, emptyList(), 200_000)!!
        assertTrue("started at $start", start in 70_000..82_000)
    }

    @Test
    fun `it starts on a line, not in the middle of a word`() {
        assertEquals(78_750L, BestPart.startMs(curve, listOf(line(20, "a"), line(79, "b"), line(120, "c")), 200_000))
    }

    @Test
    fun `without a curve the chorus answers`() {
        assertEquals(49_750L, BestPart.startMs(null, chorus, 200_000))
    }

    @Test
    fun `a curve of another edition is not used`() {
        assertEquals(49_750L, BestPart.startMs(curve, chorus, 240_000))
        assertNull(BestPart.startMs(curve, emptyList(), 240_000))
    }

    @Test
    fun `nothing to go by gives no answer`() {
        assertNull(BestPart.startMs(null, emptyList(), 200_000))
        assertNull(BestPart.startMs(Heatmap(2_000, List(100) { 0.5f }), emptyList(), 200_000))
        assertNull(BestPart.startMs(null, chorus, 40_000))
    }

    @Test
    fun `the curve is found wherever YouTube puts it`() {
        val markers =
            JSONArray().apply {
                repeat(12) { put(JSONObject().put("startMillis", "${it * 2_000}").put("durationMillis", "2000").put("intensityScoreNormalized", it / 12.0)) }
            }

        fun answer(type: String) =
            JSONObject().put(
                "updates",
                JSONArray().put(
                    JSONObject().put(
                        "payload",
                        JSONObject().put("macroMarkersListEntity", JSONObject().put("markersList", JSONObject().put("markerType", type).put("markers", markers))),
                    ),
                ),
            )
        val heat = BestPart.parseHeatmap(answer("MARKER_TYPE_HEATMAP"))!!
        assertEquals(2_000L, heat.segmentMs)
        assertEquals(12, heat.intensity.size)
        assertNull(BestPart.parseHeatmap(answer("MARKER_TYPE_CHAPTERS")))
        assertNull(BestPart.parseHeatmap(JSONObject()))
    }
}
