package com.beamlocal.app.features.discovery

import android.content.Context
import android.os.Build
import android.provider.Settings
import com.beamlocal.app.core.TrustedPeer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

class TrustStore {
    private var appContext: Context? = null

    private val _deviceId = MutableStateFlow("")
    val deviceId: StateFlow<String> = _deviceId.asStateFlow()

    private val _deviceAlias = MutableStateFlow(Build.MODEL ?: "Android")
    val deviceAlias: StateFlow<String> = _deviceAlias.asStateFlow()

    private val _useDarkGraphite = MutableStateFlow(false)
    val useDarkGraphite: StateFlow<Boolean> = _useDarkGraphite.asStateFlow()

    private val _startOnPcLink = MutableStateFlow(false)
    val startOnPcLink: StateFlow<Boolean> = _startOnPcLink.asStateFlow()

    private val _trustedPeers = MutableStateFlow<List<TrustedPeer>>(emptyList())
    val trustedPeers: StateFlow<List<TrustedPeer>> = _trustedPeers.asStateFlow()

    @Synchronized
    fun init(context: Context) {
        if (appContext != null) return
        appContext = context.applicationContext
        val prefs = context.getSharedPreferences("graviton_prefs", Context.MODE_PRIVATE)

        val storedId = prefs.getString("device_id", null) ?: UUID.randomUUID().toString().replace("-", "").take(12).also {
            prefs.edit().putString("device_id", it).apply()
        }
        _deviceId.value = storedId

        val rawModel = (Build.MODEL ?: "Android").trim()
        val savedAlias = prefs.getString("device_alias", null)
        val resolvedAlias = if (savedAlias.isNullOrBlank() || savedAlias == rawModel) {
            resolveFriendlyDeviceName(context).also {
                prefs.edit().putString("device_alias", it).apply()
            }
        } else {
            savedAlias
        }
        _deviceAlias.value = resolvedAlias
        _useDarkGraphite.value = prefs.getBoolean("use_dark_graphite", false)
        _startOnPcLink.value = prefs.getBoolean("start_on_pc_link", false)
        loadTrustedPeers()
    }

    private fun resolveFriendlyDeviceName(context: Context): String {
        val model = (Build.MODEL ?: "Android").trim()
        val sysName = runCatching {
            Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)
        }.getOrNull()?.trim().orEmpty()

        val friendly = when {
            sysName.isNotEmpty() && !sysName.equals(model, ignoreCase = true) -> {
                if (sysName.contains(model, ignoreCase = true)) sysName else "$sysName ($model)"
            }
            else -> {
                val mfr = (Build.MANUFACTURER ?: "").trim().replaceFirstChar { it.uppercase() }
                if (mfr.isNotEmpty() && !model.startsWith(mfr, ignoreCase = true)) "$mfr $model" else model
            }
        }
        return friendly.take(36)
    }

    fun setAlias(newAlias: String) {
        val clean = newAlias.trim().take(36)
        if (clean.isEmpty()) return
        _deviceAlias.value = clean
        appContext?.getSharedPreferences("graviton_prefs", Context.MODE_PRIVATE)
            ?.edit()?.putString("device_alias", clean)?.apply()
    }

    fun setDarkGraphite(enabled: Boolean) {
        _useDarkGraphite.value = enabled
        appContext?.getSharedPreferences("graviton_prefs", Context.MODE_PRIVATE)
            ?.edit()?.putBoolean("use_dark_graphite", enabled)?.apply()
    }

    fun setStartOnPcLink(enabled: Boolean) {
        _startOnPcLink.value = enabled
        appContext?.getSharedPreferences("graviton_prefs", Context.MODE_PRIVATE)
            ?.edit()?.putBoolean("start_on_pc_link", enabled)?.apply()
    }

    @Synchronized
    fun saveTrustedPeer(peerId: String, alias: String, token: String) {
        if (peerId.isBlank() || token.isBlank()) return
        val entry = TrustedPeer(
            deviceId = peerId,
            alias = alias.ifBlank { "Peer Device" },
            token = token,
            addedAt = System.currentTimeMillis()
        )
        _trustedPeers.value = listOf(entry) + _trustedPeers.value.filterNot { it.deviceId == peerId }
        persistTrustedPeers()
    }

    @Synchronized
    fun removeTrustedPeer(peerId: String) {
        _trustedPeers.value = _trustedPeers.value.filterNot { it.deviceId == peerId }
        persistTrustedPeers()
    }

    fun findTrusted(peerId: String): TrustedPeer? {
        return _trustedPeers.value.firstOrNull { it.deviceId == peerId }
    }

    fun verifyIncomingTrust(peerId: String?, token: String?): Boolean {
        if (peerId.isNullOrBlank() || token.isNullOrBlank()) return false
        return _trustedPeers.value.any { it.deviceId == peerId && it.token == token }
    }

    fun generateTrustToken(): String {
        return UUID.randomUUID().toString().replace("-", "")
    }

    private fun loadTrustedPeers() {
        val raw = appContext?.getSharedPreferences("graviton_prefs", Context.MODE_PRIVATE)
            ?.getString("trusted_peers_json", null) ?: return
        try {
            val arr = JSONArray(raw)
            val list = mutableListOf<TrustedPeer>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list.add(
                    TrustedPeer(
                        deviceId = o.getString("id"),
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
                    .put("id", p.deviceId)
                    .put("alias", p.alias)
                    .put("token", p.token)
                    .put("addedAt", p.addedAt)
            )
        }
        appContext?.getSharedPreferences("graviton_prefs", Context.MODE_PRIVATE)
            ?.edit()?.putString("trusted_peers_json", arr.toString())?.apply()
    }
}