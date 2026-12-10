package com.cloudpulse.music.domain.lyrics

import com.cloudpulse.music.cloud.SecureTokenStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

@Serializable
enum class AiProviderType(
  val displayName: String,
  val defaultModel: String,
  val defaultBaseUrl: String
) {
  GEMINI(
    displayName = "Google Gemini",
    defaultModel = "auto",
    defaultBaseUrl = "https://generativelanguage.googleapis.com/v1beta"
  ),
  OPENAI(
    displayName = "OpenAI",
    defaultModel = "gpt-4o-mini",
    defaultBaseUrl = "https://api.openai.com/v1"
  ),
  OPENROUTER(
    displayName = "OpenRouter",
    defaultModel = "google/gemini-2.5-flash",
    defaultBaseUrl = "https://openrouter.ai/api/v1"
  ),
  GROQ(
    displayName = "Groq",
    defaultModel = "auto",
    defaultBaseUrl = "https://api.groq.com/openai/v1"
  ),
  OPENAI_COMPATIBLE(
    displayName = "OpenAI-Compatible",
    defaultModel = "gpt-4o-mini",
    defaultBaseUrl = ""
  );

  companion object {
    const val AUTO_MODEL = "auto"
  }
}

@Serializable
data class AiApiKeyEntry(
  val id: String = UUID.randomUUID().toString(),
  val label: String = "",
  val provider: AiProviderType = AiProviderType.GEMINI,
  val apiKey: String,
  val model: String = provider.defaultModel,
  val baseUrl: String = provider.defaultBaseUrl,
  val enabled: Boolean = true,
  val resolvedModel: String? = null
)

data class AiApiKeySummary(
  val id: String,
  val label: String,
  val provider: AiProviderType,
  val maskedKey: String,
  val model: String,
  val resolvedModel: String?,
  val baseUrl: String,
  val enabled: Boolean
)

@Serializable
data class AiSongIdentification(
  val title: String = "",
  val artist: String = "",
  val language: String = "",
  val heardLyrics: String = "",
  val confidence: String = "medium",
  val note: String = ""
) {
  val isUsable: Boolean
    get() = title.trim().isNotBlank() && !LyricsMatcher.isGenericTrackTitle(title)
}

@Serializable
data class GeminiModelDescriptor(
  val name: String = "",
  val supportedGenerationMethods: List<String> = emptyList()
)

@Serializable
private data class GeminiModelsListResponse(
  val models: List<GeminiModelDescriptor> = emptyList()
)

/**
 * Pure-Kotlin selector that inspects `/v1beta/models` output from Gemini and ranks
 * the best active text-generation models (Flash / Flash-Lite first, newest version first),
 * eliminating hard-coded deprecated model breakage.
 */
object GeminiModelSelector {
  private val VERSION_REGEX = Regex("""gemini-(\d+)(?:\.(\d+))?""", RegexOption.IGNORE_CASE)
  private val EXCLUDED_KEYWORDS = listOf(
    "embedding", "imagen", "veo", "tts", "audio", "image", "robotics",
    "computer-use", "deep-research", "aqa", "bison", "gecko", "live",
    "learnlm", "vision", "nano"
  )

  val STATIC_FALLBACK_MODELS: List<String> = listOf(
    "gemini-2.5-flash-lite",
    "gemini-flash-lite-latest",
    "gemini-2.5-flash",
    "gemini-flash-latest",
    "gemini-2.0-flash-lite"
  )

  fun normalizeModelId(rawName: String): String =
    rawName.trim().removePrefix("models/").trim()

  fun selectRankedModels(
    models: List<GeminiModelDescriptor>,
    preferredModel: String? = null
  ): List<String> {
    val eligible = models.filter { descriptor ->
      val id = normalizeModelId(descriptor.name).lowercase()
      val supportsGenerate = descriptor.supportedGenerationMethods.any {
        it.equals("generateContent", ignoreCase = true)
      }
      supportsGenerate &&
        id.startsWith("gemini-") &&
        EXCLUDED_KEYWORDS.none { id.contains(it) }
    }.map { normalizeModelId(it.name) }.distinct()

    val ranked = eligible.sortedWith(
      compareByDescending<String> { scoreModel(it) }
        .thenBy { it.length }
        .thenBy { it }
    )

    val pref = preferredModel?.let(::normalizeModelId)?.takeIf {
      it.isNotBlank() && !it.equals(AiProviderType.AUTO_MODEL, ignoreCase = true)
    }

    return buildList {
      if (pref != null && eligible.any { it.equals(pref, ignoreCase = true) }) {
        add(eligible.first { it.equals(pref, ignoreCase = true) })
      }
      ranked.forEach { if (!contains(it)) add(it) }
    }
  }

  private fun scoreModel(modelId: String): Int {
    val id = modelId.lowercase()
    var score = 0

    // Prioritize Flash-Lite FIRST for ultra-low-latency (0.5–1.5s) audio/lyrics tasks,
    // avoiding heavy reasoning models (like gemini-3.8-flash / pro) that often time out on audio.
    when {
      id.contains("flash-lite") -> score += 480
      id.contains("flash") -> score += 380
      id.contains("pro") -> score += 180
      else -> score += 100
    }

    // Prefer newer Gemini generations dynamically (e.g. 3.5 > 3.0 > 2.5 > 2.0 > 1.5)
    val match = VERSION_REGEX.find(id)
    if (match != null) {
      val major = match.groupValues[1].toIntOrNull() ?: 0
      val minor = match.groupValues[2].toIntOrNull() ?: 0
      score += major * 40 + minor * 4
    } else if (id.endsWith("-latest")) {
      score += 110
    }

    // Prefer stable GA releases over experimental / preview / dated snapshots
    if (id.contains("-exp")) score -= 90
    if (id.contains("preview")) score -= 60
    if (id.contains("thinking")) score -= 60
    if (Regex("""-\d{2}-\d{2}$""").containsMatchIn(id)) score -= 10

    return score
  }

  /**
   * Builds generation-appropriate low-latency thinking configuration:
   * - Gemini 3.x models use `thinkingLevel` (`"minimal"` for flash-lite / preview, `"low"` for 3.8+)
   * - Gemini 2.5 models use `thinkingBudget = 0`
   * - Older models do not use `thinkingConfig`
   */
  fun recommendedThinkingMode(modelId: String): String {
    val id = normalizeModelId(modelId).lowercase()
    val match = VERSION_REGEX.find(id)
    val major = match?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
    val minor = match?.groupValues?.getOrNull(2)?.toIntOrNull() ?: 0
    return when {
      major >= 3 -> if (id.contains("flash-lite") || minor < 8) "level:minimal" else "level:low"
      major == 2 && minor >= 5 -> "budget:0"
      else -> "none"
    }
  }

  /**
   * Splits pasted text by newline / comma / semicolon so users can paste multiple API keys at once.
   */
  fun parseBatchApiKeys(rawInput: String): List<String> =
    rawInput
      .split('\n', '\r', ',', ';')
      .map { it.trim() }
      .filter { it.isNotBlank() }
      .distinct()

  /**
   * Detects whether an API error means the chosen model is deprecated / unsupported / missing.
   */
  fun isModelUnsupportedError(httpCode: Int, errorMessage: String): Boolean {
    if (httpCode == 404) return true
    val msg = errorMessage.lowercase()
    return (httpCode == 400 || httpCode == 403) && (
      msg.contains("not found") ||
        msg.contains("does not exist") ||
        msg.contains("do not have access") ||
        msg.contains("decommissioned") ||
        msg.contains("not supported") ||
        msg.contains("no longer available") ||
        msg.contains("deprecated") ||
        msg.contains("retired") ||
        msg.contains("is not enabled") ||
        msg.contains("invalid model")
      )
  }

  /**
   * Ranks available chat models returned by OpenAI-compatible `GET /models` (e.g. Groq),
   * excluding audio/STT/TTS/guard/embedding models and prioritizing fast instruction models.
   */
  fun selectRankedOpenAiChatModels(modelIds: List<String>): List<String> {
    val excluded = listOf(
      "whisper", "tts", "guard", "embed", "moderation", "playai",
      "orpheus", "audio", "speech", "vision-preview", "rerank", "dall-e"
    )
    return modelIds
      .map { it.trim() }
      .filter { id ->
        id.isNotBlank() && excluded.none { id.lowercase().contains(it) }
      }
      .distinct()
      .sortedByDescending { id ->
        val low = id.lowercase()
        var s = 0
        when {
          low.contains("llama-3.1-8b-instant") -> s += 500
          low.contains("llama-4-scout") -> s += 480
          low.contains("llama-3.3") -> s += 460
          low.contains("gpt-oss-20b") -> s += 450
          low.contains("gpt-4o-mini") || low.contains("gpt-4.1-mini") -> s += 470
          low.contains("qwen") -> s += 420
          low.contains("llama") -> s += 400
          low.contains("gemma") -> s += 380
          low.contains("mistral") || low.contains("mixtral") -> s += 360
          else -> s += 200
        }
        if (low.contains("instant") || low.contains("mini") || low.contains("fast")) s += 40
        if (low.contains("compound")) s -= 80
        s
      }
  }

  /**
   * Ranks available Whisper STT models returned by Groq `GET /models`.
   */
  fun selectRankedWhisperModels(modelIds: List<String>): List<String> =
    modelIds
      .map { it.trim() }
      .filter { it.lowercase().contains("whisper") }
      .distinct()
      .sortedByDescending { id ->
        val low = id.lowercase()
        when {
          low == "whisper-large-v3-turbo" -> 500
          low.contains("turbo") -> 450
          low == "whisper-large-v3" -> 420
          low.contains("v3") -> 400
          else -> 300
        }
      }

  /**
   * Returns `true` when trying the next available Gemini model makes sense:
   * - deprecated / unsupported / missing model (404 / 400)
   * - model temporarily overloaded / experiencing high demand (503 / 500 / 502 / 504)
   * - per-model free-tier quota / rate limit (429) — e.g. `flash` exhausted while `flash-lite` is open
   * Returns `false` for invalid API key errors (401 / 403 invalid key).
   */
  fun shouldTryNextModel(httpCode: Int, errorMessage: String): Boolean {
    if (isModelUnsupportedError(httpCode, errorMessage)) return true
    if (httpCode == 429 || httpCode in 500..599) return true
    val msg = errorMessage.lowercase()
    return msg.contains("high demand") ||
      msg.contains("overloaded") ||
      msg.contains("try again later") ||
      msg.contains("temporarily unavailable") ||
      msg.contains("resource exhausted")
  }

  fun isJsonModeUnsupportedError(httpCode: Int, errorMessage: String): Boolean {
    if (httpCode != 400) return false
    val msg = errorMessage.lowercase()
    return msg.contains("responsemimetype") ||
      msg.contains("response_mime_type") ||
      msg.contains("json mode") ||
      msg.contains("response_format")
  }

  fun isThinkingConfigUnsupportedError(httpCode: Int, errorMessage: String): Boolean {
    if (httpCode != 400) return false
    val msg = errorMessage.lowercase()
    return msg.contains("thinkingconfig") ||
      msg.contains("thinking_config") ||
      msg.contains("thinkingbudget") ||
      msg.contains("thinking_budget") ||
      msg.contains("thinkinglevel") ||
      msg.contains("thinking_level") ||
      msg.contains("unknown name \"thinking")
  }
}

/**
 * Pure-Kotlin parser for Gemini / OpenAI JSON responses identifying a song from a lyric snippet.
 * Handles markdown code fences and surrounding prose gracefully (unit-testable on JVM).
 */
object AiSongRecognitionParser {
  private val json = Json { ignoreUnknownKeys = true; isLenient = true }

  fun parse(rawModelText: String?): Result<AiSongIdentification> = runCatching {
    val raw = rawModelText?.trim().orEmpty()
    require(raw.isNotBlank()) { "AI trả về phản hồi trống." }

    val unfenced = raw
      .replace(Regex("""^```(?:json)?\s*""", RegexOption.IGNORE_CASE), "")
      .replace(Regex("""\s*```$"""), "")
      .trim()

    val startIdx = unfenced.indexOf('{')
    val endIdx = unfenced.lastIndexOf('}')
    require(startIdx >= 0 && endIdx > startIdx) {
      "Không tìm thấy dữ liệu JSON hợp lệ trong phản hồi AI."
    }

    val jsonObjectStr = unfenced.substring(startIdx, endIdx + 1)
    val parsed = json.decodeFromString<AiSongIdentification>(jsonObjectStr)
    require(parsed.title.isNotBlank()) {
      parsed.note.ifBlank { "AI không nhận diện được bài hát từ đoạn lời này. Hãy thử nhập thêm 1 câu hát nữa." }
    }
    parsed.copy(
      title = parsed.title.trim(),
      artist = parsed.artist.trim(),
      language = parsed.language.trim(),
      heardLyrics = parsed.heardLyrics.trim(),
      confidence = parsed.confidence.trim().lowercase().ifBlank { "medium" },
      note = parsed.note.trim()
    )
  }

  fun maskApiKey(rawKey: String?): String? {
    val key = rawKey?.trim().orEmpty()
    if (key.isEmpty()) return null
    return if (key.length <= 8) "••••••"
    else "${key.take(4)}••••••${key.takeLast(4)}"
  }
}

@Serializable
private data class GeminiRequest(
  val contents: List<GeminiContent>,
  val generationConfig: GeminiGenerationConfig? = null
)

@Serializable
private data class GeminiContent(
  val parts: List<GeminiPart>
)

@Serializable
private data class GeminiInlineData(
  val mimeType: String,
  val data: String
)

@Serializable
private data class GeminiPart(
  val text: String? = null,
  val inlineData: GeminiInlineData? = null
)

@Serializable
private data class GeminiThinkingConfig(
  val thinkingBudget: Int? = null,
  val thinkingLevel: String? = null
)

@Serializable
private data class GeminiGenerationConfig(
  val temperature: Double = 0.0,
  val maxOutputTokens: Int = 160,
  val responseMimeType: String = "application/json",
  val thinkingConfig: GeminiThinkingConfig? = null
)

@Serializable
private data class WhisperTranscriptionResponse(
  val text: String = ""
)

@Serializable
private data class OpenAiModelsListResponse(
  val data: List<OpenAiModelItem> = emptyList()
)

@Serializable
private data class OpenAiModelItem(
  val id: String = ""
)

@Serializable
private data class GeminiResponse(
  val candidates: List<GeminiCandidate> = emptyList(),
  val error: GeminiError? = null
)

@Serializable
private data class GeminiCandidate(
  val content: GeminiContent? = null
)

@Serializable
private data class GeminiError(
  val message: String? = null
)

@Serializable
private data class OpenAiChatRequest(
  val model: String,
  val messages: List<OpenAiMessage>,
  val temperature: Double = 0.0,
  val max_tokens: Int = 160
)

@Serializable
private data class OpenAiMessage(
  val role: String,
  val content: String
)

@Serializable
private data class OpenAiChatResponse(
  val choices: List<OpenAiChoice> = emptyList(),
  val error: OpenAiError? = null
)

@Serializable
private data class OpenAiChoice(
  val message: OpenAiMessage? = null
)

@Serializable
private data class OpenAiError(
  val message: String? = null
)

private class ApiCallException(
  val httpCode: Int,
  override val message: String
) : IOException(message)

/**
 * Multi-key, multi-provider AI Lyrics helper (keys encrypted via Android Keystore AES-256-GCM
 * inside [SecureTokenStore]).
 *
 * - Supports unlimited API keys across Google Gemini, OpenAI, OpenRouter, Groq, or any
 *   OpenAI-compatible endpoint, with automatic failover / key rotation on quota or errors.
 * - For Gemini keys, automatically discovers active Flash models from `/v1beta/models`
 *   so deprecated model IDs (like `gemini-2.0-flash`) never break the app.
 */
class AiLyricsService(
  private val secureTokenStore: SecureTokenStore,
  private val okHttpClient: OkHttpClient
) {
  private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
  @OptIn(ExperimentalSerializationApi::class)
  private val geminiRequestJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    explicitNulls = false
  }
  private val poolLock = Any()
  private val sessionCache = ConcurrentHashMap<String, AiSongIdentification>()
  private val fastHttpClient: OkHttpClient by lazy {
    okHttpClient.newBuilder()
      .connectTimeout(10, TimeUnit.SECONDS)
      .readTimeout(18, TimeUnit.SECONDS)
      .callTimeout(20, TimeUnit.SECONDS)
      .build()
  }
  private val audioHttpClient: OkHttpClient by lazy {
    okHttpClient.newBuilder()
      .connectTimeout(10, TimeUnit.SECONDS)
      .writeTimeout(18, TimeUnit.SECONDS)
      .readTimeout(20, TimeUnit.SECONDS)
      .callTimeout(24, TimeUnit.SECONDS)
      .build()
  }

  fun isConfigured(): Boolean = getEntries().any { it.enabled && it.apiKey.isNotBlank() }

  fun exportKeyEntries(): List<AiApiKeyEntry> = getEntries()

  fun replaceKeyEntries(entries: List<AiApiKeyEntry>) {
    synchronized(poolLock) {
      saveEntriesLocked(entries.filter { it.apiKey.isNotBlank() })
    }
  }

  fun getKeySummaries(): List<AiApiKeySummary> = getEntries().map { entry ->
    AiApiKeySummary(
      id = entry.id,
      label = entry.label.ifBlank { entry.provider.displayName },
      provider = entry.provider,
      maskedKey = AiSongRecognitionParser.maskApiKey(entry.apiKey) ?: "••••••",
      model = entry.model.ifBlank { entry.provider.defaultModel },
      resolvedModel = entry.resolvedModel,
      baseUrl = entry.baseUrl.ifBlank { entry.provider.defaultBaseUrl },
      enabled = entry.enabled
    )
  }

  fun getMaskedApiKey(): String? {
    val entries = getEntries()
    if (entries.isEmpty()) return null
    val active = entries.filter { it.enabled }
    val firstMasked = AiSongRecognitionParser.maskApiKey(
      (active.firstOrNull() ?: entries.first()).apiKey
    ) ?: return null
    return if (entries.size == 1) {
      val e = entries.first()
      "$firstMasked (${e.provider.displayName})"
    } else {
      "${active.size}/${entries.size} Key đang bật • $firstMasked..."
    }
  }

  /** Legacy single-key helper kept for compatibility; adds or updates a Gemini key. */
  fun saveApiKey(apiKey: String) {
    addApiKeys(
      rawKeysInput = apiKey,
      provider = AiProviderType.GEMINI,
      label = "",
      model = AiProviderType.AUTO_MODEL,
      baseUrl = AiProviderType.GEMINI.defaultBaseUrl
    )
  }

  /**
   * Adds one or multiple API keys (supports pasting multiple keys separated by newlines/commas).
   * Deduplicates existing identical `(provider, apiKey)` entries by updating their settings.
   * Returns the number of newly added or updated keys.
   */
  fun addApiKeys(
    rawKeysInput: String,
    provider: AiProviderType = AiProviderType.GEMINI,
    label: String = "",
    model: String = provider.defaultModel,
    baseUrl: String = provider.defaultBaseUrl
  ): Int {
    val parsedKeys = GeminiModelSelector.parseBatchApiKeys(rawKeysInput)
    if (parsedKeys.isEmpty()) return 0

    val cleanModel = model.trim().ifBlank { provider.defaultModel }
    val cleanBaseUrl = baseUrl.trim().trimEnd('/').ifBlank { provider.defaultBaseUrl }
    val cleanLabel = label.trim()

    synchronized(poolLock) {
      val current = getEntriesLocked().toMutableList()
      var count = 0
      parsedKeys.forEachIndexed { idx, key ->
        val existingIndex = current.indexOfFirst {
          it.provider == provider && it.apiKey == key
        }
        val entryLabel = when {
          cleanLabel.isNotBlank() && parsedKeys.size == 1 -> cleanLabel
          cleanLabel.isNotBlank() -> "$cleanLabel #${idx + 1}"
          else -> "${provider.displayName} #${current.size + 1}"
        }
        if (existingIndex >= 0) {
          val prev = current[existingIndex]
          current[existingIndex] = prev.copy(
            label = if (cleanLabel.isNotBlank()) entryLabel else prev.label,
            model = cleanModel,
            baseUrl = cleanBaseUrl,
            enabled = true,
            resolvedModel = if (cleanModel == prev.model) prev.resolvedModel else null
          )
        } else {
          current.add(
            AiApiKeyEntry(
              label = entryLabel,
              provider = provider,
              apiKey = key,
              model = cleanModel,
              baseUrl = cleanBaseUrl,
              enabled = true
            )
          )
        }
        count++
      }
      saveEntriesLocked(current)
      return count
    }
  }

  fun setKeyEnabled(entryId: String, enabled: Boolean) {
    synchronized(poolLock) {
      val updated = getEntriesLocked().map { entry ->
        if (entry.id == entryId) entry.copy(enabled = enabled) else entry
      }
      saveEntriesLocked(updated)
    }
  }

  fun updateKeyModel(entryId: String, newModel: String) {
    synchronized(poolLock) {
      val updated = getEntriesLocked().map { entry ->
        if (entry.id == entryId) {
          val clean = newModel.trim().ifBlank { entry.provider.defaultModel }
          entry.copy(model = clean, resolvedModel = null)
        } else {
          entry
        }
      }
      saveEntriesLocked(updated)
    }
  }

  fun removeApiKey(entryId: String) {
    synchronized(poolLock) {
      val remaining = getEntriesLocked().filterNot { it.id == entryId }
      saveEntriesLocked(remaining)
    }
  }

  fun clearApiKey() {
    synchronized(poolLock) {
      secureTokenStore.deleteSecret(SECRET_AI_KEY_POOL)
      secureTokenStore.deleteSecret(SECRET_GEMINI_API_KEY)
    }
  }

  suspend fun testKey(entryId: String): Result<String> = withContext(Dispatchers.IO) {
    runCatching {
      val entry = getEntries().firstOrNull { it.id == entryId }
        ?: throw IllegalStateException("Không tìm thấy API Key này.")
      val (_, usedModel) = executePromptWithEntry(
        entry = entry,
        prompt = """Reply with JSON: {"status":"ok"}""",
        useJsonMode = true
      )
      "Kết nối ${entry.provider.displayName} ($usedModel) thành công!"
    }
  }

  suspend fun testConnection(): Result<String> = withContext(Dispatchers.IO) {
    runCatching {
      val enabled = getEntries().filter { it.enabled && it.apiKey.isNotBlank() }
      if (enabled.isEmpty()) {
        throw IllegalStateException("Chưa có API Key nào đang bật.")
      }
      var successCount = 0
      val details = mutableListOf<String>()
      val failures = mutableListOf<String>()

      for (entry in enabled) {
        val label = entry.label.ifBlank { entry.provider.displayName }
        runCatching {
          executePromptWithEntry(
            entry = entry,
            prompt = """Reply with JSON: {"status":"ok"}""",
            useJsonMode = true
          )
        }.onSuccess { (_, usedModel) ->
          successCount++
          details.add("$label ($usedModel)")
        }.onFailure { err ->
          failures.add("$label: ${err.localizedMessage ?: "Lỗi kết nối"}")
        }
      }

      if (successCount == 0) {
        throw IOException(failures.joinToString("\n"))
      }
      val summary = "Hoạt động $successCount/${enabled.size} Key: ${details.joinToString(", ")}"
      if (failures.isEmpty()) summary
      else "$summary\nLỗi: ${failures.joinToString("; ")}"
    }
  }

  /**
   * Fast, low-token AI song normalization directly from a messy filename / combined title-artist
   * (e.g. `"02. Khánh Ly - Diễm Xưa [FLAC]"` or `"Thym in the rain"`), BEFORE asking the user
   * to type remembered lyrics.
   */
  suspend fun identifySongFromTitle(
    rawTitle: String,
    rawArtist: String = "",
    rawAlbum: String = "",
    languageHint: LyricsLanguageHint = LyricsLanguageHint.AUTO
  ): Result<AiSongIdentification> = withContext(Dispatchers.IO) {
    runCatching {
      val cleanTitle = rawTitle.trim()
      require(cleanTitle.length >= 2 && !LyricsMatcher.isGenericTrackTitle(cleanTitle)) {
        "Tên file quá chung chung (VD: AudioTrack 02), hãy nhập thêm 1 câu lời hoặc tên bài."
      }
      val cacheKey = "title:${cleanTitle.lowercase()}|${rawArtist.trim().lowercase()}|${languageHint.name}"
      sessionCache[cacheKey]?.let { return@runCatching it }

      val meta = buildString {
        append("File/Title:\"$cleanTitle\"")
        val a = rawArtist.trim()
        if (a.isNotBlank() && a.lowercase() !in GENERIC_ARTIST_LABELS) append(" Artist:\"$a\"")
        val al = rawAlbum.trim()
        if (al.isNotBlank() && al.lowercase() !in GENERIC_ALBUM_LABELS) append(" Album:\"$al\"")
        if (languageHint.promptInstruction.isNotBlank()) append("\n${languageHint.promptInstruction}")
      }
      val prompt = """Extract/fix exact original song metadata from noisy audio filename (may combine artist+title or have typos).
$meta
Return ONLY JSON: {"title":"","artist":"","language":"","confidence":"high|medium|low","note":""}
Empty title if unknown."""

      runSongIdentificationPrompt(prompt).also { sessionCache[cacheKey] = it }
    }
  }

  /**
   * Flexible AI lookup from ANY user clue: remembered lyric snippet, partial song title, or singer name.
   */
  suspend fun identifySongFromSnippet(
    lyricSnippet: String,
    hintTitle: String = "",
    hintArtist: String = "",
    languageHint: LyricsLanguageHint = LyricsLanguageHint.AUTO
  ): Result<AiSongIdentification> = withContext(Dispatchers.IO) {
    runCatching {
      val cleanSnippet = lyricSnippet.trim()
      require(cleanSnippet.length >= 2) { "Hãy nhập tên bài, ca sĩ hoặc 1 câu hát bạn nhớ." }

      val cacheKey = "clue:${cleanSnippet.lowercase()}|${hintTitle.trim().lowercase()}|${hintArtist.trim().lowercase()}|${languageHint.name}"
      sessionCache[cacheKey]?.let { return@runCatching it }

      val hint = buildString {
        if (hintTitle.isNotBlank() && !LyricsMatcher.isGenericTrackTitle(hintTitle)) {
          append(" FileHint:\"$hintTitle\"")
        }
        val a = hintArtist.trim()
        if (a.isNotBlank() && a.lowercase() !in GENERIC_ARTIST_LABELS) {
          append(" ArtistHint:\"$a\"")
        }
        if (languageHint.promptInstruction.isNotBlank()) {
          append("\n${languageHint.promptInstruction}")
        }
      }

      val prompt = """Identify exact original song from clue (lyric line, partial title, or singer, may have typos).
Clue:"$cleanSnippet"$hint
Return ONLY JSON: {"title":"","artist":"","language":"","confidence":"high|medium|low","note":"brief Vietnamese note if unsure"}
Empty title if unknown."""

      runSongIdentificationPrompt(prompt).also { sessionCache[cacheKey] = it }
    }
  }

  /**
   * Sends a compact 2-window audio collage (~16s total, ~512 Gemini audio tokens) directly to
   * Gemini Flash (`thinkingBudget = 0`). Supports progressive retries ("Nghe thêm đoạn khác")
   * by accumulating previously heard lyric lines and explicitly excluding rejected wrong guesses.
   */
  suspend fun identifySongFromAudioClip(
    audioBytes: ByteArray,
    mimeType: String,
    hintTitle: String = "",
    hintArtist: String = "",
    previousHeardLyrics: List<String> = emptyList(),
    excludedGuesses: List<String> = emptyList(),
    sampledTimeSummary: String = "",
    languageHint: LyricsLanguageHint = LyricsLanguageHint.AUTO
  ): Result<AiSongIdentification> = withContext(Dispatchers.IO) {
    runCatching {
      require(audioBytes.size >= 4_000) { "Đoạn âm thanh quá ngắn để nhận diện." }
      val entries = getEntries().filter { it.enabled && it.apiKey.isNotBlank() }

      // Fast Path A: Groq Whisper Large-v3-Turbo (~0.5s free multilingual Speech-to-Text!)
      val groqKeys = entries.filter { it.provider == AiProviderType.GROQ }
      if (groqKeys.isNotEmpty()) {
        for (groqEntry in groqKeys) {
          val transcribed = runCatching {
            transcribeWithGroqWhisper(groqEntry, audioBytes, mimeType, languageHint)
          }.getOrNull()?.trim().orEmpty()

          if (transcribed.length >= 6) {
            val combinedClue = (previousHeardLyrics + transcribed).distinct().joinToString(" / ")
            val excludedLine = if (excludedGuesses.isNotEmpty()) {
              " (NOT: ${excludedGuesses.joinToString(", ")})"
            } else ""
            val identified = identifySongFromSnippet(
              lyricSnippet = "$combinedClue$excludedLine",
              hintTitle = hintTitle,
              hintArtist = hintArtist,
              languageHint = languageHint
            ).getOrNull()

            if (identified != null && identified.isUsable) {
              val noteParts = listOfNotNull(
                "Groq Whisper (~0.5s)",
                sampledTimeSummary.takeIf { it.isNotBlank() }?.let { "mốc $it" },
                identified.note.takeIf { it.isNotBlank() }
              )
              return@runCatching identified.copy(
                heardLyrics = transcribed,
                note = noteParts.joinToString(" • ")
              )
            }
          }
        }
      }

      // Fast Path B: Gemini Flash-Lite native multimodal audio understanding
      val geminiKeys = entries.filter { it.provider == AiProviderType.GEMINI }
      if (geminiKeys.isEmpty()) {
        throw IllegalStateException(
          "Chế độ AI nghe đoạn nhạc cần ít nhất 1 Google Gemini hoặc Groq API Key đang bật trong Cài đặt."
        )
      }

      val base64Audio = Base64.getEncoder().encodeToString(audioBytes)
      val extraContext = buildString {
        if (languageHint.promptInstruction.isNotBlank()) {
          append("\n${languageHint.promptInstruction}")
        }
        if (hintTitle.isNotBlank() && !LyricsMatcher.isGenericTrackTitle(hintTitle)) {
          append("\nFileHint: \"$hintTitle\"")
        }
        val a = hintArtist.trim()
        if (a.isNotBlank() && a.lowercase() !in GENERIC_ARTIST_LABELS) {
          append("\nArtistHint: \"$a\"")
        }
        if (previousHeardLyrics.isNotEmpty()) {
          append("\nEarlier segments from the SAME song had these lyrics: \"${previousHeardLyrics.joinToString(" / ")}\"")
        }
        if (excludedGuesses.isNotEmpty()) {
          append("\nIMPORTANT — User rejected these WRONG guesses, do NOT suggest them again: ${excludedGuesses.joinToString(", ")}")
        }
      }
      val prompt = """This audio contains 1-2 short excerpts from the same song. Transcribe the clearest vocal lyric lines you hear into "heardLyrics", combine with any earlier clues, and identify the EXACT original song (pay close attention to original language & melody).$extraContext
Return ONLY JSON: {"title":"","artist":"","language":"","heardLyrics":"","confidence":"high|medium|low","note":"brief Vietnamese note if instrumental or unclear"}
If only instrumental music with no vocals, set title="" and explain in note."""

      val parts = listOf(
        GeminiPart(inlineData = GeminiInlineData(mimeType = mimeType, data = base64Audio)),
        GeminiPart(text = prompt)
      )

      val errors = mutableListOf<String>()
      for (entry in geminiKeys) {
        val attempt = runCatching {
          val (rawReply, _) = callGeminiWithAutoDiscovery(
            entry = entry,
            prompt = prompt,
            useJsonMode = true,
            customParts = parts
          )
          val parsed = AiSongRecognitionParser.parse(rawReply).getOrThrow()
          if (sampledTimeSummary.isNotBlank()) {
            val combinedNote = listOf("Đã nghe: $sampledTimeSummary", parsed.note)
              .filter { it.isNotBlank() }
              .joinToString(" • ")
            parsed.copy(note = combinedNote)
          } else {
            parsed
          }
        }
        if (attempt.isSuccess) return@runCatching attempt.getOrThrow()
        val msg = attempt.exceptionOrNull()?.localizedMessage ?: "Lỗi nhận diện âm thanh"
        errors.add("${entry.label.ifBlank { entry.provider.displayName }}: $msg")
      }
      throw IOException("AI không nhận diện được từ đoạn nhạc:\n${errors.joinToString("\n")}")
    }
  }

  private fun runSongIdentificationPrompt(prompt: String): AiSongIdentification {
    val enabled = getEntries().filter { it.enabled && it.apiKey.isNotBlank() }
    if (enabled.isEmpty()) {
      throw IllegalStateException("Chưa cấu hình AI API Key trong mục Cài đặt.")
    }

    val errors = mutableListOf<String>()
    for (entry in enabled) {
      val attempt = runCatching {
        val (rawReply, _) = executePromptWithEntry(entry = entry, prompt = prompt, useJsonMode = true)
        AiSongRecognitionParser.parse(rawReply).getOrThrow()
      }
      if (attempt.isSuccess) {
        return attempt.getOrThrow()
      }
      val errMsg = attempt.exceptionOrNull()?.localizedMessage ?: "Lỗi không xác định"
      errors.add("${entry.label.ifBlank { entry.provider.displayName }}: $errMsg")
    }

    throw IOException("Tất cả ${enabled.size} API Key đều thất bại:\n${errors.joinToString("\n")}")
  }

  private fun executePromptWithEntry(
    entry: AiApiKeyEntry,
    prompt: String,
    useJsonMode: Boolean
  ): Pair<String, String> = when (entry.provider) {
    AiProviderType.GEMINI -> callGeminiWithAutoDiscovery(entry, prompt, useJsonMode)
    AiProviderType.OPENAI,
    AiProviderType.OPENROUTER,
    AiProviderType.GROQ,
    AiProviderType.OPENAI_COMPATIBLE -> callOpenAiCompatible(entry, prompt)
  }

  private fun callGeminiWithAutoDiscovery(
    entry: AiApiKeyEntry,
    prompt: String,
    useJsonMode: Boolean,
    customParts: List<GeminiPart>? = null
  ): Pair<String, String> {
    val baseUrl = entry.baseUrl.ifBlank { AiProviderType.GEMINI.defaultBaseUrl }.trimEnd('/')
    val requestedModel = entry.model.trim()
    val isAuto = requestedModel.isBlank() || requestedModel.equals(AiProviderType.AUTO_MODEL, ignoreCase = true)

    // 1. Fast path: try previously resolved working model or explicit user model first.
    // For audio requests in auto mode, skip heavy non-lite 3.8+ models that tend to stall on audio.
    val firstTryModel = if (isAuto) {
      entry.resolvedModel?.takeIf {
        it.isNotBlank() && (customParts == null || it.contains("lite", ignoreCase = true) || it.contains("2.5-flash", ignoreCase = true))
      }
    } else {
      GeminiModelSelector.normalizeModelId(requestedModel)
    }

    var lastError: Throwable? = null
    val triedModels = mutableListOf<String>()
    if (!firstTryModel.isNullOrBlank()) {
      triedModels.add(firstTryModel)
      try {
        val text = invokeGeminiModel(baseUrl, entry.apiKey, firstTryModel, prompt, useJsonMode, customParts)
        rememberResolvedModel(entry.id, firstTryModel)
        return text to firstTryModel
      } catch (e: ApiCallException) {
        lastError = e
        if (!GeminiModelSelector.shouldTryNextModel(e.httpCode, e.message)) {
          throw e
        }
      } catch (e: java.net.SocketTimeoutException) {
        // Model timed out -> fall through to auto-discover faster flash-lite model instead of failing
        lastError = IOException("Model $firstTryModel phản hồi chậm (timeout)", e)
      }
    }

    // 2. Auto-discover models actually available for this API key via /v1beta/models
    val discovered = runCatching { fetchAvailableGeminiModels(baseUrl, entry.apiKey) }
      .getOrDefault(emptyList())
    val candidates = buildList {
      GeminiModelSelector.selectRankedModels(discovered, preferredModel = requestedModel.takeUnless { isAuto })
        .forEach { if (it != firstTryModel && !contains(it)) add(it) }
      if (isEmpty()) {
        GeminiModelSelector.STATIC_FALLBACK_MODELS.forEach {
          if (it != firstTryModel && !contains(it)) add(it)
        }
      }
    }.take(if (customParts != null) 2 else MAX_GEMINI_FALLBACK_ATTEMPTS)

    for (candidate in candidates) {
      triedModels.add(candidate)
      try {
        val text = invokeGeminiModel(baseUrl, entry.apiKey, candidate, prompt, useJsonMode, customParts)
        rememberResolvedModel(entry.id, candidate)
        return text to candidate
      } catch (e: ApiCallException) {
        lastError = e
        if (!GeminiModelSelector.shouldTryNextModel(e.httpCode, e.message)) {
          throw e
        }
      } catch (e: java.net.SocketTimeoutException) {
        lastError = IOException("Model $candidate phản hồi chậm (timeout)", e)
      }
    }

    val lastMsg = lastError?.localizedMessage ?: "Không tìm thấy model Gemini khả dụng."
    val modelsInfo = triedModels.takeIf { it.isNotEmpty() }?.joinToString(", ")
    throw IOException(
      if (modelsInfo != null) "$lastMsg (đã thử: $modelsInfo)" else lastMsg
    )
  }

  private fun fetchAvailableGeminiModels(
    baseUrl: String,
    apiKey: String
  ): List<GeminiModelDescriptor> {
    val request = Request.Builder()
      .url("$baseUrl/models?key=$apiKey&pageSize=100")
      .get()
      .build()

    fastHttpClient.newCall(request).execute().use { response ->
      val bodyStr = response.body?.string().orEmpty()
      if (!response.isSuccessful) {
        val err = runCatching { json.decodeFromString<GeminiResponse>(bodyStr) }
          .getOrNull()?.error?.message
          ?: "Gemini API lỗi HTTP ${response.code}"
        throw ApiCallException(response.code, err)
      }
      return runCatching { json.decodeFromString<GeminiModelsListResponse>(bodyStr) }
        .getOrNull()?.models.orEmpty()
    }
  }

  private fun invokeGeminiModel(
    baseUrl: String,
    apiKey: String,
    modelId: String,
    prompt: String,
    useJsonMode: Boolean,
    customParts: List<GeminiPart>? = null
  ): String {
    val cleanModel = GeminiModelSelector.normalizeModelId(modelId)
    val url = "$baseUrl/models/$cleanModel:generateContent?key=$apiKey"
    val requestParts = customParts ?: listOf(GeminiPart(text = prompt))

    val thinkingCfg = when (GeminiModelSelector.recommendedThinkingMode(cleanModel)) {
      "level:minimal" -> GeminiThinkingConfig(thinkingLevel = "minimal")
      "level:low" -> GeminiThinkingConfig(thinkingLevel = "low")
      "budget:0" -> GeminiThinkingConfig(thinkingBudget = 0)
      else -> null
    }

    fun send(withJsonMode: Boolean, withThinkingCfg: Boolean): Pair<Int, String> {
      val effectiveThinking = if (withThinkingCfg) thinkingCfg else null
      val genConfig = when {
        withJsonMode -> GeminiGenerationConfig(
          maxOutputTokens = if (customParts != null) 200 else 160,
          thinkingConfig = effectiveThinking
        )
        effectiveThinking != null -> GeminiGenerationConfig(
          maxOutputTokens = if (customParts != null) 200 else 160,
          responseMimeType = "text/plain",
          thinkingConfig = effectiveThinking
        )
        else -> null
      }
      val bodyObj = GeminiRequest(
        contents = listOf(GeminiContent(parts = requestParts)),
        generationConfig = genConfig
      )
      val payload = geminiRequestJson.encodeToString(bodyObj).toRequestBody(JSON_MEDIA_TYPE)
      val request = Request.Builder()
        .url(url)
        .header("Content-Type", "application/json")
        .post(payload)
        .build()
      val client = if (customParts != null) audioHttpClient else fastHttpClient
      client.newCall(request).execute().use { response ->
        return response.code to response.body?.string().orEmpty()
      }
    }

    var activeJsonMode = useJsonMode
    var activeZeroThinking = true
    var (code, bodyStr) = send(activeJsonMode, activeZeroThinking)

    // Gracefully downgrade thinkingConfig or responseMimeType if a specific model rejects them
    repeat(2) {
      if (code in 200..299) return@repeat
      val errMsg = runCatching { json.decodeFromString<GeminiResponse>(bodyStr) }
        .getOrNull()?.error?.message.orEmpty()
      when {
        activeZeroThinking && GeminiModelSelector.isThinkingConfigUnsupportedError(code, errMsg) -> {
          activeZeroThinking = false
          val retry = send(activeJsonMode, activeZeroThinking)
          code = retry.first
          bodyStr = retry.second
        }
        activeJsonMode && GeminiModelSelector.isJsonModeUnsupportedError(code, errMsg) -> {
          activeJsonMode = false
          val retry = send(activeJsonMode, activeZeroThinking)
          code = retry.first
          bodyStr = retry.second
        }
        else -> return@repeat
      }
    }

    val parsed = runCatching { json.decodeFromString<GeminiResponse>(bodyStr) }.getOrNull()
    if (code !in 200..299) {
      val errMsg = parsed?.error?.message ?: "Gemini API lỗi HTTP $code ($cleanModel)"
      throw ApiCallException(code, errMsg)
    }
    return parsed?.candidates
      ?.firstOrNull()
      ?.content
      ?.parts
      ?.mapNotNull { it.text?.takeIf(String::isNotBlank) }
      ?.joinToString("\n")
      .orEmpty()
  }

  private fun fetchAvailableOpenAiModels(
    baseUrl: String,
    apiKey: String
  ): List<String> {
    val modelsUrl = baseUrl.trimEnd('/').removeSuffix("/chat/completions") + "/models"
    val request = Request.Builder()
      .url(modelsUrl)
      .header("Authorization", "Bearer $apiKey")
      .get()
      .build()

    fastHttpClient.newCall(request).execute().use { response ->
      if (!response.isSuccessful) return emptyList()
      val bodyStr = response.body?.string().orEmpty()
      return runCatching { json.decodeFromString<OpenAiModelsListResponse>(bodyStr) }
        .getOrNull()?.data?.map { it.id }?.filter { it.isNotBlank() }.orEmpty()
    }
  }

  private fun transcribeWithGroqWhisper(
    entry: AiApiKeyEntry,
    audioBytes: ByteArray,
    mimeType: String,
    languageHint: LyricsLanguageHint
  ): String {
    val base = entry.baseUrl.trim().trimEnd('/').ifBlank { AiProviderType.GROQ.defaultBaseUrl }
    val ext = if (mimeType.contains("mp3") || mimeType.contains("mpeg")) "mp3" else "wav"
    val isoLang = when (languageHint) {
      LyricsLanguageHint.VIETNAMESE -> "vi"
      LyricsLanguageHint.ENGLISH -> "en"
      LyricsLanguageHint.CHINESE -> "zh"
      LyricsLanguageHint.KOREAN -> "ko"
      LyricsLanguageHint.JAPANESE -> "ja"
      LyricsLanguageHint.AUTO -> null
    }

    fun sendWhisper(whisperModel: String): Pair<Int, String> {
      val multipart = MultipartBody.Builder()
        .setType(MultipartBody.FORM)
        .addFormDataPart("model", whisperModel)
        .addFormDataPart("response_format", "json")
        .addFormDataPart("temperature", "0")
        .apply { if (isoLang != null) addFormDataPart("language", isoLang) }
        .addFormDataPart("file", "clip.$ext", audioBytes.toRequestBody(mimeType.toMediaType()))
        .build()

      val request = Request.Builder()
        .url("$base/audio/transcriptions")
        .header("Authorization", "Bearer ${entry.apiKey}")
        .post(multipart)
        .build()

      audioHttpClient.newCall(request).execute().use { response ->
        return response.code to response.body?.string().orEmpty()
      }
    }

    var (code, bodyStr) = sendWhisper("whisper-large-v3-turbo")
    if (code !in 200..299 && GeminiModelSelector.isModelUnsupportedError(code, bodyStr)) {
      val discovered = GeminiModelSelector.selectRankedWhisperModels(
        fetchAvailableOpenAiModels(base, entry.apiKey)
      ).filterNot { it == "whisper-large-v3-turbo" }.ifEmpty { listOf("whisper-large-v3") }
      for (alt in discovered.take(2)) {
        val retry = sendWhisper(alt)
        code = retry.first
        bodyStr = retry.second
        if (code in 200..299) break
      }
    }

    if (code !in 200..299) {
      throw ApiCallException(code, "Groq Whisper lỗi HTTP $code")
    }
    return runCatching { json.decodeFromString<WhisperTranscriptionResponse>(bodyStr) }
      .getOrNull()?.text.orEmpty()
  }

  private fun callOpenAiCompatible(
    entry: AiApiKeyEntry,
    prompt: String
  ): Pair<String, String> {
    val rawBase = entry.baseUrl.trim().trimEnd('/').ifBlank { entry.provider.defaultBaseUrl }
    require(rawBase.isNotBlank()) { "Thiếu địa chỉ Base URL cho ${entry.provider.displayName}." }
    val endpoint = if (rawBase.endsWith("/chat/completions", ignoreCase = true)) {
      rawBase
    } else {
      "$rawBase/chat/completions"
    }
    val requestedModel = entry.model.trim()
    val isAuto = requestedModel.isBlank() || requestedModel.equals(AiProviderType.AUTO_MODEL, ignoreCase = true)

    fun invokeChat(modelId: String): String {
      val bodyObj = OpenAiChatRequest(
        model = modelId,
        messages = listOf(OpenAiMessage(role = "user", content = prompt))
      )
      val payload = json.encodeToString(bodyObj).toRequestBody(JSON_MEDIA_TYPE)
      val request = Request.Builder()
        .url(endpoint)
        .header("Content-Type", "application/json")
        .header("Authorization", "Bearer ${entry.apiKey}")
        .apply {
          if (entry.provider == AiProviderType.OPENROUTER) {
            header("HTTP-Referer", "https://music-c.local")
            header("X-Title", "Music-C")
          }
        }
        .post(payload)
        .build()

      fastHttpClient.newCall(request).execute().use { response ->
        val bodyStr = response.body?.string().orEmpty()
        val parsed = runCatching { json.decodeFromString<OpenAiChatResponse>(bodyStr) }.getOrNull()
        if (!response.isSuccessful) {
          val errMsg = parsed?.error?.message ?: "${entry.provider.displayName} lỗi HTTP ${response.code}"
          throw ApiCallException(response.code, errMsg)
        }
        val reply = parsed?.choices?.firstOrNull()?.message?.content.orEmpty()
        if (reply.isBlank()) throw IOException("${entry.provider.displayName} trả về phản hồi trống.")
        return reply
      }
    }

    val firstModel = if (isAuto) {
      entry.resolvedModel?.takeIf { it.isNotBlank() }
    } else {
      requestedModel
    }

    var lastErr: Throwable? = null
    if (!firstModel.isNullOrBlank()) {
      try {
        val reply = invokeChat(firstModel)
        rememberResolvedModel(entry.id, firstModel)
        return reply to firstModel
      } catch (e: ApiCallException) {
        lastErr = e
        if (!GeminiModelSelector.shouldTryNextModel(e.httpCode, e.message)) {
          throw e
        }
      }
    }

    // Auto-discover available chat models via GET /models (fixes decommissioned Groq/OpenAI models automatically)
    val discovered = GeminiModelSelector.selectRankedOpenAiChatModels(
      fetchAvailableOpenAiModels(rawBase, entry.apiKey)
    ).filterNot { it == firstModel }.take(3)

    for (candidate in discovered) {
      try {
        val reply = invokeChat(candidate)
        rememberResolvedModel(entry.id, candidate)
        return reply to candidate
      } catch (e: ApiCallException) {
        lastErr = e
        if (!GeminiModelSelector.shouldTryNextModel(e.httpCode, e.message)) {
          throw e
        }
      }
    }

    throw lastErr ?: IOException("Không tìm thấy model khả dụng cho ${entry.provider.displayName}.")
  }

  private fun rememberResolvedModel(entryId: String, resolvedModel: String) {
    synchronized(poolLock) {
      val entries = getEntriesLocked()
      val idx = entries.indexOfFirst { it.id == entryId }
      if (idx < 0 || entries[idx].resolvedModel == resolvedModel) return
      val updated = entries.toMutableList()
      updated[idx] = entries[idx].copy(resolvedModel = resolvedModel)
      saveEntriesLocked(updated)
    }
  }

  private fun getEntries(): List<AiApiKeyEntry> = synchronized(poolLock) { getEntriesLocked() }

  private fun getEntriesLocked(): List<AiApiKeyEntry> {
    val rawPool = secureTokenStore.getSecret(SECRET_AI_KEY_POOL)
    if (!rawPool.isNullOrBlank()) {
      val decoded = runCatching { json.decodeFromString<List<AiApiKeyEntry>>(rawPool) }.getOrNull()
      if (decoded != null) return decoded
    }

    // Seamless one-time migration from legacy single Gemini API key
    val legacyKey = secureTokenStore.getSecret(SECRET_GEMINI_API_KEY)?.trim()
    if (!legacyKey.isNullOrBlank()) {
      val migrated = listOf(
        AiApiKeyEntry(
          label = "Google Gemini #1",
          provider = AiProviderType.GEMINI,
          apiKey = legacyKey,
          model = AiProviderType.AUTO_MODEL,
          baseUrl = AiProviderType.GEMINI.defaultBaseUrl,
          enabled = true
        )
      )
      saveEntriesLocked(migrated)
      secureTokenStore.deleteSecret(SECRET_GEMINI_API_KEY)
      return migrated
    }
    return emptyList()
  }

  private fun saveEntriesLocked(entries: List<AiApiKeyEntry>) {
    if (entries.isEmpty()) {
      secureTokenStore.deleteSecret(SECRET_AI_KEY_POOL)
    } else {
      secureTokenStore.saveSecret(SECRET_AI_KEY_POOL, json.encodeToString(entries))
    }
  }

  companion object {
    private const val SECRET_GEMINI_API_KEY = "ai_gemini_api_key"
    private const val SECRET_AI_KEY_POOL = "ai_api_key_pool_v2"
    private const val MAX_GEMINI_FALLBACK_ATTEMPTS = 4
    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    private val GENERIC_ARTIST_LABELS = setOf(
      "unknown artist", "nghệ sĩ chưa rõ", "google drive", "google drive (chia sẻ)", "nguồn trực tuyến"
    )
    private val GENERIC_ALBUM_LABELS = setOf(
      "unknown album", "album chưa rõ", "liên kết trực tiếp"
    )
  }
}
