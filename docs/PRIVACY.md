# Privacy · Gizlilik · 隐私

## English

Baba Kumanda has no account, ads, analytics or developer-operated back end. It keeps the selected TV address, language, phone favorites and shortcut preferences in app storage. The app opts out of Android backup. Use **Forget TV** for the current selection or clear the app’s storage to remove all local preferences.

When you tap Find TVs, the app sends two local discovery requests and waits up to three seconds for candidates. You decide which address to connect to. Commands and TV data use unencrypted local HTTP. Device verification checks compatibility, not ownership. Use trusted Wi-Fi only.

Android sharing pre-fills a link for review. Sending a URL can cause DNS lookups and the TV may contact the destination, follow redirects and retain browser history. Web links use a temporary phone-side page for the selected TV. It expires after two minutes of inactivity and stops when the activity stops. Direct media links are sent to the TV renderer. Avoid private URLs or links containing credentials.

**Starting with beta 3.** The app explicitly excludes its files from cloud backup and Android device transfers. It rejects common password, API key, session token and signature fields in shared URLs before looking up the destination. This filter cannot identify every private link. Review the full address before sending. These changes are not in the signed beta 2 APK.

## Türkçe

Hesap, reklam, analiz servisi ve geliştiriciye ait bir sunucu yoktur. TV adresi, dil, telefondaki favoriler ve kısayol tercihleri uygulamada tutulur. Uygulama, Android yedeklemesini devre dışı bırakır. Seçili TV için **TV’yi unut** seçeneğini kullanabilir veya tüm tercihleri kaldırmak için Android’den uygulama verilerini silebilirsin.

TV aramasını sen başlatırsın. Uygulama yerel ağda iki keşif isteği gönderir ve üç saniyeye kadar yanıt bekler. Bağlanılacak adresi sen seçersin. TV ile iletişim şifresiz HTTP kullanır. Uyumluluk denetimi cihazın kimliğini kanıtlamaz. Yalnızca güvendiğin Wi-Fi ağında kullan.

Paylaşılan bağlantı önce ekranda gösterilir. Gönderince alan adı sorgulanabilir. TV siteyi açabilir, yönlendirmeleri izleyebilir ve geçmişe kaydedebilir. Web bağlantıları için telefon, seçilen TV’ye iki dakika süreli geçici bir sayfa sunar. Uygulama durduğunda sayfa kapanır. Medya bağlantıları TV oynatıcısına iletilir. Gizli bilgiler içeren bağlantılar gönderme.

**Beta 3 ve sonrası.** Uygulama, dosyalarını bulut yedeklemesinden ve Android cihazlar arası aktarımdan ayrıca hariç tutar. Paylaşım adresinde bilinen parola, API anahtarı, oturum belirteci ve imza alanları varsa alan adını sorgulamadan gönderimi durdurur. Filtre her özel bağlantıyı tanıyamaz. Göndermeden önce adresin tamamını kontrol edin. Bu değişiklikler imzalı Beta 2 APK’sında yer almıyor.

## 简体中文

无需账号，无广告和使用情况分析，也没有开发者运营的后台服务。应用在本机保存所选电视的地址、语言、收藏和快捷频道设置。已禁用 Android 备份。选择“忘记此电视”可移除当前电视。清除应用数据可删除所有本地设置。

点击“搜索电视”后，应用在局域网内发送两条发现请求，最多等候三秒。由你选择要连接的电视。电视控制使用未加密的 HTTP，兼容性检查无法验证设备身份。请仅在可信的 Wi-Fi 网络上使用。

分享链接后需要确认发送。发送时可能进行 DNS 查询，电视可能访问目标网站、跟随重定向并保留浏览记录。发送网页时，手机仅向所选电视提供临时页面，两分钟后到期，应用停止时关闭。媒体链接会直接发送到电视播放器。请勿发送含有私人信息或凭据的链接。

**从 Beta 3 开始。** 应用会明确排除云端备份和 Android 设备间传输，并在查询目标域名之前拒绝包含常见密码、API 密钥、会话令牌或签名字段的链接。过滤器无法识别所有私人链接，请在发送前检查完整网址。已签名的 Beta 2 APK 不含上述更改。
