package re.muwmix.yuma.car

import android.content.res.Resources
import androidx.annotation.StringRes
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import re.muwmix.yuma.R
import re.muwmix.yuma.audiodsp.AudioLabEqPreset

enum class AudioProfileCategory {
    CAR,
    HEADPHONE,
    SPEAKER,
}

/**
 * Assinatura acústica Bluetooth de 10 bandas (31, 62, 125, 250, 500, 1k, 2k, 4k, 8k, 16k Hz)
 * calibrada para carros (ressonância de cabine / som Bose/JBL/OEM) e fones Bluetooth
 * (ex.: Huawei FreeClip 2 open-ear, Galaxy Buds, AirPods Pro, Sony XM5).
 */
data class CarAudioProfile(
    val id: String,
    val displayName: String,
    val shortName: String,
    val description: String,
    val preampDb: Float,
    val gainsDb: List<Float>,
    val autoMatchKeywords: List<String> = emptyList(),
    val category: AudioProfileCategory = AudioProfileCategory.CAR,
    /** Nome traduzido, para os que não são só marca e modelo. */
    @StringRes val nameRes: Int? = null,
    @StringRes val shortNameRes: Int? = null,
) {
    fun localizedName(resources: Resources): String = nameRes?.let(resources::getString) ?: displayName

    fun localizedShortName(resources: Resources): String = shortNameRes?.let(resources::getString) ?: shortName

    fun toEqPreset(): AudioLabEqPreset =
        AudioLabEqPreset(
            id = "bt_$id",
            name = displayName,
            gainsDb = gainsDb,
            preampDb = preampDb,
        )
}

object CarAudioProfiles {
    const val AUTO_DETECT_ID = "auto"
    const val OFF_ID = "off"
    const val CUSTOM_SAVED_ID = "custom_saved"
    const val PHONE_SPEAKER_KEY = "__phone_speaker__"
    const val WIRED_HEADSET_KEY = "__wired_headset__"

    // ── Perfis Automotivos ──────────────────────────────────────────────
    val SentraBose = CarAudioProfile(
        id = "sentra_bose",
        displayName = "Nissan Sentra · Bose Premium",
        shortName = "Sentra Bose",
        description = "Controla ressonância de porta (125–250 Hz), abre clareza vocal e recupera brilho/ar dos tweeters Bose.",
        preampDb = -3.0f,
        // 31, 62, 125, 250, 500, 1k, 2k, 4k, 8k, 16k Hz
        gainsDb = listOf(2.5f, 1.5f, -2.5f, -1.5f, 0.0f, 1.0f, 1.5f, 1.0f, 2.5f, 3.0f),
        autoMatchKeywords = listOf("sentra", "nissan", "my-car", "my car", "nissanconnect"),
        category = AudioProfileCategory.CAR,
    )

    val BoseAuto = CarAudioProfile(
        id = "bose_auto",
        nameRes = R.string.car_profile_bose,
        displayName = "Bose Automotivo",
        shortName = "Bose Auto",
        description = "Assinatura equilibrada para sistemas Bose automotivos: grave limpo, médios claros e agudos estendidos.",
        preampDb = -2.5f,
        gainsDb = listOf(2.0f, 1.0f, -2.0f, -1.5f, 0.0f, 1.0f, 1.5f, 1.0f, 2.0f, 2.5f),
        autoMatchKeywords = listOf("bose"),
        category = AudioProfileCategory.CAR,
    )

    val JblAuto = CarAudioProfile(
        id = "jbl_auto",
        nameRes = R.string.car_profile_jbl,
        displayName = "JBL Automotivo",
        shortName = "JBL Auto",
        description = "Suaviza pico em 4 kHz típico de tweeters JBL e mantém sub-grave encorpado na cabine.",
        preampDb = -1.5f,
        gainsDb = listOf(1.5f, 0.5f, -1.0f, -0.5f, 0.5f, 1.0f, 0.5f, -0.5f, 1.0f, 1.5f),
        autoMatchKeywords = listOf("jbl"),
        category = AudioProfileCategory.CAR,
    )

    val HarmanKardon = CarAudioProfile(
        id = "harman_kardon",
        displayName = "Harman Kardon Auto",
        shortName = "Harman Auto",
        description = "Ajuste fino de cabine para sistemas Harman Kardon com leve controle em 125 Hz e brilho sutil.",
        preampDb = -1.5f,
        gainsDb = listOf(1.0f, 0.5f, -1.0f, -0.5f, 0.0f, 0.5f, 1.0f, 0.5f, 1.0f, 1.5f),
        autoMatchKeywords = listOf("harman", "kardon"),
        category = AudioProfileCategory.CAR,
    )

    val BeatsFender = CarAudioProfile(
        id = "beats_fender",
        displayName = "Beats / Fender Auto",
        shortName = "Beats/Fender",
        description = "Doma o excesso de médio-grave e traz vozes e instrumentos para frente.",
        preampDb = -2.0f,
        gainsDb = listOf(-1.5f, -2.0f, -2.5f, -1.0f, 0.5f, 1.5f, 2.0f, 1.5f, 2.0f, 2.0f),
        autoMatchKeywords = listOf("beats", "fender"),
        category = AudioProfileCategory.CAR,
    )

    val OemCabin = CarAudioProfile(
        id = "oem_cabin",
        nameRes = R.string.car_profile_oem,
        shortNameRes = R.string.car_profile_oem_short,
        displayName = "Som Original de Fábrica (Cabine)",
        shortName = "Cabine OEM",
        description = "Compensa ruído de rodagem, limpa o grave abafado das portas e dá definição a falantes originais.",
        preampDb = -3.0f,
        gainsDb = listOf(3.0f, 2.0f, -1.5f, -1.0f, 0.5f, 1.5f, 2.0f, 1.5f, 2.5f, 2.5f),
        autoMatchKeywords = emptyList(),
        category = AudioProfileCategory.CAR,
    )

    // ── Perfis para Fones Bluetooth ─────────────────────────────────────
    val HuaweiFreeClip2 = CarAudioProfile(
        id = "huawei_freeclip_2",
        nameRes = R.string.car_profile_freeclip_balanced,
        displayName = "Huawei FreeClip 2 · Punchy Equilibrado",
        shortName = "FreeClip 2",
        description = "Compensa a perda natural de sub-grave do design open-ear C-bridge (31–125 Hz) com pré-amp seguro (-4,5 dB) contra distorção, vocais nítidos e agudos suaves.",
        preampDb = -4.5f,
        // 31, 62, 125, 250, 500, 1k, 2k, 4k, 8k, 16k Hz
        gainsDb = listOf(4.5f, 4.0f, 2.5f, 1.0f, 0.0f, 0.0f, 1.5f, 2.0f, 1.0f, -0.5f),
        autoMatchKeywords = listOf("freeclip 2", "freeclip2", "freeclip", "huawei freeclip", "clips 2"),
        category = AudioProfileCategory.HEADPHONE,
    )

    val HuaweiFreeClip2Vocal = CarAudioProfile(
        id = "huawei_freeclip_2_vocal",
        nameRes = R.string.car_profile_freeclip_voice,
        shortNameRes = R.string.car_profile_freeclip_voice_short,
        displayName = "Huawei FreeClip 2 · Voz & Podcast",
        shortName = "FreeClip Voz",
        description = "Reduz vento/estrondo externo no open-ear e projeta clareza de voz em podcasts, chamadas e acústicos.",
        preampDb = -3.0f,
        gainsDb = listOf(-2.0f, -2.0f, -2.0f, -1.0f, -1.0f, 1.5f, 3.0f, 2.5f, 1.0f, 0.0f),
        autoMatchKeywords = emptyList(),
        category = AudioProfileCategory.HEADPHONE,
    )

    val HuaweiFreeBudsPro = CarAudioProfile(
        id = "huawei_freebuds_pro",
        displayName = "Huawei FreeBuds Pro / 5i / 6i",
        shortName = "FreeBuds",
        description = "Limpa leve excesso em 125–250 Hz dos in-ear Huawei e destaca presença vocal e brilho.",
        preampDb = -2.5f,
        gainsDb = listOf(1.5f, 1.0f, -1.5f, -1.0f, 0.5f, 1.0f, 1.5f, 1.0f, 1.5f, 2.0f),
        autoMatchKeywords = listOf("freebuds"),
        category = AudioProfileCategory.HEADPHONE,
    )

    val GalaxyBudsPro = CarAudioProfile(
        id = "galaxy_buds_pro",
        displayName = "Samsung Galaxy Buds2 / Buds3 Pro",
        shortName = "Galaxy Buds",
        description = "Suaviza leve pico em 4 kHz, controla 125 Hz e preserva sub-grave e palco sonoro natural.",
        preampDb = -2.0f,
        gainsDb = listOf(1.0f, 0.5f, -1.0f, -0.5f, 0.5f, 1.0f, 1.5f, -0.5f, 1.5f, 1.0f),
        autoMatchKeywords = listOf("galaxy buds", "buds2", "buds3", "buds fe", "buds pro", "buds live"),
        category = AudioProfileCategory.HEADPHONE,
    )

    val AirPodsPro = CarAudioProfile(
        id = "airpods_pro",
        displayName = "Apple AirPods Pro / Max",
        shortName = "AirPods",
        description = "Reforça leve extensão de sub-grave e ar nos agudos mantendo médios equilibrados.",
        preampDb = -2.0f,
        gainsDb = listOf(1.5f, 1.0f, -0.5f, 0.0f, 0.5f, 0.5f, 1.5f, 1.0f, 1.5f, 1.5f),
        autoMatchKeywords = listOf("airpods"),
        category = AudioProfileCategory.HEADPHONE,
    )

    val SonyXm = CarAudioProfile(
        id = "sony_xm",
        displayName = "Sony WF / WH-1000XM4 · XM5",
        shortName = "Sony XM",
        description = "Reduz o grave quente típico da linha Sony XM (62–125 Hz) e abre clareza vocal e detalhes em 2–8 kHz.",
        preampDb = -2.5f,
        gainsDb = listOf(-1.5f, -2.0f, -2.0f, -1.0f, 0.5f, 1.0f, 2.0f, 2.5f, 2.0f, 1.5f),
        autoMatchKeywords = listOf("wf-1000xm", "wh-1000xm", "1000xm", "linkbuds", "ult wear"),
        category = AudioProfileCategory.HEADPHONE,
    )

    val JblHeadphones = CarAudioProfile(
        id = "jbl_headphones",
        nameRes = R.string.car_profile_jbl_headphones,
        shortNameRes = R.string.car_profile_jbl_headphones_short,
        displayName = "JBL Tune / Live / Tour (Fones)",
        shortName = "JBL Fone",
        description = "Equilibra o JBL Pure Bass em 62–125 Hz para entregar graves firmes sem abafar os médios.",
        preampDb = -2.0f,
        gainsDb = listOf(-1.0f, -1.5f, -1.5f, -0.5f, 0.5f, 1.0f, 1.5f, 1.0f, 1.5f, 1.5f),
        autoMatchKeywords = listOf("jbl tune", "jbl live", "jbl tour", "jbl wave", "jbl vibe", "jbl endurance", "jbl reflect", "jbl club"),
        category = AudioProfileCategory.HEADPHONE,
    )

    val Soundcore = CarAudioProfile(
        id = "anker_soundcore",
        displayName = "Anker Soundcore Liberty / Space",
        shortName = "Soundcore",
        description = "Controla assinatura em V da Soundcore, limpa médio-graves e equilibra vocais.",
        preampDb = -2.5f,
        gainsDb = listOf(-1.5f, -2.0f, -1.5f, -0.5f, 0.5f, 1.5f, 2.0f, 1.0f, 0.5f, 1.5f),
        autoMatchKeywords = listOf("soundcore", "liberty 4", "space a40", "space q45"),
        category = AudioProfileCategory.HEADPHONE,
    )

    val OpenEarGeneric = CarAudioProfile(
        id = "open_ear_generic",
        nameRes = R.string.car_profile_open_ear,
        displayName = "Fone Open-Ear / Clip Genérico",
        shortName = "Open-Ear",
        description = "Compensa perda acústica de graves em fones abertos (clip/condução aérea) com pré-amp seguro.",
        preampDb = -4.0f,
        gainsDb = listOf(4.0f, 3.5f, 2.0f, 1.0f, 0.0f, 0.5f, 1.5f, 1.5f, 1.0f, 0.0f),
        autoMatchKeywords = listOf("openfit", "openrun", "shokz", "openrock", "aerofit", "open ear", "open-ear"),
        category = AudioProfileCategory.HEADPHONE,
    )

    val PhoneSpeaker = CarAudioProfile(
        id = "phone_speaker",
        nameRes = R.string.car_profile_phone_speaker,
        shortNameRes = R.string.signal_path_device_speaker,
        displayName = "Alto-falante do Celular · Estéreo",
        shortName = "Alto-falante",
        description = "Encorpa médio-graves sem distorcer os micro-falantes do celular e abre clareza de voz.",
        preampDb = -2.0f,
        gainsDb = listOf(0.5f, 2.0f, 1.5f, 0.5f, -0.5f, 1.0f, 1.5f, 1.0f, 1.5f, 0.5f),
        autoMatchKeywords = emptyList(),
        category = AudioProfileCategory.SPEAKER,
    )

    val CarProfiles: List<CarAudioProfile> = listOf(
        SentraBose,
        BoseAuto,
        JblAuto,
        HarmanKardon,
        BeatsFender,
        OemCabin,
    )

    val HeadphoneProfiles: List<CarAudioProfile> = listOf(
        HuaweiFreeClip2,
        HuaweiFreeClip2Vocal,
        HuaweiFreeBudsPro,
        GalaxyBudsPro,
        AirPodsPro,
        SonyXm,
        JblHeadphones,
        Soundcore,
        OpenEarGeneric,
    )

    val SpeakerProfiles: List<CarAudioProfile> = listOf(
        PhoneSpeaker,
    )

    val All: List<CarAudioProfile> = CarProfiles + HeadphoneProfiles + SpeakerProfiles

    /** Ordem de detecção automática: palavras específicas de fone (ex.: "jbl tune") antes de genéricas ("jbl"). */
    private val DetectionOrder: List<CarAudioProfile> = HeadphoneProfiles + CarProfiles

    fun byId(id: String?): CarAudioProfile? =
        id?.trim()?.takeIf(String::isNotEmpty)?.let { target ->
            All.firstOrNull { it.id.equals(target, ignoreCase = true) }
        }

    fun detectFromDeviceName(deviceName: String?): CarAudioProfile? {
        val norm = deviceName?.trim()?.lowercase()?.takeIf(String::isNotEmpty) ?: return null
        return DetectionOrder.firstOrNull { profile ->
            profile.autoMatchKeywords.any { keyword -> norm.contains(keyword) }
        }
    }

    /**
     * Resolve qual perfil acústico aplicar para a saída Bluetooth ativa:
     * 1) Se auto-EQ estiver desligado -> null.
     * 2) Mapeamento explícito por endereço/nome salvo pelo usuário.
     * 3) Auto-detecção por nome do carro/sistema de som (ex.: Sentra, Nissan, MY-CAR, Bose...).
     * 4) Se for um carro reconhecido (Android Auto, Bluetooth CAR_AUDIO/HANDSFREE ou marcado em Meu carro):
     *    usa o perfil padrão escolhido pelo usuário (ou OemCabin se o perfil padrão for AUTO).
     */
    fun resolveForDevice(
        deviceName: String?,
        deviceAddress: String?,
        isKnownCar: Boolean,
        autoEnabled: Boolean,
        defaultProfileId: String,
        deviceOverrides: Map<String, String> = emptyMap(),
        customCurves: Map<String, SavedDeviceEqCurve> = emptyMap(),
    ): CarAudioProfile? {
        if (!autoEnabled) return null

        val overrideKey =
            deviceAddress?.takeIf { it in deviceOverrides || it in customCurves }
                ?: deviceName?.takeIf { it in deviceOverrides || it in customCurves }
        val overrideId = overrideKey?.let { deviceOverrides[it] }
        if (overrideId == OFF_ID) return null
        if (overrideId == CUSTOM_SAVED_ID && overrideKey != null) {
            customCurves[overrideKey]?.let { curve ->
                return curve.toProfile(overrideKey, deviceName ?: curve.label)
            }
        }
        if (overrideId != null && overrideId != AUTO_DETECT_ID) {
            return byId(overrideId)
        }
        // Se o usuário salvou uma curva personalizada direta para este dispositivo (mesmo sem overrideId), aplica-a!
        if (overrideKey != null) {
            customCurves[overrideKey]?.let { curve ->
                return curve.toProfile(overrideKey, deviceName ?: curve.label)
            }
        }

        val detected = detectFromDeviceName(deviceName)
        if (detected != null) return detected

        if (!isKnownCar) return null

        return when (defaultProfileId) {
            OFF_ID -> null
            AUTO_DETECT_ID -> OemCabin
            else -> byId(defaultProfileId) ?: OemCabin
        }
    }

    data class SavedDeviceEqCurve(
        val label: String,
        val preampDb: Float,
        val gainsDb: List<Float>,
    ) {
        fun toProfile(deviceKey: String, displayLabel: String): CarAudioProfile =
            CarAudioProfile(
                id = "custom_${deviceKey.lowercase().filter { it.isLetterOrDigit() }}",
                displayName = "$displayLabel (Personalizado)",
                shortName = displayLabel.take(14),
                description = "Curva de 10 bandas salva pelo usuário para $displayLabel.",
                preampDb = preampDb,
                gainsDb = if (gainsDb.size == 10) gainsDb else List(10) { gainsDb.getOrElse(it) { 0f } },
                category = AudioProfileCategory.HEADPHONE,
            )
    }

    fun decodeCustomCurves(raw: String?): Map<String, SavedDeviceEqCurve> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            val root = json.parseToJsonElement(raw).jsonObject
            root.entries.mapNotNull { (key, value) ->
                val obj = value as? JsonObject ?: return@mapNotNull null
                val label = (obj["label"] as? JsonPrimitive)?.contentOrNull ?: key
                val preamp = (obj["preampDb"] as? JsonPrimitive)?.contentOrNull?.toFloatOrNull() ?: 0f
                val gainsStr = (obj["gains"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                val gains = gainsStr.split(',').mapNotNull { it.trim().toFloatOrNull() }
                if (gains.size != 10) return@mapNotNull null
                key to SavedDeviceEqCurve(label = label, preampDb = preamp, gainsDb = gains)
            }.toMap()
        }.getOrDefault(emptyMap())
    }

    fun encodeCustomCurves(map: Map<String, SavedDeviceEqCurve>): String {
        if (map.isEmpty()) return ""
        return buildJsonObject {
            map.forEach { (key, curve) ->
                put(
                    key,
                    buildJsonObject {
                        put("label", curve.label)
                        put("preampDb", curve.preampDb)
                        put("gains", curve.gainsDb.joinToString(","))
                    },
                )
            }
        }.toString()
    }

    private val json = Json { ignoreUnknownKeys = true }

    fun decodeDeviceMap(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            val obj = json.parseToJsonElement(raw).jsonObject
            obj.entries.mapNotNull { (k, v) ->
                val value = (v as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank) ?: return@mapNotNull null
                k to value
            }.toMap()
        }.getOrDefault(emptyMap())
    }

    fun encodeDeviceMap(map: Map<String, String>): String {
        if (map.isEmpty()) return ""
        return buildJsonObject {
            map.forEach { (k, v) -> put(k, v) }
        }.toString()
    }
}
