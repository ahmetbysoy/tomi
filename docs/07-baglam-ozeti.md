# 07 — Canlı Bağlam Özeti

- **Repo:** `https://github.com/ahmetbysoy/tomi` (`public`, branch `main`)
- **Mevcut faz:** `v0.2.1` — Cloud-archive (silme bulutu asla etkilemez) + kopyala/kes olay-bazlı auto-sync (3 sn debounce) + `Buluttan Geri Yükle` + `Yedek Geçmişi` **YEŞİL** (`39b2b5e`).
- **CI Kanıtı:** `Security Scan` SUCCESS (run `51273653530`) · `Android CI` SUCCESS (run `51273653474`) — **28/28 test (`0.483s`)**, **0 Lint hatası** (44 uyarı), **imzalı R8 `tomi-release-apk` (`1.16 MB` zip)**, `tomi-debug-apk` (`15.38 MB` zip).
- **Aktif kararlar:** Public `tomi` reposu (sınırsız ücretsiz CI + imzalı R8 APK); pano yedeği için ayrı **private** `tomi-vault` repo (arşiv modu, haftada 1 son 4 yedek saklı compaction); Apps Script çıkarıldı; bağlı Supabase projesine dokunulmadı.
- **Sıradaki adım (onay bekliyor):** `v0.2.1` APK'yı gerçek telefonda üstüne güncelleyip kopyala/kes auto-sync ve `Buluttan Geri Yükle` + `Yedek Geçmişi` test etmek.
