# tomi

**tomi** — sıfırdan yazılan, **local-first**, Türkçe locale uyumlu, **Jetpack Compose + Room + Android Keystore** tabanlı Android pano yöneticisi.

> **v0.1.0 Durum:** Tamamen yerel çalışır (`INTERNET` izni **yoktur**). Tüm derleme, birim test, Lint ve güvenlik taramaları **GitHub Actions** üzerinde yürütülür.

## Mimari Özet

- **Dil & UI:** Kotlin 2.1.21, Jetpack Compose + Material 3, Edge-to-Edge (`enableEdgeToEdge()`)
- **Veri:** Room 2.7.1 + `@Fts4` (`TOKENIZER_UNICODE61`), tombstone tabanlı silme, `Mutex` korumalı yazma
- **Güvenlik:**
  - `INTERNET` izni yok (v0.1.0); bulut senkronu yalnızca **Supabase Auth + istemci tarafı E2EE** ile eklenecek (`SyncContracts.kt` sadece arayüz).
  - `androidx.security:security-crypto` (`EncryptedSharedPreferences`) deprecated olduğu için doğrudan **Android Keystore `AES-256-GCM`** (`KeystoreCipher.kt`) kullanılır.
  - Android Auto Backup / Device Transfer devre dışı (`allowBackup="false"` + `data_extraction_rules.xml`).
  - `Locale.ROOT` + Türkçe `İ/ı` katlaması ile `API_KEY`, `PIN KODU`, `GİRİŞ KODU` doğru yakalanır.
- **CI/CD (GitHub Actions):**
  - `Security Scan` (`.github/workflows/security.yml`): yasaklı dosya kontrolü + özel pattern taraması + Gitleaks
  - `Android CI` (`.github/workflows/android-ci.yml`): JDK 17 + Android SDK 35 + Gradle 8.11.1 → `testDebugUnitTest` + `lintDebug` + `assembleDebug` → Debug APK & rapor artifact'ları

## Yerel Kurulum (isteğe bağlı)

Proje Actions-first olarak kurgulandığı için yerel ortamda sadece:

```bash
gradle wrapper --gradle-version 8.11.1
./gradlew testDebugUnitTest lintDebug assembleDebug
```

## Dokümantasyon Haritası

- [`STEERING.md`](STEERING.md) — Ekip beyni (nöral ağ)
- [`docs/01-mimari.md`](docs/01-mimari.md) — Katmanlar ve paket ağacı
- [`docs/02-kararlar.md`](docs/02-kararlar.md) — ADR karar kayıtları
- [`docs/03-gorevler.md`](docs/03-gorevler.md) — Görev panosu
- [`docs/04-arastirma.md`](docs/04-arastirma.md) — Güncel teknik araştırma ve sürüm matrisi
- [`docs/05-hatalar-ve-cozumler.md`](docs/05-hatalar-ve-cozumler.md) — Doğrulanmış dersler & tuzaklar
- [`docs/06-guvenlik.md`](docs/06-guvenlik.md) — Public repo güvenlik kuralları
- [`docs/07-baglam-ozeti.md`](docs/07-baglam-ozeti.md) — Canlı bağlam özeti
