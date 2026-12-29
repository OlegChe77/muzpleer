package ru.muzpleer

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import ru.muzpleer.data.Prefs
import ru.muzpleer.ui.Cassette
import ru.muzpleer.ui.DeckKey
import ru.muzpleer.ui.Hand
import ru.muzpleer.ui.LibraryScreen
import ru.muzpleer.ui.MuzTheme
import ru.muzpleer.ui.NowPlayingScreen
import ru.muzpleer.ui.SettingsScreen
import ru.muzpleer.ui.Tape

class MainActivity : ComponentActivity() {
    private val vm: PlayerViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.init(this)
        ru.muzpleer.playback.AudioFx.init(this)
        val systemDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        Tape.dark = isDark(Prefs.state.value.theme, systemDark)
        bars(Tape.dark)
        if (savedInstanceState == null) handleIntent(intent)
        setContent {
            val settings by Prefs.state.collectAsState()
            val dark = isDark(settings.theme, isSystemInDarkTheme())
            Tape.dark = dark
            LaunchedEffect(dark) { bars(dark) }
            MuzTheme(settings.textScale) { App(vm) }
        }
    }

    private fun isDark(theme: Int, system: Boolean) = theme == 1 || (theme == 2 && system)

    private fun bars(dark: Boolean) {
        val style = if (dark) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        val uri = intent?.takeIf { it.action == Intent.ACTION_VIEW }?.data ?: return
        vm.openExternal(uri)
    }
}

private val AUDIO_PERMISSION =
    if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE

@Composable
fun App(vm: PlayerViewModel) {
    val ctx = LocalContext.current
    fun check() = ContextCompat.checkSelfPermission(ctx, AUDIO_PERMISSION) == PackageManager.PERMISSION_GRANTED
    var granted by remember { mutableStateOf(check()) }
    var asks by remember { mutableIntStateOf(0) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        granted = it
        asks++
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { granted = check(); vm.onResume() }
    LaunchedEffect(granted) {
        if (granted) vm.loadLibrary() else if (asks == 0) launcher.launch(AUDIO_PERMISSION)
    }

    val now by vm.now.collectAsState()
    val showPlayer by vm.showPlayer.collectAsState()
    val showSettings by vm.showSettings.collectAsState()
    BackHandler(showPlayer) { vm.showPlayer.value = false }

    Box(Modifier.fillMaxSize().background(Tape.Mustard)) {
        if (granted) LibraryScreen(vm)
        else PermissionScreen(
            onAsk = {
                if (asks < 2) launcher.launch(AUDIO_PERMISSION)
                else ctx.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null)),
                )
            },
            toSettings = asks >= 2,
        )
        AnimatedVisibility(
            visible = showPlayer && now.track != null,
            enter = slideInVertically { it },
            exit = slideOutVertically { it },
        ) { NowPlayingScreen(vm) }
        AnimatedVisibility(
            visible = showSettings,
            enter = slideInHorizontally { it },
            exit = slideOutHorizontally { it },
        ) {
            BackHandler { vm.showSettings.value = false }
            SettingsScreen(vm)
        }
    }
}

@Composable
private fun PermissionScreen(onAsk: () -> Unit, toSettings: Boolean) {
    Column(
        Modifier.fillMaxSize().padding(28.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Cassette(null, 0f, false, onClick = {}, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(28.dp))
        Text("Нужен доступ к музыке", fontFamily = Hand, fontWeight = FontWeight.Bold, fontSize = 36.sp, color = Tape.Ink)
        Text(
            if (toSettings) "Разрешение выключено. Откройте настройки приложения и включите «Музыка и аудио»."
            else "Плеер читает песни с телефона и ничего никуда не отправляет.",
            fontSize = 15.sp, color = Tape.Brown,
        )
        Spacer(Modifier.height(20.dp))
        DeckKey(onAsk, "Разрешить", Modifier.fillMaxWidth(), height = 56.dp) {
            Text(if (toSettings) "Открыть настройки" else "Разрешить", fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
        }
    }
}
