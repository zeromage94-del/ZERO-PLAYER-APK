package moe.rukamori.archivetune.ai

import kotlinx.coroutines.runBlocking
import moe.rukamori.archivetune.constants.AiProvider
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class AiTextServiceOpenRouterTest {
    @Test
    fun `live openrouter free router health check, models fetch, and AI mix generation`() = runBlocking {
        val apiKey = System.getenv("OPENROUTER_LIVE_TEST_KEY")?.trim().orEmpty()
        assumeTrue("OPENROUTER_LIVE_TEST_KEY not set — skipping live OpenRouter test", apiKey.isNotBlank())

        val config =
            AiServiceConfig(
                provider = AiProvider.OPENROUTER,
                apiKey = apiKey,
                customEndpoint = "",
                model = "", // Deve usar automaticamente o default "openrouter/free"
            )

        // 1) Health check (AiTextService.test)
        AiTextService.test(config)

        // 2) Lista de modelos deve conter openrouter/free em primeiro lugar
        val models = AiTextService.fetchModels(config)
        assertTrue("Lista de modelos OpenRouter vazia", models.isNotEmpty())
        assertEquals("openrouter/free", models.first().id)

        // 3) Geração real de Mix IA no mesmo formato do RefreshLibraryTopMixesUseCase
        val candidates =
            JSONArray()
                .put(JSONObject().put("id", "s1").put("title", "Nightcall").put("artists", "Kavinsky").put("recentRank", 1))
                .put(JSONObject().put("id", "s2").put("title", "Veridis Quo").put("artists", "Daft Punk").put("recentRank", 2))
                .put(JSONObject().put("id", "s3").put("title", "Midnight City").put("artists", "M83").put("recentRank", 3))
                .put(JSONObject().put("id", "s4").put("title", "Bohemian Rhapsody").put("artists", "Queen").put("recentRank", 4))
                .put(JSONObject().put("id", "s5").put("title", "Hotel California").put("artists", "Eagles").put("recentRank", 5))

        val response =
            AiTextService.complete(
                config = config.copy(model = "openrouter/free"),
                systemPrompt =
                    """
                    You are a music curator for ArchiveTune.
                    Build up to 2 personal mixes using only the provided candidate song IDs.
                    Return JSON only with this schema: {"mixes":[{"title":"short title containing Mix","description":"short genre and mood description","songIds":["id"]}]}.
                    Every title must contain the word Mix.
                    """.trimIndent(),
                userPrompt =
                    JSONObject()
                        .put("basis", "recent listening history")
                        .put("maxMixes", 2)
                        .put("candidates", candidates)
                        .toString(),
                temperature = 0.35,
                maxTokens = 4096,
            )

        val json = JSONObject(response.substringAfter('{').substringBeforeLast('}').let { "{$it}" })
        val mixes = json.optJSONArray("mixes")
        assertTrue("IA deve retornar ao menos 1 mix válido", mixes != null && mixes.length() >= 1)
        val firstMix = mixes!!.getJSONObject(0)
        val title = firstMix.optString("title")
        val songIds = firstMix.optJSONArray("songIds")
        assertTrue("Título do mix não pode ser vazio", title.isNotBlank())
        assertTrue("Mix deve conter ao menos 1 songId válido", songIds != null && songIds.length() >= 1)
        println("APK_LIVE_MIX_TITLE=$title COUNT=${songIds!!.length()} TOTAL_MIXES=${mixes.length()}")
    }
}
