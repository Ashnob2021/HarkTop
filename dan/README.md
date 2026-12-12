# DAN

رابط گرافیکی و VPN سیستمی اندروید (فقط arm64-v8a، اندروید ۱۰ به بالا) دور هسته‌ی رسمی
**Aether v2.5.0** از CluvexStudio ـ powered by the Aether core by CluvexStudio.
DAN محصول رسمی آن پروژه نیست؛ نام و لوگوی آن پروژه طبق TRADEMARK.md آن در برندینگ DAN استفاده نمی‌شود.

## چطور کار می‌کند
1. **کیل‌سوییچ:** با زدن «اتصال» اول TUN ساخته می‌شود (مسیرهای `0.0.0.0/0` و `::/0`) و هیچ چیزی به آن وصل نیست؛
   یعنی همه‌ی برنامه‌ها از همان لحظه اینترنت بیرون از تونل ندارند. خود DAN با `addDisallowedApplication` بیرون از VPN است،
   و هسته و Psiphon پروسه‌های فرزند DAN با همان uid هستند، پس سوکت‌هایشان از شبکه‌ی واقعی می‌رود و به TUN برنمی‌گردد
   (در حالت «مسدود کردن اتصال‌های بدون VPN» هم اندروید خود برنامه‌ی VPN را مستثنا می‌کند).
2. `libaether.so` (همان باینری `aether` از تاربال رسمی) از `nativeLibraryDir` به‌صورت پروسه‌ی فرزند و با محیط تمیز
   (بدون هیچ `AETHER_*`/`RUST_LOG`/`SSL_CERT_*` ارث‌رسیده) اجرا می‌شود؛ SOCKS5 روی یک آدرس تصادفی `127.x.y.z` و پورت تصادفی
   در هر اجرا (`--bind`)، هویت WARP در `filesDir/core/dan*.toml` (`--config`) و Psiphon از طریق `--native-lib-dir`.
3. تا وقتی یک درخواست واقعی HTTPS به `https://www.cloudflare.com/cdn-cgi/trace` از طریق همان SOCKS
   (با نام‌یابی در سمت خروجی و بررسی گواهی) موفق نشود **و** پاسخ `warp=on` یا `warp=plus` نباشد، «وصل» نشان داده نمی‌شود.
   (برای «فقط Psiphon» و Zero Trust این شرط warp برداشته می‌شود.)
4. بعد [hev-socks5-tunnel](https://github.com/heiher/hev-socks5-tunnel) به همان TUN وصل می‌شود (TCP و UDP).
   هر دقیقه همان تست تکرار می‌شود؛ اگر دو بار پشت سر هم جواب ندهد، وضعیت «در حال اتصال دوباره» است (ترافیک داخل تونل می‌ماند).
5. اگر هسته بسته شود، hev جدا می‌شود (دوباره مسدود)، و هسته با فاصله‌ی ۲، ۴، ۸، ۱۵، ۳۰، ۶۰ ثانیه دوباره اجرا می‌شود.
   بعد از ۶ تلاش ناموفق پشت سر هم، DAN دست نگه می‌دارد ولی TUN را نمی‌بندد (وضعیت «مسدود») تا کاربر «قطع اتصال» بزند.
   TUN فقط با «قطع اتصال»، لغو مجوز VPN از طرف سیستم، یا خطای تنظیمات پیش از ساخته شدن TUN بسته می‌شود.
6. برای پوشش بعد از ری‌استارت یا بسته شدن اپ، دکمه‌ی «باز کردن تنظیمات VPN» در اپ هست: «VPN همیشه روشن» و
   «مسدود کردن اتصال‌های بدون VPN» را برای DAN روشن کنید.

Tor همراه این اپ نیست (`pt/lyrebird` بسته‌بندی نمی‌شود و فلگ‌های `--tor*` پذیرفته نمی‌شوند).

## امنیت
- **بررسی گواهی گیت‌وی** (پیش‌فرض روشن): `--tls-verify`؛ کلید گیت‌وی MASQUE با کلیدهای پین‌شده‌ی هسته و API ثبت WARP و
  DoH با گواهی‌های سیستم بررسی می‌شوند. DAN فقط ریشه‌های `system:` از `AndroidCAStore` را در `noBackupFilesDir/cacerts.pem`
  می‌نویسد و با `SSL_CERT_FILE` به هسته می‌دهد (CA نصب‌شده توسط کاربر حساب نمی‌شود). اگر اتصال با آن شکست بخورد، متن خطا
  می‌گوید این گزینه را خاموش کنید.
- **محدودیت هسته‌ی v2.5.0:** پراکسی SOCKS روی `--bind` احراز هویت ندارد و هسته گزینه‌ای برای آن ندارد. آدرس و پورت تصادفی
  `127.x.y.z` فقط پیدا کردنش را سخت‌تر می‌کند؛ برنامه‌ای روی همین گوشی که آن را پیدا کند می‌تواند از آن رد شود و، اگر قانون
  «مستقیم» تنظیم شده باشد، IP واقعی را ببیند. Psiphon کمکی `--handshake-via` هم روی `127.0.0.1` با پورت تصادفی و بدون رمز است
  و آدرسش در v2.5.0 قابل تنظیم نیست. هر دو باید در هسته (upstream) درست شوند.
- فهرست فلگ‌های اضافه و آدرس پراکسی Psiphon/HTTP خودتان با کلید Android Keystore (AES-GCM) رمز شده ذخیره می‌شوند.
  مقادیر `--access-*`، `--team`، `--organization`، `--upstream` و نام کاربری/رمز داخل URLها در لاگ پوشانده می‌شوند.
- `--http-proxy`، `--psiphon-bind` و `--psiphon-http` فقط با آدرس loopback پذیرفته می‌شوند.
- دکمه‌ی «کپی» لاگ را بدون شناسه‌ی دستگاه، UUIDها، ایمیل، IPها (به‌جز رنج‌های عمومی گیت‌وی Cloudflare و 1.1.1.1) و توکن‌ها
  کپی می‌کند و کلیپ‌بورد را «حساس» علامت می‌زند. لاگ فقط در حافظه است.
- `dataExtractionRules` و `fullBackupContent` همه چیز را از پشتیبان ابری و انتقال به گوشی جدید مستثنا می‌کنند.

## فلگ‌ها
| در اپ | فلگ هسته |
|---|---|
| MASQUE · HTTP/3 | `--masque --h3` |
| MASQUE · HTTP/2 (+ فرگمنت) | `--masque --h2` (`--fragment`) |
| gool + کشور NAT64 | `--gool` (`--nat64 NL\|GB\|FI\|US\|off`، خودکار = بدون فلگ) |
| mim | `--mim` |
| WireGuard | `--wg` |
| نوع اسکن | `--scan turbo\|balanced\|thorough\|verified\|ironclad` |
| دست‌دادن از خارج (فقط HTTP/3، پیش‌فرض آلمان) | `--handshake-via DE\|NL\|FR\|GB\|AT\|SE\|FI\|US\|CA` یا `socks5://…`/`http://…` |
| SNI | `--masque-sni <names>` |
| مبهم‌سازی | `--noize off\|light\|firewall\|balanced\|gfw\|aggressive` (پیش‌فرض = بدون فلگ) |
| اتصال سریع | `--quick-reconnect` / `--no-quick-reconnect` |
| بررسی گواهی گیت‌وی (پیش‌فرض روشن) | `--tls-verify` |
| کشور خروجی مجاز | `--exit-loc '!IR'\|DE\|…\|<لیست>` (خودکار = بدون فلگ؛ هسته خودش کشور دست‌دادن را می‌گیرد) |
| Psiphon به‌عنوان مسیر | `--psiphon-reverse` یا `--psiphon-only`؛ `--psiphon-mode cdn` |
| مسیریابی | `--routes <noBackupFilesDir/routes.conf>` با بخش‌های `[block]` و `[direct]`: `ir`، چند سایت ایرانی، رنج IP ایران (RIPE)، `private`، فهرست‌های خود کاربر |
| بازکننده‌ی HTTP/3 | `--opener stun\|quic-v2\|off` (auto = بدون فلگ) |
| گیت‌وی ثابت | `--peer ip:port` (برای mim: `--mim-outer`) |
| مهلت‌ها | `--startup-secs`، `--validate-secs` |
| ECH | `--ech auto --ech-dns https://1.1.1.1/dns-query` |
| همیشه | `--config`، `--native-lib-dir`، `--bind 127.x.y.z:<port>`، `-4` |
| فلگ‌های اضافه | هر گزینه‌ای که در `parse_args` نسخه‌ی v2.5.0 وجود دارد، جز `--bind`/`--config`/`--*-config`/`--routes`/`--native-lib-dir`/`--psiphon-bin`/`--register`/help/version/Tor |

فهرست رنج‌های IP ایران (`src/main/assets/routes/ir-ip.txt`) از آمار delegated مرکز RIPE NCC (کد کشور IR، وضعیت allocated/assigned)
ساخته و تجمیع شده است. کشور ثبت با محل واقعی یکی نیست؛ این فهرست فقط وقتی استفاده می‌شود که کاربر آن گزینه را روشن کند.

## بیلد
`dan/fetch-core.sh` تاربال `aether-android-arm64.tar.gz` را دانلود و با `.sha256` منتشرشده و هش پین‌شده تطبیق می‌دهد،
`aether` و `pt/psiphon-tunnel-core` را به `libs/jniLibs/arm64-v8a/libaether.so` و `libpsiphon.so` تبدیل می‌کند و
AAR رسمی hev-socks5-tunnel نسخه‌ی 2.21.0 را با هش پین‌شده می‌گیرد. هیچ‌کدام کامیت نمی‌شوند. CI همین را اجرا و `DAN.apk` (فلیور `lite`) را منتشر می‌کند.

## نسخه‌ی منتشرشده (از 1.3)
از نسخه‌ی 1.3، `DAN.apk` همان فلیور `lite` با شناسه‌ی خود DAN (`com.hark.dan`) است و روی DAN قبلی نصب می‌شود.
فلیور `full` (جلسه‌ی 1.2 با کیل‌سوییچ، بررسی‌ها و اجرای دوباره) در کد مانده ولی منتشر نمی‌شود.
فلیور `lite` فقط کار خود Aether را انجام می‌دهد:
هسته اجرا می‌شود، یک بار trace از طریق SOCKS گرفته می‌شود، بعد TUN باز و hev وصل می‌شود. کیل‌سوییچ، بررسی دوره‌ای خروجی،
بررسی warp، و اجرای دوباره‌ی خودکار هسته ندارد؛ اگر هسته بسته شود TUN هم بسته می‌شود و ترافیک مستقیم می‌رود.

## مجوز
DAN تحت AGPL-3.0 است ([LICENSE](LICENSE)). مجوزها و اطلاعیه‌های شخص ثالث (هسته، psiphon-tunnel-core با GPL-3.0،
hev-socks5-tunnel و وابستگی‌هایش با MIT/BSD، و فونت Vazirmatn و طرح حروف DAN از Montserrat، هر دو با SIL OFL 1.1) در `src/main/assets/licenses/` و داخل APK هستند.
کد منبع هسته: https://github.com/CluvexStudio/Aether/tree/v2.5.0
