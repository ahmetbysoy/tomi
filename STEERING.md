# STEERING — tomi Ekip Beyni (Nöral Ağ)

> Her doğrulanmış çözümden sonra bu dosya güncellenir. Gizli bilgi, token, özel Drive ID'si veya sabit anahtar **asla** yazılmaz.

## 1. Ekip Tablosu

| # | Geliştirici | Rol | Sorumlu Alan |
|---|---|---|---|
| 1 | Kerem | Baş Mimar / Lider | Mimari, ADR, CI/CD tasarımı |
| 2 | Rıza | Araştırma | Sürüm matrisi, AOSP/Android dokümanları |
| 3 | Nehir | Steering / Hafıza | `STEERING.md`, `docs/01..07-*.md` |
| 4 | Poyraz | UI / UX | Compose ekranlar, Material 3, Edge-to-Edge |
| 5 | Kadir | Backend / Veri | Room, FTS4, Keystore, gelecek Auth+E2EE |
| 6 | Zeynep | Güvenlik | `security.yml`, `.gitleaks.toml`, Manifest |
| 7 | Tolga | Git / DevOps | `android-ci.yml`, GitHub Actions, Artifact/Release |
| 8 | Berk | QA / Test | Birim testler (`tr-TR`, `kotlinx.serialization`), Lint |

## 2. Zorunlu Döngü

Her görevde: **Ne?** → **Neden?** → **Nasıl?** → **Ne için?** → Onay → Uygulama → CI Doğrulama → `STEERING.md` güncelleme.

## 3. Öğrenilmiş Nöral Bağlantılar (Doğrulanmış Desenler)

- `[INIT-01]` Public repo hijyeni: credential/keystore dosyaları asla commit edilmez; `.gitignore` + `security.yml` + `.gitleaks.toml` üçlü kalkan aktiftir.
- `[INIT-02]` Tek doğruluk kaynağı: `STEERING.md` + `docs/01..07-*.md`; çelişkili sürüm/karar notları tutulmaz.
- `[AUDIT-01]` Türkçe Locale tuzağı: `.lowercase()` asla `Locale.ROOT` olmadan çağrılmaz; `İ/ı` katlaması `SensitiveDetector.normalizeForMatch` ile yapılır ve `tr-TR` birim testiyle çivilenir.
- `[AUDIT-02]` Test kör noktası yasağı: `unitTests.isReturnDefaultValues = false` zorunludur; JSON testleri gerçek `kotlinx-serialization-json` ile koşar.
- `[AUDIT-03]` Keystore standardı: `androidx.security:security-crypto` (deprecated 2025) yerine doğrudan Android Keystore `AES-256-GCM` kullanılır; Auto Backup kapalıdır.
- `[AUDIT-04]` Sync & Tombstone kuralı: `pickNewer` eşitlikte `deleted = true` kazandırır; duplicate merge eski kaydı tombstone yapar; Apps Script tamamen dışlanmıştır.
- `[CI-01]` Actions-first: yerel sandboxta SDK/emulator yok; derleme, test, lint, secret scan ve Debug APK dağıtımı tamamen GitHub Actions (`ubuntu-latest`, JDK 17, Gradle 8.11.1, Android SDK 35) üzerinde yürür.
- `[CI-02]` `yes | sdkmanager --licenses` `set -euo pipefail` altında `SIGPIPE` (`Broken pipe`) verip CI kırar; `set +o pipefail` ile sarmalanıp hemen sonra `set -o pipefail` açılır (`2a0cc59`).
- `[CI-03]` KSP plugin (`com.google.devtools.ksp`) Google Maven'da yoktur (yalnızca Maven Central). `google()` bloğunda `excludeGroup("com.google.devtools.ksp")` + `maven-central.storage-download.googleapis.com` mirror + `2.1.21-2.0.2` ile ilk yeşil build alındı (`2e017aa`: 15/15 test, 0 Lint hatası, Debug APK artifact).
- `[CI-04]` Release imzalama: PKCS12 RSA-4096 keystore repodan tamamen dışarıda tutulur; `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD` Actions Secrets üzerinden `$RUNNER_TEMP` içine çözülüp `if: always()` ile silinir. Fork/PR build'leri imza yoksa sorunsuz debug derler.
- `[SYNC-01]` **GitHub Private Vault (v0.2.0):** Pano verisi şifreli olsa bile **asla** public repoya veya Secret Gist'e yazılmaz. `GitHubVaultSyncEngine` her senkrondan önce `GET /repos/{owner}/{repo}` ile `private == true` şartını zorlar; `false` ise sert engeller.
- `[SYNC-02]` Sıfır-bilgi zarf: `VaultCrypto` (`PBKDF2WithHmacSHA256`, `120_000` iter, `16B` salt, `AES-256-GCM`, `12B` IV, `128-bit` tag, AAD=`tomi-vault-v1`). Ham parola & Fine-grained PAT cihazda Android Keystore ile şifrelenir (`VaultConfigStore`), APK/BuildConfig/Actions Secret içine gömülmez.
- `[SYNC-03]` Yanlış parola veya bozuk MAC durumunda **fail-closed**: uzak kasa üzerine asla yazılmaz. HTTP `409`/`422` SHA çakışmaları `3` kez yeniden denenip arşiv birleştirme ile tamamlanır.
- `[SYNC-04]` **Cloud Archive Kuralı (`v0.2.1`):** Uygulamada silmek (`delete` / `clearAll`) **buluttaki veriyi asla silmez** (`mergeForCloudArchive` yerel tombstone itmez; `selectPullForLocal` normal senkronda yerel silmeyi diriltmez). Geri getirmek için `Buluttan Geri Yükle` veya `Yedek Geçmişi` (commit SHA) salt-okunur kullanılır.
- `[SYNC-05]` **Olay-Bazlı Otomatik Senkron (`v0.2.1`):** Arka plan polling/timer yok; her yeni kopyalama veya kesme (`Kes`/`Cut`/`Kesildi`) `AutoVaultSyncScheduler` ile `3 sn` debounce edilerek tek seferde buluta itilir.

## 4. Kırmızı Çizgiler

1. Public repoda sabit/ortak API anahtarı, token, PAT, e-posta parolası, çerez veya özel Drive ID'si yasak.
2. `INTERNET` izni yalnızca gerçek kullanıcı bazlı Auth + istemci tarafı E2EE hazır olduğunda eklenir.
3. CI kırmızıysa "çalışıyor" iddiası yapılmaz.
4. `EncryptedSharedPreferences` ve Apps Script geri getirilmez.
