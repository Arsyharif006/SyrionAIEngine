package com.example.ai

import android.util.Log
import com.example.model.AiModelSpec
import com.example.model.ChatMessage
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout

private const val TAG = "ChatAiRepository"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

val SUPPORTED_AI_MODELS = listOf(
    AiModelSpec(
        modelId = "gemini-4-hydrogen",
        label = "Gemini Hydrogen (Default)",
        subtitle = "Cepat & cerdas untuk obrolan umum dan analisis link",
        badge = "LOW Thinking"
    ),
    AiModelSpec(
        modelId = "gemini-3.5-flash-lite",
        label = "Gemini Flash-Lite",
        subtitle = "Latensi ultra-rendah untuk respons instan",
        badge = "MINIMAL Thinking"
    ),
    AiModelSpec(
        modelId = "gemini-3.8-flash",
        label = "Gemini Flash 3.8",
        subtitle = "Alternatif seimbang untuk penulisan & ringkasan",
        badge = "LOW Thinking"
    )
)

class ChatAiRepository {
    private val systemPrompt = content {
        text(
            "Kamu adalah asisten Chat AI di dalam aplikasi Syrion. " +
                "Jawab dengan bahasa Indonesia yang ramah, ringkas, jelas, dan membantu. " +
                "Jika pengguna bertanya dalam bahasa lain, sesuaikan dengan bahasanya."
        )
    }

    private fun thinkingLevelFor(modelId: String): ThinkingLevel = when (modelId) {
        "gemini-3.5-flash-lite" -> ThinkingLevel.MINIMAL
        else -> ThinkingLevel.LOW
    }

    private fun createModel(modelName: String): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig {
                    thinkingLevel = thinkingLevelFor(modelName)
                }
            },
            systemInstruction = systemPrompt
        )

    private val fallbackModel by lazy {
        createModel("gemini-3.5-flash-lite")
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    suspend fun streamReply(
        selectedModelId: String,
        history: List<ChatMessage>,
        userPrompt: String,
        onDelta: (String) -> Unit
    ): String {
        val primary = createModel(selectedModelId)
        val sdkHistory: List<Content> = history
            .filter { it.text.isNotBlank() && !it.isStreaming }
            .takeLast(16)
            .map { msg ->
                content(if (msg.isUser) "user" else "model") {
                    text(msg.text)
                }
            }

        suspend fun execute(model: GenerativeModel): String {
            val chat = model.startChat(history = sdkHistory)
            val buffer = StringBuilder()
            chat.sendMessageStream(userPrompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                    onDelta(buffer.toString())
                }
            }
            return buffer.toString()
        }

        return try {
            withTimeout(PRIMARY_TIMEOUT_MS) { execute(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model $selectedModelId timed out; failing over to gemini-3.5-flash-lite", e)
            withTimeout(FALLBACK_TIMEOUT_MS) { execute(fallbackModel) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e) || selectedModelId == "gemini-3.5-flash-lite") {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; failing over to gemini-3.5-flash-lite", e)
            withTimeout(FALLBACK_TIMEOUT_MS) { execute(fallbackModel) }
        }
    }
}
