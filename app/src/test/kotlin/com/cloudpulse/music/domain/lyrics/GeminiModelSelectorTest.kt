package com.cloudpulse.music.domain.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GeminiModelSelectorTest {

  @Test
  fun selectRankedModels_filtersNonTextModelsAndPrefersNewestStableFlash() {
    val models = listOf(
      GeminiModelDescriptor("models/text-embedding-004", listOf("embedContent")),
      GeminiModelDescriptor("models/imagen-3.0-generate-002", listOf("predict")),
      GeminiModelDescriptor("models/gemini-2.5-flash-preview-tts", listOf("generateContent")),
      GeminiModelDescriptor("models/gemini-2.5-flash-image-preview", listOf("generateContent")),
      GeminiModelDescriptor("models/gemini-2.5-pro", listOf("generateContent")),
      GeminiModelDescriptor("models/gemini-2.5-flash", listOf("generateContent")),
      GeminiModelDescriptor("models/gemini-3.5-flash-lite", listOf("generateContent")),
      GeminiModelDescriptor("models/gemini-3.0-flash", listOf("generateContent")),
      GeminiModelDescriptor("models/gemini-2.0-flash-exp", listOf("generateContent")),
      GeminiModelDescriptor("models/gemini-1.5-flash", listOf("generateContent"))
    )

    val ranked = GeminiModelSelector.selectRankedModels(models)

    assertFalse(ranked.any { it.contains("embedding") || it.contains("imagen") || it.contains("tts") || it.contains("image") })
    // Flash-Lite ranks first for ultra-low latency audio/lyrics tasks
    assertEquals("gemini-3.5-flash-lite", ranked.first())
    assertTrue(ranked.indexOf("gemini-3.0-flash") < ranked.indexOf("gemini-2.5-flash"))
    assertTrue(ranked.indexOf("gemini-2.5-flash") < ranked.indexOf("gemini-2.0-flash-exp"))
    assertTrue(ranked.indexOf("gemini-2.5-flash") < ranked.indexOf("gemini-2.5-pro"))
  }

  @Test
  fun selectRankedModels_honorsExplicitPreferredModelWhenAvailable() {
    val models = listOf(
      GeminiModelDescriptor("models/gemini-2.5-flash", listOf("generateContent")),
      GeminiModelDescriptor("models/gemini-2.5-pro", listOf("generateContent"))
    )

    val ranked = GeminiModelSelector.selectRankedModels(models, preferredModel = "models/gemini-2.5-pro")
    assertEquals("gemini-2.5-pro", ranked.first())
    assertEquals(listOf("gemini-2.5-pro", "gemini-2.5-flash"), ranked)
  }

  @Test
  fun parseBatchApiKeys_splitsNewlinesCommasSemicolonsAndDeduplicates() {
    val input = """
      AIzaSyKeyOne1111111111
      AIzaSyKeyTwo2222222222, AIzaSyKeyThree3333333333;
      AIzaSyKeyOne1111111111
      
    """.trimIndent()

    assertEquals(
      listOf("AIzaSyKeyOne1111111111", "AIzaSyKeyTwo2222222222", "AIzaSyKeyThree3333333333"),
      GeminiModelSelector.parseBatchApiKeys(input)
    )
  }

  @Test
  fun errorClassifiers_detectDeprecatedModelsAndJsonModeErrors() {
    assertTrue(GeminiModelSelector.isModelUnsupportedError(404, "models/gemini-2.0-flash is not found"))
    assertTrue(GeminiModelSelector.isModelUnsupportedError(400, "Model gemini-2.5-flash is not supported for generateContent"))
    assertTrue(GeminiModelSelector.isModelUnsupportedError(400, "models/gemini-2.0-flash is no longer available to new users"))
    assertFalse(GeminiModelSelector.isModelUnsupportedError(429, "Quota exceeded for quota metric"))
    assertFalse(GeminiModelSelector.isModelUnsupportedError(401, "API key not valid"))

    assertTrue(GeminiModelSelector.isJsonModeUnsupportedError(400, "JSON mode is not enabled for this model"))
    assertTrue(GeminiModelSelector.isJsonModeUnsupportedError(400, "Invalid argument: responseMimeType not supported"))
    assertFalse(GeminiModelSelector.isJsonModeUnsupportedError(429, "Rate limit exceeded"))

    // 503 high demand & 429 per-model quota should fall back to next candidate model; 401 should NOT
    assertTrue(GeminiModelSelector.shouldTryNextModel(503, "This model is currently experiencing high demand."))
    assertTrue(GeminiModelSelector.shouldTryNextModel(429, "Quota exceeded for quota metric"))
    assertTrue(GeminiModelSelector.shouldTryNextModel(404, "Model not found"))
    assertFalse(GeminiModelSelector.shouldTryNextModel(401, "API key not valid"))

    assertTrue(GeminiModelSelector.isThinkingConfigUnsupportedError(400, "Unknown name \"thinkingConfig\" at generation_config"))
    assertFalse(GeminiModelSelector.isThinkingConfigUnsupportedError(429, "Rate limit exceeded"))
  }

  @Test
  fun selectRankedModels_prefersStableFlashLiteOverPreviewAndHeavyFlash() {
    val models = listOf(
      GeminiModelDescriptor("models/gemini-3.0-flash-preview", listOf("generateContent")),
      GeminiModelDescriptor("models/gemini-3.8-flash", listOf("generateContent")),
      GeminiModelDescriptor("models/gemini-2.5-flash", listOf("generateContent")),
      GeminiModelDescriptor("models/gemini-2.5-flash-lite", listOf("generateContent"))
    )
    val ranked = GeminiModelSelector.selectRankedModels(models)
    assertEquals("gemini-2.5-flash-lite", ranked.first())

    assertEquals("level:minimal", GeminiModelSelector.recommendedThinkingMode("gemini-3.5-flash-lite"))
    assertEquals("level:low", GeminiModelSelector.recommendedThinkingMode("gemini-3.8-flash"))
    assertEquals("budget:0", GeminiModelSelector.recommendedThinkingMode("gemini-2.5-flash"))
    assertEquals("none", GeminiModelSelector.recommendedThinkingMode("gemini-1.5-flash"))
  }

  @Test
  fun selectRankedOpenAiAndWhisperModels_filtersAndRanksGroqModelsCleanly() {
    val groqModels = listOf(
      "whisper-large-v3",
      "whisper-large-v3-turbo",
      "playai-tts",
      "meta-llama/llama-guard-4-12b",
      "llama-3.1-8b-instant",
      "meta-llama/llama-4-scout-17b-16e-instruct",
      "openai/gpt-oss-20b"
    )
    val chat = GeminiModelSelector.selectRankedOpenAiChatModels(groqModels)
    assertFalse(chat.any { it.contains("whisper") || it.contains("tts") || it.contains("guard") })
    assertEquals("llama-3.1-8b-instant", chat.first())

    val whisper = GeminiModelSelector.selectRankedWhisperModels(groqModels)
    assertEquals(listOf("whisper-large-v3-turbo", "whisper-large-v3"), whisper)

    assertTrue(
      GeminiModelSelector.isModelUnsupportedError(
        404,
        "The model `llama-3.3-70b-versatile` does not exist or you do not have access to it."
      )
    )
  }
}
