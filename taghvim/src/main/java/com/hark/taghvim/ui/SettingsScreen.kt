package com.hark.taghvim.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hark.taghvim.data.fa

class SettingsState(
    val ancient: Boolean,
    val international: Boolean,
    val holidayReminder: Boolean,
    val reminderHour: Int,
)

@Composable
fun SettingsScreen(
    state: SettingsState,
    onAncient: (Boolean) -> Unit,
    onInternational: (Boolean) -> Unit,
    onHolidayReminder: (Boolean) -> Unit,
    onHour: (Int) -> Unit,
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

        SectionLabel("یادآوری")
        Column(Modifier.padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SwitchRow("اعلان تعطیلی فردا", "شب قبل از هر تعطیل رسمی خبرت می‌کنم", state.holidayReminder, onChange = onHolidayReminder)
            Column(Modifier.fillMaxWidth().raised(20.dp, 4.dp).padding(16.dp)) {
                T("ساعت یادآوری‌ها", 14.sp)
                T("برای تعطیلی فردا و یادداشت‌هایی که یادآوری دارند", 11.5.sp, color = Neu.muted)
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(18, 19, 20, 21, 22).forEach { h ->
                        val on = h == state.reminderHour
                        Box(
                            Modifier.weight(1f).height(40.dp)
                                .then(if (on) Modifier.inset(12.dp, 3.dp) else Modifier.raised(12.dp, 3.dp))
                                .clip(RoundedCornerShape(12.dp)).tap { onHour(h) },
                            contentAlignment = Alignment.Center
                        ) { T("${h.fa()}:۰۰", 13.sp, if (on) FontWeight.Bold else FontWeight.Normal, if (on) Neu.accent else Neu.text2) }
                    }
                }
            }
        }

        SectionLabel("درباره")
        Column(Modifier.padding(horizontal = 18.dp).fillMaxWidth().inset(20.dp, 4.dp).padding(16.dp)) {
            T(
                "مناسبت‌ها و تعطیلات از تقویم رسمی کشور (مرکز تقویم مؤسسهٔ ژئوفیزیک دانشگاه تهران) گرفته شده. " +
                    "تاریخ قمری تا پایان سال ۱۴۰۵ مطابق تقویم رسمی است؛ برای سال‌های بعد محاسبه‌ای است و ممکن است با رؤیت هلال یک روز جابه‌جا شود.",
                12.5.sp, color = Neu.text2, lineHeight = 22.sp
            )
            Spacer(Modifier.height(8.dp))
            T("تقویم، نسخهٔ ۱.۰.۱", 11.5.sp, color = Neu.muted)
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
