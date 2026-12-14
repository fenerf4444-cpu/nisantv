# 📺 Atlas IPTV (v2.0) — Profesyonel Android TV IPTV Uygulaması

Atlas IPTV, tamamen kamuya açık ve telif hakkı taşımayan IPTV/XMLTV yayın listelerini oynatmak üzere tasarlanmış, kumanda dostu (10ft UI), gelişmiş bir **Android TV & Android Box** canlı yayın oynatıcı uygulamasıdır.

Bu uygulama, geleneksel uydu alıcı (satellite receiver) konforunu akıllı TV platformlarına taşıyarak; anında kanal değiştirme, zapping, ebeveyn kilidi, favori yönetimi ve elektronik program rehberi (EPG) eşleştirmelerini destekler.

---

## ✨ Öne Çıkan Özellikler

1. **Çoklu Kaynak & Kesintisiz Bağlantı (Failover M3U)**
   - Birincil kanal kaynağı başarısız olduğunda sistem otomatik olarak ikincil yedek listelere bağlanır. Hiçbir zaman yayınsız kalmazsınız.
2. **XMLTV EPG (Elektronik Program Rehberi) Entegrasyonu**
   - IPTV-org rehber verileri arka planda indirilir ve kanalların id (`tvg-id`) bilgileriyle eşleştirilir.
   - Her kanalda o esnada yayınlanan program, kalan süre ve ilerleme barı dinamik olarak gösterilir.
3. **⭐ Gelişmiş Favoriler Sistemi**
   - Kanal kartı üzerinde d-pad **tamam (OK) tuşuna uzun basarak** kanalları favorilerinize ekleyin veya kaldırın. Favori kanallar listenin en üstünde yer alır.
4. **▶️ Son İzlenen Kanalı Hatırlama**
   - Uygulama her açıldığında kaldığı yeri hatırlar, en son izlediğiniz kanal üzerinde otomatik olarak yayını başlatır.
5. **🔒 Ebeveyn Kilidi (Parental Lock - PIN)**
   - SHA-256 algoritmasıyla şifrelenmiş 4 haneli PIN kodu koruması.
   - Grup adında `adult`, `+18`, `xxx` veya `yetişkin` geçen tüm kanallar ve kategoriler PIN doğrulanana kadar tamamen şunlardan gizlenir.
6. **⚡ Kumanda ile Hızlı Zapping & Sayısal Tuş Takımı**
   - TV kumandanızın d-pad yukarı/aşağı tuşları ile kanallar arasında hızlıca gezinebilirsiniz.
   - **0-9 sayısal tuşları** kullanarak doğrudan kanal numarasını girip geçiş yapabilirsiniz (örn. 101 -> Spor kanalı). 2 saniyelik gecikmeli onay sayacı ile zapping deneyimi.
   - Kanal değişimlerinde alt tarafta 4 saniye süresince kalan canlı EPG Bilgi Segmenti belirir.
7. **🛠️ Otomatik Link Sağlık Taraması (WorkManager)**
   - Arka planda günde bir kez tüm akış bağlantılarına hızlı `HEAD` ve `GET` talepleri gönderilir. Çalışmayan veya çökmüş akışlar tespit edilip ana ekranda akıllıca filtrelenebilir.
8. **🌾 Veri Tasarrufu Modu (Data Saver)**
   - Ayarlar menüsünden aktif edildiğinde ExoPlayer üzerinde maksimum video bit hızı 1.5 Mbps (`1_500_000 bps`) olarak sınırlandırılır, donmalar azaltılır.
9. **🌐 Çoklu Ses Bandı Seçimi**
   - Yayın esnasında OK tuşuna uzun basarak akışta sunulan farklı dillerdeki ses bantları arasında kumandayla kolayca geçiş yapabilirsiniz.
10. **🎨 10ft TV UI Tasarımı**
    - Material Design 3 temelli, 3 metre mesafeden kolayca okunabilen yüksek kontrastlı karanlık kozmik tema.
    - D-pad odağına göre odaklanan kartlarda **%10 büyüme (1.1x zoom, 150ms)** yumuşak görsel efektleri.

---

## 🏗️ Mimari Yapı (Dosya Yapısı & Teknolojiler)

```
app/src/main/java/com/example/
├── MainActivity.kt                 # State tabanlı ekran yönlendiricisi (Browse, Settings, Player)
├── data/
│   ├── Channel.kt                  # Room Kanal Veri Sınıfı (Favorites, Channel Numbers, Health flags)
│   ├── EpgProgram.kt               # Room XMLTV Yayın Akışı Bilgileri Tablosu
│   ├── ChannelDao.kt               # Kanal SQL Sorguları arayüzü
│   ├── EpgDao.kt                   # EPG Yayın Akışı SQL arayüzü
│   ├── AppDatabase.kt              # Room Veritabanı Sınıfı
│   ├── M3uParser.kt                # IPTV M3U Listesi Regex/Satır işlemcisi ve kanal sıralama algoritması
│   ├── EpgParser.kt                # XmlPullParser temelli hızlı XMLTV program akış işlemcisi
│   ├── PlaylistSourceManager.kt    # Çoklu M3U ve EPG web yükleyicisi (Failover OkHttp)
│   ├── StreamHealthChecker.kt      # WorkManager arka plan işçisi (Link sağlık tarayıcısı)
│   ├── SettingsManager.kt          # Preference DataStore anahtarları (Son izlenen, data saver, şifre)
│   └── ChannelRepository.kt        # MVVM Repository Sınıfı (Veri koordinatörü)
├── ui/
│   ├── MainViewModel.kt            # Kanal / Zapping / Şifre kontrol MVVM ViewModel yapısı
│   ├── BrowseView.kt               # Yatay satırlı ana kanal listeleme görünümü
│   ├── SettingsView.kt             # Ayarlar, kanal tara, PIN oluşturma kontrol paneli
│   ├── IPTVPlayerView.kt           # ExoPlayer video katmanı, sayıcı HUD, ses bandı seçici popup
│   ├── ParentalPinDialog.kt        # Sanal TV d-pad klavyesi içeren şifre doğrulama ve kurulum dialogu
│   └── ChannelCard.kt              # 1.1x odaklama animasyonlu ve o anki yayın ilerleme barı içeren kanal kartı
└── utils/
    ├── LetterAvatar.kt             # Logosu olmayan kanallar için harf kısaltmalı dairesel renkli görsel
    └── PinHasher.kt                # SHA-256 veri hashing kriptolama yardımcısı
```

### Kullanılan Kütüphaneler ve Standartlar:
- **Kotlin & Jetpack Compose**: Tamamen modern bildirimsel arayüz (UI declaratives).
- **androidx.media3 (ExoPlayer & HLS)**: Gelişmiş donanım hızlandırmalı IPTV akış oynatıcısı.
- **Room Database**: Offline cache ve kalıcı kanal/EPG veritabanı.
- **WorkManager**: Batarya dostu, günde 1 kez tetiklenen sistem seviyesi arka plan tarama işi.
- **DataStore Preferences**: Güvenli, şifreli ve asenkron anahtar-değer ayarlar depolayıcısı.
- **Coil**: Kanalların logolarını asenkron ve belleği optimize ederek çeken görsel kütüphanesi.

---

## 🚀 Derleme ve Android Box / TV Sideloading

Uygulamayı yerelinizde derlemek ve fiziksel TV Box (X96, Mi Box, Next vb.) veya Android TV sisteminize yüklemek için aşağıdaki adımları takip edebilirsiniz:

### 1. Yerel Derleme (Gradle)
Proje dizininin kök klasöründen terminal yardımıyla `release` veya `debug` paketini derleyebilirsiniz:

```bash
# Debug APK Üretimi (Tavsiye Edilen)
gradle assembleDebug
```
Derleme tamamlandığında üretilen APK dosyası şu konumda yer alır:
`app/build/outputs/apk/debug/app-debug.apk`

---

### 2. Android TV / Box Üzerine Yükleme (Sideload - ADB)

IPTV uygulamanızı TV ünitesine ethernet veya kablosuz ağ üzerinden yüklemek için terminalde **ADB (Android Debug Bridge)** aracını kullanabilirsiniz:

#### A. Cihazınızda Geliştirici Seçeneklerini Açın
1. TV / Box cihazınızın **Ayarlar -> Cihaz Tercihleri -> Hakkında** kısmına gidin.
2. **Yapım Numarası (Build Number)** seçeneği üzerine kumandayla arka arkaya 7 kez tıklayarak geliştirici seçeneğini açın.
3. Bir önceki menüde beliren **Geliştirici Seçenekleri**'ne girip **USB Hata Ayıklama** ve **Ağ Üzerinden Hata Ayıklama** kutularını aktif edin.

#### B. TV IP Adresini Öğrenin
TV'nizin **Ayarlar -> Ağ ve İnternet** menüsünden bağlı olduğunuz Wi-Fi veya Ethernet detaylarına bakarak ağdaki lokal IP adresini (örn: `192.168.1.150`) not edin.

#### C. ADB ile Bağlanın ve APK'yı Sideload Edin
Terminalinizi açın ve aşağıdaki komutları uygulayın:

```bash
# 1. TV Box'a lokal ağ üzerinden bağlanın
adb connect 192.168.1.150:5555

# 2. Bağlantı durumunu kontrol edin (TV listelenmelidir)
adb devices

# 3. Derlediğiniz APK'yı box'a uzaktan yükleyin
adb install app/build/outputs/apk/debug/app-debug.apk

# 4. Yükleme tamamlandığında cihaz bağlantısını koparın
adb disconnect
```

Yükleme başarılı olduğunda, **Atlas IPTV** TV launcher ana ekranınızda (veya uygulamalar listenizde) belirecektir. TV kumandanızı elinize alıp Canlı TV keyfinin tadını çıkarabilirsiniz!

---

## 📜 Yasal Uyarı (Disclaimer)

*Bu uygulama hiçbir televizyon akışını ve kanal bağlantılarını kendi sunucularında barındırmaz. Uygulamadaki tüm IPTV ve EPG verileri, kamuya açık ve açık kaynaklı [iptv-org/iptv](https://github.com/iptv-org/iptv) ve [iptv-org/epg](https://github.com/iptv-org/epg) depolarından dinamik olarak talep edilir. Uygulama sadece bu kamuya açık adresleri oynatmakla yükümlü bir arayüz oynatıcısıdır.*
