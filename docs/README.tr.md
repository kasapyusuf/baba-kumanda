# Baba Kumanda

Eski Philips televizyonları aynı Wi-Fi ağına bağlı Android telefondan kontrol et. Kızılötesi verici, hesap veya sürekli açık bilgisayar gerekmez.

[İmzalı beta sürümünü indir](https://github.com/kasapyusuf/baba-kumanda/releases) · [English](../README.md) · [简体中文](README.zh-CN.md) · [Gizlilik](PRIVACY.md)

<p><img src="screens/remote-tr.png" width="32%" alt="Türkçe kumanda ve hızlı erişim"> <img src="screens/channels.png" width="32%" alt="Kanal arama ve iki sütunlu liste"></p>

*Örnek kanallarla arayüz önizlemesi. Telefon gerçek kanal listesini TV’den okur.*

## Kurulum

1. Android 8 veya üzeri bir telefonda Android System WebView’i güncelle. GitHub sürüm sayfasından APK dosyasını indir.
2. Televizyon açıkken iki cihazı da güvendiğin aynı Wi-Fi ağına bağla. VPN veya misafir ağı bağlantıya engel olabilir.
3. Dil menüsünden **Türkçe** seç. **TV ara** düğmesine dokun. TV’deki adresi kontrol edip eşleşen cihazı seç. Liste boşsa cihazın yerel IPv4 adresini elle yaz. Philips 6309 serisinde adresi **Kurulum → Ağ ayarları → Ağ ayarlarını görüntüle** bölümünde bulabilirsin.
4. Ses düğmesini dene. **Kanallar** bölümünden istasyon ara, yıldızla veya hızlı erişimde basılı tutup sürükleyerek sırayı değiştir. TV’nin kanal sırası değişmez. Bağlantı simgesinden dili ve TV’yi değiştirebilirsin.

### Kaynak koddan derlenen sürümde klavye kullanımı

**Tab** ile bölüm çubuğuna geçin. **Sol** ve **Sağ** ok tuşları odağı taşır. **Home** ilk, **End** son bölüme gider. Odaktaki bölümü açmak için **Enter** veya **Boşluk** tuşuna basın. Yalnızca odağı taşımak devam eden aktarımı durdurmaz. **Sayılar** bölümünde kanal numarasını yazıp **Enter** tuşuna basın. **Esc** açık pencereyi kapatır ve odağı pencereyi açan düğmeye döndürür.

## Uyumluluk

- Bu sürüm, 1925 numaralı bağlantı noktasında JointSPACE v1 sunan Philips TV’ler için hazırlanmıştır. PIN ve HTTPS ile eşleşen modeller desteklenmez.
- TV, radyo ve favoriler seçili kaynağa bağlıdır. Yanlış yayın açılırsa TV’de **LIST → Tümü** seç. Güç tuşu onayla beklemeye alır. Wi-Fi üzerinden açma işlevi yoktur.
- YouTube için uyumlu DIAL hizmeti gerekir. JPEG veya MP4 bağlantıları için medya oynatmayı aç. Web bağlantısı gönderirken uygulamayı açık tutup **Gönder** bölümündeki telefon adresini iki dakika içinde TV tarayıcısında aç. Hedefi kontrol ederek TV’den onayla.
- İlk kişisel sürüm Philips 47PFK6309/12 üzerinde kullanıldı. Bu açık beta yazılım ve arayüz testlerinden geçti. Fiziksel cihaz doğrulaması henüz yapılmadı.

**Güvenlik** — Eski TV protokolü yerel ağda şifresiz HTTP kullanır. Cihaz kimliğini doğrulayamaz. Modemde port açma, özel veya oturum bilgisi içeren bağlantılar gönderme. Güncellemeler GitHub sürüm sayfasında yayımlanır.

[Kaynak koddan derleme](../CONTRIBUTING.md) · [Güvenlik bildirimi](../SECURITY.md) · [MIT lisansı](../LICENSE)
