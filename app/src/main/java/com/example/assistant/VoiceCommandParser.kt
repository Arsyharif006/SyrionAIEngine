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

data class MusicCommandPlan(
    val query: String,
    val preferLibraryOnly: Boolean = false
)

object VoiceCommandParser {

    private const val WAKE_PREFIX = """(?:hai|hay|hey|hei|halo|hello|helo|hi|ai|oke|ok|oy|oi|eh)"""
    private const val WAKE_NAMES_WITH_PREFIX =
        """(?:syrion|sirion|syirion|syri\s*on|siri\s*on|siri\s*om|siri\s*yang|si\s*rion|seri\s*on|serion|serian|sirian|seriun|cerion|suryon|cyrion|syrian|shirien|shirion|shyrion|shirin|syrien|siriyon|siriyun|siren|sarion|cireon|sirio)"""
    private const val WAKE_NAMES_CLIPPED =
        """(?:syrion|sirion|syirion|syri\s*on|siri\s*on|siri\s*om|si\s*rion|seri\s*on|shirien|shirion|shyrion|siriyon|siriyun)"""

    private val WAKE_REGEX = Regex(
        """(?:(?:^|\b)$WAKE_PREFIX[\s,.:;!?-]+$WAKE_NAMES_WITH_PREFIX|(?:^|[\s,.:;!?-])$WAKE_NAMES_CLIPPED)\b[\s,.:;!?-]*(.*)""",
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

    fun parseHeuristicMusicCommand(rawInput: String): MusicCommandPlan? {
        val normalized = stripLeadingPoliteFillers(rawInput)
        if (normalized.isBlank()) return null

        val musicMatch = Regex(
            """^(?:setel(?:kan|in)?|stel(?:kan|in)?|putar(?:kan|in)?|mainkan|play|dengar(?:kan|in)?|dengerin|nyalakan)\s+(.+)""",
            RegexOption.IGNORE_CASE
        ).find(normalized) ?: return null

        var body = musicMatch.groupValues[1].trim()
        if (body.isBlank()) return null

        // Do not hijack game/app launches like "mainkan game Mobile Legends"
        if (Regex("""^(?:game|gim|permainan|aplikasi|app)\b""", RegexOption.IGNORE_CASE).containsMatchIn(body)) {
            return null
        }

        val preferLibraryOnly = Regex("""\b(?:di|dari)\s+(?:library|koleksi|musik saya)\b""", RegexOption.IGNORE_CASE)
            .containsMatchIn(body)

        body = body
            .replace(Regex("""^(?:lagu|musik|song|track|audio)(?:\s+(?:berjudul|judul))?\s+""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s+(?:di|dari)\s+(?:library(?:\s+aplikasi)?(?:\s+syrion)?|aplikasi\s+syrion|syrion|koleksi(?:\s+saya)?)\b.*$""", RegexOption.IGNORE_CASE), "")
            .let { cleanTrailingFillers(it) }

        if (body.length < 2) return null
        if (body.lowercase() in setOf("lagu", "musik", "song", "music", "video", "youtube", "instagram", "tiktok")) {
            return null
        }

        return MusicCommandPlan(
            query = body,
            preferLibraryOnly = preferLibraryOnly
        )
    }

    fun parseHeuristicDeviceCommand(rawInput: String): DeviceCommandPlan? {
        val normalized = stripLeadingPoliteFillers(rawInput)
        if (normalized.isBlank()) return null

        // Support "buka...", "bukakan...", "open...", "jalankan...", "pindah ke...", "mainkan game ..."
        val openMatch = Regex(
            """^(?:buka(?:kan|in)?|open|jalankan|launch|pindah(?:\s+ke)?|ganti(?:\s+ke)?|switch(?:\s+to)?|mainkan(?=\s+(?:game|gim|permainan)\b))\s+(.+)""",
            RegexOption.IGNORE_CASE
        ).find(normalized) ?: return null

        val body = openMatch.groupValues[1].trim()
        if (body.isBlank()) return null

        // Split multi-step connectors: "lalu", "terus", "dan buka...", comma, or second action verb
        val stepSplitRegex = Regex(
            """\s+(?:lalu|terus|trs|kemudian|habis itu|lanjut|then|and then|,)\s+|\s+(?:dan|and)\s+(?=(?:buka|bukakan|bukain|cari|carikan|search|ketik|pilih|masuk|ke|tab|chat|grup|group)\b)|\s+(?=(?:buka|bukakan|bukain|cari|carikan|search|ketik|pilih|masuk ke|tab|chat|grup|group)\b)""",
            RegexOption.IGNORE_CASE
        )
        val parts = body.split(stepSplitRegex).map { it.trim() }.filter { it.isNotBlank() }
        if (parts.isEmpty()) return null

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
                """(?:buka(?:kan|in)?\s+|ke\s+|pilih\s+|masuk(?:\s+ke)?\s+)?tab\s+(.+)""",
                RegexOption.IGNORE_CASE
            ).find(s)
            if (tabMatch != null) {
                tabTarget = cleanTrailingFillers(tabMatch.groupValues[1])
                continue
            }

            // 2. Chat / group target: "buka chat dari ibu", "chat ibu", "buka grup FBI", "kirim pesan ke ibu"
            val chatMatch = Regex(
                """(?:buka(?:kan|in)?\s+|cari(?:kan|in)?\s+|masuk\s+ke\s+|kirim\s+)?(?:chat|obrolan|pesan|kontak|grup|group)\s+(?:dari\s+|ke\s+|sama\s+|dengan\s+|bernama\s+)?(.+)""",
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

            // 4. Bare "buka reels" or "masuk ke reels" right after "buka instagram"
            val bareOpenMatch = Regex("""^(?:buka(?:kan|in)?|ke|pilih|masuk(?:\s+ke)?)\s+(.+)""", RegexOption.IGNORE_CASE).find(s)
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

    private fun stripLeadingPoliteFillers(rawInput: String): String {
        var cur = rawInput.trim()
        val prefixRegex = Regex("""^(?:tolong(?:\s+dong)?|coba|please|bisa|ayo|silakan|minta\s+tolong)\s+""", RegexOption.IGNORE_CASE)
        repeat(3) {
            val next = cur.replace(prefixRegex, "").trim()
            if (next == cur) return cur
            cur = next
        }
        return cur
    }

    private fun cleanAppTarget(raw: String): String {
        return raw
            .replace(Regex("""^(?:aplikasi|app|game|gim|permainan)\s+""", RegexOption.IGNORE_CASE), "")
            .let { cleanTrailingFillers(it) }
    }

    private fun cleanTrailingFillers(raw: String): String {
        return raw.trim()
            .replace(Regex("""\s+(?:dong|ya|yah|deh|sih|tolong|please|sekarang)$""", RegexOption.IGNORE_CASE), "")
            .trim(',', '.', '!', '?', '"', '\'', ' ')
    }
}
