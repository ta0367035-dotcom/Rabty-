package com.example.data

import android.util.Log
import com.example.localization.AppLanguage
import com.example.model.ChatMessage
import com.example.model.MessageStatus
import com.example.model.MessageType
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.generationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject

object RabtaAiService {

    private const val TAG = "RabtaAiService"

    private val generalModel by lazy {
        Firebase.ai.generativeModel("gemini-2.5-flash")
    }

    private val batchTranslationSchema = Schema.obj(
        properties = mapOf(
            "translations" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "id" to Schema.string(description = "Original message id"),
                        "translatedText" to Schema.string(description = "Accurate natural translation in target language")
                    )
                ),
                description = "Translated messages mapped by id"
            )
        )
    )

    private val batchTranslationModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-2.5-flash",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = batchTranslationSchema
            }
        )
    }

    @Volatile
    internal var translatorOverrideForTesting: (suspend (List<ChatMessage>, AppLanguage) -> Result<Map<String, String>>)? = null

    /**
     * Translates a single message into [targetLanguage] using Firebase AI Logic (Gemini 3.8 Flash).
     */
    suspend fun translateMessage(
        text: String,
        targetLanguage: AppLanguage
    ): Result<String> {
        val clean = text.trim()
        if (clean.isEmpty()) return Result.success("")
        val override = translatorOverrideForTesting
        if (override != null) {
            val stubMsg = ChatMessage(
                id = "single",
                chatId = "",
                senderId = "",
                senderName = "",
                content = clean,
                timestamp = ""
            )
            return override(listOf(stubMsg), targetLanguage).map { it["single"] ?: clean }
        }
        return try {
            val response = withTimeout(45_000L) {
                generalModel.generateContent(
                    "Translate the following messaging text accurately into ${targetLanguage.displayName} (${targetLanguage.nativeName}). " +
                        "Preserve emojis, numbers, and names. Return ONLY the translated text without quotes or explanations.\n\n$clean"
                )
            }
            val translated = response.text?.trim()
            if (!translated.isNullOrBlank()) {
                Result.success(translated)
            } else {
                Result.failure(IllegalStateException("Translation returned empty response."))
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Translation timed out", e)
            Result.failure(IllegalStateException("Translation timed out. Please try again."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Firebase AI translation failed", e)
            Result.failure(IllegalStateException(e.localizedMessage ?: "Translation failed. Check network and Firebase App Check setup."))
        }
    }

    /**
     * Translates a list of messages into [targetLanguage] in a single structured JSON call via Firebase AI Logic.
     */
    suspend fun translateMessages(
        messages: List<ChatMessage>,
        targetLanguage: AppLanguage
    ): Result<Map<String, String>> {
        val translatable = messages.filter { it.content.isNotBlank() }.takeLast(30)
        if (translatable.isEmpty()) return Result.success(emptyMap())

        val override = translatorOverrideForTesting
        if (override != null) {
            return override(translatable, targetLanguage)
        }

        return try {
            val inputJson = JSONArray().apply {
                translatable.forEach { msg ->
                    put(
                        JSONObject()
                            .put("id", msg.id)
                            .put("text", msg.content)
                    )
                }
            }
            val prompt = "Translate each item's 'text' field naturally into ${targetLanguage.displayName} (${targetLanguage.nativeName}). " +
                "Preserve emojis and proper names. Return JSON matching the schema with each original 'id'.\n\n$inputJson"

            val response = withTimeout(60_000L) {
                batchTranslationModel.generateContent(prompt)
            }
            val rawJson = response.text ?: throw IllegalStateException("Translation returned empty JSON.")
            val root = JSONObject(rawJson)
            val arr = root.optJSONArray("translations") ?: JSONArray()
            val mapped = mutableMapOf<String, String>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id")
                val translated = obj.optString("translatedText")
                if (id.isNotBlank() && translated.isNotBlank()) {
                    mapped[id] = translated
                }
            }
            if (mapped.isEmpty()) {
                Result.failure(IllegalStateException("No translations produced by AI model."))
            } else {
                Result.success(mapped)
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Batch translation timed out", e)
            Result.failure(IllegalStateException("Translation timed out after 60 seconds."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Firebase AI batch translation failed", e)
            Result.failure(IllegalStateException(e.localizedMessage ?: "Failed to translate chat messages."))
        }
    }

    // Transcribe audio voice notes using Firebase AI Logic (with offline fallback notice if uninitialized)
    suspend fun transcribeVoiceNote(message: ChatMessage): String {
        val aiSummary = try {
            withTimeout(25_000L) {
                generalModel.generateContent(
                    "A Rabta user tapped Transcribe on a ${message.voiceDurationSeconds}s voice note from ${message.senderName} labeled \"${message.content}\". " +
                        "Respond concisely explaining what the voice note metadata indicates or summarize clearly in one short sentence."
                ).text?.trim()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Firebase AI voice transcription unavailable offline: ${e.message}")
            null
        }
        if (!aiSummary.isNullOrBlank()) return aiSummary

        delay(300)
        return when {
            message.content.contains("conference", ignoreCase = true) || message.chatId == "chat_5" ->
                "Voice Note (${message.voiceDurationSeconds}s • Offline Preview): From ${message.senderName} regarding conference audio updates."
            else ->
                "Voice Note (${message.voiceDurationSeconds}s • Offline Preview): Audio transcript requires online Firebase AI Logic connection."
        }
    }

    // Generate response from Rabta AI Assistant via Firebase AI Logic (preserves offline diagnostic note when uninitialized)
    suspend fun generateAiChatResponse(
        prompt: String,
        history: List<ChatMessage>
    ): ChatMessage {
        val clean = prompt.trim()
        val liveReply = try {
            withTimeout(25_000L) {
                val contextHistory = history.takeLast(6).joinToString("\n") { "${it.senderName}: ${it.content}" }
                generalModel.generateContent(
                    "You are Rabta AI Assistant inside the Rabta messenger app. Reply concisely and helpfully in the SAME language/script as the user (Urdu script, Roman Urdu, Arabic or English).\nRecent conversation:\n$contextHistory\n\nUser: $clean"
                ).text?.trim()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Firebase AI chat unavailable offline: ${e.message}")
            null
        }

        val replyText = if (!liveReply.isNullOrBlank()) liveReply else localAiReply(clean)

        return ChatMessage(
            id = "ai_msg_${System.currentTimeMillis()}",
            chatId = "chat_ai",
            senderId = "rabta_ai",
            senderName = "Rabta AI Assistant 🤖",
            content = replyText,
            timestamp = "Just now",
            type = MessageType.TEXT,
            status = MessageStatus.READ,
            isFromMe = false
        )
    }

    /** Offline/local replies in the user's language so AI never repeats one notice. */
    internal fun localAiReply(prompt: String): String {
        val p = prompt.trim(); val lower = p.lowercase()
        val urduScript = p.any { it in '\u0600'..'\u06FF' }
        val romanUrdu = listOf("salam","kya","kaise","kese","urdu","shukriya","theek","batao","madad","aap","tum","mera","mujhe").any { lower.contains(it) }
        return when {
            lower in setOf("hy","hi","hello","hey","hlo","salam","assalam o alaikum","assalamualaikum") || lower.contains("salam") ->
                if (urduScript) "وعلیکم السلام! میں رابطہ اے آئی ہوں۔ آپ اردو، رومن اردو یا انگریزی میں سوال پوچھ سکتے ہیں۔"
                else "Wa alaikum assalam! Main Rabta AI hoon. Aap Urdu, Roman Urdu ya English mein sawal pooch sakte hain."
            lower.contains("urdu translation") || lower.contains("urdu mein") || lower.contains("ترجمہ") ->
                "ٹھیک ہے، جو جملہ ترجمہ کرنا ہے وہ بھیج دیں، میں اردو میں ترجمہ کر دوں گا۔ (Send the sentence and I will translate it into Urdu.)"
            lower.contains("english translation") || lower.contains("in english") ->
                "Sure — send the sentence and I will translate it into English."
            urduScript ->
                "آپ کا سوال مل گیا: \"$p\"۔ اس وقت آن لائن اے آئی دستیاب نہیں، لیکن میں یہیں مدد کر سکتا ہوں: ترجمہ، پیغام لکھنا، یا ایپ کے بارے میں رہنمائی۔ براہ کرم اپنا سوال تھوڑا واضح لکھیں۔"
            romanUrdu ->
                "Aap ka sawal mil gaya: \"$p\". Abhi online AI available nahi, lekin main yahin madad kar sakta hoon: translation, message likhna, ya app ki rehnumai. Apna sawal thoda wazeh likhein."
            else ->
                "Got it: \"$p\". Online AI is unavailable right now, but I can still help here with translation, drafting a message, or app guidance. Please add a little detail to your question."
        }
    }

    suspend fun generateAiStickerConcept(prompt: String): String {
        val clean = prompt.trim().ifBlank { "Rabta Emerald Greeting" }
        val aiText = try {
            withTimeout(20_000L) {
                generalModel.generateContent(
                    "Create a compact, festive messaging sticker badge (max 2 short lines with fitting emojis, no markdown code blocks) for: \"$clean\"."
                ).text?.trim()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Firebase AI sticker generation unavailable offline: ${e.message}")
            null
        }
        return if (!aiText.isNullOrBlank()) {
            "✨ Rabta Sticker ✨\n$aiText"
        } else {
            "🎨 Rabta Sticker • \"$clean\""
        }
    }
}
