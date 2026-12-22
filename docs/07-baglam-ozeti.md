# 07 — Canlı Bağlam Özeti

- **Repo:** `https://github.com/ahmetbysoy/tomi` (`public`, branch `main`)
- **Mevcut faz:** `v0.2.0` — Sıfırdan local-first Android + **GitHub Private Vault (E2EE, PBKDF2WithHmacSHA256 + AES-256-GCM)** + sabit PKCS12 Release imzalama (`ahmetbysoy/tomi`).
- **Aktif kararlar:** Public `tomi` reposu (sınırsız ücretsiz CI + imzalı R8 APK); pano yedeği için ayrı **private** `tomi-vault` repo + Fine-grained PAT (cihazda Keystore'da) + kullanıcı Kasa Parolası (sıfır-bilgi E2EE); Apps Script çıkarıldı; bağlı Supabase projesine dokunulmadı.
- **Sıradaki adım:** `v0.2.0` GitHub Actions yeşil doğrulaması + isteğe bağlı boş `private` `tomi-vault` reposu oluşturma ve gerçek cihaz testi.
