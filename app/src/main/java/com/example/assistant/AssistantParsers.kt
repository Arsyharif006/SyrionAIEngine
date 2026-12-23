package com.example.assistant

import java.util.Calendar

internal object AssistantParsers {

    fun parseAlarmAndTimerCommand(normalized: String): DeviceCommandPlan? {
        val lower = normalized.lowercase().trim()

        // 1. Check / open alarm list: "buka daftar alarm", "cek alarm", "lihat alarm"
        val showAlarmsRegex = Regex(
            """^(?:buka(?:kan|in)?|cek|lihat|tampilkan|show|check)\s+(?:daftar\s+|semua\s+)?alarms?$""",
            RegexOption.IGNORE_CASE
        )
        if (showAlarmsRegex.matches(lower.trimEnd('.', '!', '?', ' '))) {
            return DeviceCommandPlan(
                appQuery = "",
                actionType = DeviceActionType.SHOW_ALARMS
            )
        }

        // 2. Dismiss alarm: "matikan alarm terdekat", "matikan alarm sahur", "nonaktifkan alarm"
        val dismissMatch = Regex(
            """^(?:matikan|nonaktifkan|hentikan|dismiss|cancel|turn\s+off|stop)\s+alarms?(?:\s+(.*))?$""",
            RegexOption.IGNORE_CASE
        ).find(normalized)
        if (dismissMatch != null) {
            val rest = dismissMatch.groupValues[1]
                .replace(Regex("""^(?:yang\s+)?(?:terdekat|berikutnya|selanjutnya|next|sekarang)\b""", RegexOption.IGNORE_CASE), "")
                .replace(Regex("""^(?:berlabel|label|bernama|nama)\s+""", RegexOption.IGNORE_CASE), "")
                .trim(' ', '.', '!', '?', '"', '\'')
            return DeviceCommandPlan(
                appQuery = "",
                actionType = DeviceActionType.DISMISS_ALARM,
                alarmLabel = rest
            )
        }

        // 3. Timer: "set timer 15 menit buat masak mie", "hitung mundur 25 menit buat belajar"
        val hasTimerTrigger = Regex(
            """^(?:(?:set(?:el)?|pasang|buat(?:kan)?|mulai|start)\s+)?(?:timer|hitung\s+mundur|pewaktu|countdown)\b""",
            RegexOption.IGNORE_CASE
        ).containsMatchIn(lower)
        if (hasTimerTrigger) {
            val hours = Regex("""(\d+)\s*(?:jam|hours?|hr)\b""", RegexOption.IGNORE_CASE)
                .find(lower)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            val minutes = Regex("""(\d+)\s*(?:menit|mnt|minutes?|min)\b""", RegexOption.IGNORE_CASE)
                .find(lower)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            val seconds = Regex("""(\d+)\s*(?:detik|dtk|sekon|seconds?|sec)\b""", RegexOption.IGNORE_CASE)
                .find(lower)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            val totalSeconds = hours * 3600 + minutes * 60 + seconds
            if (totalSeconds > 0) {
                val label = extractTimerOrAlarmLabel(normalized, stripDuration = true)
                return DeviceCommandPlan(
                    appQuery = "",
                    actionType = DeviceActionType.SET_TIMER,
                    timerSeconds = totalSeconds,
                    alarmLabel = label
                )
            }
        }

        // 4. Set alarm: "Set alarm jam 5 pagi besok label Sahur", "Pasang alarm tidur jam 22.30 tiap hari kerja"
        val alarmTriggerMatch = Regex(
            """^(?:(?:set(?:el)?|pasang|buat(?:kan)?|atur|aktifkan|tambah(?:kan)?)\s+)?alarm\b(.*)$""",
            RegexOption.IGNORE_CASE
        ).find(normalized)
        if (alarmTriggerMatch != null) {
            val body = alarmTriggerMatch.groupValues[1].trim()
            val timeMatch = Regex(
                """\b(?:jam|pukul|at)?\s*(\d{1,2})(?:[:.](\d{1,2}))?\s*(pagi|subuh|siang|sore|petang|malam|am|pm)?\b""",
                RegexOption.IGNORE_CASE
            ).find(body)

            if (timeMatch != null) {
                val rawHour = timeMatch.groupValues[1].toIntOrNull()
                val rawMin = timeMatch.groupValues[2].toIntOrNull() ?: 0
                val meridiem = timeMatch.groupValues[3].lowercase()
                if (rawHour != null && rawHour in 0..23 && rawMin in 0..59) {
                    val resolvedHour = resolveHourWithMeridiem(rawHour, meridiem)
                    val days = parseAlarmDays(body)
                    val label = extractAlarmLabelFromBody(body, timeMatch.range)
                    return DeviceCommandPlan(
                        appQuery = "",
                        actionType = DeviceActionType.SET_ALARM,
                        alarmHour = resolvedHour,
                        alarmMinutes = rawMin,
                        alarmDays = days,
                        alarmLabel = label
                    )
                }
            }
        }

        return null
    }

    fun parseMapsCommand(normalized: String): DeviceCommandPlan? {
        // 1. Navigation / routes: "arahkan ke kampus", "buka rute pulang ke rumah", "navigasi ke bandara"
        val navMatch = Regex(
            """^(?:arahkan(?:\s+(?:aku|saya))?\s+ke|navigasi(?:kan)?\s+ke|buka(?:kan)?\s+(?:rute|arah|jalan)\s+(?:pulang\s+ke|menuju|ke)?|tunjukkan\s+(?:rute|arah|jalan)\s+(?:ke|menuju)|rute\s+(?:ke|menuju)|jalan\s+ke|antar\s+ke)\s+(.+)""",
            RegexOption.IGNORE_CASE
        ).find(normalized)
        if (navMatch != null) {
            val dest = cleanMapsTarget(navMatch.groupValues[1])
            if (dest.isNotBlank()) {
                return DeviceCommandPlan(
                    appQuery = "maps",
                    searchQuery = dest,
                    actionType = DeviceActionType.NAVIGATE_MAPS,
                    mapsSearchOnly = false
                )
            }
        }

        // Handle "pulang ke rumah" / "buka rute pulang"
        if (Regex("""^(?:buka(?:kan)?\s+)?(?:rute\s+)?pulang(?:\s+ke\s+rumah)?$""", RegexOption.IGNORE_CASE)
                .matches(normalized.trimEnd('.', '!', '?'))
        ) {
            return DeviceCommandPlan(
                appQuery = "maps",
                searchQuery = "rumah",
                actionType = DeviceActionType.NAVIGATE_MAPS,
                mapsSearchOnly = false
            )
        }

        // 2. Maps search: "cari SPBU terdekat di Maps", "cari kafe di Google Maps", "buka maps ke ..."
        val mapsOpenRouteMatch = Regex(
            """^(?:buka(?:kan)?\s+(?:google\s+)?maps\s+(?:ke|menuju|arahkan\s+ke)\s+)(.+)""",
            RegexOption.IGNORE_CASE
        ).find(normalized)
        if (mapsOpenRouteMatch != null) {
            val dest = cleanMapsTarget(mapsOpenRouteMatch.groupValues[1])
            if (dest.isNotBlank()) {
                return DeviceCommandPlan(
                    appQuery = "maps",
                    searchQuery = dest,
                    actionType = DeviceActionType.NAVIGATE_MAPS,
                    mapsSearchOnly = false
                )
            }
        }

        val mapsSearchMatch = Regex(
            """^(?:cari(?:kan|in)?|temukan|search|find)\s+(.+?)\s+(?:di|pada|pakai|lewat)\s+(?:google\s+)?maps\b.*$""",
            RegexOption.IGNORE_CASE
        ).find(normalized)
        if (mapsSearchMatch != null) {
            val query = cleanMapsTarget(mapsSearchMatch.groupValues[1])
            if (query.isNotBlank()) {
                return DeviceCommandPlan(
                    appQuery = "maps",
                    searchQuery = query,
                    actionType = DeviceActionType.NAVIGATE_MAPS,
                    mapsSearchOnly = true
                )
            }
        }

        val nearbyPlaceMatch = Regex(
            """^(?:cari(?:kan|in)?|temukan)\s+((?:spbu|pom\s+bensin|atm|bank|masjid|mushola|restoran|rumah\s+makan|kafe|cafe|warung|apotek|rumah\s+sakit|rs|klinik|minimarket|indomaret|alfamart|halte|stasiun|bandara|parkiran|hotel|mall|mal)\b.+?terdekat.*)$""",
            RegexOption.IGNORE_CASE
        ).find(normalized)
        if (nearbyPlaceMatch != null) {
            val query = cleanMapsTarget(nearbyPlaceMatch.groupValues[1])
            if (query.isNotBlank()) {
                return DeviceCommandPlan(
                    appQuery = "maps",
                    searchQuery = query,
                    actionType = DeviceActionType.NAVIGATE_MAPS,
                    mapsSearchOnly = true
                )
            }
        }

        return null
    }

    fun parseHandsFreeNavigationCommand(normalized: String): DeviceCommandPlan? {
        val clean = normalized
            .replace(Regex("""\s+(?:dong|ya|yah|deh|sih|tolong|please)$""", RegexOption.IGNORE_CASE), "")
            .trim(' ', '.', '!', '?', '"', '\'')
        if (clean.isBlank()) return null

        // 1. Kunci layar / matikan layar / lock screen
        val lockScreenRegex = Regex(
            """^(?:(?:kunci|lock|matikan)\s+(?:layar|screen)(?:\s+(?:hp|ponsel|perangkat|ini|sekarang))?|lock\s+screen)$""",
            RegexOption.IGNORE_CASE
        )
        if (lockScreenRegex.matches(clean)) {
            return DeviceCommandPlan(
                appQuery = "",
                actionType = DeviceActionType.LOCK_SCREEN
            )
        }

        // 2. Ke beranda / home / layar utama (checked before NAVIGATE_BACK so "kembali ke beranda" routes to Home)
        val homeRegex = Regex(
            """^(?:(?:kembali|balik|pulang|keluar|pindah|buka(?:kan|in)?|ke|tekan|pencet|klik|go(?:\s+to)?)\s+(?:ke\s+)?(?:tombol\s+)?)?(?:beranda(?:\s+hp)?|home(?:\s*screen)?|layar\s+utama|halaman\s+utama)$""",
            RegexOption.IGNORE_CASE
        )
        if (homeRegex.matches(clean)) {
            return DeviceCommandPlan(
                appQuery = "",
                actionType = DeviceActionType.NAVIGATE_HOME
            )
        }

        // 3. Kembali / halaman sebelumnya
        val backRegex = Regex(
            """^(?:(?:tekan|pencet|klik|go)\s+(?:tombol\s+)?)?(?:kembali|back|balik|mundur)(?:\s+(?:ke\s+)?(?:halaman|layar|menu)?\s*sebelumnya)?$|^(?:(?:ke|buka)\s+)?(?:halaman|layar|menu)\s+sebelumnya$""",
            RegexOption.IGNORE_CASE
        )
        if (backRegex.matches(clean)) {
            return DeviceCommandPlan(
                appQuery = "",
                actionType = DeviceActionType.NAVIGATE_BACK
            )
        }

        return null
    }

    fun parseScreenAndScreenshotCommand(normalized: String, rawInput: String): DeviceCommandPlan? {
        // 1. Screenshot: "Ambil screenshot layar ini", "Screenshot layar", "Tangkap layar"
        val screenshotRegex = Regex(
            """^(?:(?:ambil(?:kan)?|buat(?:kan)?|capture|take|tekan)\s+)?(?:screenshot|tangkapan\s+layar|tangkap\s+layar|ss)(?:\s+(?:layar(?:\s+ini)?|ini|sekarang))?(?:\s+lalu\s+.*)?$""",
            RegexOption.IGNORE_CASE
        )
        if (screenshotRegex.matches(normalized.trimEnd('.', '!', '?'))) {
            return DeviceCommandPlan(
                appQuery = "",
                actionType = DeviceActionType.TAKE_SCREENSHOT
            )
        }

        // 2. Click UI element on active screen: "Klik tombol Checkout", "Tekan Lanjutkan", "Klik Download"
        val clickMatch = Regex(
            """^(?:klik|click|tekan|pencet|tap|pilih)\s+(?:tombol|button|opsi|menu|ikon|icon|link|tautan)?\s*(.+)$""",
            RegexOption.IGNORE_CASE
        ).find(normalized)
        if (clickMatch != null) {
            val target = clickMatch.groupValues[1]
                .replace(Regex("""^(?:yang\s+(?:bertuliskan|bernama)\s+)""", RegexOption.IGNORE_CASE), "")
                .replace(Regex("""\s+(?:di\s+layar(?:\s+ini)?|ini|sekarang|dong|ya|yah)$""", RegexOption.IGNORE_CASE), "")
                .trim(' ', '.', '!', '?', '"', '\'')
            // Avoid hijacking "pilih lagu ..." or "pilih model ..."
            if (target.isNotBlank() &&
                !target.startsWith("lagu ", ignoreCase = true) &&
                !target.startsWith("musik ", ignoreCase = true) &&
                !target.startsWith("tab ", ignoreCase = true)
            ) {
                return DeviceCommandPlan(
                    appQuery = "",
                    actionType = DeviceActionType.CLICK_SCREEN_ELEMENT,
                    screenTargetText = target
                )
            }
        }

        // 3. Contextual active-screen reading / summarizing / translating:
        // "Baca chat/artikel yang lagi kubuka lalu ringkas", "Terjemahkan postingan di layar ini"
        val screenContextRegex = Regex(
            """^(?:baca(?:kan)?|ringkas(?:kan)?|rangkum(?:kan)?|terjemahkan|translate|jelaskan|analisis|cek|apa\s+isi)\s+.*?\b(?:layar(?:\s+ini)?|halaman(?:\s+ini)?|chat(?:\s+(?:ini|yang\s+(?:lagi|sedang)\s+(?:ku|di)?buka))?|artikel(?:\s+(?:ini|yang\s+(?:lagi|sedang)\s+(?:ku|di)?buka))?|postingan(?:\s+(?:di\s+layar\s+ini|ini))?|berita(?:\s+ini)?|yang\s+(?:lagi|sedang)\s+(?:ku|saya|di)?buka)\b""",
            RegexOption.IGNORE_CASE
        )
        if (screenContextRegex.containsMatchIn(normalized)) {
            return DeviceCommandPlan(
                appQuery = "",
                actionType = DeviceActionType.CAPTURE_SCREEN_CONTEXT,
                screenPrompt = rawInput.trim()
            )
        }

        return null
    }

    fun parseAppControlCommand(normalized: String): DeviceCommandPlan? {
        val clean = normalized.trimEnd('.', '!', '?', ' ')

        // 1. Open Kontrol Aplikasi / Analisis
        val openControlRegex = Regex(
            """^(?:buka(?:kan|in)?|lihat|cek|tampilkan|open|show)\s+(?:menu\s+)?(?:kontrol\s+aplikasi|analisis(?:\s+pemakaian(?:\s+aplikasi)?)?|batas\s+aplikasi|penggunaan\s+aplikasi|app\s+control)$""",
            RegexOption.IGNORE_CASE
        )
        if (openControlRegex.matches(clean)) {
            return DeviceCommandPlan(
                appQuery = "",
                actionType = DeviceActionType.OPEN_APP_CONTROL
            )
        }

        // 2. Unlock app: "Buka kunci WhatsApp", "Lepas kunci Instagram", "Unlock TikTok"
        val unlockMatch = Regex(
            """^(?:buka\s+kunci|buka\s+lock|lepas\s+kunci|hapus\s+kunci|unlock)\s+(?:aplikasi\s+|app\s+)?(.+)$""",
            RegexOption.IGNORE_CASE
        ).find(clean)
        if (unlockMatch != null) {
            val targetApp = unlockMatch.groupValues[1]
                .replace(Regex("""\s+(?:dong|ya|yah|sekarang)$""", RegexOption.IGNORE_CASE), "")
                .trim(' ', '"', '\'')
            if (targetApp.isNotBlank()) {
                return DeviceCommandPlan(
                    appQuery = targetApp,
                    actionType = DeviceActionType.UNLOCK_APP
                )
            }
        }

        // 3. Lock app: "Kunci WhatsApp sampai besok jam 7", "Lock Instagram 3 jam", "Kunci TikTok"
        val lockMatch = Regex(
            """^(?:kunci|lock|blokir|batasi)\s+(?:aplikasi\s+|app\s+)?(.+)$""",
            RegexOption.IGNORE_CASE
        ).find(clean)
        if (lockMatch != null) {
            val rest = lockMatch.groupValues[1].trim()
            if (rest.isBlank()) return null

            // Duration form: e.g. "WhatsApp 3 jam" or "Instagram selama 2 jam 30 menit"
            val durationMatch = Regex(
                """^(.+?)\s+(?:selama\s+)?(\d+)\s*(jam|menit|mnt|hours?|hr|min)\b.*$""",
                RegexOption.IGNORE_CASE
            ).find(rest)
            if (durationMatch != null && !rest.contains("jam ", ignoreCase = true)) {
                val appPart = durationMatch.groupValues[1]
                    .replace(Regex("""\s+(?:selama|untuk)$""", RegexOption.IGNORE_CASE), "")
                    .trim(' ', '"', '\'')
                val amount = durationMatch.groupValues[2].toIntOrNull() ?: 0
                val unit = durationMatch.groupValues[3].lowercase()
                val seconds = if (unit.startsWith("j") || unit.startsWith("h")) amount * 3600 else amount * 60
                if (appPart.isNotBlank() && seconds > 0) {
                    return DeviceCommandPlan(
                        appQuery = appPart,
                        actionType = DeviceActionType.LOCK_APP,
                        timerSeconds = seconds
                    )
                }
            }

            // Tomorrow schedule form: e.g. "WhatsApp sampai besok jam 7 pagi" / "Instagram sampai jam 07.00"
            val scheduleMatch = Regex(
                """^(.+?)\s+(?:sampai|hingga|until)\s+(?:besok(?:\s+hari)?\s+)?(?:(?:jam|pukul)\s*(\d{1,2})(?:[:.](\d{1,2}))?\s*(pagi|subuh|siang|sore|petang|malam|am|pm)?|besok(?:\s+hari)?)$""",
                RegexOption.IGNORE_CASE
            ).find(rest)
            if (scheduleMatch != null) {
                val appPart = scheduleMatch.groupValues[1].trim(' ', '"', '\'')
                val rawHour = scheduleMatch.groupValues[2].toIntOrNull()
                val rawMin = scheduleMatch.groupValues[3].toIntOrNull() ?: 0
                val meridiem = scheduleMatch.groupValues[4].lowercase()
                val resolvedHour = if (rawHour != null && rawHour in 0..23) {
                    resolveHourWithMeridiem(rawHour, meridiem)
                } else {
                    -1
                }
                if (appPart.isNotBlank()) {
                    return DeviceCommandPlan(
                        appQuery = appPart,
                        actionType = DeviceActionType.LOCK_APP,
                        alarmHour = resolvedHour,
                        alarmMinutes = rawMin.coerceIn(0, 59)
                    )
                }
            }

            // Simple form: "Kunci WhatsApp" -> uses default tomorrow unlock hour
            val simpleApp = rest
                .replace(Regex("""\s+(?:sekarang|dong|ya|yah)$""", RegexOption.IGNORE_CASE), "")
                .trim(' ', '"', '\'')
            if (simpleApp.isNotBlank() && !simpleApp.equals("layar", ignoreCase = true)) {
                return DeviceCommandPlan(
                    appQuery = simpleApp,
                    actionType = DeviceActionType.LOCK_APP
                )
            }
        }

        return null
    }

    private fun resolveHourWithMeridiem(hour: Int, meridiem: String): Int {
        if (hour > 12) return hour.coerceIn(0, 23)
        return when (meridiem) {
            "pagi", "subuh", "am" -> if (hour == 12) 0 else hour
            "siang" -> if (hour in 1..4) hour + 12 else hour
            "sore", "petang", "pm" -> if (hour in 1..11) hour + 12 else hour
            "malam" -> if (hour == 12) 0 else if (hour in 1..11) hour + 12 else hour
            else -> hour
        }.coerceIn(0, 23)
    }

    private fun parseAlarmDays(body: String): List<Int> {
        val low = body.lowercase()
        if (low.contains("hari kerja") || low.contains("weekday") || low.contains("senin sampai jumat")) {
            return listOf(
                Calendar.MONDAY,
                Calendar.TUESDAY,
                Calendar.WEDNESDAY,
                Calendar.THURSDAY,
                Calendar.FRIDAY
            )
        }
        if (low.contains("akhir pekan") || low.contains("weekend")) {
            return listOf(Calendar.SATURDAY, Calendar.SUNDAY)
        }
        if (low.contains("setiap hari") || low.contains("tiap hari")) {
            return listOf(
                Calendar.SUNDAY,
                Calendar.MONDAY,
                Calendar.TUESDAY,
                Calendar.WEDNESDAY,
                Calendar.THURSDAY,
                Calendar.FRIDAY,
                Calendar.SATURDAY
            )
        }
        val dayMap = listOf(
            "minggu" to Calendar.SUNDAY,
            "ahad" to Calendar.SUNDAY,
            "senin" to Calendar.MONDAY,
            "selasa" to Calendar.TUESDAY,
            "rabu" to Calendar.WEDNESDAY,
            "kamis" to Calendar.THURSDAY,
            "jumat" to Calendar.FRIDAY,
            "jum'at" to Calendar.FRIDAY,
            "sabtu" to Calendar.SATURDAY
        )
        val found = linkedSetOf<Int>()
        dayMap.forEach { (name, calDay) ->
            if (Regex("""\b$name\b""", RegexOption.IGNORE_CASE).containsMatchIn(low)) {
                found.add(calDay)
            }
        }
        return found.toList()
    }

    private fun extractAlarmLabelFromBody(body: String, timeRange: IntRange): String {
        val explicitMatch = Regex(
            """\b(?:label|berlabel|judul|nama|namanya|untuk|buat)\s+([^,\n]+)$""",
            RegexOption.IGNORE_CASE
        ).find(body)
        if (explicitMatch != null) {
            return cleanLabelText(explicitMatch.groupValues[1])
        }
        val prefixBeforeTime = body.substring(0, timeRange.first)
            .replace(Regex("""\b(?:jam|pukul|besok|hari\s+ini|tiap|setiap)\b""", RegexOption.IGNORE_CASE), " ")
            .trim()
        if (prefixBeforeTime.isNotBlank()) {
            return cleanLabelText(prefixBeforeTime)
        }
        return ""
    }

    private fun extractTimerOrAlarmLabel(fullText: String, stripDuration: Boolean): String {
        val match = Regex(
            """\b(?:buat|untuk|label|berlabel|judul|nama)\s+(.+)$""",
            RegexOption.IGNORE_CASE
        ).find(fullText) ?: return ""
        var raw = match.groupValues[1]
        if (stripDuration) {
            raw = raw.replace(Regex("""\d+\s*(?:jam|menit|mnt|detik|dtk|sekon)""", RegexOption.IGNORE_CASE), "")
        }
        return cleanLabelText(raw)
    }

    private fun cleanLabelText(raw: String): String {
        return raw
            .replace(Regex("""\b(?:tiap\s+hari\s+kerja|tiap\s+hari|setiap\s+hari|hari\s+kerja|akhir\s+pekan|besok|dong|ya|yah|tolong|please)\b""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s{2,}"""), " ")
            .trim(' ', '.', ',', '!', '?', '"', '\'')
            .replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
    }

    private fun cleanMapsTarget(raw: String): String {
        return raw
            .replace(Regex("""^(?:lokasi|alamat|tempat|tujuan)\s+""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s+(?:di\s+(?:google\s+)?maps|pakai\s+(?:google\s+)?maps|dong|ya|yah|tolong|please)$""", RegexOption.IGNORE_CASE), "")
            .trim(' ', '.', ',', '!', '?', '"', '\'')
    }
}
