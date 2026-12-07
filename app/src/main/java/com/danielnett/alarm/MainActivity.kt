package com.danielnett.alarm

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import com.danielnett.alarm.alarm.AlarmStore
import com.danielnett.alarm.alarm.Music
import com.danielnett.alarm.alarm.SleepMode
import com.danielnett.alarm.tidal.TidalAccount
import com.danielnett.alarm.tidal.TidalApp
import com.danielnett.alarm.tidal.TidalCatalog
import com.danielnett.alarm.tidal.TidalNowPlaying
import com.danielnett.alarm.ui.AccountScreen
import com.danielnett.alarm.ui.AlarmEditorScreen
import com.danielnett.alarm.ui.AlarmListScreen
import com.danielnett.alarm.ui.LoginScreen
import com.danielnett.alarm.ui.MusicPicker
import com.danielnett.alarm.ui.SetupWarning
import com.danielnett.alarm.ui.theme.AlarmTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    /** Checked again on every resume: permissions get granted in system settings. */
    private var warnings by mutableStateOf<List<SetupWarning>>(emptyList())

    private val notificationPermission =
        registerForActivityResult(RequestPermission()) { granted ->
            // Denied before: Android no longer shows the prompt, only settings can allow it.
            if (!granted) {
                startActivity(
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                )
            }
            warnings = SetupWarning.missing(this)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val store = AlarmStore.get(this)
        val account = TidalAccount.get(this)
        val catalog = TidalCatalog(account)
        setContent {
            AlarmTheme {
                AlarmApp(
                    store = store,
                    sleep = SleepMode.get(this),
                    account = account,
                    catalog = catalog,
                    warnings = warnings,
                    onFixWarning = ::fixWarning,
                    onTestPlay = { music, shuffle ->
                        lifecycleScope.launch { TidalApp.play(this@MainActivity, catalog.playable(music, shuffle)) }
                    },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        warnings = SetupWarning.missing(this)
    }

    private fun fixWarning(warning: SetupWarning) {
        when (warning) {
            SetupWarning.TIDAL_NOT_INSTALLED ->
                try {
                    startActivity(TidalApp.storeIntent())
                } catch (_: ActivityNotFoundException) {
                    // No app store on the phone; nothing to open.
                }
            SetupWarning.OVERLAY_PERMISSION -> startActivity(TidalApp.backgroundPermissionIntent(this))
            SetupWarning.NOTIFICATIONS ->
                if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                    notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            SetupWarning.NOW_PLAYING_ACCESS -> startActivity(TidalNowPlaying.accessSettingsIntent(this))
            SetupWarning.DND_ACCESS -> startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
            SetupWarning.SETTINGS_ACCESS -> {
                getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText("adb command", SleepMode.GRANT_COMMAND))
                Toast.makeText(this, "Copied: ${SleepMode.GRANT_COMMAND}", Toast.LENGTH_LONG).show()
            }
        }
    }
}

private sealed interface Screen {
    data object Alarms : Screen

    /** `id == null` creates a new alarm. */
    data class Edit(val id: Long?) : Screen

    data object Account : Screen

    data object Login : Screen
}

@Composable
private fun AlarmApp(
    store: AlarmStore,
    sleep: SleepMode,
    account: TidalAccount,
    catalog: TidalCatalog,
    warnings: List<SetupWarning>,
    onFixWarning: (SetupWarning) -> Unit,
    onTestPlay: (Music, Boolean) -> Unit,
) {
    val backStack = remember { mutableStateListOf<Screen>(Screen.Alarms) }
    // Keeps each screen's saved state while another is on top, e.g. an editor draft during login.
    val stateHolder = rememberSaveableStateHolder()
    val scope = rememberCoroutineScope()
    val alarms by store.alarms.collectAsState()
    val snooze by store.snooze.collectAsState()
    val loggedIn by account.loggedIn.collectAsState()
    val sleeping by sleep.active.collectAsState()
    var loginError by remember { mutableStateOf<String?>(null) }
    var loginFinishing by remember { mutableStateOf(false) }
    val usesSleep = sleeping || alarms.any { it.endsSleep }
    val setupItems = SetupWarning.entries.filter { !it.forSleep || usesSleep }
    val shownWarnings = warnings.filter { it in setupItems }

    fun open(screen: Screen) {
        backStack.add(screen)
    }
    fun back() {
        if (backStack.size > 1) stateHolder.removeState(backStack.removeAt(backStack.lastIndex).toString())
    }

    BackHandler(enabled = backStack.size > 1) { back() }

    val screen = backStack.last()
    stateHolder.SaveableStateProvider(screen.toString()) {
        when (screen) {
            Screen.Alarms ->
                AlarmListScreen(
                    alarms = alarms,
                    nextRing = remember(alarms, snooze) { store.nextRing() },
                    warnings = shownWarnings,
                    sleeping = sleeping,
                    sleepTurnsOffGlyphs = remember { sleep.hasGlyphs },
                    onSleepChange = { on ->
                        when {
                            !on -> sleep.end()
                            sleep.hasDndAccess -> sleep.start()
                            else -> onFixWarning(SetupWarning.DND_ACCESS)
                        }
                    },
                    onAdd = { open(Screen.Edit(null)) },
                    onOpen = { open(Screen.Edit(it)) },
                    onToggle = store::setEnabled,
                    onSkipNext = store::skipNext,
                    onUnskip = store::unskip,
                    onFixWarning = onFixWarning,
                    onOpenAccount = { open(Screen.Account) },
                )
            is Screen.Edit ->
                AlarmEditorScreen(
                    initial = remember(screen) { screen.id?.let(store::alarm) },
                    newId = remember(screen) { store.newId() },
                    onSave = {
                        store.upsert(it)
                        back()
                    },
                    onDelete = screen.id?.let { id -> { store.delete(id); back() } },
                    onBack = ::back,
                    onTestPlay = onTestPlay,
                    musicPicker = { onPicked, onDismiss ->
                        val onLogin = { open(if (account.isConfigured) Screen.Login else Screen.Account) }
                        MusicPicker(catalog, loggedIn, onLogin, onPicked, onDismiss)
                    },
                )
            Screen.Account ->
                AccountScreen(
                    configured = account.isConfigured,
                    loggedIn = loggedIn,
                    loginError = loginError,
                    items = setupItems,
                    warnings = shownWarnings,
                    onLogin = { open(Screen.Login) },
                    onLogout = { scope.launch { account.logout() } },
                    onFixWarning = onFixWarning,
                    onBack = ::back,
                )
            Screen.Login -> {
                val loginUrl = remember { account.loginUrl() }
                LoginScreen(
                    loginUrl = loginUrl,
                    redirectUri = account.redirectUri,
                    finishing = loginFinishing,
                    onRedirect = { uri ->
                        loginFinishing = true
                        scope.launch {
                            loginError = account.finishLogin(uri)
                            loginFinishing = false
                            back()
                        }
                    },
                    onBack = ::back,
                )
            }
        }
    }
}
