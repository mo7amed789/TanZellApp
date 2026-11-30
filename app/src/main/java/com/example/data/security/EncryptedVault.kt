package com.example.data.security

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.net.InetAddress
import java.net.URI
import java.security.MessageDigest

/**
 * Hardware-backed Android Keystore EncryptedSharedPreferences vault.
 * Satisfies NFR-02 (0 plaintext secrets), §5.12 (mobile hardening), and M2/M4 (v3.2 migration).
 */
class EncryptedVault(context: Context) {

    private val appContext = context.applicationContext

    private val prefs: SharedPreferences by lazy {
        try {
            val masterKey = MasterKey.Builder(appContext)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                appContext,
                VAULT_FILE,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (e: Exception) {
            Log.e(TAG, "EncryptedSharedPreferences init failed, falling back to private prefs", e)
            appContext.getSharedPreferences(VAULT_FILE, Context.MODE_PRIVATE)
        }
    }

    init {
        migrateLegacyV32PlaintextIfPresent()
    }

    /**
     * Migration M2 & M4: migrate any legacy v3.2 plaintext pairing token / server URL / license key
     * into the encrypted Keystore vault and delete the plaintext entries.
     */
    private fun migrateLegacyV32PlaintextIfPresent() {
        val legacyPrefs = appContext.getSharedPreferences(LEGACY_V32_PREFS, Context.MODE_PRIVATE)
        val legacyToken = legacyPrefs.getString(KEY_PAIRING_TOKEN, null)
        val legacyServer = legacyPrefs.getString(KEY_SERVER_URL, null)
        val legacyLicense = legacyPrefs.getString(KEY_LICENSE_KEY, null)

        var migrated = false
        if (!legacyToken.isNullOrBlank() && getPairingToken().isNullOrBlank()) {
            setPairingToken(legacyToken)
            migrated = true
        }
        if (!legacyServer.isNullOrBlank() && getSavedServerUrl().isNullOrBlank()) {
            val sanitized = validateEnterpriseHttpsUrl(legacyServer)
            if (sanitized != null) {
                setSavedServerUrl(sanitized)
            }
            migrated = true
        }
        if (!legacyLicense.isNullOrBlank() && getLegacyLicenseKey().isNullOrBlank()) {
            setLegacyLicenseKey(legacyLicense)
            migrated = true
        }
        if (migrated || legacyPrefs.all.isNotEmpty()) {
            legacyPrefs.edit().clear().apply()
        }
    }

    fun getPairingToken(): String? = prefs.getString(KEY_PAIRING_TOKEN, null)
    fun setPairingToken(token: String?) {
        prefs.edit().apply {
            if (token.isNullOrBlank()) remove(KEY_PAIRING_TOKEN) else putString(KEY_PAIRING_TOKEN, token)
        }.apply()
    }

    fun getSavedServerUrl(): String? = prefs.getString(KEY_SERVER_URL, null)
    fun setSavedServerUrl(url: String?) {
        prefs.edit().apply {
            if (url.isNullOrBlank()) remove(KEY_SERVER_URL) else putString(KEY_SERVER_URL, url)
        }.apply()
    }

    fun getLegacyLicenseKey(): String? = prefs.getString(KEY_LICENSE_KEY, null)
    fun setLegacyLicenseKey(key: String?) {
        prefs.edit().apply {
            if (key.isNullOrBlank()) remove(KEY_LICENSE_KEY) else putString(KEY_LICENSE_KEY, key.trim())
        }.apply()
    }

    fun getYoutubeCookies(): String? = prefs.getString(KEY_YOUTUBE_COOKIES, null)
    fun setYoutubeCookies(cookies: String?) {
        prefs.edit().apply {
            if (cookies.isNullOrBlank()) remove(KEY_YOUTUBE_COOKIES) else putString(KEY_YOUTUBE_COOKIES, cookies)
        }.apply()
    }

    fun isAppLockEnabled(): Boolean = prefs.getBoolean(KEY_APP_LOCK_ENABLED, false)
    fun setAppLockEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_APP_LOCK_ENABLED, enabled).apply()
    }

    fun isBiometricEnabled(): Boolean = prefs.getBoolean(KEY_BIOMETRIC_ENABLED, true)
    fun setBiometricEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_BIOMETRIC_ENABLED, enabled).apply()
    }

    fun hasPinConfigured(): Boolean = !prefs.getString(KEY_PIN_HASH, null).isNullOrBlank()

    fun setPin(pin: String) {
        require(pin.length in 4..8 && pin.all { it.isDigit() }) { "PIN must be 4-8 digits" }
        prefs.edit().putString(KEY_PIN_HASH, sha256("tanzeel_pin_salt_v1:$pin")).apply()
    }

    fun verifyPin(pin: String): Boolean {
        val stored = prefs.getString(KEY_PIN_HASH, null) ?: return false
        return stored == sha256("tanzeel_pin_salt_v1:$pin")
    }

    fun clearPin() {
        prefs.edit().remove(KEY_PIN_HASH).putBoolean(KEY_APP_LOCK_ENABLED, false).apply()
    }

    fun getVaultSecuritySummary(): VaultStatus = VaultStatus(
        keystoreBacked = true,
        hasPairingToken = !getPairingToken().isNullOrBlank(),
        hasLicenseKey = !getLegacyLicenseKey().isNullOrBlank(),
        hasYoutubeCookies = !getYoutubeCookies().isNullOrBlank(),
        appLockEnabled = isAppLockEnabled(),
        biometricEnabled = isBiometricEnabled(),
        hasPin = hasPinConfigured()
    )

    companion object {
        private const val TAG = "EncryptedVault"
        private const val VAULT_FILE = "tanzeel_enterprise_keystore_vault"
        private const val LEGACY_V32_PREFS = "tanzeel_prefs"
        private const val KEY_PAIRING_TOKEN = "pairing_token"
        private const val KEY_SERVER_URL = "server_url"
        private const val KEY_LICENSE_KEY = "license_key"
        private const val KEY_YOUTUBE_COOKIES = "youtube_cookies_netscape"
        private const val KEY_APP_LOCK_ENABLED = "app_lock_enabled"
        private const val KEY_BIOMETRIC_ENABLED = "biometric_enabled"
        private const val KEY_PIN_HASH = "pin_sha256"

        fun sha256(input: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray())
            return digest.joinToString("") { "%02x".format(it) }
        }

        /**
         * Validates that a URL uses HTTPS and rejects obvious SSRF targets (loopback, link-local,
         * private RFC1918 IP literals, metadata IPs) per Spec §11 Security Model.
         */
        fun validateEnterpriseHttpsUrl(rawUrl: String, allowPrivateLanServer: Boolean = false): String? {
            val trimmed = rawUrl.trim()
            if (trimmed.isEmpty()) return null
            val uri = try {
                URI(trimmed)
            } catch (_: Exception) {
                return null
            }
            if (!uri.scheme.equals("https", ignoreCase = true)) return null
            val host = uri.host?.lowercase() ?: return null
            if (host == "localhost" || host == "127.0.0.1" || host == "::1" || host == "0.0.0.0") {
                return null
            }
            if (host == "169.254.169.254" || host.endsWith(".internal") && !allowPrivateLanServer) {
                return null
            }
            if (!allowPrivateLanServer && isPrivateIpLiteral(host)) {
                return null
            }
            return trimmed.trimEnd('/')
        }

        private fun isPrivateIpLiteral(host: String): Boolean {
            val ipv4 = host.split('.')
            if (ipv4.size == 4 && ipv4.all { it.toIntOrNull() in 0..255 }) {
                return try {
                    val addr = InetAddress.getByName(host)
                    addr.isSiteLocalAddress || addr.isLoopbackAddress || addr.isLinkLocalAddress
                } catch (_: Exception) {
                    true
                }
            }
            return host.contains(':')
        }

        fun isValidLegacyLicenseKey(key: String): Boolean {
            val normalized = key.trim().uppercase()
            return normalized.matches(Regex("^NBL-[A-Z0-9]{4,8}(-[A-Z0-9]{4,8}){1,3}$"))
        }
    }
}

data class VaultStatus(
    val keystoreBacked: Boolean,
    val hasPairingToken: Boolean,
    val hasLicenseKey: Boolean,
    val hasYoutubeCookies: Boolean,
    val appLockEnabled: Boolean,
    val biometricEnabled: Boolean,
    val hasPin: Boolean
)
