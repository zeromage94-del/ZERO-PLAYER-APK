/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * Mochy-Music (2026) | Original work by © Mochy
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.playback.audio

import moe.rukamori.archivetune.audiodsp.AudioLabEqSettings
import moe.rukamori.archivetune.audiodsp.AudioLabState
import moe.rukamori.archivetune.audiodsp.EightDParams
import moe.rukamori.archivetune.audiodsp.LoudnessParams
import moe.rukamori.archivetune.audiodsp.ReverbParams
import moe.rukamori.archivetune.audiodsp.SpatialMode
import moe.rukamori.archivetune.audiodsp.SpatialParams
import org.json.JSONArray
import org.json.JSONObject

internal object AudioLabStateCodec {
    fun encode(state: AudioLabState): String {
        val root = JSONObject()

        val eqObj = JSONObject()
        eqObj.put("enabled", state.eq.enabled)
        eqObj.put("presetId", state.eq.presetId)
        eqObj.put("preampDb", state.eq.preampDb.toDouble())
        val bandsArr = JSONArray()
        state.eq.bandGainsDb.forEach { bandsArr.put(it.toDouble()) }
        eqObj.put("bandGainsDb", bandsArr)
        root.put("eq", eqObj)

        val revObj = JSONObject()
        revObj.put("enabled", state.reverb.enabled)
        revObj.put("mix", state.reverb.mix.toDouble())
        revObj.put("roomSize", state.reverb.roomSize.toDouble())
        revObj.put("damping", state.reverb.damping.toDouble())
        revObj.put("wet", state.reverb.wet.toDouble())
        revObj.put("dry", state.reverb.dry.toDouble())
        revObj.put("width", state.reverb.width.toDouble())
        revObj.put("preDelayMs", state.reverb.preDelayMs.toDouble())
        revObj.put("lowCutHz", state.reverb.lowCutHz.toDouble())
        root.put("reverb", revObj)

        val loudObj = JSONObject()
        loudObj.put("enabled", state.loudness.enabled)
        loudObj.put("boostDb", state.loudness.boostDb.toDouble())
        loudObj.put("compression", state.loudness.compression.toDouble())
        root.put("loudness", loudObj)

        val spatObj = JSONObject()
        spatObj.put("enabled", state.spatial.enabled)
        spatObj.put("mode", state.spatial.mode.name)
        spatObj.put("cutoffHz", state.spatial.cutoffHz.toDouble())
        spatObj.put("feedDb", state.spatial.feedDb.toDouble())
        spatObj.put("speakerAngle", state.spatial.speakerAngle.toDouble())
        spatObj.put("amount", state.spatial.amount.toDouble())
        spatObj.put("surround", state.spatial.surround)
        spatObj.put("mono", state.spatial.mono)
        root.put("spatial", spatObj)

        val eightObj = JSONObject()
        eightObj.put("enabled", state.eightD.enabled)
        eightObj.put("rotationSpeedHz", state.eightD.rotationSpeedHz.toDouble())
        eightObj.put("depth", state.eightD.depth.toDouble())
        eightObj.put("reverbLevel", state.eightD.reverbLevel.toDouble())
        root.put("eightD", eightObj)

        return root.toString()
    }

    fun decode(json: String): AudioLabState {
        return runCatching {
            val root = JSONObject(json)

            val eq = if (root.has("eq")) {
                val o = root.getJSONObject("eq")
                val bands = mutableListOf<Float>()
                val arr = o.optJSONArray("bandGainsDb")
                if (arr != null) {
                    for (i in 0 until arr.length()) bands.add(arr.optDouble(i, 0.0).toFloat())
                }
                while (bands.size < 10) bands.add(0f)
                AudioLabEqSettings(
                    enabled = o.optBoolean("enabled", false),
                    presetId = o.optString("presetId", "flat"),
                    preampDb = o.optDouble("preampDb", 0.0).toFloat(),
                    bandGainsDb = bands.take(10),
                )
            } else AudioLabEqSettings()

            val reverb = if (root.has("reverb")) {
                val o = root.getJSONObject("reverb")
                ReverbParams(
                    enabled = o.optBoolean("enabled", false),
                    mix = o.optDouble("mix", 0.5).toFloat(),
                    roomSize = o.optDouble("roomSize", 0.55).toFloat(),
                    damping = o.optDouble("damping", 0.45).toFloat(),
                    wet = o.optDouble("wet", 0.6).toFloat(),
                    dry = o.optDouble("dry", 1.0).toFloat(),
                    width = o.optDouble("width", 1.0).toFloat(),
                    preDelayMs = o.optDouble("preDelayMs", 12.0).toFloat(),
                    lowCutHz = o.optDouble("lowCutHz", 180.0).toFloat(),
                )
            } else ReverbParams()

            val loudness = if (root.has("loudness")) {
                val o = root.getJSONObject("loudness")
                LoudnessParams(
                    enabled = o.optBoolean("enabled", false),
                    boostDb = o.optDouble("boostDb", 4.0).toFloat(),
                    compression = o.optDouble("compression", 0.3).toFloat(),
                )
            } else LoudnessParams()

            val spatial = if (root.has("spatial")) {
                val o = root.getJSONObject("spatial")
                val mode = runCatching { SpatialMode.valueOf(o.optString("mode")) }.getOrDefault(SpatialMode.Crossfeed)
                SpatialParams(
                    enabled = o.optBoolean("enabled", false),
                    mode = mode,
                    cutoffHz = o.optDouble("cutoffHz", 700.0).toFloat(),
                    feedDb = o.optDouble("feedDb", 4.5).toFloat(),
                    speakerAngle = o.optDouble("speakerAngle", 30.0).toFloat(),
                    amount = o.optDouble("amount", 1.0).toFloat(),
                    surround = o.optBoolean("surround", false),
                    mono = o.optBoolean("mono", false),
                )
            } else SpatialParams()

            val eightD = if (root.has("eightD")) {
                val o = root.getJSONObject("eightD")
                EightDParams(
                    enabled = o.optBoolean("enabled", false),
                    rotationSpeedHz = o.optDouble("rotationSpeedHz", 0.15).toFloat(),
                    depth = o.optDouble("depth", 0.85).toFloat(),
                    reverbLevel = o.optDouble("reverbLevel", 0.4).toFloat(),
                )
            } else EightDParams()

            // "stage" de versoes antigas e ignorado: o Stage foi removido.
            AudioLabState(
                eq = eq,
                reverb = reverb,
                loudness = loudness,
                spatial = spatial,
                eightD = eightD,
            )
        }.getOrDefault(AudioLabState())
    }
}
