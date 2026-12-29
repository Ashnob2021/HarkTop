package com.hark.taghvim

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import com.hark.taghvim.data.CustomOccasion
import com.hark.taghvim.data.Note
import com.hark.taghvim.data.Repo
import com.hark.taghvim.data.Store
import com.hark.taghvim.data.todayJdn
import com.hark.taghvim.ui.CustomOccasionsScreen
import com.hark.taghvim.ui.DayScreen
import com.hark.taghvim.data.MonthPhotos
import com.hark.taghvim.ui.MainScreen
import com.hark.taghvim.ui.MonthPhotosScreen
import com.hark.taghvim.ui.Neu
import com.hark.taghvim.ui.SettingsScreen
import com.hark.taghvim.system.DateNotification
import com.hark.taghvim.system.NoteReminders
import com.hark.taghvim.ui.SettingsState

class MainActivity : ComponentActivity() {
    private val today = mutableLongStateOf(0L)
    private val openDay = mutableLongStateOf(0L)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        today.longValue = todayJdn()
        openDay.longValue = intent?.getLongExtra(NoteReminders.EXTRA_OPEN_JDN, 0L) ?: 0L
        DateNotification.refresh(this)
        NoteReminders.rescheduleAll(this)
        setContent { TaghvimApp(this, today.longValue, openDay.longValue.takeIf { it != 0L }) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val jdn = intent.getLongExtra(NoteReminders.EXTRA_OPEN_JDN, 0L)
        if (jdn != 0L) openDay.longValue = jdn
    }

    override fun onResume() {
        super.onResume()
        today.longValue = todayJdn()
        DateNotification.refresh(this)
        NoteReminders.rescheduleAll(this)
    }

}

private enum class Screen { MAIN, DAY, SETTINGS, MONTH_PHOTOS, CUSTOM_OCCASIONS }

@Composable
fun TaghvimApp(context: Context, today: Long, openDay: Long? = null) {
    val store = remember { Store(context) }
    var settingsVersion by remember { mutableStateOf(0) }
    val repo = remember(settingsVersion) { Repo.get(context).also { it.enabled = store.enabledSources() } }
    var selected by remember(today) { mutableLongStateOf(openDay ?: today) }
    var screen by remember { mutableStateOf(if (openDay != null) Screen.DAY else Screen.MAIN) }
    androidx.compose.runtime.LaunchedEffect(openDay) {
        if (openDay != null) { selected = openDay; screen = Screen.DAY }
    }
    var weekMode by remember { mutableStateOf(false) }
    var monthPhotoVersion by remember { mutableStateOf(0) }
    var occasions by remember { mutableStateOf(store.customOccasions()) }
    fun saveOccasion(o: CustomOccasion) {
        val withId = if (o.id == 0L) o.copy(id = System.currentTimeMillis()) else o
        occasions = occasions.filter { it.id != withId.id } + withId
        store.setCustomOccasions(occasions)
        repo.customOccasions = occasions
        settingsVersion++
    }
    fun deleteOccasion(o: CustomOccasion) {
        occasions = occasions.filter { it.id != o.id }
        store.setCustomOccasions(occasions)
        repo.customOccasions = occasions
        settingsVersion++
    }
    val notes = remember {
        mutableStateMapOf<Long, Note>().apply { store.noteDays().forEach { j -> store.note(j)?.let { put(j, it) } } }
    }
    var settings by remember {
        mutableStateOf(SettingsState(store.showAncient, store.showInternational, store.showNotification, store.themeMode))
    }
    // Theme: 0=light, 1=dark, 2=auto follows the phone. Default light.
    val dark = when (settings.theme) {
        1 -> true
        2 -> isSystemInDarkTheme()
        else -> false
    }
    Neu.darkMode = dark
    val view = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.SideEffect {
        val window = (view.context as? android.app.Activity)?.window ?: return@SideEffect
        androidx.core.view.WindowInsetsControllerCompat(window, view).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
    val notifPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { DateNotification.refresh(context) }
    fun askNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 && !DateNotification.hasPermission(context)) {
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    // Default is on, so ask once on first open; if denied, the toggle stays
    // on but nothing shows until permission is granted (toggle re-asks).
    androidx.compose.runtime.LaunchedEffect(Unit) {
        if (store.showNotification) askNotificationPermission()
    }

    BackHandler(screen != Screen.MAIN) { screen = if (screen == Screen.MONTH_PHOTOS || screen == Screen.CUSTOM_OCCASIONS) Screen.SETTINGS else Screen.MAIN }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Box(Modifier.fillMaxSize().background(Neu.bg)) {
            AnimatedContent(screen, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "screen") { s ->
                when (s) {
                    Screen.MAIN -> MainScreen(
                        repo = repo, today = today, selected = selected, weekMode = weekMode, notes = notes,
                        onSelect = { selected = it },
                        onOpenDay = { selected = it; screen = Screen.DAY },
                        onWeekMode = { weekMode = it },
                        onSettings = { screen = Screen.SETTINGS },
                        monthPhotoVersion = monthPhotoVersion,
                    )
                    Screen.DAY -> DayScreen(
                        repo = repo, jdn = selected, today = today, note = notes[selected],
                        onNote = { n ->
                            store.setNote(selected, n)
                            val saved = store.note(selected)
                            if (saved == null) notes.remove(selected) else notes[selected] = saved
                            NoteReminders.schedule(context, selected, saved)
                            if (saved?.reminderAt != null) askNotificationPermission()
                        },
                        occasions = occasions,
                        onSaveOccasion = { saveOccasion(it) },
                        onDeleteOccasion = { deleteOccasion(it) },
                        onBack = { screen = Screen.MAIN },
                        onPrev = { selected -= 1 },
                        onNext = { selected += 1 },
                    )
                    Screen.SETTINGS -> SettingsScreen(
                        state = settings,
                        onAncient = { store.showAncient = it; settings = settings.copyWith(ancient = it); settingsVersion++ },
                        onInternational = { store.showInternational = it; settings = settings.copyWith(international = it); settingsVersion++ },
                        onNotification = {
                            store.showNotification = it
                            settings = settings.copyWith(notification = it)
                            if (it) { askNotificationPermission(); DateNotification.refresh(context) }
                            else DateNotification.cancel(context)
                        },
                        photoCount = remember(monthPhotoVersion) { MonthPhotos.monthsWithPhoto(context).size },
                        onTheme = { store.themeMode = it; settings = settings.copyWith(theme = it) },
                        onMonthPhotos = { screen = Screen.MONTH_PHOTOS },
                        occasionCount = occasions.size,
                        onCustomOccasions = { screen = Screen.CUSTOM_OCCASIONS },
                        onBack = { screen = Screen.MAIN },
                    )
                    Screen.CUSTOM_OCCASIONS -> CustomOccasionsScreen(
                        occasions = occasions, today = today,
                        onSave = { saveOccasion(it) },
                        onDelete = { deleteOccasion(it) },
                        onBack = { screen = Screen.SETTINGS },
                    )
                    Screen.MONTH_PHOTOS -> MonthPhotosScreen(
                        onChanged = { monthPhotoVersion++ },
                        onBack = { screen = Screen.SETTINGS },
                    )
                }
            }
        }
    }
}

private fun SettingsState.copyWith(
    ancient: Boolean = this.ancient, international: Boolean = this.international,
    notification: Boolean = this.notification, theme: Int = this.theme,
) = SettingsState(ancient, international, notification, theme)
