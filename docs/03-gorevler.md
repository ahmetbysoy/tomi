# 03 — Görev Panosu

| ID | Görev | Sahip | Durum |
|---|---|---|---|
| G-001 | `ahmetbysoy/tomi` public repo oluşturma ve clone | Tolga | `[TAMAM]` |
| G-002 | Faz 0 `STEERING.md` + `docs/01..07-*.md` iskeleti | Nehir | `[TAMAM]` |
| G-003 | Önceki kaynak zip'in 116 dosyasının tam denetimi ve kanıtlı rapor | Tüm Ekip | `[TAMAM]` |
| G-004 | Drive çalışma klasörü oluşturma (ID repoda tutulmaz) | Tolga | `[TAMAM]` |
| G-005 | Mimari kararlar: Sıfırdan yazım + Public + Debug CI + Apps Script iptali | Kerem | `[TAMAM]` |
| G-006 | `tomi` v0.1.0 kaynak kodu + `.github/workflows/{security,android-ci}.yml` | Tüm Ekip | `[TAMAM]` |
| G-007 | GitHub Actions ilk push + yeşil CI / Debug APK artifact kanıtı (`2e017aa`: 15/15 test, 0 Lint hata) | Tolga + Berk | `[TAMAM]` |
| G-008 | Sabit PKCS12 Release Keystore + 4 Actions Secret + R8 imzalı `tomi-release-apk` + `apksigner verify` (`7ad76c8`: 1,06 MiB) | Zeynep + Tolga | `[TAMAM]` |
| G-009 | `tomi` v0.2.0: `VaultCrypto` (PBKDF2 + AES-256-GCM) + `VaultConfigStore` + `GitHubVaultSyncEngine` + Ayarlar UI + `templates/tomi-vault` + `VaultSyncTest` (`72b9e6b`: 24/24 test, 0 Lint hata, `1,10 MiB` imzalı Release APK) | Tüm Ekip | `[TAMAM]` |
| G-010 | `tomi` v0.2.1: Cloud-archive kuralı (silme bulutu etkilemez) + kopyala/kes olay-bazlı auto-sync (3 sn debounce) + `Buluttan Geri Yükle` + `Yedek Geçmişi` + `Temizle` onayı + 4 haftalık backup compaction (`39b2b5e`: 28/28 test, 0 Lint hata, `1,11 MiB` imzalı APK) | Tüm Ekip | `[TAMAM]` |
| G-008 | v0.2.0: Supabase Auth + istemci tarafı E2EE + delta senkron | Kadir + Zeynep | `[PLANLI]` |
| G-009 | Release signing (GitHub Actions Secrets) + GitHub Releases otomasyonu | Tolga + Zeynep | `[PLANLI]` |
| G-010 | Quick Settings Tile + Share-to-Tomi + OTP auto-expire TTL | Poyraz + Kerem | `[PLANLI]` |
