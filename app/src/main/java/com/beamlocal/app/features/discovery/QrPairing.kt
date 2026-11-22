package com.beamlocal.app.features.discovery

data class PairingPayload(
    val ip: String,
    val port: Int,
    val pin: String,
    val deviceId: String,
    val alias: String
)

object QrPairing {
    // Compact direct-connect token for strict college/office Wi-Fi routers with AP Isolation
    fun encode(ip: String, port: Int, pin: String, deviceId: String, alias: String): String {
        val safeAlias = alias.replace("|", " ").trim()
        return "GDROP|$ip|$port|$pin|$deviceId|$safeAlias"
    }

    fun decode(rawInput: String): PairingPayload? {
        val text = rawInput.trim()
        if (text.isEmpty()) return null

        if (text.startsWith("GDROP|")) {
            val p = text.split("|")
            if (p.size >= 4) {
                val ip = p[1].trim()
                val port = p[2].trim().toIntOrNull() ?: 8080
                val pin = p[3].trim()
                val id = p.getOrNull(4)?.trim().orEmpty().ifEmpty { "manual_$ip" }
                val alias = p.getOrNull(5)?.trim().orEmpty().ifEmpty { ip }
                if (ip.isNotEmpty() && pin.length == 4) {
                    return PairingPayload(ip, port, pin, id, alias)
                }
            }
            return null
        }

        // Also accepts simple manual entry like "192.168.1.14:8080:4820" or "192.168.1.14 4820"
        val cleaned = text.removePrefix("http://").removePrefix("https://")
        val tokens = cleaned.split(":", " ", "/").filter { it.isNotBlank() }
        return when {
            tokens.size >= 3 -> {
                val ip = tokens[0]
                val port = tokens[1].toIntOrNull() ?: 8080
                val pin = tokens[2]
                if (pin.length == 4) PairingPayload(ip, port, pin, "manual_$ip", ip) else null
            }
            tokens.size == 2 -> {
                val ip = tokens[0]
                val pin = tokens[1]
                if (pin.length == 4) PairingPayload(ip, 8080, pin, "manual_$ip", ip) else null
            }
            else -> null
        }
    }
}