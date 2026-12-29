package com.hark.taghvim.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hark.taghvim.data.MonthPhotos
import com.hark.taghvim.data.persianMonths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Separate page: pick/change/remove the background photo of each Jalali month. */
@Composable
fun MonthPhotosScreen(onChanged: () -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var version by remember { mutableStateOf(0) }
    var pendingMonth by remember { mutableStateOf(0) }

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        val month = pendingMonth
        if (uri != null && month in 1..12) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) { MonthPhotos.save(context, month, uri) }
                if (ok) { version++; onChanged() }
            }
        }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState())) {
        Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 22.dp, top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            CircleButton("→", onClick = onBack)
            Spacer(Modifier.weight(1f))
            T("عکس ماه‌ها", 16.sp, FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            Spacer(Modifier.width(44.dp))
        }
        T(
            "برای هر ماه یه عکس انتخاب کن؛ اون ماه با همون عکس باز می‌شه. ماه بدون عکس، ظاهر پیش‌فرض رو داره.",
            12.5.sp, color = Neu.muted, lineHeight = 22.sp,
            modifier = Modifier.padding(start = 26.dp, end = 26.dp, top = 14.dp)
        )
        Spacer(Modifier.height(16.dp))
        Column(Modifier.padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            for (month in 1..12) {
                val file = remember(version, month) { MonthPhotos.file(context, month) }
                val thumb = remember(version, month) { file?.let { MonthPhotos.load(it) } }
                Row(
                    Modifier.fillMaxWidth().raised(20.dp, 4.dp).padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (thumb != null) {
                        Image(
                            thumb.asImageBitmap(), contentDescription = null,
                            modifier = Modifier.size(width = 52.dp, height = 38.dp).clip(RoundedCornerShape(12.dp)),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        Box(Modifier.size(width = 52.dp, height = 38.dp).inset(12.dp, 3.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    T(persianMonths[month - 1], 15.sp, modifier = Modifier.weight(1f))
                    if (file == null) {
                        T("انتخاب عکس", 13.sp, FontWeight.Bold, Neu.accent,
                            modifier = Modifier.tap {
                                pendingMonth = month
                                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            }.padding(horizontal = 6.dp, vertical = 8.dp))
                    } else {
                        T("تغییر", 13.sp, FontWeight.Bold, Neu.accent,
                            modifier = Modifier.tap {
                                pendingMonth = month
                                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            }.padding(horizontal = 6.dp, vertical = 8.dp))
                        T("حذف", 13.sp, color = Color(0xFFC0392B),
                            modifier = Modifier.tap {
                                MonthPhotos.delete(context, month); version++; onChanged()
                            }.padding(horizontal = 6.dp, vertical = 8.dp))
                    }
                }
            }
        }
        Spacer(Modifier.height(28.dp))
    }
}
