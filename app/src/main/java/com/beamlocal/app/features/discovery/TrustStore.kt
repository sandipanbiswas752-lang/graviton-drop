package com.beamlocal.app.features.discovery

import android.content.Context
import android.os.Build
import com.beamlocal.app.core.AppRegistry
import com.beamlocal.app.core.TrustedBrowser
import com.beamlocal.app.core.TrustedPeer
import com.beamlocal.app.features.indexer.WhatsAppMediaBridge
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID

class TrustStore {
    private val _deviceId = MutableStateFlow("")
    val deviceId: StateFlow<String> = _deviceId.asStateFlow()

    private val _deviceAlias = MutableStateFlow("")
    val deviceAlias: StateFlow<String> = _deviceAlias.asStateFlow()

    private val _useDarkGraphite = MutableStateFlow(false)
    val useDarkGraphite: StateFlow<Boolean> = _useDarkGraphite.asStateFlow()

    private val _startOnPcLink = MutableStateFlow(false)
    val startOnPcLink: StateFlow<Boolean> = _startOnPcLink.asStateFlow()

    private val _autoStartPcLink = MutableStateFlow(true)
    val autoStartPcLink: StateFlow<Boolean> = _autoStartPcLink.asStateFlow()

    private val _autoHideUrlOnConnect = MutableStateFlow(true)
    val autoHideUrlOnConnect: StateFlow<Boolean> = _autoHideUrlOnConnect.asStateFlow()

    // Opt-in offline bridge: lets connected PC Link browser pull WhatsApp Docs, Photos, Videos & Voice Notes
    private val _shareWhatsAppToPc = MutableStateFlow(false)
    val shareWhatsAppToPc: StateFlow<Boolean> = _shareWhatsAppToPc.asStateFlow()

    // "SAND" (WhatsApp Warm), "MINT" (WhatsApp Green), "SKY" (Cool Slate), "MINIMAL" (Flat)
    private val _chatWallpaper = MutableStateFlow("SAND")
    val chatWallpaper: StateFlow<String> = _chatWallpaper.asStateFlow()

    private val _trustedPeers = MutableStateFlow<List<TrustedPeer>>(emptyList())
    val trustedPeers: StateFlow<List<TrustedPeer>> = _trustedPeers.asStateFlow()

    private val _trustedBrowsers = MutableStateFlow<List<TrustedBrowser>>(emptyList())
    val trustedBrowsers: StateFlow<List<TrustedBrowser>> = _trustedBrowsers.asStateFlow()

    private var appContext: Context? = null
    private val secureRandom = SecureRandom()

    @Synchronized
    fun init(context: Context) {
        if (appContext != null) return
        appContext = context.applicationContext
        val prefs = context.getSharedPreferences("graviton_prefs", Context.MODE_PRIVATE)

        val savedId = prefs.getString("device_id", null) ?: UUID.randomUUID().toString()
            .replace("-", "")
            .take(12)
            .also { prefs.edit().putString("device_id", it).apply() }
        _deviceId.value = savedId

        val defaultAlias = "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}".trim()
        _deviceAlias.value = prefs.getString("device_alias", null)?.takeIf { it.isNotBlank() } ?: defaultAlias
        _useDarkGraphite.value = prefs.getBoolean("dark_graphite", false)
        _startOnPcLink.value = prefs.getBoolean("start_on_pc_link", false)
        _autoStartPcLink.value = prefs.getBoolean("auto_start_pc_link", true)
        _autoHideUrlOnConnect.value = prefs.getBoolean("auto_hide_url_on_connect", true)
        _shareWhatsAppToPc.value = prefs.getBoolean("share_whatsapp_to_pc", false)
        _chatWallpaper.value = prefs.getString("chat_wallpaper", "SAND") ?: "SAND"

        loadTrustedPeers()
        loadTrustedBrowsers()
    }

    fun setAlias(newAlias: String) {
        val clean = newAlias.trim().take(36)
        if (clean.isEmpty()) return
        _deviceAlias.value = clean
        prefs()?.edit()?.putString("device_alias", clean)?.apply()
        AppRegistry.bumpStateVersion()
    }

    fun setDarkGraphite(enabled: Boolean) {
        _useDarkGraphite.value = enabled
        prefs()?.edit()?.putBoolean("dark_graphite", enabled)?.apply()
    }

    fun setStartOnPcLink(enabled: Boolean) {
        _startOnPcLink.value = enabled
        prefs()?.edit()?.putBoolean("start_on_pc_link", enabled)?.apply()
    }

    fun setAutoStartPcLink(enabled: Boolean) {
        _autoStartPcLink.value = enabled
        prefs()?.edit()?.putBoolean("auto_start_pc_link", enabled)?.apply()
    }

    fun setAutoHideUrlOnConnect(enabled: Boolean) {
        _autoHideUrlOnConnect.value = enabled
        prefs()?.edit()?.putBoolean("auto_hide_url_on_connect", enabled)?.apply()
    }

    fun setShareWhatsAppToPc(enabled: Boolean) {
        _shareWhatsAppToPc.value = enabled
        prefs()?.edit()?.putBoolean("share_whatsapp_to_pc", enabled)?.apply()
        if (!enabled) {
            WhatsAppMediaBridge.clearCache()
        }
        AppRegistry.bumpStateVersion()
    }

    fun setChatWallpaper(style: String) {
        val normalized = style.uppercase()
        _chatWallpaper.value = normalized
        prefs()?.edit()?.putString("chat_wallpaper", normalized)?.apply()
    }

    fun generateTrustToken(): String {
        val bytes = ByteArray(16)
        secureRandom.nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun generateBrowserTrustToken(): String {
        val bytes = ByteArray(32)
        secureRandom.nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    @Synchronized
    fun saveTrustedPeer(deviceId: String, alias: String, token: String) {
        if (deviceId.isBlank() || token.isBlank()) return
        val entry = TrustedPeer(
            deviceId = deviceId,
            alias = alias.ifBlank { "Graviton Phone" },
            token = token,
            addedAt = System.currentTimeMillis()
        )
        _trustedPeers.value = listOf(entry) + _trustedPeers.value.filterNot { it.deviceId == deviceId }
        persistTrustedPeers()
    }

    @Synchronized
    fun removeTrustedPeer(deviceId: String) {
        _trustedPeers.value = _trustedPeers.value.filterNot { it.deviceId == deviceId }
        persistTrustedPeers()
    }

    fun findTrusted(deviceId: String): TrustedPeer? {
        return _trustedPeers.value.firstOrNull { it.deviceId == deviceId }
    }

    fun verifyIncomingTrust(peerId: String?, token: String?): Boolean {
        if (peerId.isNullOrBlank() || token.isNullOrBlank()) return false
        val saved = findTrusted(peerId) ?: return false
        return MessageDigest.isEqual(
            saved.token.toByteArray(Charsets.UTF_8),
            token.toByteArray(Charsets.UTF_8)
        )
    }

    @Synchronized
    fun trustBrowser(clientId: String, name: String): TrustedBrowser {
        val cleanId = clientId.trim()
        val cleanName = name.trim().take(38).ifEmpty { "PC Browser" }
        val existing = _trustedBrowsers.value.firstOrNull { it.clientId == cleanId }
        val entry = TrustedBrowser(
            clientId = cleanId,
            name = cleanName,
            token = existing?.token ?: generateBrowserTrustToken(),
            addedAt = existing?.addedAt ?: System.currentTimeMillis()
        )
        _trustedBrowsers.value = listOf(entry) + _trustedBrowsers.value.filterNot { it.clientId == cleanId }
        persistTrustedBrowsers()
        AppRegistry.bumpStateVersion()
        return entry
    }

    @Synchronized
    fun untrustBrowser(clientId: String) {
        val cleanId = clientId.trim()
        if (cleanId.isEmpty()) return
        val next = _trustedBrowsers.value.filterNot { it.clientId == cleanId }
        if (next.size != _trustedBrowsers.value.size) {
            _trustedBrowsers.value = next
            persistTrustedBrowsers()
            AppRegistry.bumpStateVersion()
        }
    }

    fun findTrustedBrowser(clientId: String?): TrustedBrowser? {
        if (clientId.isNullOrBlank()) return null
        val cleanId = clientId.trim()
        return _trustedBrowsers.value.firstOrNull { it.clientId == cleanId }
    }

    fun isBrowserTrusted(clientId: String?): Boolean = findTrustedBrowser(clientId) != null

    fun verifyTrustedBrowser(clientId: String?, token: String?): Boolean {
        if (clientId.isNullOrBlank() || token.isNullOrBlank()) return false
        val saved = findTrustedBrowser(clientId) ?: return false
        return MessageDigest.isEqual(
            saved.token.toByteArray(Charsets.UTF_8),
            token.trim().toByteArray(Charsets.UTF_8)
        )
    }

    private fun prefs() = appContext?.getSharedPreferences("graviton_prefs", Context.MODE_PRIVATE)

    private fun loadTrustedPeers() {
        val raw = prefs()?.getString("trusted_peers_json", null) ?: return
        try {
            val arr = JSONArray(raw)
            val list = mutableListOf<TrustedPeer>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list.add(
                    TrustedPeer(
                        deviceId = o.getString("deviceId"),
                        alias = o.optString("alias", "Peer"),
                        token = o.getString("token"),
                        addedAt = o.optLong("addedAt", 0L)
                    )
                )
            }
            _trustedPeers.value = list
        } catch (_: Exception) {
            _trustedPeers.value = emptyList()
        }
    }

    private fun persistTrustedPeers() {
        val arr = JSONArray()
        _trustedPeers.value.forEach { p ->
            arr.put(
                JSONObject()
                    .put("deviceId", p.deviceId)
                    .put("alias", p.alias)
                    .put("token", p.token)
                    .put("addedAt", p.addedAt)
            )
        }
        prefs()?.edit()?.putString("trusted_peers_json", arr.toString())?.commit()
    }

    private fun loadTrustedBrowsers() {
        val raw = prefs()?.getString("trusted_browsers_json", null) ?: return
        try {
            val arr = JSONArray(raw)
            val list = mutableListOf<TrustedBrowser>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val cid = o.optString("clientId", "").trim()
                val tok = o.optString("token", "").trim()
                if (cid.isEmpty() || tok.isEmpty()) continue
                list.add(
                    TrustedBrowser(
                        clientId = cid,
                        name = o.optString("name", "PC Browser"),
                        token = tok,
                        addedAt = o.optLong("addedAt", 0L)
                    )
                )
            }
            _trustedBrowsers.value = list
        } catch (_: Exception) {
            _trustedBrowsers.value = emptyList()
        }
    }

    private fun persistTrustedBrowsers() {
        val arr = JSONArray()
        _trustedBrowsers.value.forEach { b ->
            arr.put(
                JSONObject()
                    .put("clientId", b.clientId)
                    .put("name", b.name)
                    .put("token", b.token)
                    .put("addedAt", b.addedAt)
            )
        }
        prefs()?.edit()?.putString("trusted_browsers_json", arr.toString())?.commit()
    }
}