package com.example.assistant

import org.json.JSONObject

data class WakeParseResult(
    val triggered: Boolean,
    val trailingCommand: String = ""
)

enum class DeviceActionType {
    LAUNCH_OR_NAVIGATE,
    CLOSE_ALL_TABS,
    CLOSE_APP,
    TYPE_IN_CHAT,
    OPEN_REELS,
    SCROLL_SHORT_VIDEO,
    SET_ALARM,
    SET_TIMER,
    SHOW_ALARMS,
    DISMISS_ALARM,
    NAVIGATE_MAPS,
    CLICK_SCREEN_ELEMENT,
    CAPTURE_SCREEN_CONTEXT,
    TAKE_SCREENSHOT,
    OPEN_APP_CONTROL,
    LOCK_APP,
    UNLOCK_APP,
    NAVIGATE_BACK,
    NAVIGATE_HOME,
    LOCK_SCREEN
}

data class DeviceCommandPlan(
    val appQuery: String,
    val searchQuery: String = "",
    val chatTarget: String = "",
    val tabTarget: String = "",
    val preferChannel: Boolean = false,
    val actionType: DeviceActionType = DeviceActionType.LAUNCH_OR_NAVIGATE,
    val typeText: String = "",
    val scrollDirection: Int = 1,
    val awaitDictationPrompt: Boolean = false,
    val alarmHour: Int = -1,
    val alarmMinutes: Int = 0,
    val alarmDays: List<Int> = emptyList(),
    val alarmLabel: String = "",
    val timerSeconds: Int = 0,
    val mapsSearchOnly: Boolean = false,
    val screenTargetText: String = "",
    val screenPrompt: String = ""
)

data class MusicCommandPlan(
    val query: String,
    val preferLibraryOnly: Boolean = false
)

object VoiceCommandParser {

    private const val WAKE_PREFIX = """(?:hai|hay|hey|hei|ha+lo+|hallo|hello|helo|hi|oke|ok)"""
    private const val WAKE_NAMES_WITH_PREFIX =
        """(?:syrion|sirion|syirion|syri\s*on|siri\s*on|siri\s*om|siri\s*yang|siri\s*an|siri\s*ann|siri\s*and|siri\s*ya|siri'?s?|si\s*rion|seri\s*on|serion|serian|sirian|siryan|siria|seriun|siriun|cerion|cerian|suryon|cyrion|syrian|syrians|syrian'?s|shirien|shirion|shyrion|shirian|shiryan|shirin|shireen|shereen|sherian|sharian|sharion|sheridan|syrien|siriyon|siriyun|siriyen|siriyam|siriam|siryon|syriyan|syriyon|shiri\s*an|shiri\s*on|shiri\s*yan|sherion|seriyon|seriyan|cyrian|cirian|cirion|chirion|sirin|sherin|sheryn|seryan|silian|silion|sharon|syria|serial|serious|serene|cillian|sillian|celia|cirrus|syrus|cyrus|see\s*ryan|sir\s*ian|sir\s*eon)"""
    private const val WAKE_NAMES_CLIPPED =
        """(?:syrion|sirion|syirion|syri\s*on|siri\s*on|siri\s*om|siri\s*an|si\s*rion|seri\s*on|shirien|shirion|shyrion|shirian|shiryan|sherian|siriyon|siriyun|sirian|siryan|siriun)"""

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
                val actionRaw = obj.optString("action", "").trim().lowercase()
                val app = obj.optString("app", "").trim()
                val search = obj.optString("search", "").trim()
                val chat = obj.optString("chat", "").trim()
                val tab = obj.optString("tab", "").trim()
                val typeText = obj.optString("typeText", obj.optString("type", "")).trim()
                val directionStr = obj.optString("direction", "").trim().lowercase()
                val scrollDir = if (directionStr in setOf("up", "prev", "previous", "atas", "-1")) -1 else 1
                val preferChannel = obj.optBoolean("preferChannel", false) ||
                    search.startsWith("channel ", ignoreCase = true) ||
                    search.startsWith("kanal ", ignoreCase = true)
                val cleanSearch = search
                    .replace(Regex("""^(?:channel|kanal)\s+""", RegexOption.IGNORE_CASE), "")
                    .trim()

                val actionType = when (actionRaw) {
                    "close_all_tabs", "closealltabs", "clear_tabs" -> DeviceActionType.CLOSE_ALL_TABS
                    "close_app", "closeapp" -> DeviceActionType.CLOSE_APP
                    "type_in_chat", "type", "dictate" -> DeviceActionType.TYPE_IN_CHAT
                    "open_reels", "reels", "shorts" -> DeviceActionType.OPEN_REELS
                    "scroll", "scroll_short_video" -> DeviceActionType.SCROLL_SHORT_VIDEO
                    "set_alarm", "alarm" -> DeviceActionType.SET_ALARM
                    "set_timer", "timer" -> DeviceActionType.SET_TIMER
                    "show_alarms", "list_alarms" -> DeviceActionType.SHOW_ALARMS
                    "dismiss_alarm", "stop_alarm" -> DeviceActionType.DISMISS_ALARM
                    "maps_navigate", "maps", "navigate" -> DeviceActionType.NAVIGATE_MAPS
                    "click_element", "click", "tap" -> DeviceActionType.CLICK_SCREEN_ELEMENT
                    "take_screenshot", "screenshot" -> DeviceActionType.TAKE_SCREENSHOT
                    "open_app_control", "app_control" -> DeviceActionType.OPEN_APP_CONTROL
                    "lock_app", "lock" -> DeviceActionType.LOCK_APP
                    "unlock_app", "unlock" -> DeviceActionType.UNLOCK_APP
                    "navigate_back", "back" -> DeviceActionType.NAVIGATE_BACK
                    "navigate_home", "home" -> DeviceActionType.NAVIGATE_HOME
                    "lock_screen", "lockscreen" -> DeviceActionType.LOCK_SCREEN
                    else -> when {
                        typeText.isNotBlank() && app.isBlank() && chat.isBlank() -> DeviceActionType.TYPE_IN_CHAT
                        else -> DeviceActionType.LAUNCH_OR_NAVIGATE
                    }
                }

                val alarmHour = obj.optInt("hour", -1)
                val alarmMinutes = obj.optInt("minutes", 0).coerceIn(0, 59)
                val alarmLabel = obj.optString("label", "").trim()
                val timerSeconds = obj.optInt("seconds", 0).coerceAtLeast(0)
                val mapsSearchOnly = obj.optBoolean("searchOnly", false)
                val targetText = obj.optString("target", obj.optString("element", "")).trim()

                if (actionType != DeviceActionType.LAUNCH_OR_NAVIGATE ||
                    app.isNotBlank() || search.isNotBlank() || chat.isNotBlank() || tab.isNotBlank()
                ) {
                    list.add(
                        DeviceCommandPlan(
                            appQuery = app.ifBlank { if (chat.isNotBlank()) "whatsapp" else "" },
                            searchQuery = cleanSearch,
                            chatTarget = chat,
                            tabTarget = tab,
                            preferChannel = preferChannel,
                            actionType = actionType,
                            typeText = typeText,
                            scrollDirection = scrollDir,
                            alarmHour = alarmHour,
                            alarmMinutes = alarmMinutes,
                            alarmLabel = alarmLabel,
                            timerSeconds = timerSeconds,
                            mapsSearchOnly = mapsSearchOnly,
                            screenTargetText = targetText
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

    fun parseHeuristicMusicSearchCommand(rawInput: String): MusicCommandPlan? {
        val normalized = stripLeadingPoliteFillers(rawInput)
        if (normalized.isBlank()) return null

        val searchMatch = Regex(
            """^(?:cari(?:kan|in)?|temukan|search|find)\s+(?:lagu|musik|song|track|audio)(?:\s+(?:berjudul|judul))?\s+(.+)""",
            RegexOption.IGNORE_CASE
        ).find(normalized) ?: return null

        var body = searchMatch.groupValues[1].trim()
        if (body.isBlank()) return null

        val preferLibraryOnly = Regex("""\b(?:di|dari)\s+(?:library|koleksi|musik saya)\b""", RegexOption.IGNORE_CASE)
            .containsMatchIn(body)

        body = body
            .replace(Regex("""\s+(?:di|dari)\s+(?:library(?:\s+aplikasi)?(?:\s+syrion)?|aplikasi\s+syrion|syrion|koleksi(?:\s+saya)?|online)\b.*$""", RegexOption.IGNORE_CASE), "")
            .let { cleanTrailingFillers(it) }

        if (body.length < 2) return null
        return MusicCommandPlan(
            query = body,
            preferLibraryOnly = preferLibraryOnly
        )
    }

    fun parseHeuristicDeviceCommand(rawInput: String): DeviceCommandPlan? {
        val normalized = stripLeadingPoliteFillers(rawInput)
        if (normalized.isBlank()) return null

        // 0. Specialized daily commands: Alarm/Timer, Google Maps, Hands-free Navigation, App Control, Screenshot & Screen Context
        AssistantParsers.parseAlarmAndTimerCommand(normalized)?.let { return it }
        AssistantParsers.parseMapsCommand(normalized)?.let { return it }
        AssistantParsers.parseHandsFreeNavigationCommand(normalized)?.let { return it }
        AssistantParsers.parseAppControlCommand(normalized)?.let { return it }
        AssistantParsers.parseScreenAndScreenshotCommand(normalized, rawInput)?.let { return it }

        // 1. Close all tabs / recents
        val closeAllTabsRegex = Regex(
            """^(?:close|tutup|hapus|bersihkan|clear)\s+(?:semua|all|seluruh)\s+(?:tab|tabs|jendela|recent(?:\s*apps?)?|aplikasi)(?:\s+(?:di\s+)?(?:hp|browser|sini))?$""",
            RegexOption.IGNORE_CASE
        )
        val closeRecentSimpleRegex = Regex(
            """^(?:bersihkan|clear|close|tutup)\s+(?:recent|recents|recent\s+apps?)$""",
            RegexOption.IGNORE_CASE
        )
        val cleanedForTabs = cleanTrailingFillers(normalized)
        if (closeAllTabsRegex.matches(cleanedForTabs) || closeRecentSimpleRegex.matches(cleanedForTabs)) {
            return DeviceCommandPlan(
                appQuery = "",
                actionType = DeviceActionType.CLOSE_ALL_TABS
            )
        }

        // 2. Close active app / specific app
        val closeAppRegex = Regex(
            """^(?:tutup|close|exit|quit|keluar(?:\s+dari)?)\s+(?:aplikasi|app)(?:\s+(?:ini|sekarang|now))?$""",
            RegexOption.IGNORE_CASE
        )
        if (closeAppRegex.matches(cleanedForTabs)) {
            return DeviceCommandPlan(
                appQuery = "",
                actionType = DeviceActionType.CLOSE_APP
            )
        }
        val closeNamedAppMatch = Regex(
            """^(?:tutup|close|keluar\s+dari|matikan)\s+(?:aplikasi\s+|app\s+)?(.+)$""",
            RegexOption.IGNORE_CASE
        ).find(cleanedForTabs)
        if (closeNamedAppMatch != null) {
            val target = cleanAppTarget(closeNamedAppMatch.groupValues[1])
            if (target.isNotBlank() &&
                !target.contains("tab", ignoreCase = true) &&
                !target.equals("musik", ignoreCase = true) &&
                !target.equals("lagu", ignoreCase = true)
            ) {
                return DeviceCommandPlan(
                    appQuery = if (target in setOf("ini", "this")) "" else target,
                    actionType = DeviceActionType.CLOSE_APP
                )
            }
        }

        // 3. Voice dictation into open chat (e.g., "ketikkan Halo Bro, apa kabar?" or "ketikan")
        val typePromptOnlyRegex = Regex(
            """^(?:ketik(?:k?an|in)?|tulis(?:kan)?|tuliskanlah|type|dictate)(?:\s+(?:ini|pesan(?:\s+ini)?|teks(?:\s+ini)?|this))?$""",
            RegexOption.IGNORE_CASE
        )
        if (typePromptOnlyRegex.matches(cleanedForTabs)) {
            return DeviceCommandPlan(
                appQuery = "",
                actionType = DeviceActionType.TYPE_IN_CHAT,
                awaitDictationPrompt = true
            )
        }
        val typeTextMatch = Regex(
            """^(?:ketik(?:k?an|in)?|tulis(?:kan)?|type)\s+(.+)$""",
            RegexOption.IGNORE_CASE
        ).find(normalized)
        if (typeTextMatch != null) {
            var body = typeTextMatch.groupValues[1].trim()
            val afterIni = Regex("""^(?:ini|pesan|teks|this|bahwa)\s+(.+)$""", RegexOption.IGNORE_CASE).find(body)
            if (afterIni != null) {
                body = afterIni.groupValues[1].trim()
            }
            val cleanedBody = body.trim().trim('"', '\'')
            if (cleanedBody.isBlank()) {
                return DeviceCommandPlan(
                    appQuery = "",
                    actionType = DeviceActionType.TYPE_IN_CHAT,
                    awaitDictationPrompt = true
                )
            }
            return DeviceCommandPlan(
                appQuery = "",
                actionType = DeviceActionType.TYPE_IN_CHAT,
                typeText = cleanedBody
            )
        }

        // 4. Scroll screen (articles, recipes, web pages, Instagram Reels, YouTube Shorts)
        val scrollDirectionUp = Regex(
            """\b(?:atas|up|sebelumnya|prev|previous|balik|mundur)\b""",
            RegexOption.IGNORE_CASE
        ).containsMatchIn(cleanedForTabs)
        val scrollMatch = Regex(
            """^(?:scroll|gulir|geser(?:\s+ke)?|next|lanjut(?:kan)?(?:\s+ke)?)\s+(.+)$""",
            RegexOption.IGNORE_CASE
        ).find(cleanedForTabs)
        val isBareScroll = cleanedForTabs.equals("scroll", ignoreCase = true) ||
            cleanedForTabs.equals("gulir", ignoreCase = true) ||
            cleanedForTabs.equals("geser", ignoreCase = true) ||
            cleanedForTabs.equals("next reel", ignoreCase = true) ||
            cleanedForTabs.equals("next short", ignoreCase = true) ||
            cleanedForTabs.equals("next shorts", ignoreCase = true)
        if (isBareScroll || scrollMatch != null) {
            val bodyLower = scrollMatch?.groupValues?.getOrNull(1)?.lowercase()?.trim().orEmpty()
            val isSwitchToReels = Regex(
                """^geser\s+(?:ke\s+)?(?:tab\s+)?(reels|shorts)$""",
                RegexOption.IGNORE_CASE
            ).find(cleanedForTabs)
            if (isSwitchToReels != null) {
                return DeviceCommandPlan(
                    appQuery = "",
                    tabTarget = isSwitchToReels.groupValues[1],
                    actionType = DeviceActionType.OPEN_REELS
                )
            }
            val isYoutubeHome = bodyLower.contains("beranda") ||
                (bodyLower.contains("youtube") && !bodyLower.contains("short"))
            if (isYoutubeHome) {
                return DeviceCommandPlan(
                    appQuery = "",
                    tabTarget = "youtube_home",
                    actionType = DeviceActionType.SCROLL_SHORT_VIDEO,
                    scrollDirection = if (scrollDirectionUp) -1 else 1
                )
            }
            val looksValidScroll = isBareScroll ||
                bodyLower.contains("reel") ||
                bodyLower.contains("short") ||
                Regex(
                    """\b(?:atas|bawah|up|down|halaman|artikel|resep|layar|page|berita|teks|lagi|berikutnya|sebelumnya|ini|video)\b""",
                    RegexOption.IGNORE_CASE
                ).containsMatchIn(bodyLower)
            if (looksValidScroll) {
                val targetHint = when {
                    bodyLower.contains("reel") -> "reels"
                    bodyLower.contains("short") -> "shorts"
                    else -> ""
                }
                return DeviceCommandPlan(
                    appQuery = "",
                    tabTarget = targetHint,
                    actionType = DeviceActionType.SCROLL_SHORT_VIDEO,
                    scrollDirection = if (scrollDirectionUp) -1 else 1
                )
            }
        }

        // 5. Standalone switch to Reels or Shorts (when already inside IG/YT or launching directly)
        val standaloneReelsMatch = Regex(
            """^(?:buka(?:kan|in)?|open|ke|geser(?:\s+ke)?|pindah(?:\s+ke)?|masuk(?:\s+ke)?)\s+(?:tab\s+)?(reels|shorts)$""",
            RegexOption.IGNORE_CASE
        ).find(cleanedForTabs)
        if (standaloneReelsMatch != null) {
            return DeviceCommandPlan(
                appQuery = "",
                tabTarget = standaloneReelsMatch.groupValues[1].lowercase(),
                actionType = DeviceActionType.OPEN_REELS
            )
        }

        // 6. Launch app / multi-step navigation: "buka...", "open...", "jalankan...", "pindah ke...", "mainkan game ..."
        val openMatch = Regex(
            """^(?:buka(?:kan|in)?|open|jalankan|launch|pindah(?:\s+ke)?|ganti(?:\s+ke)?|switch(?:\s+to)?|mainkan(?=\s+(?:game|gim|permainan)\b))\s+(.+)""",
            RegexOption.IGNORE_CASE
        ).find(normalized) ?: return null

        val body = openMatch.groupValues[1].trim()
        if (body.isBlank()) return null

        // Split multi-step connectors: "lalu", "terus", "dan buka...", comma, or second action verb
        val stepSplitRegex = Regex(
            """\s+(?:lalu|terus|trs|kemudian|habis itu|lanjut|then|and then|,)\s+|\s+(?:dan|and)\s+(?=(?:buka|bukakan|bukain|cari|carikan|search|ketik|ketikkan|tulis|tuliskan|type|pilih|masuk|ke|tab|chat|grup|group)\b)|\s+(?=(?:buka|bukakan|bukain|cari|carikan|search|ketik|ketikkan|tulis|tuliskan|type|pilih|masuk ke|tab|chat|grup|group)\b)""",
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
        var typeText = ""

        for (step in parts.drop(1)) {
            val s = step.trim()
            // 1. Tab target: "buka tab reels", "ke tab reels", "tab shorts"
            val tabMatch = Regex(
                """(?:buka(?:kan|in)?\s+|ke\s+|pilih\s+|masuk(?:\s+ke)?\s+|geser(?:\s+ke)?\s+|pindah(?:\s+ke)?\s+)?tab\s+(.+)""",
                RegexOption.IGNORE_CASE
            ).find(s)
            if (tabMatch != null) {
                tabTarget = cleanTrailingFillers(tabMatch.groupValues[1])
                continue
            }

            // 2. Dictation step chained after chat: "ketikkan Halo Bu" / "tulis apa kabar"
            val inlineTypeMatch = Regex(
                """^(?:ketik(?:kan|in)?|tulis(?:kan)?|type)\s+(.+)""",
                RegexOption.IGNORE_CASE
            ).find(s)
            if (inlineTypeMatch != null) {
                var txt = inlineTypeMatch.groupValues[1].trim()
                val afterIni = Regex("""^(?:ini|pesan|teks)\s+(.+)$""", RegexOption.IGNORE_CASE).find(txt)
                if (afterIni != null) txt = afterIni.groupValues[1].trim()
                typeText = txt.trim('"', '\'')
                continue
            }

            // 3. Chat / group target: "buka chat dari ibu", "chat ibu", "buka grup FBI", "kirim pesan ke ibu"
            val chatMatch = Regex(
                """(?:buka(?:kan|in)?\s+|cari(?:kan|in)?\s+|masuk\s+ke\s+|kirim\s+)?(?:chat|obrolan|pesan|kontak|grup|group)\s+(?:dari\s+|ke\s+|sama\s+|dengan\s+|bernama\s+)?(.+)""",
                RegexOption.IGNORE_CASE
            ).find(s)
            if (chatMatch != null) {
                chatTarget = cleanTrailingFillers(chatMatch.groupValues[1])
                continue
            }

            // 4. Search target: "search channel droomp", "cari video kucing", "cari droomp"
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

            // 5. Bare "buka reels" or "masuk ke reels" right after "buka instagram"
            val bareOpenMatch = Regex("""^(?:buka(?:kan|in)?|ke|pilih|masuk(?:\s+ke)?|geser(?:\s+ke)?)\s+(.+)""", RegexOption.IGNORE_CASE).find(s)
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
            preferChannel = preferChannel,
            actionType = DeviceActionType.LAUNCH_OR_NAVIGATE,
            typeText = typeText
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
