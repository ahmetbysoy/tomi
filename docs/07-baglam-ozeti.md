# 07 — Canlı Bağlam Özeti

- **Repo:** `https://github.com/ahmetbysoy/tomi` (`public`, branch `main`)
- **Mevcut faz:** `v0.1.0` sıfırdan local-first Android uygulaması + GitHub Actions CI/CD **YEŞİL** (`2e017aa`).
- **CI Kanıtı:** `Security Scan` SUCCESS (run `51115124562`) · `Android CI` SUCCESS (run `51115124554`) — 15/15 birim test (`0.081s`), 0 Lint hatası (41 uyarı), `tomi-debug-apk` (`15.28 MB` zip) ve `tomi-reports` artifact yüklendi.
- **Aktif kararlar:** Sıfırdan Compose + Room + Keystore (`AES-256-GCM`); public repo; Actions Secrets üzerinden sabit PKCS12 Release imzalama (R8); Apps Script tamamen çıkarıldı; bağlı Supabase projesine henüz dokunulmadı (kullanıcı GitHub private vault opsiyonunu değerlendiriyor).
- **Sıradaki adım (onay bekliyor):** v0.1.1 cila (gerçek cihaz testi + Lint uyarı temizliği + API 36 hazırlığı) veya v0.2.0 (Supabase Auth + istemci tarafı E2EE + delta senkron / Release signing).
