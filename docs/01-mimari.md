# 01 — Mimari (tomi v0.1.0)

## Paket Ağacı

```text
tomi/
├── .github/workflows/
│   ├── android-ci.yml         # JDK 17 + SDK 35 + Gradle 8.11.1 → test, lint, debug APK
│   └── security.yml           # yasaklı dosya + custom regex + Gitleaks
├── .gitleaks.toml
├── gradle/
│   ├── libs.versions.toml     # Version Catalog (AGP 8.10.1, Kotlin 2.1.21, Room 2.7.1)
│   └── wrapper/gradle-wrapper.properties
├── app/
│   ├── build.gradle.kts       # minSdk 29, targetSdk 35, compileSdk 35, R8 release
│   ├── proguard-rules.pro
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml          # INTERNET yok (local-first v0.1.0)
│       │   ├── res/                         # values, values-night, xml, drawable, mipmap
│       │   └── java/com/tomi/app/
│       │       ├── TomiApplication.kt
│       │       ├── domain/model/ClipModels.kt
│       │       ├── domain/rules/            # Saf Kotlin (100% JVM test edilebilir)
│       │       │   ├── ClipClassifier.kt
│       │       │   ├── SensitiveDetector.kt
│       │       │   ├── MutationRules.kt
│       │       │   └── PureRules.kt         # SearchMatcher, ExportRules, PageRules, SignalGate
│       │       ├── core/crypto/KeystoreCipher.kt
│       │       ├── core/util/CoreUtils.kt   # Hashing, ForegroundTracker, ClipboardWriter
│       │       ├── data/local/              # TomiDatabase (Room + FTS4), TomiRepository
│       │       ├── data/sync/SyncContracts.kt
│       │       ├── service/                 # MonitorService (specialUse), Accessibility, Reader, Notify
│       │       └── ui/                      # Compose M3 + Edge-to-Edge + MainViewModel
│       └── test/java/com/tomi/app/          # SensitiveDetectorTest (tr-TR), DomainRulesTest
└── docs/01..07-*.md
```

## Veri Akışı

`Clipboard / Accessibility` → `SignalGate` → `TomiRepository (Mutex)` → `SensitiveDetector (Locale.ROOT)` → `PendingCapture` *(queue)* veya `Room (clips + clips_fts)` → `StateFlow` → `Compose UI`.
