package re.muwmix.yuma.playback.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow

/**
 * Parser e catálogo de perfis AutoEQ (formato ParametricEQ / GraphicEQ padrão).
 * Converte qualquer perfil ParametricEQ em 10 bandas padrão + preamp compatíveis com o Audio Lab.
 */
data class AutoEqFilter(
    val freqHz: Double,
    val gainDb: Double,
    val q: Double = 1.41,
    val type: String = "PK",
)

data class AutoEqProfile(
    val id: String,
    val name: String,
    val category: String,
    val preampDb: Float,
    val bandGainsDb: List<Float>,
)

object AutoEqParser {
    val STANDARD_BANDS_HZ = listOf(31.0, 62.0, 125.0, 250.0, 500.0, 1000.0, 2000.0, 4000.0, 8000.0, 16000.0)

    private val PREAMP_RE = Regex("""Preamp:\s*([+-]?\d+(?:\.\d+)?)\s*dB""", RegexOption.IGNORE_CASE)
    private val FILTER_RE = Regex(
        """Filter\s+\d+:\s*ON\s+(PK|LSC|HSC)\s+Fc\s+(\d+(?:\.\d+)?)\s*Hz\s+Gain\s+([+-]?\d+(?:\.\d+)?)\s*dB(?:\s+Q\s+(\d+(?:\.\d+)?))?""",
        RegexOption.IGNORE_CASE,
    )

    fun parseParametricText(
        rawText: String,
        profileName: String = "AutoEQ Importado",
    ): AutoEqProfile? {
        val filters = mutableListOf<AutoEqFilter>()
        var preamp = 0.0
        PREAMP_RE.find(rawText)?.groupValues?.getOrNull(1)?.toDoubleOrNull()?.let { preamp = it }

        for (line in rawText.lineSequence()) {
            val m = FILTER_RE.find(line) ?: continue
            val type = m.groupValues[1].uppercase()
            val fc = m.groupValues[2].toDoubleOrNull() ?: continue
            val gain = m.groupValues[3].toDoubleOrNull() ?: continue
            val q = m.groupValues.getOrNull(4)?.toDoubleOrNull()?.coerceIn(0.1, 20.0) ?: 1.41
            if (fc in 15.0..22000.0 && abs(gain) <= 24.0) {
                filters += AutoEqFilter(freqHz = fc, gainDb = gain, q = q, type = type)
            }
        }
        if (filters.isEmpty()) return null

        // Um FixedBandEQ já traz o ganho de cada banda do app: somar a influência das vizinhas distorceria a curva.
        val isFixedBand = filters.size == STANDARD_BANDS_HZ.size &&
            filters.map { it.freqHz } == STANDARD_BANDS_HZ &&
            filters.all { it.type == "PK" }
        val bands = STANDARD_BANDS_HZ.mapIndexed { index, targetHz ->
            val sumDb = if (isFixedBand) filters[index].gainDb else filters.sumOf { filterContributionDb(it, targetHz) }
            sumDb.coerceIn(-12.0, 12.0).toFloat()
        }
        val maxBoost = bands.maxOrNull()?.coerceAtLeast(0f) ?: 0f
        val safePreamp = if (preamp < 0.0) {
            preamp.coerceIn(-12.0, 0.0).toFloat()
        } else {
            (-maxBoost).coerceIn(-12f, 0f)
        }
        val slug = profileName.lowercase().replace(Regex("""[^a-z0-9]+"""), "_").trim('_').ifEmpty { "custom" }
        return AutoEqProfile(
            id = "autoeq_$slug",
            name = profileName,
            category = "Importado",
            preampDb = safePreamp,
            bandGainsDb = bands,
        )
    }

    /** Aproximação analítica suave em dB da contribuição de cada filtro na frequência alvo. */
    private fun filterContributionDb(f: AutoEqFilter, targetHz: Double): Double {
        val ratio = targetHz / f.freqHz
        val octaves = abs(ln(ratio) / ln(2.0))
        return when (f.type) {
            "LSC" -> if (targetHz <= f.freqHz) f.gainDb else f.gainDb / (1.0 + (octaves * f.q * 2.0).pow(2.0))
            "HSC" -> if (targetHz >= f.freqHz) f.gainDb else f.gainDb / (1.0 + (octaves * f.q * 2.0).pow(2.0))
            else -> {
                val bw = (1.0 / f.q).coerceIn(0.15, 3.0)
                val x = octaves / (bw * 0.75)
                f.gainDb / (1.0 + x * x * (PI / 2.0))
            }
        }
    }

    /** Catálogo curado de curvas Harman/AutoEQ para fones populares (uso 100% offline). */
    val builtInProfiles: List<AutoEqProfile> = listOf(
        AutoEqProfile(
            id = "autoeq_galaxy_buds3_pro",
            name = "Galaxy Buds3 Pro",
            category = "TWS",
            preampDb = -3.2f,
            bandGainsDb = listOf(-1.2f, -1.8f, -1.4f, 0.2f, 0.8f, 0.5f, 1.4f, -0.6f, 2.2f, 1.5f),
        ),
        AutoEqProfile(
            id = "autoeq_galaxy_buds2_pro",
            name = "Galaxy Buds2 Pro",
            category = "TWS",
            preampDb = -2.8f,
            bandGainsDb = listOf(0.5f, -0.8f, -1.2f, -0.4f, 0.6f, 0.4f, 1.1f, -1.5f, -2.0f, 1.8f),
        ),
        AutoEqProfile(
            id = "autoeq_sony_wh1000xm5",
            name = "Sony WH-1000XM5",
            category = "Over-Ear",
            preampDb = -4.5f,
            bandGainsDb = listOf(-2.5f, -3.4f, -3.0f, -1.2f, 0.9f, 1.8f, 3.2f, 2.8f, 1.4f, 2.5f),
        ),
        AutoEqProfile(
            id = "autoeq_sony_wf1000xm5",
            name = "Sony WF-1000XM5",
            category = "TWS",
            preampDb = -3.6f,
            bandGainsDb = listOf(-0.6f, -1.5f, -1.8f, -0.5f, 0.5f, 1.2f, 2.6f, 2.4f, 0.8f, 1.6f),
        ),
        AutoEqProfile(
            id = "autoeq_airpods_pro2",
            name = "AirPods Pro 2",
            category = "TWS",
            preampDb = -2.4f,
            bandGainsDb = listOf(0.8f, 0.2f, -0.6f, -0.5f, 0.4f, 0.9f, 1.5f, 1.2f, -0.4f, 1.4f),
        ),
        AutoEqProfile(
            id = "autoeq_sennheiser_hd600",
            name = "Sennheiser HD 600",
            category = "Audiófilo",
            preampDb = -5.5f,
            bandGainsDb = listOf(5.2f, 3.8f, 1.2f, -0.8f, -0.4f, -0.2f, 0.3f, -1.2f, 1.6f, 2.2f),
        ),
        AutoEqProfile(
            id = "autoeq_ath_m50x",
            name = "Audio-Technica M50x",
            category = "Estúdio",
            preampDb = -3.8f,
            bandGainsDb = listOf(-0.8f, -1.6f, -2.2f, -0.5f, 1.2f, 0.6f, 2.4f, -1.4f, 0.8f, -1.2f),
        ),
        AutoEqProfile(
            id = "autoeq_moondrop_chu2",
            name = "Moondrop Chu II",
            category = "IEM",
            preampDb = -2.2f,
            bandGainsDb = listOf(0.6f, -0.4f, -0.8f, 0.2f, 0.5f, 0.3f, -0.6f, -1.1f, 1.4f, 0.9f),
        ),
    )
}
