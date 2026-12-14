# Nisan TV — Google Play yayın rehberi

Bu belge uygulamayı Google Play'e (telefon + Android TV) yüklemeden önce yapılması gerekenleri özetler.

## 1. Teknik durum (bu sürümde yapılanlar)

| Konu | Durum |
|---|---|
| Hedef SDK | `targetSdk = 36` (Android 16). Google Play, 31 Ağustos 2026'dan beri yeni uygulama ve güncellemelerde API 36 istiyor. |
| Sürüm | `versionCode = 2`, `versionName = 1.1.0`. Her yüklemede `versionCode` bir artırılmalı. |
| R8 küçültme | Release derlemede `isMinifyEnabled = true` ve `isShrinkResources = true`. APK küçülür, açılış hızlanır. |
| Android TV | `LEANBACK_LAUNCHER`, `android:banner` (320×180), dokunmatik ekran zorunlu değil, PiP isteğe bağlı. |
| İkon | Uyarlanabilir (adaptive) ikon + Android 13 tematik (monochrome) ikon + eski cihazlar için PNG. |
| Ağ güvenliği | Varsayılan olarak yalnızca HTTPS; düz HTTP sadece birkaç izinli alan adında. |
| CI | `.github/workflows/android.yml` her push'ta debug APK, release APK ve AAB üretir, birim testlerini çalıştırır. Çıktılar GitHub Actions sayfasında "nisantv-builds" artefaktı olarak indirilebilir. |

## 2. İmzalama (upload key)

1. Bir kez upload anahtarı oluşturun (bu dosyayı **asla** repoya koymayın):
   ```bash
   keytool -genkeypair -v -keystore nisan-upload.jks -alias upload -keyalg RSA -keysize 4096 -validity 10000
   ```
2. Proje köküne `keystore.properties` oluşturun (git tarafından yok sayılır):
   ```properties
   storeFile=/tam/yol/nisan-upload.jks
   storePassword=...
   keyAlias=upload
   keyPassword=...
   ```
   Alternatif: `KEYSTORE_PATH`, `STORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD` ortam değişkenleri.
3. `./gradlew bundleRelease` → `app/build/outputs/bundle/release/app-release.aab`.
4. Play Console'da **Play App Signing**'i açık bırakın; Google son imzayı kendisi atar.

Anahtar yoksa derleme yine çalışır ama release çıktısı imzasız olur (Play'e yüklenemez).

## 3. Paket adı (önemli, geri alınamaz)

Şu anki `applicationId`: `com.aistudio.atlasitv.klnxpa`. Play'e ilk yüklemeden sonra paket adı **bir daha değiştirilemez**.
Uygulama henüz yayınlanmadıysa daha temiz bir ad (ör. `tv.nisan.app`) seçmek için şimdi doğru zaman.
Not: Paket adını değiştirmek, cihazdaki mevcut kurulumla ayrı bir uygulama olarak yüklenmesine neden olur (favoriler/ayarlar taşınmaz).

## 4. Play Console içerik ve politika kontrol listesi

- **Gizlilik politikası URL'si** (zorunlu). Uygulama hesap açmıyor, kişisel veri toplamıyor; izlenen kanal geçmişi ve ayarlar sadece cihazda (Room/DataStore) tutuluyor. Bunu açıkça yazan bir sayfa yayınlayın.
- **Veri güvenliği formu**: "Veri toplanmıyor / paylaşılmıyor" (cihaz dışına veri gönderilmiyor). Akış sağlık kontrolleri yalnızca yayın sunucularına istek atar.
- **Telif / içerik politikası** — IPTV uygulamaları için en sık red sebebi budur:
  - Sadece kamuya açık, yayıncının kendi resmî sitesinde/yayınında ücretsiz sunduğu akışları kullanın.
  - Ücretli/şifreli kanalları (beIN, S Sport, Tivibu Spor vb.) içeren listeleri varsayılan olarak **eklemeyin**.
  - Mağaza açıklamasında ve ekran görüntülerinde kanal logolarını/marka adlarını "resmî ortaklık" izlenimi verecek şekilde kullanmayın.
  - Kullanıcının kendi M3U listesini eklediği özellik varsa, açıklamada "uygulama içerik sağlamaz, kullanıcı kendi yasal listesini ekler" ifadesini kullanın.
- **Yetişkin içerik**: Ebeveyn kilidi var; yine de içerik derecelendirme anketinde doğru yanıt verin. Mümkünse yetişkin grupları Play sürümünden tamamen çıkarın.
- **Hedef kitle**: 13 yaş altını hedef kitle olarak seçmeyin (Aileler politikası ek yükümlülük getirir).
- **Android TV kalite yönergeleri**: TV için ayrı ekran görüntüleri (1920×1080) ve TV banner'ı (aşağıda) yükleyin; "Android TV" form faktörünü Play Console > Gelişmiş ayarlar > Form faktörleri'nden ekleyin.

## 5. Mağaza görselleri (repo içinde hazır)

`docs/store/` klasöründe:
- `play_icon_512.png` — Play Store uygulama ikonu (512×512)
- `feature_graphic_1024x500.png` — Öne çıkan grafik
- `tv_banner_1280x720.png` — Android TV banner'ı (Play Console)
- `logo_foreground.svg` — logonun vektör kaynağı

## 6. Yayın öncesi test

1. `./gradlew assembleRelease` ile R8'li sürümü bir TV kutusunda ve bir telefonda deneyin (R8 sadece release'te açık).
2. Play Console > Test > **Dahili test** kanalına yükleyin; "Ön lansman raporu" çökme ve erişilebilirlik sorunlarını gösterir.
3. Android TV'de sadece kumanda ile: açılış → kategori → Yabancı Kanallar → ülke → tür → kanal → tam ekran → geri tuşu akışını deneyin.
