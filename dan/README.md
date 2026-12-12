# DAN

رابط گرافیکی و VPN سیستمی اندروید (فقط arm64-v8a، اندروید ۱۰ به بالا) دور هسته‌ی رسمی
**Aether v2.5.0** از CluvexStudio ـ powered by the Aether core by CluvexStudio.
DAN محصول رسمی آن پروژه نیست؛ نام و لوگوی آن پروژه طبق TRADEMARK.md آن در برندینگ DAN استفاده نمی‌شود.

## چطور کار می‌کند
1. `libaether.so` (همان باینری `aether` از تاربال رسمی) از `nativeLibraryDir` به‌صورت پروسه‌ی فرزند اجرا می‌شود؛
   SOCKS5 روی `127.0.0.1` و یک پورت تصادفی در هر جلسه (`--bind`)، هویت WARP در `filesDir/core/dan*.toml` (`--config`)
   و Psiphon از طریق `--native-lib-dir` (فایل `libpsiphon.so`) پیدا می‌شود. لاگ هسته زنده در صفحه نمایش داده می‌شود.
2. تا وقتی یک درخواست واقعی HTTPS به `https://www.cloudflare.com/cdn-cgi/trace` از طریق همان SOCKS
   (با نام‌یابی در سمت خروجی و بررسی گواهی) موفق نشود، «وصل» نشان داده نمی‌شود. IP، colo و کشور خروجی از همین پاسخ می‌آید.
3. بعد TUN ساخته می‌شود (خود DAN با `addDisallowedApplication` بیرون از VPN است، پس سوکت‌های هسته و Psiphon که با uid خود DAN
   اجرا می‌شوند دور نمی‌زنند) و با [hev-socks5-tunnel](https://github.com/heiher/hev-socks5-tunnel) به SOCKS وصل می‌شود (TCP و UDP).

Tor همراه این اپ نیست (`pt/lyrebird` بسته‌بندی نمی‌شود و فلگ‌های `--tor*` پذیرفته نمی‌شوند).

## فلگ‌ها
| در اپ | فلگ هسته |
|---|---|
| MASQUE · HTTP/3 | `--masque --h3` |
| MASQUE · HTTP/2 (+ فرگمنت) | `--masque --h2` (`--fragment`) |
| gool + کشور NAT64 | `--gool` (`--nat64 NL\|GB\|FI\|US\|off`، خودکار = بدون فلگ) |
| mim | `--mim` |
| WireGuard | `--wg` |
| نوع اسکن | `--scan turbo\|balanced\|thorough\|verified\|ironclad` |
| دست‌دادن از آلمان (فقط HTTP/3: h3، gool، mim) | `--handshake-via DE` |
| SNI | `--masque-sni <names>` |
| مبهم‌سازی | `--noize off\|light\|firewall\|balanced\|gfw\|aggressive` (پیش‌فرض = بدون فلگ) |
| اتصال سریع | `--quick-reconnect` / `--no-quick-reconnect` |
| همیشه | `--config`، `--native-lib-dir`، `--bind 127.0.0.1:<port>`، `-4` |
| فلگ‌های اضافه | هر گزینه‌ای که در `parse_args` نسخه‌ی v2.5.0 وجود دارد، جز `--bind`/`--config`/`--*-config`/`--native-lib-dir`/`--psiphon-bin`/`--register`/help/version/Tor |

## بیلد
`dan/fetch-core.sh` تاربال `aether-android-arm64.tar.gz` را دانلود و با `.sha256` منتشرشده و هش پین‌شده تطبیق می‌دهد،
`aether` و `pt/psiphon-tunnel-core` را به `libs/jniLibs/arm64-v8a/libaether.so` و `libpsiphon.so` تبدیل می‌کند و
AAR رسمی hev-socks5-tunnel نسخه‌ی 2.21.0 را با هش پین‌شده می‌گیرد. هیچ‌کدام کامیت نمی‌شوند. CI همین را اجرا و `DAN.apk` را منتشر می‌کند.

## مجوز
DAN تحت AGPL-3.0 است ([LICENSE](LICENSE)). مجوزها و اطلاعیه‌های شخص ثالث (هسته، psiphon-tunnel-core با GPL-3.0،
hev-socks5-tunnel و وابستگی‌هایش با MIT/BSD) در `src/main/assets/licenses/` و داخل APK هستند.
کد منبع هسته: https://github.com/CluvexStudio/Aether/tree/v2.5.0
