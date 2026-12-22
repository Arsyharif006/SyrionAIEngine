package com.example.assistant

import org.json.JSONObject

data class WakeParseResult(
    val triggered: Boolean,
    val trailingCommand: String = ""
)

data class DeviceCommandPlan(
    val appQuery: String,
    val searchQuery: String = "",
    val chatTarget: String = "",
    val tabTarget: String = "",
    val preferChannel: Boolean = false
)

object VoiceCommandParser {

    private val WAKE_REGEX = Regex(
        """\b(?:hai|hey|halo|hello|hi|oke|ok|oy|eh)\s+(?:syrion|sirion|syirion|serion|suryon|cyrion|syrian|siri\s*on|siriyon)\b[\s,.:;!?-]*(.*)""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )

    private val ACTION_TAG_REGEX = Regex("""\[\[ACTION:\s*(\{.*?\})\s*]]""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))

    fun parseWakeWordTrigger(transcript: String): WakeParseResult {
        val clean = transcript.trim()
        if (clean.isBlank()) return WakeParseResult(triggered = false)
        val match = WAKE_REGEX.find(clean) ?: return WakeParseResult(triggered = false)
        val trailing = match.groupValues.getOrNull(1).orEmpty().trim()
            .trimStart(',', '.', ':', ';', '!', '?', '-', ' ')
        return WakeParseResult(triggered = true, trailingCommand = trailing)
    }

    fun extractDeviceActionsFromAi(rawText: String): List<DeviceCommandPlan> {
        val list = mutableListOf<DeviceCommandPlan>()
        ACTION_TAG_REGEX.findAll(rawText).forEach { match ->
            val jsonStr = match.groupValues[1]
            runCatching {
                val obj = JSONObject(jsonStr)
                val app = obj.optString("app", "").trim()
                val search = obj.optString("search", "").trim()
                val chat = obj.optString("chat", "").trim()
                val tab = obj.optString("tab", "").trim()
                val preferChannel = obj.optBoolean("preferChannel", false) ||
                    search.startsWith("channel ", ignoreCase = true) ||
                    search.startsWith("kanal ", ignoreCase = true)
                val cleanSearch = search
                    .replace(Regex("""^(?:channel|kanal)\s+""", RegexOption.IGNORE_CASE), "")
                    .trim()
                if (app.isNotBlank() || search.isNotBlank() || chat.isNotBlank() || tab.isNotBlank()) {
                    list.add(
                        DeviceCommandPlan(
                            appQuery = app.ifBlank { if (chat.isNotBlank()) "whatsapp" else "" },
                            searchQuery = cleanSearch,
                            chatTarget = chat,
                            tabTarget = tab,
                            preferChannel = preferChannel
                        )
                    )
                }
            }
        }
        return list
    }

    fun stripActionTags(rawText: String, isStreaming: Boolean): String {
        val withoutComplete = ACTION_TAG_REGEX.replace(rawText, "").trim()
        return if (isStreaming) {
            withoutComplete.replace(Regex("""\[\[ACTION:[^\]]*$"""), "").trimEnd()
        } else {
            withoutComplete
        }
    }

    fun parseHeuristicDeviceCommand(rawInput: String): DeviceCommandPlan? {
        val normalized = rawInput.trim()
            .replace(Regex("""^(?:tolong|coba|please|bisa|ayo|silakan)\s+""", RegexOption.IGNORE_CASE), "")
            .trim()
        if (normalized.isBlank()) return null

        // Must express an open/launch/search/tab/chat action intent
        val openMatch = Regex(
            """^(?:buka(?:kan|in)?|open|jalankan|launch)\s+(.+)""",
            RegexOption.IGNORE_CASE
        ).find(normalized) ?: return null

        val body = openMatch.groupValues[1].trim()
        if (body.isBlank()) return null

        // Split multi-step connectors: "lalu", "terus", "kemudian", "dan", "then", comma, or second "buka"
        val stepSplitRegex = Regex(
            """\s+(?:lalu|terus|trs|kemudian|habis itu|lanjut|then|and then|,)\s+|\s+(?=(?:buka|cari|search|ketik|pilih|masuk ke|tab|chat|grup|group)\b)""",
            RegexOption.IGNORE_CASE
        )
        val parts = body.split(stepSplitRegex).map { it.trim() }.filter { it.isNotBlank() }
        if (parts.isEmpty()) return null

        // Guard against web/in-app music commands unless clearly targeting a phone app
        val firstPart = cleanAppTarget(parts.first())
        if (firstPart.isBlank()) return null

        var searchQuery = ""
        var chatTarget = ""
        var tabTarget = ""
        var preferChannel = false

        for (step in parts.drop(1)) {
            val s = step.trim()
            // 1. Tab target: "buka tab reels", "ke tab reels", "tab shorts"
            val tabMatch = Regex(
                """(?:buka\s+|ke\s+|pilih\s+|masuk\s+)?tab\s+(.+)""",
                RegexOption.IGNORE_CASE
            ).find(s)
            if (tabMatch != null) {
                tabTarget = cleanTrailingFillers(tabMatch.groupValues[1])
                continue
            }

            // 2. Chat / group target: "buka chat dari ibu", "chat ibu", "buka grup FBI", "kirim pesan ke ibu"
            val chatMatch = Regex(
                """(?:buka\s+|cari\s+|masuk\s+ke\s+)?(?:chat|obrolan|pesan|kontak|grup|group)\s+(?:dari\s+|ke\s+|sama\s+|dengan\s+|bernama\s+)?(.+)""",
                RegexOption.IGNORE_CASE
            ).find(s)
            if (chatMatch != null) {
                chatTarget = cleanTrailingFillers(chatMatch.groupValues[1])
                continue
            }

            // 3. Search target: "search channel droomp", "cari video kucing", "cari droomp"
            val searchMatch = Regex(
                """^(?:search|cari(?:kan|in)?|temukan|telusuri)\s+(.+)""",
                RegexOption.IGNORE_CASE
            ).find(s)
            if (searchMatch != null) {
                var q = cleanTrailingFillers(searchMatch.groupValues[1])
                if (Regex("""^(?:channel|kanal)\s+""", RegexOption.IGNORE_CASE).containsMatchIn(q)) {
                    preferChannel = true
                    q = q.replace(Regex("""^(?:channel|kanal)\s+""", RegexOption.IGNORE_CASE), "").trim()
                }
                searchQuery = q
                continue
            }

            // 4. Bare "buka reels" right after "buka instagram"
            val bareOpenMatch = Regex("""^(?:buka(?:kan|in)?|ke|pilih)\s+(.+)""", RegexOption.IGNORE_CASE).find(s)
            if (bareOpenMatch != null) {
                val target = cleanTrailingFillers(bareOpenMatch.groupValues[1])
                if (target.equals("reels", true) || target.equals("shorts", true) ||
                    target.equals("home", true) || target.equals("status", true) ||
                    target.equals("explore", true) || target.equals("subscriptions", true)
                ) {
                    tabTarget = target
                } else if (firstPart.contains("whatsapp", true) || firstPart == "wa" || firstPart.contains("telegram", true)) {
                    chatTarget = target
                } else if (searchQuery.isBlank()) {
                    searchQuery = target
                }
            }
        }

        // Ignore generic in-Syrion browser tab or music-library phrases
        if (firstPart in setOf("lagu", "musik", "music", "now playing", "pengaturan", "settings", "download", "unduhan", "browser")) {
            return null
        }

        return DeviceCommandPlan(
            appQuery = firstPart,
            searchQuery = searchQuery,
            chatTarget = chatTarget,
            tabTarget = tabTarget,
            preferChannel = preferChannel
        )
    }

    private fun cleanAppTarget(raw: String): String {
        return raw
            .replace(Regex("""^(?:aplikasi|app)\s+""", RegexOption.IGNORE_CASE), "")
            .let { cleanTrailingFillers(it) }
    }

    private fun cleanTrailingFillers(raw: String): String {
        return raw.trim()
            .replace(Regex("""\s+(?:dong|ya|yah|deh|sih|tolong|please)$""", RegexOption.IGNORE_CASE), "")
            .trim(',', '.', '!', '?', '"', '\'', ' ')
    }
}
