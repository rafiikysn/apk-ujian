package id.cbt.exambrowser.security

import android.webkit.CookieManager
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Verifikasi PIN pengawas ke server.
 *
 * PIN ujian hidup di server (`exams.exit_pin`, diatur dari dashboard) dan sengaja TIDAK
 * pernah disimpan di perangkat. Artinya:
 *  - siswa tidak bisa menghafal PIN statis dari APK yang sama;
 *  - guru bisa mengganti PIN kapan saja, termasuk di tengah ujian;
 *  - menebak PIN dibatasi server (10 percobaan / 5 menit per sesi).
 *
 * Konsekuensinya: tanpa koneksi ke server, PIN tidak bisa dipakai. Jalan keluarnya adalah
 * tombol "Buka Kunci" di dashboard pengawas (juga lewat server).
 */
object ExitPinCheck {

    data class PinResult(val ok: Boolean, val message: String)

    fun verify(store: LocalSecurityStore, sessionId: Long, pin: String): PinResult {
        if (sessionId <= 0L) return PinResult(false, "Sesi tidak ditemukan. Minta guru membuka lewat dashboard.")
        if (store.sessionToken.isBlank()) {
            return PinResult(false, "Sesi perangkat ini tidak lengkap. Minta guru membuka lewat dashboard.")
        }
        return try {
            val path = "/api/student/sessions/$sessionId/verify-pin"
            val conn = (URL("${store.serverUrl}$path").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 5000
                readTimeout = 5000
                setRequestProperty("Content-Type", "application/json")
                val ts = (System.currentTimeMillis() / 1000).toString()
                setRequestProperty("x-app-timestamp", ts)
                setRequestProperty("x-device-id", store.deviceId)
                setRequestProperty("x-app-signature", store.computeHmacSignature("POST", path, ts))
                setRequestProperty("x-session-token", store.sessionToken)
                val cookie = CookieManager.getInstance().getCookie(store.serverUrl)
                if (!cookie.isNullOrBlank()) setRequestProperty("Cookie", cookie)
            }
            conn.outputStream.use { it.write(JSONObject().put("pin", pin).toString().toByteArray(Charsets.UTF_8)) }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() } ?: ""
            conn.disconnect()

            val json = runCatching { JSONObject(body) }.getOrNull()
            when {
                code == 200 && json?.optBoolean("ok") == true -> PinResult(true, "")
                code == 429 -> PinResult(false, json?.optString("error").orEmpty().ifBlank { "Terlalu banyak percobaan PIN." })
                json?.optString("error").orEmpty().isNotBlank() -> PinResult(false, json!!.optString("error"))
                else -> PinResult(false, "PIN ditolak server (HTTP $code).")
            }
        } catch (_: Exception) {
            PinResult(false, "Tidak bisa menghubungi server. Minta guru membuka lewat dashboard.")
        }
    }
}
