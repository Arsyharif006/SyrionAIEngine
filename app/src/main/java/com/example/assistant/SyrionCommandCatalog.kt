package com.example.assistant

enum class SyrionCommandCategory(val label: String) {
    ALL("Semua"),
    COMBO("Kombo Harian"),
    CONTROL("Setel & HP"),
    MUSIC("Musik"),
    SOCIAL_NAV("Chat & Rute"),
    AI_CHAT("Tanya AI")
}

data class SyrionQuickCommand(
    val id: String,
    val title: String,
    val subtitle: String,
    val command: String,
    val category: SyrionCommandCategory,
    val badge: String
)

object SyrionCommandCatalog {

    val allCommands: List<SyrionQuickCommand> = listOf(
        // Kombo Harian ("buka apa terus nge-set apa")
        SyrionQuickCommand(
            id = "combo_yt_vol",
            title = "YouTube + Volume 70%",
            subtitle = "Buka YouTube sekaligus atur volume nyaman",
            command = "Buka YouTube lalu setel volume 70%",
            category = SyrionCommandCategory.COMBO,
            badge = "Kombo"
        ),
        SyrionQuickCommand(
            id = "combo_maps_vol",
            title = "Maps Rute + Volume Naik",
            subtitle = "Cari SPBU terdekat & keraskan suara navigasi",
            command = "Cari rute ke SPBU terdekat lalu besarkan volume",
            category = SyrionCommandCategory.COMBO,
            badge = "Kombo"
        ),
        SyrionQuickCommand(
            id = "combo_cam_flash",
            title = "Senter + Kamera",
            subtitle = "Nyalakan senter lalu buka kamera foto",
            command = "Nyalakan senter lalu buka kamera",
            category = SyrionCommandCategory.COMBO,
            badge = "Kombo"
        ),
        SyrionQuickCommand(
            id = "combo_pause_wa",
            title = "Jeda Lagu + WhatsApp",
            subtitle = "Pause musik lalu buka chat Ibu di WhatsApp",
            command = "Pause lagu lalu buka WhatsApp chat Ibu",
            category = SyrionCommandCategory.COMBO,
            badge = "Kombo"
        ),
        SyrionQuickCommand(
            id = "combo_alarm_mute",
            title = "Alarm Pagi + Volume Pelan",
            subtitle = "Pasang alarm jam 05:30 & kecilkan volume media",
            command = "Setel alarm jam 05:30 pagi lalu kecilkan volume",
            category = SyrionCommandCategory.COMBO,
            badge = "Kombo"
        ),
        SyrionQuickCommand(
            id = "combo_timer_music",
            title = "Timer 10 Menit + Musik",
            subtitle = "Pasang timer fokus lalu putar lagu",
            command = "Setel timer 10 menit lalu putar lagu Another Life",
            category = SyrionCommandCategory.COMBO,
            badge = "Kombo"
        ),

        // Setel & Kontrol HP
        SyrionQuickCommand(
            id = "ctrl_alarm",
            title = "Setel Alarm 06:00",
            subtitle = "Pasang alarm bangun pagi otomatis",
            command = "Setel alarm jam 06:00 bangun pagi",
            category = SyrionCommandCategory.CONTROL,
            badge = "Alarm"
        ),
        SyrionQuickCommand(
            id = "ctrl_timer",
            title = "Timer 5 Menit",
            subtitle = "Mulai hitung mundur cepat untuk aktivitas",
            command = "Setel timer 5 menit",
            category = SyrionCommandCategory.CONTROL,
            badge = "Timer"
        ),
        SyrionQuickCommand(
            id = "ctrl_vol_50",
            title = "Volume 50%",
            subtitle = "Atur volume media tepat ke setengah",
            command = "Setel volume 50%",
            category = SyrionCommandCategory.CONTROL,
            badge = "Audio"
        ),
        SyrionQuickCommand(
            id = "ctrl_flash_on",
            title = "Nyalakan Senter",
            subtitle = "Hidupkan lampu flash belakang seketika",
            command = "Nyalakan senter",
            category = SyrionCommandCategory.CONTROL,
            badge = "Lampu"
        ),
        SyrionQuickCommand(
            id = "ctrl_flash_off",
            title = "Matikan Senter",
            subtitle = "Padamkan lampu flash kamera",
            command = "Matikan senter",
            category = SyrionCommandCategory.CONTROL,
            badge = "Lampu"
        ),
        SyrionQuickCommand(
            id = "ctrl_wifi",
            title = "Pengaturan WiFi",
            subtitle = "Buka panel koneksi WiFi cepat",
            command = "Buka pengaturan WiFi",
            category = SyrionCommandCategory.CONTROL,
            badge = "Sistem"
        ),
        SyrionQuickCommand(
            id = "ctrl_bluetooth",
            title = "Pengaturan Bluetooth",
            subtitle = "Sambungkan TWS atau speaker",
            command = "Buka pengaturan Bluetooth",
            category = SyrionCommandCategory.CONTROL,
            badge = "Sistem"
        ),
        SyrionQuickCommand(
            id = "ctrl_screenshot",
            title = "Ambil Screenshot",
            subtitle = "Tangkap layar otomatis via Kontrol Layar",
            command = "Ambil screenshot",
            category = SyrionCommandCategory.CONTROL,
            badge = "Layar"
        ),
        SyrionQuickCommand(
            id = "ctrl_notif",
            title = "Buka Notifikasi",
            subtitle = "Tarik panel notifikasi HP ke bawah",
            command = "Buka notifikasi",
            category = SyrionCommandCategory.CONTROL,
            badge = "Layar"
        ),
        SyrionQuickCommand(
            id = "ctrl_nav_back",
            title = "Kembali (Navigasi)",
            subtitle = "Tekan Kembali ke halaman atau layar sebelumnya",
            command = "Kembali",
            category = SyrionCommandCategory.CONTROL,
            badge = "Layar"
        ),
        SyrionQuickCommand(
            id = "ctrl_nav_home",
            title = "Ke Beranda HP",
            subtitle = "Kembali langsung ke layar utama ponsel",
            command = "Ke beranda",
            category = SyrionCommandCategory.CONTROL,
            badge = "Layar"
        ),
        SyrionQuickCommand(
            id = "ctrl_lock_screen",
            title = "Kunci Layar",
            subtitle = "Matikan dan kunci layar HP tanpa tombol fisik",
            command = "Kunci layar",
            category = SyrionCommandCategory.CONTROL,
            badge = "Layar"
        ),
        SyrionQuickCommand(
            id = "ctrl_scroll_down",
            title = "Scroll ke Bawah",
            subtitle = "Gulir artikel, resep, atau Reels ke bawah",
            command = "Scroll ke bawah",
            category = SyrionCommandCategory.CONTROL,
            badge = "Layar"
        ),
        SyrionQuickCommand(
            id = "ctrl_scroll_up",
            title = "Scroll ke Atas",
            subtitle = "Gulir halaman atau resep kembali ke atas",
            command = "Scroll ke atas",
            category = SyrionCommandCategory.CONTROL,
            badge = "Layar"
        ),

        // Musik
        SyrionQuickCommand(
            id = "music_play",
            title = "Putar Lagu Favorit",
            subtitle = "Cari & langsung putar di Syrion",
            command = "Setelkan lagu In Another Life",
            category = SyrionCommandCategory.MUSIC,
            badge = "Putar"
        ),
        SyrionQuickCommand(
            id = "music_search",
            title = "Carikan Lagu",
            subtitle = "Cari di Music Library & katalog online",
            command = "Carikan lagu Mangu",
            category = SyrionCommandCategory.MUSIC,
            badge = "Cari"
        ),
        SyrionQuickCommand(
            id = "music_next",
            title = "Lagu Berikutnya",
            subtitle = "Lewati ke trek selanjutnya di antrean",
            command = "Lagu berikutnya",
            category = SyrionCommandCategory.MUSIC,
            badge = "Kontrol"
        ),
        SyrionQuickCommand(
            id = "music_pause",
            title = "Jeda Musik",
            subtitle = "Hentikan sementara lagu yang diputar",
            command = "Pause lagu",
            category = SyrionCommandCategory.MUSIC,
            badge = "Kontrol"
        ),

        // Sosial & Navigasi
        SyrionQuickCommand(
            id = "soc_wa_type",
            title = "WhatsApp + Ketik Pesan",
            subtitle = "Buka chat Ibu & langsung ketik pesan",
            command = "Buka WhatsApp chat Ibu lalu ketikkan Aku OTW pulang",
            category = SyrionCommandCategory.SOCIAL_NAV,
            badge = "WhatsApp"
        ),
        SyrionQuickCommand(
            id = "soc_maps",
            title = "Cari Rute Maps",
            subtitle = "Buka Google Maps menuju lokasi tujuan",
            command = "Cari rute ke Stasiun terdekat",
            category = SyrionCommandCategory.SOCIAL_NAV,
            badge = "Maps"
        ),
        SyrionQuickCommand(
            id = "soc_ig_reels",
            title = "Instagram Reels",
            subtitle = "Buka Instagram langsung ke tab Reels",
            command = "Buka Instagram lalu tab Reels",
            category = SyrionCommandCategory.SOCIAL_NAV,
            badge = "Reels"
        ),
        SyrionQuickCommand(
            id = "soc_browser",
            title = "Cari di Browser Syrion",
            subtitle = "Buka pencarian web langsung di Syrion",
            command = "Cari di browser resep kopi susu gula aren",
            category = SyrionCommandCategory.SOCIAL_NAV,
            badge = "Browser"
        ),
        SyrionQuickCommand(
            id = "soc_close_tabs",
            title = "Tutup Semua Tab",
            subtitle = "Bersihkan tab browser & aplikasi terbuka",
            command = "Tutup semua tab",
            category = SyrionCommandCategory.SOCIAL_NAV,
            badge = "Bersih"
        ),

        // Tanya AI
        SyrionQuickCommand(
            id = "ai_table",
            title = "Jadwal Belajar (Tabel)",
            subtitle = "Minta AI buat jadwal rapi dalam tabel",
            command = "Buatkan jadwal belajar efektif 5 hari dalam bentuk tabel",
            category = SyrionCommandCategory.AI_CHAT,
            badge = "Tabel AI"
        ),
        SyrionQuickCommand(
            id = "ai_dev",
            title = "Tentang Pengembang",
            subtitle = "Tanya profil pengembang Syrion",
            command = "Siapa pengembang aplikasi Syrion dan model AI apa ini?",
            category = SyrionCommandCategory.AI_CHAT,
            badge = "Info"
        )
    )

    val homeFeaturedCommands: List<SyrionQuickCommand> = listOf(
        allCommands.first { it.id == "combo_yt_vol" },
        allCommands.first { it.id == "ctrl_alarm" },
        allCommands.first { it.id == "ctrl_timer" },
        allCommands.first { it.id == "ctrl_flash_on" },
        allCommands.first { it.id == "combo_maps_vol" },
        allCommands.first { it.id == "soc_wa_type" },
        allCommands.first { it.id == "music_play" },
        allCommands.first { it.id == "ctrl_wifi" }
    )
}
