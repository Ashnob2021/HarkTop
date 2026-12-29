package com.hark.taghvim.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import com.hark.taghvim.data.fa
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

class SettingsState(
    val ancient: Boolean,
    val international: Boolean,
    val notification: Boolean = true,
    /** 0=light, 1=dark, 2=auto. */
    val theme: Int = 0,
)

@Composable
fun SettingsScreen(
    state: SettingsState,
    onAncient: (Boolean) -> Unit,
    onInternational: (Boolean) -> Unit,
    onNotification: (Boolean) -> Unit = {},
    onTheme: (Int) -> Unit = {},
    photoCount: Int = 0,
    onMonthPhotos: () -> Unit = {},
    occasionCount: Int = 0,
    onCustomOccasions: () -> Unit = {},
    onBack: () -> Unit,
) {
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState())) {
        Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 22.dp, top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            CircleButton("→", onClick = onBack)
            Spacer(Modifier.weight(1f))
            T("تنظیمات", 16.sp, FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            Spacer(Modifier.width(44.dp))
        }

        SectionLabel("مناسبت‌ها")
        Column(Modifier.padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SwitchRow("مناسبت‌های رسمی ایران", "همیشه نمایش داده می‌شود", true, enabled = false) {}
            SwitchRow("جشن‌های ایران باستان", "مثل سده، مهرگان و جشن‌های ماهانه", state.ancient, onChange = onAncient)
            SwitchRow("روزهای جهانی", "روزهای نام‌گذاری‌شده بین‌المللی", state.international, onChange = onInternational)
        }

        SectionLabel("مناسبت‌های شخصی")
        Column(Modifier.padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                Modifier.fillMaxWidth().raised(20.dp, 4.dp).clip(RoundedCornerShape(20.dp)).tap(onCustomOccasions)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    T("افزودن مناسبت", 14.sp)
                    T(
                        if (occasionCount == 0) "هنوز مناسبتی اضافه نشده" else "${occasionCount.fa()} مناسبت شخصی داری",
                        11.5.sp, color = Neu.muted
                    )
                }
                T("‹", 20.sp, color = Neu.muted)
            }
        }

        SectionLabel("ظاهر")
        Column(Modifier.padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(
                Modifier.fillMaxWidth().raised(20.dp, 4.dp).padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                T("حالت شب و روز", 14.sp)
                T("خودکار یعنی با تم گوشی عوض می‌شود", 11.5.sp, color = Neu.muted)
                Spacer(Modifier.height(12.dp))
                Segmented(listOf("روشن", "تیره", "خودکار"), state.theme, onTheme, Modifier.fillMaxWidth())
            }
            Row(
                Modifier.fillMaxWidth().raised(20.dp, 4.dp).clip(RoundedCornerShape(20.dp)).tap(onMonthPhotos)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    T("انتخاب عکس برای هر ماه", 14.sp)
                    T(
                        if (photoCount == 0) "هنوز عکسی انتخاب نشده" else "${photoCount.fa()} ماه عکس دارن",
                        11.5.sp, color = Neu.muted
                    )
                }
                T("‹", 20.sp, color = Neu.muted)
            }
        }

        SectionLabel("نوتیف")
        Column(Modifier.padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SwitchRow(
                "نمایش تاریخ در نوتیف",
                "تاریخ شمسی، میلادی و قمری همیشه در پنل بالای گوشی",
                state.notification, onChange = onNotification
            )
        }

        SectionLabel("درباره")
        Column(Modifier.padding(horizontal = 18.dp).fillMaxWidth().inset(20.dp, 4.dp).padding(16.dp)) {
            T(
                "مناسبت‌ها و تعطیلات از تقویم رسمی کشور (مرکز تقویم مؤسسهٔ ژئوفیزیک دانشگاه تهران) گرفته شده. " +
                    "تاریخ قمری تا پایان سال ۱۴۰۶ مطابق تقویم رسمی است؛ برای سال‌های بعد محاسبه‌ای است و ممکن است با رؤیت هلال یک روز جابه‌جا شود.",
                12.5.sp, color = Neu.text2, lineHeight = 22.sp
            )
            Spacer(Modifier.height(8.dp))
            T("MP Calendar، نسخهٔ ۱.۰.۱۱", 11.5.sp, color = Neu.muted)
        }
        Spacer(Modifier.height(28.dp))
    }
}

@Composable
private fun SwitchRow(title: String, subtitle: String, on: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().raised(20.dp, 4.dp).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            T(title, 14.sp, color = if (enabled) Neu.text else Neu.text2)
            T(subtitle, 11.5.sp, color = Neu.muted)
        }
        Toggle(on) { if (enabled) onChange(it) }
    }
}
