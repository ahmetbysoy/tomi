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

## Release İmzalama (GitHub Actions Secrets)

- **Keystore türü:** PKCS12, RSA 4096-bit, `SHA256withRSA`, geçerlilik `2026-12-22` – `2054-05-09`
- **Public sertifika SHA-256 parmak izi:** `B6:48:A4:40:FC:8D:76:28:B2:66:72:E0:A9:B8:27:57:33:7F:CF:E7:3F:E8:F7:60:8D:72:4B:4D:1E:DD:27:D0`
- **Secret adları (değerler repoya girmez):** `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD`
- **CI davranışı:** Sadece `push` / `workflow_dispatch` üzerinde `$RUNNER_TEMP/tomi-release.keystore` (`chmod 600`) içine çözülür, `apksigner verify` ile doğrulanır ve `if: always()` adımında silinir. Pull request'lerde sırlar yüklenmez.

## Push Öncesi Kontrol Listesi

- [ ] `git status` temiz ve izlenen tüm dosyalar güvenli
- [ ] Hardcoded key/URL/ID yok
- [ ] Android Auto Backup kapalı (`allowBackup="false"` + `data_extraction_rules.xml`)
- [ ] `security.yml` ve `android-ci.yml` yeşil
