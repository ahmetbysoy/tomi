# `tomi-vault` (Private Repo) Kurulum Şablonu

> **Kırmızı çizgi:** Pano yedeği **şifreli olsa bile** public `tomi` reposunda **asla** tutulmaz. Yalnızca **Private** ayrı bir repoda tutulur.

## 1. Ayrı Private Repo Oluştur
- GitHub → **New repository** → ad: `tomi-vault` → görünürlük: **`Private`**
- README veya `.gitignore` ile başlat (`main` branch oluşsun).

## 2. Sadece Bu Repoya Yetkili Fine-grained PAT Oluştur
- GitHub → **Settings → Developer settings → Personal access tokens → Fine-grained tokens**
- Repository access: **Only select repositories → `tomi-vault`**
- Permissions → Repository permissions: **`Contents: Read and write`** *(başka yetki verme!)*
- Süre: önerilen 90 gün – 1 yıl (süre dolunca yenileyip telefonda güncelle).
- **Token’ı hiçbir koda/repoya/Actions Secret’a koyma** — sadece telefonda `tomi → Ayarlar → Bulut Senkron` ekranına gir (Android Keystore `AES-256-GCM` ile cihazda şifrelenir).

## 3. İsteğe Bağlı: Haftalık Geçmiş Sıkıştırma
Bu klasördeki `compact-vault.yml` dosyasını `tomi-vault` reposunun `.github/workflows/compact-vault.yml` yoluna koyarsan, Git geçmişi haftada bir tek orphan commit’e indirilir ve repo boyutu ufak kalır.

## 4. Çoklu Cihaz / Paralel Kullanım
- 1. cihazda: repo (`kullanici/tomi-vault`), Fine-grained PAT ve **kendi Kasa Parolan** (en az 10 karakter) gir.
- 2. cihazda: aynı repo + PAT + **aynı Kasa Parolası** gir → `Şimdi Eşitle`.
- **Uyarı:** Parolan hiçbir sunucuya gitmez. Unutursan `vault/state.enc` kurtarılamaz!
