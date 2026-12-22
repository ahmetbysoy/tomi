# 06 — Public Repo Güvenlik Kuralları

## Kırmızı Çizgiler

- Token, PAT, parola, çerez, keystore (`*.jks`, `*.keystore`), `keystore.properties`, `local.properties`, `.env*`, özel Drive ID'leri repoya **asla** girmez.
- Sabit/ortak sunucu kullanıcı anahtarları veya publishable/secret key literalleri koda gömülmez.
- Public repoda Actions logları ve artifact'ları herkese açıktır; workflow loglarında gizli değer basılmaz.

## Otomatik Kontroller

`.github/workflows/security.yml` her `push` ve `pull_request` üzerinde:
1. Yasaklı dosya adlarını (`git ls-files`) engeller.
2. Özel secret pattern taraması (`git grep`) yapar ve eşleşmede sadece dosya/satır numarası verir.
3. `.gitleaks.toml` ile Gitleaks taraması koşar.

## Push Öncesi Kontrol Listesi

- [ ] `git status` temiz ve izlenen tüm dosyalar güvenli
- [ ] Hardcoded key/URL/ID yok
- [ ] Android Auto Backup kapalı (`allowBackup="false"` + `data_extraction_rules.xml`)
- [ ] `security.yml` ve `android-ci.yml` yeşil
