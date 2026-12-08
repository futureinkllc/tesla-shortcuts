package com.futureink.teslashortcuts.data

import android.content.Context
import android.util.Base64
import com.futureink.teslashortcuts.tesla.protocol.LocalKey

enum class Region(val label: String, val fleetHost: String) {
    NORTH_AMERICA_ASIA_PACIFIC("North America / Asia-Pacific", "fleet-api.prd.na.vn.cloud.tesla.com"),
    EUROPE_MIDDLE_EAST_AFRICA("Europe / Middle East / Africa", "fleet-api.prd.eu.vn.cloud.tesla.com"),
}

/** Everything the app remembers between runs. Secrets go through [SecureStore]. */
class AppSettings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val secure = SecureStore(context)

    var clientId: String
        get() = prefs.getString("client_id", null) ?: DEFAULT_CLIENT_ID
        set(v) = prefs.edit().putString("client_id", v.trim()).apply()

    var clientSecret: String
        get() = secure.getString("client_secret") ?: ""
        set(v) = secure.putString("client_secret", v.trim())

    var domain: String
        get() = prefs.getString("domain", DEFAULT_DOMAIN) ?: DEFAULT_DOMAIN
        set(v) = prefs.edit().putString("domain", v.trim().removePrefix("https://").trimEnd('/')).apply()

    val redirectUri: String get() = "https://$domain/callback/"

    var region: Region
        get() = Region.entries.firstOrNull { it.name == prefs.getString("region", null) } ?: Region.NORTH_AMERICA_ASIA_PACIFIC
        set(v) = prefs.edit().putString("region", v.name).remove("fleet_host").apply()

    /** API host; starts at the region default and follows Tesla's "use base URL" redirects. */
    var fleetHost: String
        get() = prefs.getString("fleet_host", null) ?: region.fleetHost
        set(v) = prefs.edit().putString("fleet_host", v).apply()

    var domainRegistered: Boolean
        get() = prefs.getBoolean("domain_registered", false)
        set(v) = prefs.edit().putBoolean("domain_registered", v).apply()

    var useFahrenheit: Boolean
        get() = prefs.getBoolean("fahrenheit", false)
        set(v) = prefs.edit().putBoolean("fahrenheit", v).apply()

    // --- OAuth tokens ---
    var accessToken: String?
        get() = secure.getString("access_token")
        set(v) = secure.putString("access_token", v)

    var refreshToken: String?
        get() = secure.getString("refresh_token")
        set(v) = secure.putString("refresh_token", v)

    var accessTokenExpiresAt: Long
        get() = prefs.getLong("access_expires", 0)
        set(v) = prefs.edit().putLong("access_expires", v).apply()

    val signedIn: Boolean get() = refreshToken != null

    fun signOut() {
        accessToken = null
        refreshToken = null
        accessTokenExpiresAt = 0
    }

    // --- Vehicle ---
    var vin: String?
        get() = prefs.getString("vin", null)
        set(v) = prefs.edit().putString("vin", v).apply()

    var vehicleName: String?
        get() = prefs.getString("vehicle_name", null)
        set(v) = prefs.edit().putString("vehicle_name", v).apply()

    // --- Virtual key ---
    fun loadKey(): LocalKey? {
        val priv = secure.getBytes("key_private") ?: return null
        val pub = prefs.getString("key_public", null)?.let { Base64.decode(it, Base64.NO_WRAP) } ?: return null
        return try { LocalKey.fromEncoded(priv, pub) } catch (e: Exception) { null }
    }

    fun saveKey(key: LocalKey) {
        secure.putBytes("key_private", key.privatePkcs8())
        prefs.edit().putString("key_public", Base64.encodeToString(key.keyPair.public.encoded, Base64.NO_WRAP)).apply()
        clearSessionCache()
    }

    // --- Cached vehicle sessions (lets a shortcut skip the handshake) ---
    fun saveSession(vin: String, domain: Int, exported: ByteArray, atMillis: Long) {
        prefs.edit()
            .putString("session_${vin}_$domain", Base64.encodeToString(exported, Base64.NO_WRAP))
            .putLong("session_${vin}_${domain}_at", atMillis)
            .apply()
    }

    fun loadSession(vin: String, domain: Int): Pair<ByteArray, Long>? {
        val data = prefs.getString("session_${vin}_$domain", null) ?: return null
        return Base64.decode(data, Base64.NO_WRAP) to prefs.getLong("session_${vin}_${domain}_at", 0)
    }

    fun clearSessionCache() {
        val editor = prefs.edit()
        prefs.all.keys.filter { it.startsWith("session_") }.forEach { editor.remove(it) }
        editor.apply()
    }

    companion object {
        const val DEFAULT_DOMAIN = "futureinkllc.github.io"
        /** Public identifier of the Tesla developer app (not a secret). */
        const val DEFAULT_CLIENT_ID = "eb3812ef-b34f-4553-9904-7c6a5fd3ac94"
    }
}
