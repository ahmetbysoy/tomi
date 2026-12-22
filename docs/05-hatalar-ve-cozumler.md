# 05 — Hatalar, Tuzaklar ve Kalıcı Çözümler

> Önceki prototip denetiminden çıkarılan ve `tomi` v0.1.0 tasarımında baştan önlenen hatalar.

| Kod | Hata / Tuzak | `tomi` Çözümü |
|---|---|---|
| `H-01` | Ortak/sabit demo API anahtarının istemcide gömülü kalması | Sıfır sabit anahtar, v0.1.0 `INTERNET` yok, `.gitleaks.toml` aktif |
| `H-02` | `tr-TR` locale'de `.lowercase()` ile `API_KEY` / `PIN KODU` kaçması | `SensitiveDetector.normalizeForMatch` + `tr-TR` birim testi |
| `H-03` | `unitTests.isReturnDefaultValues = true` yüzünden JSON testlerinin kör kalması | `isReturnDefaultValues = false` + `kotlinx-serialization-json` |
| `H-04` | `tapToCopy` switch'inin iki dalda da kopyalama yapması | Kapalıyken önizleme diyaloğu açılır (`MainViewModel.onCardTap`) |
| `H-05` | `buildCoverageText()` ulaşılamaz ölü kod + gizlenen hata uyarıları | Compose `TopAppBar` doğrudan canlı durum gösterir |
| `H-06` | `updateText` duplicate merge sırasında tombstone eksikliği | Duplicate tombstone ile işaretlenir, girintiler korunur |
| `H-07` | `pickNewer` eşitlikte `deleted` önceliğini atlaması | Eşit damga/sayaçta `deleted = true` kazanır |
| `H-08` | `NotificationHelper` tek ID ile onay bekleyen gizlilik uyarısını ezmesi | Saved ve Held bildirimleri ayrı ID uzayları kullanır |
| `H-09` | Paylaşım cache dosyasının kalıcı kalması / `EXTRA_IS_SENSITIVE` kaybı | Export öncesi temizlik + API 33+ `EXTRA_IS_SENSITIVE` koruma |
| `H-10` | `FocusClipboardReader` zaman aşımında odaksız kör okuma & `busy` sessiz düşüş | Her durumda callback çağrılır, odaksız okuma yapılmaz |
| `H-11` | `startService(ACTION_STOP)` arka plan çökme riski | `context.stopService(...)` kullanılır |
| `H-12` | Android 15/16 Edge-to-Edge ve koyu tema kontrast eksikliği | `enableEdgeToEdge()` + yüksek kontrast `DarkColors` |
| `H-13` | CI `set -euo pipefail` altında `yes | sdkmanager --licenses` SIGPIPE (`Broken pipe`) | Lisans adımında `set +o pipefail` / `set -o pipefail` (`2a0cc59`) |
| `H-14` | CI `com.google.devtools.ksp` çözümlenememe hatası | `google()` içinde `excludeGroup("com.google.devtools.ksp")` + Google Maven Central mirror + `2.1.21-2.0.2` (`2e017aa`) |
