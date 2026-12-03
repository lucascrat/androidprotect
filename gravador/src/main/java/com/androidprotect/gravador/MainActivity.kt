package com.androidprotect.gravador

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlinx.coroutines.launch
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.androidprotect.gravador.data.ApiResult
import com.androidprotect.gravador.data.ApiService
import com.androidprotect.gravador.data.PrefsManager
import com.androidprotect.gravador.service.LiveCommandService
import com.androidprotect.gravador.service.RecorderService
import com.androidprotect.gravador.ui.auth.LoginScreen
import com.androidprotect.gravador.ui.auth.NicknameScreen
import com.androidprotect.gravador.ui.auth.RegisterScreen
import com.androidprotect.gravador.ui.player.PlayerScreen
import com.androidprotect.gravador.ui.recorder.RecorderScreen
import com.androidprotect.gravador.ui.settings.SettingsScreen
import com.androidprotect.gravador.ui.theme.GravadorTheme
import com.androidprotect.gravador.ui.theme.Red

class MainActivity : ComponentActivity() {

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        // Start services after RECORD_AUDIO is granted
        startLiveCommandService()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        requestPermissions()
        startLiveCommandService()
        requestBatteryOptimizationExemption()
        requestOverlayPermission()
        requestManageFilesPermission()

        setContent {
            GravadorTheme {
                GravadorApp()
            }
        }
    }

    private fun requestBatteryOptimizationExemption() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        if (!pm.isIgnoringBatteryOptimizations(packageName)) {
            runCatching {
                startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                    data = Uri.parse("package:$packageName")
                })
            }
        }
    }

    private fun requestOverlayPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !android.provider.Settings.canDrawOverlays(this)) {
            runCatching {
                startActivity(Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION).apply {
                    data = Uri.parse("package:$packageName")
                })
            }
        }
    }

    private fun requestManageFilesPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !android.os.Environment.isExternalStorageManager()) {
            runCatching {
                startActivity(Intent(android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                    data = Uri.parse("package:$packageName")
                })
            }
        }
    }

    private fun startLiveCommandService() {
        // On Android 14+, starting a foreground service with foregroundServiceType=microphone
        // without RECORD_AUDIO granted throws SecurityException. Guard here.
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
            != android.content.pm.PackageManager.PERMISSION_GRANTED) return

        fun startSvc(cls: Class<*>) {
            val svc = Intent(this, cls)
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                startForegroundService(svc)
            } else {
                startService(svc)
            }
        }
        // RecorderService always starts so it persists in background between recordings
        startSvc(RecorderService::class.java)
        // LiveCommandService only when device is registered
        val prefs = PrefsManager(this)
        if (!prefs.deviceToken.isNullOrBlank() && !prefs.linkToken.isNullOrBlank()) {
            startSvc(LiveCommandService::class.java)
        }
    }

    private fun requestPermissions() {
        val perms = buildList {
            add(Manifest.permission.RECORD_AUDIO)
            add(Manifest.permission.READ_PHONE_STATE)
            add(Manifest.permission.READ_CALL_LOG)
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        permissionLauncher.launch(perms.toTypedArray())
    }

    override fun onStop() {
        super.onStop()
        // Service stays running if recording; bound in RecorderViewModel
    }
}

// ── Navigation routes ──────────────────────────────────────────────────────

private object Route {
    const val LOGIN    = "login"
    const val REGISTER = "register"
    const val NICKNAME = "nickname"
    const val MAIN     = "main"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GravadorApp() {
    val nav = rememberNavController()
    val prefs = remember { PrefsManager(nav.context) }
    val start = when {
        prefs.isLoggedIn && prefs.isDeviceRegistered -> Route.MAIN
        prefs.isLoggedIn -> Route.NICKNAME
        else -> Route.LOGIN
    }

    // Verify device token against server on startup — auto-redirect to NicknameScreen if stale
    if (prefs.isLoggedIn && prefs.isDeviceRegistered) {
        LaunchedEffect(Unit) {
            val token = prefs.sessionToken ?: return@LaunchedEffect
            val devToken = prefs.deviceToken ?: return@LaunchedEffect
            val result = ApiService.verifyDevice(token, devToken)
            if (result is ApiResult.Error && result.message == "not_found") {
                prefs.deviceToken = null
                prefs.deviceNickname = null
                nav.navigate(Route.NICKNAME) {
                    popUpTo(0) { inclusive = true }
                }
            }
        }
    }

    NavHost(nav, startDestination = start) {

        composable(Route.LOGIN) {
            LoginScreen(
                onSuccess = {
                    nav.navigate(Route.NICKNAME) {
                        popUpTo(Route.LOGIN) { inclusive = true }
                    }
                },
                onNavigateRegister = { nav.navigate(Route.REGISTER) },
                onSkip = {
                    nav.navigate(Route.MAIN) {
                        popUpTo(Route.LOGIN) { inclusive = true }
                    }
                }
            )
        }

        composable(Route.REGISTER) {
            RegisterScreen(
                onSuccess = {
                    nav.navigate(Route.NICKNAME) {
                        popUpTo(Route.LOGIN) { inclusive = true }
                    }
                },
                onNavigateLogin = { nav.popBackStack() }
            )
        }

        composable(Route.NICKNAME) {
            NicknameScreen(
                onDone = {
                    nav.navigate(Route.MAIN) {
                        popUpTo(Route.NICKNAME) { inclusive = true }
                    }
                }
            )
        }

        composable(Route.MAIN) {
            MainScreen(
                onLoginRequired = {
                    nav.navigate(Route.LOGIN) {
                        popUpTo(Route.MAIN) { inclusive = true }
                    }
                },
                onLogout = {
                    nav.navigate(Route.LOGIN) {
                        popUpTo(Route.MAIN) { inclusive = true }
                    }
                },
                onReregister = {
                    nav.navigate(Route.NICKNAME) {
                        popUpTo(Route.MAIN) { inclusive = true }
                    }
                }
            )
        }
    }
}

// ── Main tabbed screen ─────────────────────────────────────────────────────

private data class Tab(val route: String, val label: Int, val icon: androidx.compose.ui.graphics.vector.ImageVector)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(onLoginRequired: () -> Unit, onLogout: () -> Unit, onReregister: () -> Unit) {
    val tabNav = rememberNavController()
    val tabs = listOf(
        Tab("recorder", R.string.tab_recorder, Icons.Default.Mic),
        Tab("player",   R.string.tab_player,   Icons.Default.PlayArrow),
        Tab("settings", R.string.tab_settings,  Icons.Default.Settings),
    )

    val navBack by tabNav.currentBackStackEntryAsState()
    val current = navBack?.destination

    // Current tab label for the top bar
    val currentTab = tabs.firstOrNull { tab ->
        current?.hierarchy?.any { it.route == tab.route } == true
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = currentTab?.let { stringResource(it.label) } ?: "",
                        fontWeight = FontWeight.Bold,
                        fontSize = 20.sp
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Red,
                    titleContentColor = Color.White
                )
            )
        },
        bottomBar = {
            NavigationBar(containerColor = Color.White) {
                tabs.forEach { tab ->
                    NavigationBarItem(
                        selected = current?.hierarchy?.any { it.route == tab.route } == true,
                        onClick = {
                            tabNav.navigate(tab.route) {
                                popUpTo(tabNav.graph.findStartDestination().id) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Icon(tab.icon, contentDescription = null) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = Red,
                            indicatorColor = Color(0xFFFFEBEE)
                        )
                    )
                }
            }
        }
    ) { inner ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(inner)
                .background(Color(0xFFFAFAFA))
        ) {
            NavHost(tabNav, startDestination = "recorder") {
                composable("recorder") { RecorderScreen() }
                composable("player")   { PlayerScreen() }
                composable("settings") {
                    SettingsScreen(
                        onLoginRequired = onLoginRequired,
                        onLogout = onLogout,
                        onReregister = onReregister
                    )
                }
            }
        }
    }
}
