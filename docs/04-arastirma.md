# 04 — Araştırma Notları ve Doğrulanmış Sürüm Matrisi

## Sürüm Matrisi (v0.1.0 — Android API 35 / JDK 17)

| Bileşen | Sürüm | Not |
|---|---|---|
| Gradle | `8.11.1` | AGP 8.10.x alt sınırı |
| AGP | `8.10.1` | `compileSdk = 35` / `targetSdk = 35` |
| Kotlin / Compose Plugin / Serialization | `2.1.21` | Compose compiler Kotlin sürümünü takip eder |
| KSP | `2.1.21-2.0.2` | Kotlin 2.1.21 eşleşmesi (Maven Central / Google mirror) |
| Compose BOM | `2025.05.01` | Material 3 + icons-extended |
| Activity Compose | `1.10.1` | API 35 uyumlu, `enableEdgeToEdge()` |
| Room | `2.7.1` | `@Fts4` (`TOKENIZER_UNICODE61`); `@Fts5` Room 3.0'da |
| Coroutines | `1.10.2` | Mutex, StateFlow |
| kotlinx-serialization-json | `1.8.1` | JVM gerçek JSON round-trip testleri |

## Güncel Bulgular

1. **Google Apps Script `doPost` 302 redirect:** `ContentService` POST yanıtlarını `script.googleusercontent.com` adresine 302 yönlendirir; Apps Script zaten `ADR-005` ile kaldırıldı.
2. **`androidx.security:security-crypto` deprecation:** 2025 (`1.1.0-alpha07` / `1.1.0`) ile tüm API'ler deprecated edildi; yerine doğrudan Android Keystore `AES-256-GCM` kullanılır (`ADR-004`).
3. **Android 15/16 Edge-to-Edge:** `targetSdk = 35+` için zorunlu; `enableEdgeToEdge()` + Compose `Scaffold` `innerPadding` kullanılır. `specialUse` FGS tipi `BOOT_COMPLETED` kısıtlarına takılmaz.
4. **GitHub Actions Android CI:** `actions/setup-java@v4` (Temurin 17) + `gradle/actions/setup-gradle@v4` (cache + `gradle-version: 8.11.1`).
