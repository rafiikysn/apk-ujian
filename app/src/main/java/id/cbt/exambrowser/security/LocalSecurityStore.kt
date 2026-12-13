package id.cbt.exambrowser.security

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import id.cbt.exambrowser.BuildConfig
import java.util.UUID
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

class LocalSecurityStore(context: Context) {

    private val prefs: SharedPreferences

    init {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()

        prefs = EncryptedSharedPreferences.create(
            context,
            "cbt_secure_state",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )

        if (prefs.getString(KEY_DEVICE_ID, null).isNullOrBlank()) {
            prefs.edit().putString(KEY_DEVICE_ID, UUID.randomUUID().toString()).apply()
        }
    }

    var serverUrl: String
        get() = prefs.getString(KEY_SERVER_URL, BuildConfig.DEFAULT_SERVER_URL)
            ?: BuildConfig.DEFAULT_SERVER_URL
        set(value) {
            prefs.edit().putString(KEY_SERVER_URL, value.trim().trimEnd('/')).apply()
        }

    val deviceId: String
        get() = prefs.getString(KEY_DEVICE_ID, "") ?: ""

    var examActive: Boolean
        get() = prefs.getBoolean(KEY_EXAM_ACTIVE, false)
        set(value) {
            prefs.edit().putBoolean(KEY_EXAM_ACTIVE, value).apply()
        }

    var activeSessionId: Long
        get() = prefs.getLong(KEY_SESSION_ID, 0L)
        set(value) {
            prefs.edit().putLong(KEY_SESSION_ID, value).apply()
        }

    /**
     * Token sesi perangkat dari server. WAJIB dikirim di header `x-session-token` pada
     * heartbeat/status; tanpa ini server membalas 403, sehingga pelanggaran tidak pernah
     * tercatat dan tombol "Buka Kunci" di dashboard tidak bisa dibaca aplikasi.
     */
    var sessionToken: String
        get() = prefs.getString(KEY_SESSION_TOKEN, "") ?: ""
        set(value) {
            prefs.edit().putString(KEY_SESSION_TOKEN, value).apply()
        }

    var lockOnScreenOff: Boolean
        get() = prefs.getBoolean(KEY_LOCK_ON_SCREEN_OFF, true)
        set(value) {
            prefs.edit().putBoolean(KEY_LOCK_ON_SCREEN_OFF, value).apply()
        }

    var violationLocked: Boolean
        get() = prefs.getBoolean(KEY_VIOLATION_LOCKED, false)
        set(value) {
            prefs.edit().putBoolean(KEY_VIOLATION_LOCKED, value).apply()
        }

    var lockReason: String
        get() = prefs.getString(KEY_LOCK_REASON, "") ?: ""
        set(value) {
            prefs.edit().putString(KEY_LOCK_REASON, value).apply()
        }

    fun startExamSession(sessionId: Long, sessionToken: String, lockOnScreenOff: Boolean) {
        prefs.edit()
            .putBoolean(KEY_EXAM_ACTIVE, true)
            .putLong(KEY_SESSION_ID, sessionId)
            .putString(KEY_SESSION_TOKEN, sessionToken)
            .putBoolean(KEY_LOCK_ON_SCREEN_OFF, lockOnScreenOff)
            .putBoolean(KEY_VIOLATION_LOCKED, false)
            .putString(KEY_LOCK_REASON, "")
            .apply()
    }

    fun markViolationLock(reason: String) {
        prefs.edit()
            .putBoolean(KEY_VIOLATION_LOCKED, true)
            .putString(KEY_LOCK_REASON, reason)
            .apply()
    }

    fun clearExamSession() {
        prefs.edit()
            .putBoolean(KEY_EXAM_ACTIVE, false)
            .putLong(KEY_SESSION_ID, 0L)
            .putString(KEY_SESSION_TOKEN, "")
            .putBoolean(KEY_VIOLATION_LOCKED, false)
            .putString(KEY_LOCK_REASON, "")
            .apply()
    }

    fun computeHmacSignature(method: String, pathOnly: String, timestampSec: String): String {
        val message = "${method.uppercase()}:$pathOnly:$timestampSec:$deviceId"
        val mac = Mac.getInstance("HmacSHA256")
        val secretKey = SecretKeySpec(BuildConfig.APP_SHARED_SECRET.toByteArray(Charsets.UTF_8), "HmacSHA256")
        mac.init(secretKey)
        return mac.doFinal(message.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val KEY_SERVER_URL = "server_url"
        private const val KEY_DEVICE_ID = "device_id"
        private const val KEY_EXAM_ACTIVE = "exam_active"
        private const val KEY_SESSION_ID = "session_id"
        private const val KEY_SESSION_TOKEN = "session_token"
        private const val KEY_LOCK_ON_SCREEN_OFF = "lock_on_screen_off"
        private const val KEY_VIOLATION_LOCKED = "violation_locked"
        private const val KEY_LOCK_REASON = "lock_reason"
    }
}
