# IPTV SMART CHANNEL NETWORK V3 — Mimari ve Değişiklik Özeti

Bu doküman, **Nisan TV** (Android TV, Android Telefon ve Tablet) uygulamasına entegre edilen **IPTV Smart Channel Network V3** çok kaynaklı kanal keşfi, akıllı kimlik eşleştirme ve yayın sağlığı doğrulama mimarisini özetler.

---

## 1. Veri Kaynakları ve Öncelik Hiyerarşisi

1. **Ana Kaynak — IPTV Nexus (`https://github.com/dearbulut/iptv`)**
   - İlk kontrol: `api/v1/index.json` (`generated_at`, kanal sayıları ve uç noktalar)
   - Türkiye öncelikli dilim: `api/v1/by-country/tr.json` ve `playlists/country/tr.m3u`
   - Destekleyici uç noktalar: `channels.online.json`, `search.json`, `changes.json`, `regional.json`, `health.json`, `channels/{id}.json`, `epg/tr.xml.gz`, `playlists/best.m3u`, `playlists/online.m3u`, `playlists/index.m3u`
   - Tüm cihaz belleğini doldurmamak için küresel tam veritabanı yerine Türkiye dilimi, uzaktan `search.json` araması ve tekil `channels/{id}.json` detayı kullanılır.
2. **İkinci Kaynak — IPTV-ORG (`https://iptv-org.github.io/api/`)**
   - Mevcut entegrasyon korunarak `channels.json`, `streams.json`, `feeds.json`, `logos.json`, `guides.json`, `blocklist.json` ve `streams/tr.m3u` ile ek aday havuzu ve logo desteği sağlanır.

---

## 2. Akıllı Kimlik Eşleştirme ve NOW TV (Türkiye) Koruması

- **Feed Ayrımı:** `NOW.tr@SD` gibi ID'ler `M3uParser` içinde kanonik ID (`NOW.tr`) ve feed (`SD`) olarak ayrılır.
- **6 Aşamalı Eşleştirme (`ChannelIdentityEngine`):**
  1. Kanonik ID + aynı ülke/feed
  2. Normalize edilmiş ID (`id@feed` arındırılmış) + ülke
  3. Tam `tvg-id` eşleşmesi (ülke kontrollü)
  4. `alt_names` / takma ad eşleşmesi (ülke sınırlı)
  5. Kontrollü kanal adı + ülke eşleşmesi
  6. Çakışan genel isimlerde (`needsManualReview = true`) otomatik birleştirme yerine ayırma
- **NOW TV (Türkiye) Koruması:**
  - `NOW`, `NOW TV`, `NOW Türkiye`, `NOW (FOX Türkiye)`, `FOX Türkiye`, `FOX TV`, `NOW.tr`, `NOW.tr@SD`, `NOWTV.tr`, `Fox.tr` Türkiye kanonik `nowtv.tr` altında birleştirilir; ABD/İngiltere kaynaklı `NOW` kanallarıyla (`country != TR`) asla karıştırılmaz.
  - Aday URL (`https://uycyyuuzyh.turknet.ercdn.net/nphindgytw/nowtv/nowtv_720p.m3u8`) otomatik çalışıyor işaretlenmeden saklanır.
  - Doğrudan yayın açılmadığında kullanıcıya **"Resmî Web Sitesinde İzle"** (`https://www.nowtv.com.tr/canli-yayin`) güvenli `Intent.ACTION_VIEW` seçeneği sunulur. DRM veya HTTP 401/403 atlatılmaz.

---

## 3. Veritabanı Şeması ve Room Migrasyonu (`v6 -> v7`)

- `AppDatabase` sürümü **7**'ye yükseltildi ve yıkıcı olmayan `MIGRATION_6_7` tanımlandı.
- Kullanıcı favorileri (`favorites`), özel kanal numaraları, izleme geçmişi (`watch_history`) ve ayarları (`SettingsManager` DataStore) korunur.
- **Yeni / Güncellenen Alanlar ve Tablolar:**
  - `channels`: `streamStatus`, `officialWebUrl`, `sourceId`, `lastUpdated`, `verificationStatus`, `isNewDiscovery`
  - `stream_health`: `uptimeRatio`, `deviceCompatibilityScore`, `lastUpdated`, `sourceId`, `verificationStatus`
  - `stream_candidates`: `sourceId`, `lastUpdated`, `verificationStatus`, `bitrateBps`, `resolution`, `codec`
  - Yeni tablolar: `channel_sources`, `stream_playback_tests`, `source_sync_history`, `regional_availability`

---

## 4. Katalog–Yayın Ayrımı ve 7 Aşamalı Doğrulama

- Akışı boş (`streams: []`) veya geçici olarak erişilemeyen katalog kanalları silinmez; dürüst `ChannelStreamStatus` durumları ile gösterilir:
  - `WORKING`, `VERIFYING`, `TEMPORARILY_UNREACHABLE`, `REGIONAL_RESTRICTION`, `NO_STREAM`, `OFFICIAL_WEB_ALTERNATIVE`, `PERMANENTLY_UNAVAILABLE`
- **7 Aşamalı Doğrulama (`StreamHealthVerifier` + `StreamPlaybackTestEntity`):**
  1. `DNS_URL` — URL ve alan adı çözümlemesi
  2. `HTTP_REACHABLE` — HTTP durum kodu / 429 `Retry-After` / 403-451 bölgesel tespit
  3. `MANIFEST_VALID` — M3U8 / MPD manifest doğrulaması
  4. `MEDIA_PLAYLIST` — Varyant medya listesi doğrulaması
  5. `SEGMENT_BYTES` — Gerçek segment baytı kontrolü (HTML hata sayfası maskesi reddedilir)
  6. `CODEC_RES` — Çözünürlük, bitrate ve kodek tespiti
  7. `EXOPLAYER_RUNTIME` — Gerçek ExoPlayer oynatma telemetrisi geri bildirimi
- Test edilmemiş hiçbir yayın `isWorking = true` veya `WORKING` olarak işaretlenmez.
- Sahte EPG üretimi (`generateDynamicEpg`) tamamen kaldırıldı; XMLTV saat dilimi olmayan kayıtlar `Europe/Istanbul` olarak yorumlanır ve program yoksa kullanıcıya `"Yayın bilgisi yok"` gösterilir.

---

## 5. Arka Plan Senkronizasyonu ve Arayüz İyileştirmeleri

- **WorkManager (`StreamHealthChecker`):** Varsayılan **12 saat** (`6 / 12 / 24 saat` seçilebilir), `requiresBatteryNotLow = true`, Veri Tasarrufu modunda `NetworkType.UNMETERED`.
- **`DiagnosticsView` ("Veri Kaynakları ve Kanal Sağlığı"):** 9 göstergeli özet ızgarası, kaynak bazlı senkronizasyon geçmişi (`SourceSyncHistoryEntity`), 7 aşamalı test logları, bölgesel kısıtlama özeti ve şüpheli takma ad inceleme listesi eklendi.
- **`BrowseView` & `IPTVPlayerView` & `ClassicUyduChannelList`:** Dürüst durum rozetleri, `"Resmî Web Sitesinde İzle"` CTA düğmesi, `search.json` uzaktan kanal keşfi ve dürüst EPG/sinyal göstergeleri uygulandı.
