# Panduan Konfigurasi Syrion, Chat AI & Firebase (`com.ruangsintaks.syrion`)

Dokumen ini diringkas supaya mudah dipahami: menjelaskan cara kerja konfigurasi Firebase & Chat AI di Syrion saat ini, arti tiap file penting, dan langkah lengkap saat ingin memakai **package Firebase kamu sendiri (`com.ruangsintaks.syrion`)** untuk build pribadi atau rilis Production.

---

## 1. Kondisi Saat Ini vs Package Firebase Kamu

Agar aplikasi tetap bisa langsung dijalankan di preview/emulator tanpa error, ada dua mode identitas paket yang perlu dibedakan:

| Mode | `applicationId` di `app/build.gradle.kts` | `app/google-services.json` | Keterangan |
|---|---|---|---|
| **Preview AI Studio (Aktif Sekarang)** | `com.aistudio.bunnytl.kzmpxq` | Terhubung ke project `gen-lang-client-0636232538` | Dipakai otomatis untuk build & emulator preview di AI Studio. |
| **Firebase Pribadi / Production Kamu** | **`com.ruangsintaks.syrion`** | File `google-services.json` dari Firebase Console milikmu | Dipakai saat membangun APK/AAB dengan akun Firebase kamu sendiri. |

> **Aturan Emas Firebase:** Nilai **`applicationId`** di `app/build.gradle.kts` **HARUS SAMA PERSIS** dengan nilai **`package_name`** di dalam `app/google-services.json`. Jika berbeda satu huruf pun, plugin Google Services gagal menyuntikkan konfigurasi dan aplikasi akan error:
> `Default FirebaseApp is not initialized in the process ...`

Catatan penting lainnya: **`namespace = "com.example"` di `app/build.gradle.kts` tidak perlu diubah** saat mengganti `applicationId`, karena `namespace` hanya menentukan lokasi package kode Kotlin/resource internal (`R`).

---

## 2. Fungsi Setiap File Konfigurasi Penting

| File | Fungsi Utamanya | Kapan Perlu Diubah? |
|---|---|---|
| `app/build.gradle.kts` | Mengatur `applicationId`, versi SDK, dependensi Firebase (`firebase-ai`, `firebase-appcheck`), dan `signingConfigs` untuk APK/AAB release. | Ubah `applicationId` ke **`com.ruangsintaks.syrion`** saat beralih ke Firebase pribadi. |
| `app/google-services.json` | Menyimpan identitas project Firebase (`project_id`, `mobilesdk_app_id`, `api_key`, dan `package_name`). | Timpa dengan `google-services.json` dari Firebase Console kamu yang terdaftar untuk `com.ruangsintaks.syrion`. |
| `app/src/main/res/values/firebase_applet_config.xml` | Menyimpan `recaptcha_site_key` untuk verifikasi **Firebase App Check** pada build **Release**. | Ganti `recaptcha_site_key` dengan Site Key dari Google Cloud / Firebase project milik `com.ruangsintaks.syrion`. |
| `app/src/main/java/com/example/ai/AppCheckHelper.kt` | Menginisialisasi `FirebaseApp` sebelum UI berjalan, lalu memilih Debug App Check (mode Debug) atau reCAPTCHA Enterprise (mode Release). | Umumnya tidak perlu diubah, kecuali ingin mengganti reCAPTCHA ke Play Integrity (`PlayIntegrityAppCheckProviderFactory`). |
| `app/src/main/java/com/example/ai/ChatAiRepository.kt` | Menghubungkan Chat AI ke **Firebase AI Logic** (`Firebase.ai`), daftar model Gemini (`SUPPORTED_AI_MODELS`), ekstraksi lampiran dokumen (PDF/DOCX/PPTX/Word), serta tag `[[SONG:...]]` & `[[ACTION:...]]`. | Ubah jika ingin menambah/mengganti ID model Gemini default atau instruksi sistem. |
| `.env.example` / Secrets AI Studio | Menyimpan token opsional seperti `FIREBASE_APPCHECK_DEBUG_TOKEN` tanpa hardcode di kode sumber. | Isi di panel Secrets / `.env` lokal saat menguji Debug build dengan App Check Enforcement aktif. |

---

## 3. Langkah Mengaktifkan Package Firebase `com.ruangsintaks.syrion`

Ikuti urutan ini saat kamu ingin membangun aplikasi menggunakan project Firebase milik **`com.ruangsintaks.syrion`**:

### Langkah 1 — Daftarkan Aplikasi di Firebase Console
1. Buka [Firebase Console](https://console.firebase.google.com/) dan pilih project Firebase kamu.
2. Buka **Project Settings → Your apps → Add app → Android**.
3. Isi **Android package name** persis seperti ini:
   ```text
   com.ruangsintaks.syrion
   ```
4. Ambil sidik jari **SHA-1** dan **SHA-256** dari keystore kamu lewat terminal:
   ```bash
   keytool -list -v -keystore my-upload-key.jks -alias upload
   ```
   *(Jika rilis ke Google Play memakai Play App Signing, salin juga SHA-1 & SHA-256 dari **Play Console → App integrity → App signing**.)*
5. Unduh **`google-services.json`** lalu simpan menggantikan file **`app/google-services.json`**.
6. Buka file `app/google-services.json` dan pastikan bagian ini sudah tertulis benar:
   ```json
   "android_client_info": {
     "package_name": "com.ruangsintaks.syrion"
   }
   ```

### Langkah 2 — Sinkronkan `applicationId` di `app/build.gradle.kts`
Buka `app/build.gradle.kts` lalu ubah `applicationId` menjadi `com.ruangsintaks.syrion`:
```kotlin
android {
  namespace = "com.example" // biarkan tetap com.example

  defaultConfig {
    applicationId = "com.ruangsintaks.syrion"
    ...
  }
}
```
> **Catatan:** Jangan ubah `signingConfigs` (`release` / `debugConfig`) jika masih memakai pipeline keystore standar AI Studio.

### Langkah 3 — Aktifkan Firebase AI Logic (Gemini API)
Chat AI Syrion tidak membutuhkan API Key Gemini hardcoded di kode APK karena memakai **Firebase AI Logic SDK**:
1. Di Firebase Console project milik `com.ruangsintaks.syrion`, buka menu **Build → AI Logic** (atau **AI Logic**).
2. Klik **Get started** dan aktifkan **Gemini Developer API**.
3. Pastikan kuota / billing Google Cloud project sudah aktif agar model tidak terkena limit kuota harian.

### Langkah 4 — Atur Firebase App Check (Debug & Release)
`AppCheckHelper.kt` otomatis membedakan mode build:
- **Mode Debug (`BuildConfig.DEBUG == true`)**: memakai `DebugAppCheckProviderFactory`.
  1. Jalankan build Debug di HP/emulator, lalu cari log `DebugAppCheckProvider` di Logcat untuk menyalin UUID Debug Token.
  2. Daftarkan token tersebut di **Firebase Console → App Check → Apps → Manage debug tokens**.
- **Mode Release (`BuildConfig.DEBUG == false`)**: memakai `RecaptchaAppCheckProviderFactory`.
  1. Buka **Firebase Console → App Check → Apps** untuk `com.ruangsintaks.syrion` dan daftarkan provider **reCAPTCHA Enterprise**.
  2. Salin **Site Key** ke `app/src/main/res/values/firebase_applet_config.xml`:
     ```xml
     <?xml version="1.0" encoding="utf-8" standalone="no"?>
     <resources>
         <string name="recaptcha_site_key" translatable="false">ISI_SITE_KEY_PROJECT_KAMU</string>
     </resources>
     ```

### Langkah 5 — Build APK / AAB Release
Set environment variable keystore sebelum menjalankan Gradle:
```bash
export KEYSTORE_PATH=/path/ke/my-upload-key.jks
export STORE_PASSWORD=password_keystore_kamu
export KEY_PASSWORD=password_key_kamu
./gradlew :app:bundleRelease
```

---

## 4. Ringkasan Konfigurasi Fitur Utama Syrion

- **Model Gemini (`ChatAiRepository.kt`):**
  - `gemini-4-hydrogen` *(Default — `ThinkingLevel.LOW`)*
  - `gemini-3.5-flash-lite` *(Fallback otomatis jika model utama timeout/sibuk)*
  - `gemini-3.8-flash`
- **Lampiran File Chat AI (`ChatAiRepository.kt` & `BunnyViewModel.kt`):**
  - Mendukung foto (`image/*`), **PDF**, **Word** (`.docx`, `.doc`), **PowerPoint** (`.pptx`, `.ppt`), **Excel** (`.xlsx`, `.xls`), **OpenDocument** (`.odt`, `.odp`), **RTF**, serta file teks (`.txt`, `.csv`, `.md`).
  - File Office berbasis XML (`.docx`, `.pptx`, `.xlsx`, `.odt`, `.odp`) diekstrak langsung secara lokal sebelum dikirim ke Gemini agar pembacaan isi dokumen akurat dan hemat kuota.
- **Plugin Tonton (`WatchDiscoveryRepository.kt`):**
  - Film: `https://tv14.lk21official.cc/` (LK21)
  - Drama: `https://tv1.nontondrama.vip/` (NontonDrama)
  - Anime: `https://samehadaku.li/` (Samehadaku)
  - Baca Manga: `https://komiku.org/` (Komiku)

---

## 5. Troubleshooting Cepat & Checklist

| Masalah | Penyebab | Cara Mengatasi |
|---|---|---|
| `Default FirebaseApp is not initialized` | `package_name` di `app/google-services.json` tidak sama dengan `applicationId` di `app/build.gradle.kts`, atau file `google-services.json` hilang. | Samakan keduanya menjadi `com.ruangsintaks.syrion` lalu rebuild APK. |
| Chat AI error `401` / `403` App Check | `recaptcha_site_key` masih memakai key dari project lain, atau Debug Token belum didaftarkan di Firebase Console. | Perbarui `firebase_applet_config.xml` dengan Site Key dari project Google Cloud milik `com.ruangsintaks.syrion`. |
| Gemini gagal / quota error | **Gemini Developer API** di menu **AI Logic** Firebase Console belum diaktifkan atau limit gratis tercapai. | Aktifkan AI Logic di Firebase Console dan cek status kuota/billing project. |

### Checklist Sebelum Rilis
- [ ] `applicationId` di `app/build.gradle.kts` = `com.ruangsintaks.syrion`.
- [ ] `app/google-services.json` berasal dari project Firebase `com.ruangsintaks.syrion` dengan `"package_name": "com.ruangsintaks.syrion"`.
- [ ] SHA-1 & SHA-256 keystore release sudah terdaftar di Firebase Console.
- [ ] **AI Logic (Gemini Developer API)** dan **App Check** aktif untuk `com.ruangsintaks.syrion`.
- [ ] `recaptcha_site_key` di `app/src/main/res/values/firebase_applet_config.xml` sesuai project milikmu.
