# 07 — Canlı Bağlam Özeti

- **Repo:** `https://github.com/ahmetbysoy/tomi` (`public`, branch `main`)
- **Mevcut faz:** `v0.2.0` — Sıfırdan local-first Android + **GitHub Private Vault (E2EE, PBKDF2WithHmacSHA256 + AES-256-GCM)** + sabit PKCS12 Release imzalama **YEŞİL** (`72b9e6b`).
- **CI Kanıtı:** `Security Scan` SUCCESS (run `51168663519`) · `Android CI` SUCCESS (run `51168663412`) — **24/24 test (`0.491s`)**, **0 Lint hatası** (44 uyarı), **imzalı R8 `tomi-release-apk` (`1.15 MB` zip)**, `tomi-debug-apk` (`15.34 MB` zip).
- **Aktif kararlar:** Public `tomi` reposu (sınırsız ücretsiz CI + imzalı R8 APK); pano yedeği için ayrı **private** `tomi-vault` repo + Fine-grained PAT (cihazda Keystore'da) + kullanıcı Kasa Parolası (sıfır-bilgi E2EE); Apps Script çıkarıldı; bağlı Supabase projesine dokunulmadı.
- **Sıradaki adım (onay bekliyor):** Boş `private` `ahmetbysoy/tomi-vault` reposu + `compact-vault.yml` kurulumu, gerçek cihaz testi ve isteğe bağlı arka plan/otomatik senkron (WorkManager).
