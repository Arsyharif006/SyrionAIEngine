# Panduan Konfigurasi Chat AI & Firebase Syrion untuk Production

Dokumen ini menjelaskan arsitektur Chat AI di Syrion, penyebab error `"Default FirebaseApp is not initialized in the process ..."`, serta langkah lengkap menyiapkan konfigurasi **Firebase AI Logic** dan **App Check** sebelum merilis aplikasi ke **Production** (APK/AAB Release / Google Play).

---

## 1. Mengapa Muncul Error `"Default FirebaseApp is not initialized in the process ..."`?

Error seperti:
> `Default FirebaseApp is not initialized in the process com.studio.ai. Make sure to call FirebaseApp.initializeApp(Context) first.`

terjadi ketika kode mencoba mengakses `Firebase.ai` / `FirebaseApp.getInstance()`, tetapi plugin `com.google.gms.google-services` **tidak berhasil menyuntikkan resource konfigurasi Firebase** ke dalam APK.

### Penyebab Utama & Solusinya

1. **`package_name` di `app/google-services.json` tidak sama dengan `applicationId`**
   - Pada `app/build.gradle.kts`, nilai `applicationId` proyek ini adalah **`com.aistudio.bunnytl.kzmpxq`** (sedangkan `namespace` adalah `com.example`).
   - Jika kamu mengubah `applicationId` menjadi `com.studio.ai` (atau nama paket lain) tanpa memperbarui `app/google-services.json`, plugin Google Services hanya mengeluarkan peringatan (`MissingGoogleServicesStrategy.WARN`), lalu gagal menghasilkan resource `google_app_id` saat build.
   - **Solusi:** Pastikan `client[].client_info.android_client_info.package_name` di `app/google-services.json` **persis sama** dengan `defaultConfig.applicationId` di `app/build.gradle.kts`.

2. **File `app/google-services.json` hilang atau masih berisi placeholder**
   - Unduh file `google-services.json` asli dari **Firebase Console** dan letakkan persis di folder **`app/google-services.json`** (bukan di root proyek).

3. **Proses terpisah atau inisialisasi App Check belum berjalan**
   - Pastikan `configureAppCheck(this, intent)` di `MainActivity.onCreate()` tetap dipanggil sebelum UI Chat AI di-render.
   - Jangan menambahkan `android:process=":remote"` pada service yang memanggil Firebase kecuali `FirebaseApp.initializeApp(context)` juga dipanggil di proses tersebut.

---

## 2. Arsitektur Chat AI di Syrion

Chat AI tidak menyimpan API key Gemini secara hardcode di APK, melainkan menggunakan **Firebase AI Logic SDK** (`com.google.firebase:firebase-ai`) yang dilindungi **Firebase App Check**:

| Komponen | Lokasi File | Peran |
|---|---|---|
| Inisialisasi Firebase & App Check | `app/src/main/java/com/example/ai/AppCheckHelper.kt` | Memanggil `FirebaseApp.initializeApp(context)` dan memilih provider Debug vs Release App Check |
| Entry Point | `app/src/main/java/com/example/MainActivity.kt` | Memanggil `configureAppCheck(this, intent)` di `onCreate()` sebelum Compose UI dimuat |
| Repository & Model Gemini | `app/src/main/java/com/example/ai/ChatAiRepository.kt` | Mengonfigurasi `Firebase.ai.generativeModel(...)`, `ThinkingLevel`, prompt sistem (`[[SONG:...]]`, `[[ACTION:...]]`), dan fallback model |
| Kunci reCAPTCHA Release | `app/src/main/res/values/firebase_applet_config.xml` | Menyimpan `recaptcha_site_key` untuk verifikasi App Check pada build Release |
| Konfigurasi Project Firebase | `app/google-services.json` | Menghubungkan `applicationId` ke proyek Firebase (`project_id`, `mobilesdk_app_id`, `current_key`) |

---

## 3. Langkah Konfigurasi Production Step-by-Step

### Langkah 1 — Siapkan Proyek Firebase & Daftarkan App Android
1. Buka [Firebase Console](https://console.firebase.google.com/) dan pilih proyek Firebase kamu (atau gunakan proyek yang terhubung).
2. Masuk ke **Project Settings → Your apps → Add app (Android)**.
3. Isi **Android package name** sama persis dengan `applicationId` di `app/build.gradle.kts` (`com.aistudio.bunnytl.kzmpxq`, atau package ID produksimu jika sudah diganti secara konsisten).
4. Tambahkan sidik jari sertifikat **SHA-1** dan **SHA-256** dari keystore release:
   ```bash
   keytool -list -v -keystore my-upload-key.jks -alias upload
   ```
   *(Jika rilis lewat Google Play dengan Play App Signing, salin juga SHA-1 & SHA-256 dari **Play Console → Setup → App integrity → App signing key certificate** ke Firebase Console.)*
5. Unduh `google-services.json` terbaru dan simpan di `app/google-services.json`.

### Langkah 2 — Aktifkan Firebase AI Logic (Gemini API)
1. Di Firebase Console, buka menu **AI Logic** (atau **Build → AI Logic**).
2. Klik **Get started** dan aktifkan **Gemini Developer API**.
3. Pastikan kuota & billing (Blaze/Pay-as-you-go sesuai kebutuhan produksi) sudah aktif di Google Cloud project terkait agar request `ChatAiRepository` tidak terkena batas kuota harian development.

### Langkah 3 — Konfigurasi Firebase App Check untuk Release (Wajib untuk Production)
Saat ini `AppCheckHelper.kt` membedakan dua mode build:
- **Build Debug (`BuildConfig.DEBUG == true`)**: memakai `DebugAppCheckProviderFactory`.
  - Untuk pengujian lokal di Android Studio dengan build Debug, jalankan aplikasi, salin **App Check debug token** dari Logcat (`DebugAppCheckProvider`), lalu daftarkan di **Firebase Console → App Check → Apps → Manage debug tokens**.
- **Build Release (`BuildConfig.DEBUG == false`)**: memakai `RecaptchaAppCheckProviderFactory` dengan resource `recaptcha_site_key` dari `app/src/main/res/values/firebase_applet_config.xml`.
  1. Buka **Firebase Console → App Check → Apps**.
  2. Daftarkan aplikasi Android kamu dengan provider **reCAPTCHA Enterprise** (atau **Play Integrity** jika ingin memakai `PlayIntegrityAppCheckProviderFactory` untuk distribusi Play Store).
  3. Salin **Site Key** ke `app/src/main/res/values/firebase_applet_config.xml`:
     ```xml
     <resources>
         <string name="recaptcha_site_key" translatable="false">ISI_SITE_KEY_PRODUCTION_KAMU</string>
     </resources>
     ```
  4. **Penting:** Jika mengganti package name / proyek Firebase, `recaptcha_site_key` lama tidak akan cocok dan Chat AI akan mengembalikan error HTTP `401`/`403` atau error App Check. Pastikan Site Key berasal dari Google Cloud / Firebase project yang sama dengan `google-services.json`.

### Langkah 4 — Menyesuaikan Model Gemini & Prompt (`ChatAiRepository.kt`)
Daftar model aktif yang digunakan oleh UI pemilih model tersedia di `SUPPORTED_AI_MODELS`:
- `gemini-4-hydrogen` *(Default — `ThinkingLevel.LOW`)*
- `gemini-3.5-flash-lite` *(Cepat / Fallback otomatis saat model utama timeout/overloaded — `ThinkingLevel.MINIMAL`)*
- `gemini-3.8-flash` *(`ThinkingLevel.LOW`)*

Jika ingin mengganti model default atau fallback di `ChatAiRepository.kt`:
1. Sesuaikan `modelId` pada `SUPPORTED_AI_MODELS` dan `default` di `AppPreferencesRepository.kt` (`selectedAiModelId`).
2. Pastikan nama model yang dipakai didukung oleh SDK `firebase-ai` yang terpasang di `gradle/libs.versions.toml`.

### Langkah 5 — Konfigurasi Keystore & Build Release APK / AAB
Pada `app/build.gradle.kts`, `signingConfigs.release` membaca environment variable berikut:
- `KEYSTORE_PATH` *(default: `my-upload-key.jks` di root proyek)*
- `STORE_PASSWORD`
- `KEY_PASSWORD`
- `keyAlias = "upload"`

Contoh membangun bundle release dari terminal:
```bash
export KEYSTORE_PATH=/path/ke/my-upload-key.jks
export STORE_PASSWORD=password_keystore
export KEY_PASSWORD=password_key
./gradlew :app:bundleRelease
```

---

## 4. Checklist Cepat Sebelum Publish
- [ ] `app/google-services.json` ada dan `package_name` cocok persis dengan `applicationId` (`com.aistudio.bunnytl.kzmpxq`).
- [ ] SHA-1 & SHA-256 (Upload key + Play App Signing key) sudah terdaftar di Firebase Console.
- [ ] Firebase **AI Logic (Gemini Developer API)** berstatus aktif di project yang sama.
- [ ] **Firebase App Check** sudah terdaftar dan `recaptcha_site_key` di `firebase_applet_config.xml` sesuai dengan project Firebase production.
- [ ] Uji Chat AI menggunakan build **Release** di perangkat nyata dan pastikan tidak ada error `FirebaseApp` maupun `App Check 403`.
