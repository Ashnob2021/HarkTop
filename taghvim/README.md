# تقویم

تقویم شمسی اندروید (اندروید ۹ به بالا) با همهٔ مناسبت‌ها و تعطیلات رسمی ایران، با طراحی نئومورفیک روشن.

- نمای ماه و هفته با کشیدن به چپ و راست، تاریخ قمری و میلادی زیر هر روز، تعطیلات و جمعه‌ها نارنجی.
- جزئیات روز: مناسبت‌ها، یادداشت شخصی با یادآوری شب قبل، فاصله تا امروز و روز چندم سال.
- اعلان شب قبل از هر تعطیل رسمی (ساعت قابل انتخاب ۱۸ تا ۲۲).
- جشن‌های ایران باستان و روزهای جهانی، اختیاری از تنظیمات.
- دو ویجت: «امروز و مناسبت‌ها» (۴×۲) و «تقویم ماه» (۳×۳).

## داده و مجوزها
- مناسبت‌ها: [persian-calendar/events](https://github.com/persian-calendar/events) (CC0)، برگرفته از تقویم رسمی ۱۴۰۵ مرکز تقویم مؤسسهٔ ژئوفیزیک دانشگاه تهران.
- تبدیل تاریخ: کد [persian-calendar/calendar](https://github.com/persian-calendar/calendar) (GPL-2.0-or-later) در `src/main/java/io/github/persiancalendar`؛ تاریخ قمری تا پایان ۱۴۰۵ مطابق تقویم رسمی و بعد از آن محاسبه‌ای است. به همین دلیل این ماژول تحت GPL-2.0-or-later است (`LICENSE`).
- قلم: Vazirmatn (OFL).

## ساخت
`gradle :taghvim:testDebugUnitTest :taghvim:assembleRelease`
پیش‌نمایش صفحه‌ها (Robolectric): `gradle :taghvim:testDebugUnitTest --tests '*Previews' -Ptq.previews=/abs/dir`
