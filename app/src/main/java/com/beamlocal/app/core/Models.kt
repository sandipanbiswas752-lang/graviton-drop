package com.beamlocal.app.core

import android.net.Uri

enum class AppSection(val label: String) {
    HOME("Home"),
    PC_LINK("PC Link & Chat"),
    RADAR("Phone File Share"),
    PICKER("Smart Files"),
    SETTINGS("Settings")
}

enum class FileCategory(val label: String) {
    DOCS("Docs"),
    PHOTOS("Photos"),
    VIDEOS("Videos"),
    AUDIO("Audio"),
    APPS("Apps")
}

enum class SortMode(val label: String) {
    DATE("Date"),
    SIZE("Size"),
    NAME("Name");

    fun next(): SortMode = when (this) {
        DATE -> SIZE
        SIZE -> NAME
        NAME -> DATE
    }
}

data class IndexedFile(
    val id: String,
    val name: String,
    val sizeBytes: Long,
    val mimeType: String,
    val uri: Uri,
    val modifiedMs: Long,
    val bucket: String,
    val category: FileCategory,
    val packageName: String? = null,
    val versionName: String? = null
)

data class PeerDevice(
    val deviceId: String,
    val alias: String,
    val ip: String,
    val port: Int,
    val lastSeenMs: Long,
    val isTrusted: Boolean = false,
    val isReady: Boolean = false,
    val isDirectHotspot: Boolean = false,
    val directSsid: String = "",
    val directPass: String = ""
)

data class DirectHostState(
    val isHosting: Boolean = false,
    val isJoining: Boolean = false,
    val ssid: String = "",
    val passphrase: String = "",
    val statusText: String = "",
    val connectedDirectIp: String = "",
    val bleAdvertising: Boolean = false
)

data class TrustedPeer(
    val deviceId: String,
    val alias: String,
    val token: String,
    val addedAt: Long
)

data class TrustedBrowser(
    val clientId: String,
    val name: String,
    val token: String,
    val addedAt: Long
)

data class ConnectedBrowser(
    val clientId: String,
    val name: String,
    val ip: String,
    val lastSeenMs: Long,
    val isTrusted: Boolean = false,
    val isOnline: Boolean = true
)

data class IncomingConnectionRequest(
    val requestId: String,
    val senderId: String,
    val senderAlias: String,
    val senderIp: String,
    val senderPort: Int = 8080,
    val createdAtMs: Long = System.currentTimeMillis()
)

data class TransferProgress(
    val isActive: Boolean = false,
    val fileName: String = "",
    val currentIndex: Int = 0,
    val totalFiles: Int = 0,
    val progress: Float = 0f,
    val speedMbps: Float = 0f,
    val statusText: String = "",
    val isReceiving: Boolean = false
)

data class SharedFileItem(
    val id: String,
    val name: String,
    val sizeBytes: Long,
    val mimeType: String,
    val uri: Uri
)

data class ReceivedFileItem(
    val id: String,
    val name: String,
    val sizeBytes: Long,
    val savedLocation: String,
    val timestamp: String,
    val mimeType: String = "application/octet-stream",
    val uri: Uri? = null,
    val senderAlias: String = ""
)

data class SentFileItem(
    val id: String,
    val name: String,
    val sizeBytes: Long,
    val peerAlias: String,
    val peerDeviceId: String,
    val timestamp: String,
    val mimeType: String = "application/octet-stream",
    val uri: Uri
)

data class ChatMessage(
    val id: String,
    val sender: String,
    val text: String,
    val timestamp: String,
    val epochMs: Long = System.currentTimeMillis(),
    val fileId: String? = null,
    val fileName: String? = null,
    val mimeType: String? = null,
    val senderType: String = "",
    val isPinned: Boolean = false
)

data class ChatSummary(
    val id: String,
    val title: String,
    val createdAt: Long,
    val updatedAt: Long,
    val peerKey: String? = null,
    val deviceType: String = "GENERAL"
)

enum class ChatRetention(val label: String, val fullLabel: String, val maxAgeMs: Long) {
    DAYS_3("3D", "3 Days", 3L * 86_400_000L),
    DAYS_10("10D", "10 Days", 10L * 86_400_000L),
    DAYS_15("15D", "15 Days", 15L * 86_400_000L),
    MONTH_1("1M", "1 Month", 30L * 86_400_000L),
    MONTH_3("3M", "3 Months", 90L * 86_400_000L),
    MONTH_6("6M", "6 Months", 180L * 86_400_000L),
    NEVER("Never", "Never", Long.MAX_VALUE)
}

data class ServerState(
    val isRunning: Boolean = false,
    val url: String = "",
    val stableUrl: String = "",
    val pin: String = "",
    val statusNote: String = "Offline",
    val connectedClient: String = "",
    val isWaitingForNetwork: Boolean = false
)