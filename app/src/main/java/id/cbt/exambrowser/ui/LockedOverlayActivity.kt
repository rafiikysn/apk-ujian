package id.cbt.exambrowser.ui

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.webkit.CookieManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import id.cbt.exambrowser.security.LocalSecurityStore
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

class LockedOverlayActivity : AppCompatActivity() {

    private lateinit var store: LocalSecurityStore
    private lateinit var statusText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = LocalSecurityStore(this)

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
        }

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(0xFF7F1D1D.toInt())
            setPadding(64, 64, 64, 64)
        }

        val title = TextView(this).apply {
            text = "SESI UJIAN TERKUNCI"
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 22f
            gravity = Gravity.CENTER
        }

        statusText = TextView(this).apply {
            text = "Terdeteksi keluar aplikasi / fokus hilang / layar dimatikan (${store.lockReason}).\n\nHubungi Ibu/Bapak Guru untuk membuka kunci di Dashboard Pengawas, lalu klik tombol di bawah."
            setTextColor(0xFFFECACA.toInt())
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding(0, 32, 0, 48)
        }

        val checkBtn = Button(this).apply {
            text = "Cek Status Reset Guru"
            setOnClickListener { checkServerUnlockStatus() }
        }

        val pinBtn = Button(this).apply {
            text = "Buka Darurat (PIN Pengawas)"
            setOnClickListener { showPinDialog() }
        }

        layout.addView(title)
        layout.addView(statusText)
        layout.addView(checkBtn)
        layout.addView(pinBtn)
        setContentView(layout)
        hideSystemBars()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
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

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        return when (event.keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP,
            KeyEvent.KEYCODE_VOLUME_DOWN,
            KeyEvent.KEYCODE_VOLUME_MUTE,
            KeyEvent.KEYCODE_BACK -> true
            else -> super.dispatchKeyEvent(event)
        }
    }

    private fun checkServerUnlockStatus() {
        val sessionId = store.activeSessionId
        if (sessionId <= 0L) {
            Toast.makeText(this, "Sesi tidak ditemukan. Gunakan PIN Pengawas.", Toast.LENGTH_SHORT).show()
            return
        }

        thread {
            try {
                val path = "/api/student/sessions/$sessionId/status"
                val conn = (URL("${store.serverUrl}$path").openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 4000
                    readTimeout = 4000
                    val ts = (System.currentTimeMillis() / 1000).toString()
                    setRequestProperty("x-app-timestamp", ts)
                    setRequestProperty("x-device-id", store.deviceId)
                    setRequestProperty("x-app-signature", store.computeHmacSignature("GET", path, ts))
                    val cookie = CookieManager.getInstance().getCookie(store.serverUrl)
                    if (!cookie.isNullOrBlank()) setRequestProperty("Cookie", cookie)
                }
                val code = conn.responseCode
                val body = if (code in 200..299) conn.inputStream.bufferedReader().readText() else ""
                conn.disconnect()

                if (code == 200) {
                    val json = JSONObject(body)
                    val status = json.optString("status", "LOCKED")
                    runOnUiThread {
                        if (status != "LOCKED") {
                            store.clearExamSession()
                            val intent = Intent(this, ExamActivity::class.java)
                            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                            startActivity(intent)
                            finish()
                        } else {
                            Toast.makeText(this, "Masih terkunci di server.", Toast.LENGTH_SHORT).show()
                        }
                    }
                } else {
                    runOnUiThread {
                        Toast.makeText(this, "Gagal cek status (HTTP $code).", Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (_: Exception) {
                runOnUiThread {
                    Toast.makeText(this, "Tidak bisa terhubung ke server.", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun showPinDialog() {
        val pinInput = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            hint = "PIN Pengawas"
        }
        AlertDialog.Builder(this)
            .setTitle("Buka Kunci Darurat")
            .setView(pinInput)
            .setPositiveButton("Buka") { _, _ ->
                if (pinInput.text.toString().trim() == store.exitPin) {
                    store.clearExamSession()
                    val intent = Intent(this, ExamActivity::class.java)
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                    startActivity(intent)
                    finish()
                } else {
                    Toast.makeText(this, "PIN Pengawas salah.", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Batal", null)
            .show()
    }
}
