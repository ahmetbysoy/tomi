# 02 — Mimari Karar Kayıtları (ADR)

## ADR-001 · Public Repo Hijyeni
- **Karar:** `ahmetbysoy/tomi` public kalır; tüm gizli veriler repo dışındadır.
- **Durum:** Geçerli.

## ADR-002 · Steering + Kategorize Doküman Hafızası
- **Karar:** Tek doğruluk kaynağı `STEERING.md` ve `docs/01..07-*.md`.
- **Durum:** Geçerli.

## ADR-003 · Sıfırdan Yazım (Compose + Room + GitHub Actions CI/CD)
- **Karar:** Eski prototip kod kopyalanmaz; `tomi` sıfırdan Kotlin + Jetpack Compose + Material 3 + Room + FTS4 ile kurulur. Tüm build/test/lint/APK işleri GitHub Actions üzerinde yürür.
- **Gerekçe:** Temiz mimari, sıfır secret sızıntısı, yerel SDK/RAM bağımlılığını kaldırma.
- **Durum:** Geçerli (v0.1.0).

## ADR-004 · Android Keystore AES-256-GCM (EncryptedSharedPreferences Reddi)
- **Karar:** `androidx.security:security-crypto` 2025'te deprecated edildiği için doğrudan Android Keystore `AES-256-GCM` kullanılır; Auto Backup kapalıdır.
- **Durum:** Geçerli (v0.1.0).

## ADR-005 · Apps Script İptali ve Local-First v0.1.0
- **Karar:** Apps Script tamamen dışlanmıştır. v0.1.0 sürümünde `INTERNET` izni yoktur; bulut senkronu yalnızca v0.2.0'da Supabase Auth + istemci tarafı E2EE ile eklenecektir.
- **Durum:** Geçerli (v0.1.0).

## ADR-006 · Şimdilik Yalnızca Debug APK Artifact
- **Karar:** Release imzalama (GitHub Secrets keystore) sonraki faza bırakılmıştır; CI şimdilik Debug APK artifact üretir.
- **Durum:** Geçerli (v0.1.0).
