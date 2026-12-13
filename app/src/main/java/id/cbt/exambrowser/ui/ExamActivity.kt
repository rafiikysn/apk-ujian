package id.cbt.exambrowser.ui

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import id.cbt.exambrowser.security.ExitPinCheck
import id.cbt.exambrowser.security.LocalSecurityStore
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

class ExamActivity : AppCompatActivity() {

    private lateinit var store: LocalSecurityStore
    private lateinit var webView: WebView
    private lateinit var errorPanel: LinearLayout
    private lateinit var errorUrlText: TextView
    private lateinit var serverConfigBtn: Button
    private var internalDialogOpen = false

    private val uiHandler = Handler(Looper.getMainLooper())
    private var focusLossCheck: Runnable? = null
    private var backgroundCheck: Runnable? = null

    private val qrLauncher = registerForActivityResult(ScanContract()) { result ->
        internalDialogOpen = false
        val contents = result.contents?.trim()
        if (!contents.isNullOrBlank() && (contents.startsWith("http://") || contents.startsWith("https://"))) {
            store.serverUrl = contents
            loadServerPage()
            Toast.makeText(this, "Server diubah ke $contents", Toast.LENGTH_SHORT).show()
        }
    }

    private val cameraPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            launchQrScanner()
        } else {
            internalDialogOpen = false
            Toast.makeText(this, "Izin kamera ditolak.", Toast.LENGTH_SHORT).show()
        }
    }

    private val screenOffReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_OFF && store.examActive) {
                attemptScreenWakeUp()
                if (store.lockOnScreenOff) {
                    triggerViolation("SCREEN_OFF", "Tombol Power ditekan (layar mati)")
                }
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        store = LocalSecurityStore(this)

        // Jika sebelumnya aplikasi dimatikan paksa atau HP di-reboot saat ujian aktif -> langsung kunci!
        if (store.violationLocked || store.examActive) {
            if (!store.violationLocked && store.examActive) {
                store.markViolationLock("FORCE_CLOSE_OR_REBOOT")
            }
            openLockedOverlay()
            return
        }

        applyStrictWindowFlags()
        registerReceiver(screenOffReceiver, IntentFilter(Intent.ACTION_SCREEN_OFF))

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(24, 14, 16, 14)
            setBackgroundColor(0xFF0F172A.toInt())
        }

        val titleView = TextView(this).apply {
            text = "CBT ExamBrowser"
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 15f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        serverConfigBtn = Button(this).apply {
            text = "Server / QR"
            textSize = 11f
            setTextColor(0xFFE2E8F0.toInt())
            setBackgroundColor(0xFF1E293B.toInt())
            setPadding(20, 8, 20, 8)
            setOnClickListener {
                if (!store.examActive) {
                    showServerSettingsDialog()
                }
            }
        }

        val exitBtn = ImageButton(this).apply {
            setImageResource(android.R.drawable.ic_menu_close_clear_cancel)
            setBackgroundColor(0x00000000)
            setColorFilter(0xFFFFFFFF.toInt())
            contentDescription = "Keluar ExamBrowser"
            setPadding(20, 8, 12, 8)
            setOnClickListener { handleExitRequest() }
        }

        topBar.addView(titleView)
        topBar.addView(serverConfigBtn)
        topBar.addView(exitBtn)

        val contentFrame = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }

        webView = WebView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        setupWebView(webView)

        errorPanel = buildConnectionErrorPanel()

        contentFrame.addView(webView)
        contentFrame.addView(errorPanel)

        root.addView(topBar)
        root.addView(contentFrame)
        setContentView(root)

        hideSystemBars()
        clearSystemClipboard()
        loadServerPage()
    }

    private fun buildConnectionErrorPanel(): LinearLayout {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(0xFFF1F5F9.toInt())
            setPadding(56, 56, 56, 56)
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        val heading = TextView(this).apply {
            text = "Belum Terhubung ke Server Ujian"
            textSize = 18f
            setTextColor(0xFF0F172A.toInt())
            gravity = Gravity.CENTER
        }

        errorUrlText = TextView(this).apply {
            text = "Alamat saat ini: ${store.serverUrl}\n\nPastikan HP terhubung ke WiFi/jaringan yang sama dengan server, atau Scan QR dari proyektor guru."
            textSize = 13f
            setTextColor(0xFF475569.toInt())
            gravity = Gravity.CENTER
            setPadding(0, 20, 0, 36)
        }

        val retryBtn = Button(this).apply {
            text = "Coba Hubungkan Lagi"
            setOnClickListener { loadServerPage() }
        }

        val scanBtn = Button(this).apply {
            text = "Scan QR Server"
            setOnClickListener {
                internalDialogOpen = true
                cameraPermLauncher.launch(android.Manifest.permission.CAMERA)
            }
        }

        val editBtn = Button(this).apply {
            text = "Ketik IP Server Manual"
            setOnClickListener { showServerSettingsDialog() }
        }

        panel.addView(heading)
        panel.addView(errorUrlText)
        panel.addView(retryBtn)
        panel.addView(scanBtn)
        panel.addView(editBtn)
        return panel
    }

    private fun loadServerPage() {
        errorPanel.visibility = View.GONE
        webView.visibility = View.VISIBLE
        webView.loadUrl(store.serverUrl)
    }

    private fun applyStrictWindowFlags() {
        window.addFlags(
            WindowManager.LayoutParams.FLAG_SECURE or
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            window.setHideOverlayWindows(true)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
    }

    private fun hideSystemBars() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.insetsController?.let { controller ->
                controller.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                controller.systemBarsBehavior =
                    WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    or View.SYSTEM_UI_FLAG_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                )
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView(wv: WebView) {
        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(wv, true)

        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            cacheMode = WebSettings.LOAD_DEFAULT
            setSupportZoom(false)
            builtInZoomControls = false
            allowFileAccess = false
        }

        wv.isLongClickable = false
        wv.setOnLongClickListener { true }

        wv.addJavascriptInterface(ExamJsBridge(), "ExamBridge")

        wv.webChromeClient = WebChromeClient()
        wv.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val urlStr = request?.url?.toString() ?: return false
                // Cegah siswa membuka link eksternal keluar dari server ujian
                return !urlStr.startsWith(store.serverUrl)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                if (url != null && url.startsWith("http")) {
                    errorPanel.visibility = View.GONE
                    webView.visibility = View.VISIBLE
                }
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                if (request?.isForMainFrame == true && !store.examActive) {
                    runOnUiThread {
                        errorUrlText.text =
                            "Tidak dapat menjangkau:\n${store.serverUrl}\n\nPastikan server sudah nyala dan berada di WiFi yang sama, atau Scan QR dari guru."
                        errorPanel.visibility = View.VISIBLE
                        webView.visibility = View.GONE
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        cancelPendingChecks()
        hideSystemBars()
        if (isInMultiWindowMode) {
            if (store.examActive) {
                triggerViolation("SPLIT_SCREEN", "Mode split-screen / jendela melayang aktif")
            } else {
                internalDialogOpen = true
                AlertDialog.Builder(this)
                    .setTitle("Mode Layar Penuh Wajib")
                    .setMessage("Matikan mode Split-Screen atau Jendela Melayang terlebih dahulu untuk menggunakan CBT ExamBrowser.")
                    .setCancelable(false)
                    .setPositiveButton("Tutup App") { _, _ ->
                        internalDialogOpen = false
                        finish()
                    }
                    .show()
            }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        return when (event.keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP,
            KeyEvent.KEYCODE_VOLUME_DOWN,
            KeyEvent.KEYCODE_VOLUME_MUTE,
            KeyEvent.KEYCODE_BACK -> true
            else -> super.dispatchKeyEvent(event)
        }
    }

    override fun onMultiWindowModeChanged(isInMultiWindowMode: Boolean) {
        super.onMultiWindowModeChanged(isInMultiWindowMode)
        if (isInMultiWindowMode && store.examActive) {
            triggerViolation("SPLIT_SCREEN", "Mode split-screen terdeteksi")
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            cancelPendingChecks()
            hideSystemBars()
            if (store.examActive) clearSystemClipboard()
        } else {
            scheduleFocusLossCheck()
        }
    }

    override fun onStop() {
        super.onStop()
        scheduleBackgroundCheck()
    }

    /**
     * Popup internal WebView (mis. <select> native, dialog JS) membuat window Activity
     * kehilangan fokus sesaat tanpa benar-benar keluar aplikasi. Karena itu kehilangan fokus
     * TIDAK langsung dihitung sebagai pelanggaran: beri tenggang waktu dan batalkan bila fokus
     * kembali. Hanya kehilangan fokus yang bertahan (floating app / panel notifikasi) yang dicatat.
     */
    private fun scheduleFocusLossCheck() {
        if (!store.examActive || internalDialogOpen || isFinishing) return
        if (focusLossCheck != null) return
        val task = Runnable {
            focusLossCheck = null
            if (!store.examActive || internalDialogOpen || isFinishing) return@Runnable
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            if (!pm.isInteractive) return@Runnable
            if (hasWindowFocus()) return@Runnable
            if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@Runnable
            triggerViolation("APP_BACKGROUND", "Layar kehilangan fokus / floating app")
        }
        focusLossCheck = task
        uiHandler.postDelayed(task, FOCUS_LOSS_GRACE_MS)
    }

    private fun scheduleBackgroundCheck() {
        if (!store.examActive || internalDialogOpen || isChangingConfigurations) return
        if (backgroundCheck != null) return
        val task = Runnable {
            backgroundCheck = null
            if (!store.examActive || internalDialogOpen) return@Runnable
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            if (!pm.isInteractive) return@Runnable
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return@Runnable
            triggerViolation("APP_BACKGROUND", "Aplikasi dipindahkan ke latar belakang")
        }
        backgroundCheck = task
        uiHandler.postDelayed(task, BACKGROUND_GRACE_MS)
    }

    private fun cancelPendingChecks() {
        focusLossCheck?.let { uiHandler.removeCallbacks(it) }
        backgroundCheck?.let { uiHandler.removeCallbacks(it) }
        focusLossCheck = null
        backgroundCheck = null
    }

    private fun clearSystemClipboard() {
        try {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                cm.clearPrimaryClip()
            } else {
                cm.setPrimaryClip(ClipData.newPlainText("", ""))
            }
        } catch (_: Exception) {
        }
    }

    private fun attemptScreenWakeUp() {
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            @Suppress("DEPRECATION")
            val wl = pm.newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
                "cbt:exam_wakeup"
            )
            wl.acquire(3000L)
            wl.release()
        } catch (_: Exception) {
            // Sebagian OEM membatasi wake-up paksa; kunci sesi tetap dicatat di triggerViolation.
        }
    }

    private fun triggerViolation(eventType: String, detail: String) {
        if (store.violationLocked) return
        store.markViolationLock(eventType)

        val sessionId = store.activeSessionId
        if (sessionId > 0L) {
            thread {
                try {
                    val path = "/api/student/sessions/$sessionId/heartbeat"
                    val url = URL("${store.serverUrl}$path")
                    val conn = (url.openConnection() as HttpURLConnection).apply {
                        requestMethod = "POST"
                        doOutput = true
                        connectTimeout = 4000
                        readTimeout = 4000
                        setRequestProperty("Content-Type", "application/json")
                        val ts = (System.currentTimeMillis() / 1000).toString()
                        setRequestProperty("x-app-timestamp", ts)
                        setRequestProperty("x-device-id", store.deviceId)
                        setRequestProperty("x-app-signature", store.computeHmacSignature("POST", path, ts))
                        setRequestProperty("x-session-token", store.sessionToken)
                        val cookie = CookieManager.getInstance().getCookie(store.serverUrl)
                        if (!cookie.isNullOrBlank()) setRequestProperty("Cookie", cookie)
                    }
                    val body = JSONObject().apply {
                        put("violation", JSONObject().apply {
                            put("eventType", eventType)
                            put("detail", detail)
                        })
                    }.toString()
                    conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                    conn.responseCode
                    conn.disconnect()
                } catch (_: Exception) {
                    // Tetap terkunci secara lokal meskipun offline
                }
            }
        }

        runOnUiThread {
            openLockedOverlay()
        }
    }

    private fun openLockedOverlay() {
        val intent = Intent(this, LockedOverlayActivity::class.java)
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        startActivity(intent)
        finish()
    }

    private fun handleExitRequest() {
        if (!store.examActive) {
            try {
                stopLockTask()
            } catch (_: Exception) {
            }
            finish()
            return
        }

        internalDialogOpen = true
        val pinInput = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            hint = "Masukkan PIN Pengawas"
        }

        AlertDialog.Builder(this)
            .setTitle("Keluar Darurat")
            .setMessage("Ujian masih berlangsung. Masukkan PIN Pengawas (dibuat di dashboard ujian, dicek ke server).")
            .setView(pinInput)
            .setCancelable(false)
            .setPositiveButton("Buka Kunci") { _, _ ->
                internalDialogOpen = false
                val pin = pinInput.text.toString().trim()
                val sessionId = store.activeSessionId
                if (pin.isEmpty()) {
                    Toast.makeText(this, "PIN belum diisi.", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                // PIN diverifikasi server (exams.exit_pin) — tidak ada PIN yang disimpan di HP.
                thread {
                    val result = ExitPinCheck.verify(store, sessionId, pin)
                    runOnUiThread {
                        if (result.ok) {
                            store.clearExamSession()
                            try {
                                stopLockTask()
                            } catch (_: Exception) {
                            }
                            finish()
                        } else {
                            Toast.makeText(this, result.message, Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
            .setNegativeButton("Batal") { _, _ ->
                internalDialogOpen = false
            }
            .show()
    }

    private fun showServerSettingsDialog() {
        internalDialogOpen = true
        val input = EditText(this).apply {
            setText(store.serverUrl)
            hint = "http://192.168.1.19:3000"
        }

        AlertDialog.Builder(this)
            .setTitle("Pengaturan Server Ujian")
            .setView(input)
            .setPositiveButton("Simpan") { _, _ ->
                internalDialogOpen = false
                val nextUrl = input.text.toString().trim()
                if (nextUrl.startsWith("http://") || nextUrl.startsWith("https://")) {
                    store.serverUrl = nextUrl
                    loadServerPage()
                }
            }
            .setNeutralButton("Scan QR") { _, _ ->
                cameraPermLauncher.launch(android.Manifest.permission.CAMERA)
            }
            .setNegativeButton("Tutup") { _, _ ->
                internalDialogOpen = false
            }
            .show()
    }

    private fun launchQrScanner() {
        val options = ScanOptions().apply {
            setDesiredBarcodeFormats(ScanOptions.QR_CODE)
            setPrompt("Scan QR Server dari Proyektor / Guru")
            setBeepEnabled(false)
        }
        qrLauncher.launch(options)
    }

    override fun onDestroy() {
        cancelPendingChecks()
        try {
            unregisterReceiver(screenOffReceiver)
        } catch (_: Exception) {
        }
        super.onDestroy()
    }

    companion object {
        /** Tenggang sebelum kehilangan fokus dianggap pelanggaran (popup internal menutup lagi). */
        private const val FOCUS_LOSS_GRACE_MS = 2500L

        /** Tenggang sebelum Activity yang berhenti dianggap benar-benar ditinggalkan. */
        private const val BACKGROUND_GRACE_MS = 700L
    }

    inner class ExamJsBridge {
        @JavascriptInterface
        fun getSignedHeaders(method: String, pathOnly: String): String {
            val ts = (System.currentTimeMillis() / 1000).toString()
            val sig = store.computeHmacSignature(method, pathOnly, ts)
            return JSONObject().apply {
                put("x-app-signature", sig)
                put("x-app-timestamp", ts)
                put("x-device-id", store.deviceId)
            }.toString()
        }

        @JavascriptInterface
        // Jumlah & tipe parameter HARUS sama persis dengan pemanggil JS
        // (web/src: ExamBridge.onExamStarted(sessionId, sessionToken, lockOnScreenOff)). Kalau beda,
        // WebView melempar "Method not found" dan ujian tidak pernah terbuka.
        // PIN keluar tidak lagi dikirim server (B20), jadi pakai PIN lokal yang tersimpan.
        fun onExamStarted(sessionId: Long, sessionToken: String, lockOnScreenOff: Boolean) {
            store.startExamSession(sessionId, sessionToken, lockOnScreenOff)
            runOnUiThread {
                clearSystemClipboard()
                serverConfigBtn.visibility = View.GONE
                val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
                if (am.lockTaskModeState == ActivityManager.LOCK_TASK_MODE_NONE) {
                    try {
                        startLockTask()
                    } catch (_: Exception) {
                    }
                }
            }
        }

        @JavascriptInterface
        fun onExamFinished(sessionId: Long) {
            store.clearExamSession()
            runOnUiThread {
                serverConfigBtn.visibility = View.VISIBLE
                try {
                    stopLockTask()
                } catch (_: Exception) {
                }
            }
        }

        @JavascriptInterface
        fun onSessionLocked(sessionId: Long, reason: String) {
            store.markViolationLock(reason)
            runOnUiThread {
                openLockedOverlay()
            }
        }
    }
}
