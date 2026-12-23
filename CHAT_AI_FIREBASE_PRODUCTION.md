# Panduan Konfigurasi Syrion, Offline Qwen AI & Package (`com.ruangsintaks.syrion`)

Dokumen ini menjelaskan arsitektur **AI Offline Syrion (Qwen via `llama.cpp`)** yang tidak lagi memakai Google API key / Gemini / Firebase AI, serta langkah konfigurasi apabila kamu ingin membangun APK dengan package **`com.ruangsintaks.syrion`**.

---

## 1. Arsitektur Chat AI Offline (Tanpa Google API Key)

Chat AI Syrion sekarang berjalan **100% lokal di perangkat** menggunakan library `org.codeshipping:llama-kotlin-android:0.1.7` (`llama.cpp` native `.so` untuk `arm64-v8a` & `x86_64`) dan model kuantisasi **Qwen GGUF** dari Hugging Face.

- **Tanpa API Key & Tanpa Firebase AI / App Check:** Tidak ada panggilan ke Google AI Studio, Gemini Developer API, maupun token App Check.
- **Sekali Unduh, Lalu Offline:** Pengguna cukup mengunduh salah satu model Qwen langsung dari menu **Pilih Model AI** di aplikasi (atau mengimpor file `.gguf` lokal lewat tombol **Impor .gguf**), dan setelah tersimpan di folder privat aplikasi (`filesDir/offline_models/`), seluruh chat berjalan tanpa koneksi internet.

| ID Model (`SUPPORTED_AI_MODELS`) | Ukuran File | Rekomendasi RAM | Keterangan |
|---|---|---|---|
| `qwen2.5-0.5b-instruct-q4_k_m` *(Default)* | ~469 MB | 1.5 GB+ | Paling cepat & ringan untuk mayoritas HP & emulator |
| `qwen3-0.6b-q4_k_m` | ~378 MB | 1.5 GB+ | Generasi Qwen3 ringkas dengan respons instan |
| `qwen2.5-1.5b-instruct-q4_k_m` | ~1.07 GB | 3 GB+ | Bahasa Indonesia lebih alami & ringkasan lebih akurat |
| `qwen3-1.7b-q4_k_m` | ~1.06 GB | 3 GB+ | Penalaran Qwen3 seimbang untuk tugas harian |
| `qwen2.5-3b-instruct-q4_k_m` | ~2.01 GB | 6 GB+ | Kualitas analisis tertinggi untuk HP RAM besar |
| `custom-local-qwen-gguf` | Sesuai file | — | Pakai file `.gguf` lokal hasil unduhan manual / Ollama |

---

## 2. Fungsi File AI & Konfigurasi Penting

| File | Fungsi Utama |
|---|---|
| `app/src/main/java/com/example/ai/OfflineModelManager.kt` | Mengelola daftar model Qwen (`SUPPORTED_AI_MODELS`), download resumable (HTTP `Range`), validasi header magic `"GGUF"`, impor `.gguf` lokal, serta hapus file model. |
| `app/src/main/java/com/example/ai/ChatAiRepository.kt` | Memuat model ke RAM (`LlamaModel.load`), menyusun prompt **ChatML Qwen2.5/Qwen3**, streaming token (`generateStream`), mengekstrak teks dokumen **PDF / DOCX / PPTX / XLSX / ODT / ODP / TXT**, serta parsing tag `[[SONG:...]]` & `[[ACTION:...]]`. |
| `app/src/main/java/com/example/ui/components/OfflineAiModelPickerDialog.kt` | Dialog untuk memilih, mengunduh, membatalkan unduhan, mengimpor `.gguf`, atau menghapus file model untuk menghemat memori. |
| `gradle/libs.versions.toml` & `app/build.gradle.kts` | Menggunakan `libs.llama.kotlin.android` (`0.1.7`); dependensi `firebase-ai` dan `firebase-appcheck-*` dinonaktifkan agar APK lebih ramping. |

---

## 3. Konfigurasi Package Pribadi (`com.ruangsintaks.syrion`) & Release Build

Chat AI sudah bekerja **tanpa Firebase**, sehingga untuk build pribadi kamu cukup menyesuaikan identitas paket jika diperlukan:

| Mode | `applicationId` di `app/build.gradle.kts` | Keterangan |
|---|---|---|
| **Preview AI Studio (Aktif)** | `com.aistudio.bunnytl.kzmpxq` | Dipakai otomatis untuk build & emulator preview. |
| **Build Pribadi / Production** | **`com.ruangsintaks.syrion`** | Ubah `applicationId` di `app/build.gradle.kts` saat merilis APK pribadi. *(Biarkan `namespace = "com.example"` tetap sama.)* |

Jika suatu saat kamu mengaktifkan modul Firebase opsional (misalnya Firestore) untuk `com.ruangsintaks.syrion`:
1. Pastikan `package_name` di `app/google-services.json` sama persis dengan `applicationId` (`com.ruangsintaks.syrion`).
2. Daftarkan SHA-1 & SHA-256 keystore release (`keytool -list -v -keystore my-upload-key.jks -alias upload`) di Firebase Console.
3. Jalankan `./gradlew :app:bundleRelease` untuk membuat AAB siap rilis.

---

## 4. Ringkasan Fitur Terkait

- **Lampiran Dokumen Chat AI:** Mendukung ekstraksi teks offline langsung di perangkat untuk **PDF berbasis teks**, **Word** (`.docx`, `.doc`), **PowerPoint** (`.pptx`, `.ppt`), **Excel** (`.xlsx`, `.xls`), **OpenDocument** (`.odt`, `.odp`), **RTF**, serta file teks (`.txt`, `.csv`, `.md`).
- **Plugin Tonton (`WatchDiscoveryRepository.kt`):**
  - Film: `https://tv14.lk21official.cc/` (LK21)
  - Drama: `https://tv1.nontondrama.vip/` (NontonDrama)
  - Anime: `https://samehadaku.li/` (Samehadaku)
  - Baca Manga: `https://komiku.org/` (Komiku)

