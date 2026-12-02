package com.beamlocal.app.features.transfer

import android.content.Context
import com.beamlocal.app.core.ChatMessage
import com.beamlocal.app.core.ChatRetention
import com.beamlocal.app.core.ChatSummary
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

data class ChatRestoreStats(
    val chatsCount: Int,
    val addedMessages: Int
)

class ChatRelay {
    @Volatile
    var onDataChanged: (() -> Unit)? = null

    private val _chats = MutableStateFlow<List<ChatSummary>>(emptyList())
    val chats: StateFlow<List<ChatSummary>> = _chats.asStateFlow()

    private val _activeChatId = MutableStateFlow("")
    val activeChatId: StateFlow<String> = _activeChatId.asStateFlow()

    private val _messages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val messages: StateFlow<List<ChatMessage>> = _messages.asStateFlow()

    private val _retention = MutableStateFlow(ChatRetention.NEVER)
    val retention: StateFlow<ChatRetention> = _retention.asStateFlow()

    private var appContext: Context? = null
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    private val titleFormat = SimpleDateFormat("MMM dd · HH:mm", Locale.getDefault())

    @Synchronized
    fun init(context: Context) {
        if (appContext != null) return
        appContext = context.applicationContext
        val prefs = context.getSharedPreferences("graviton_prefs", Context.MODE_PRIVATE)
        val savedRet = prefs.getString("chat_retention", ChatRetention.NEVER.name)
        _retention.value = runCatching { ChatRetention.valueOf(savedRet ?: "") }
            .getOrDefault(ChatRetention.NEVER)

        loadIndexAndPrune()
        if (_chats.value.isEmpty()) {
            createNewChat("Main Chat", notifyChange = false)
        } else {
            val savedActive = prefs.getString("active_chat_id", null)
            val target = _chats.value.firstOrNull { it.id == savedActive } ?: _chats.value.first()
            switchChat(target.id)
        }
    }

    @Synchronized
    fun isEmptyFreshState(): Boolean {
        if (_chats.value.isEmpty()) return true
        return _chats.value.all { loadChatMessagesRaw(it.id).isEmpty() }
    }

    fun activeChatSummary(): ChatSummary? {
        val id = _activeChatId.value
        return _chats.value.firstOrNull { it.id == id }
    }

    fun activeChatTitle(): String {
        return activeChatSummary()?.title ?: "Main Chat"
    }

    // Reuses an existing chat for a known phone/browser, or opens a brand-new named thread automatically
    @Synchronized
    fun ensureDeviceChat(
        peerKey: String,
        displayName: String,
        deviceType: String,
        autoSwitch: Boolean = true
    ): ChatSummary {
        val cleanKey = peerKey.trim()
        val cleanTitle = displayName.trim().take(38).ifEmpty {
            if (deviceType == "LAPTOP") "Laptop Browser" else "Nearby Phone"
        }
        val cleanType = deviceType.uppercase(Locale.US).ifEmpty { "GENERAL" }
        val now = System.currentTimeMillis()

        val existing = _chats.value.firstOrNull { it.peerKey == cleanKey }
            ?: _chats.value.firstOrNull {
                it.peerKey == null &&
                    it.title.equals(cleanTitle, ignoreCase = true)
            }

        if (existing != null) {
            val updated = existing.copy(
                title = cleanTitle,
                peerKey = cleanKey,
                deviceType = cleanType,
                updatedAt = now
            )
            if (updated != existing) {
                _chats.value = listOf(updated) + _chats.value.filterNot { it.id == existing.id }
                saveIndex()
            }
            if (autoSwitch && _activeChatId.value != updated.id) {
                switchChat(updated.id)
            }
            return updated
        }

        // If the only thread is a blank default "Main Chat", upgrade it cleanly instead of leaving an orphan thread
        val only = _chats.value.singleOrNull()
        if (only != null &&
            only.peerKey == null &&
            only.title == "Main Chat" &&
            loadChatMessagesRaw(only.id).isEmpty()
        ) {
            val upgraded = only.copy(
                title = cleanTitle,
                peerKey = cleanKey,
                deviceType = cleanType,
                updatedAt = now
            )
            _chats.value = listOf(upgraded)
            saveIndex()
            if (autoSwitch) switchChat(upgraded.id)
            onDataChanged?.invoke()
            return upgraded
        }

        val summary = ChatSummary(
            id = UUID.randomUUID().toString().take(8),
            title = cleanTitle,
            createdAt = now,
            updatedAt = now,
            peerKey = cleanKey,
            deviceType = cleanType
        )
        _chats.value = listOf(summary) + _chats.value
        saveIndex()
        saveChatMessages(summary.id, emptyList())
        if (autoSwitch) {
            _activeChatId.value = summary.id
            _messages.value = emptyList()
            saveActivePref(summary.id)
        }
        onDataChanged?.invoke()
        return summary
    }

    @Synchronized
    fun createNewChat(
        customTitle: String? = null,
        notifyChange: Boolean = true,
        peerKey: String? = null,
        deviceType: String = "GENERAL"
    ): ChatSummary {
        val now = System.currentTimeMillis()
        val cleanTitle = customTitle?.trim()?.takeIf { it.isNotEmpty() }
            ?: "Chat ${titleFormat.format(Date(now))}"
        val summary = ChatSummary(
            id = UUID.randomUUID().toString().take(8),
            title = cleanTitle,
            createdAt = now,
            updatedAt = now,
            peerKey = peerKey,
            deviceType = deviceType
        )
        _chats.value = listOf(summary) + _chats.value
        _activeChatId.value = summary.id
        _messages.value = emptyList()
        saveActivePref(summary.id)
        saveIndex()
        saveChatMessages(summary.id, emptyList())
        if (notifyChange) onDataChanged?.invoke()
        return summary
    }

    @Synchronized
    fun switchChat(chatId: String): Boolean {
        val target = _chats.value.firstOrNull { it.id == chatId } ?: return false
        _activeChatId.value = target.id
        saveActivePref(target.id)
        _messages.value = loadChatMessages(target.id)
        return true
    }

    @Synchronized
    fun deleteChat(chatId: String) {
        chatFile(chatId)?.delete()
        val remaining = _chats.value.filterNot { it.id == chatId }
        _chats.value = remaining
        saveIndex()
        if (_activeChatId.value == chatId) {
            if (remaining.isNotEmpty()) {
                switchChat(remaining.first().id)
            } else {
                createNewChat("Main Chat", notifyChange = false)
            }
        }
        onDataChanged?.invoke()
    }

    @Synchronized
    fun addMessage(
        sender: String,
        rawText: String,
        fileId: String? = null,
        fileName: String? = null,
        mimeType: String? = null,
        senderType: String = "",
        targetChatId: String? = null
    ) {
        val normalized = rawText.replace("\r\n", "\n").replace("\r", "\n")
        if (normalized.isBlank() && fileId == null) return

        if (_activeChatId.value.isEmpty()) createNewChat("Main Chat", notifyChange = false)
        val resolvedChatId = targetChatId?.takeIf { id -> _chats.value.any { it.id == id } }
            ?: _activeChatId.value
        val now = System.currentTimeMillis()
        val resolvedType = resolveSenderType(sender, senderType)

        val msg = ChatMessage(
            id = UUID.randomUUID().toString().take(8),
            sender = sender,
            text = normalized,
            timestamp = timeFormat.format(Date(now)),
            epochMs = now,
            fileId = fileId,
            fileName = fileName,
            mimeType = mimeType,
            senderType = resolvedType
        )

        if (resolvedChatId == _activeChatId.value) {
            val updatedMsgs = _messages.value + msg
            _messages.value = updatedMsgs
            saveChatMessages(resolvedChatId, updatedMsgs)
        } else {
            val updatedMsgs = loadChatMessagesRaw(resolvedChatId) + msg
            saveChatMessages(resolvedChatId, updatedMsgs)
        }

        val current = _chats.value.firstOrNull { it.id == resolvedChatId }
        if (current != null) {
            val bumped = current.copy(updatedAt = now)
            _chats.value = listOf(bumped) + _chats.value.filterNot { it.id == resolvedChatId }
            saveIndex()
        }
        onDataChanged?.invoke()
    }

    @Synchronized
    fun deleteMessage(messageId: String) {
        val chatId = _activeChatId.value
        if (chatId.isEmpty()) return
        val updated = _messages.value.filterNot { it.id == messageId }
        _messages.value = updated
        saveChatMessages(chatId, updated)
        onDataChanged?.invoke()
    }

    @Synchronized
    fun setRetention(mode: ChatRetention) {
        _retention.value = mode
        appContext?.getSharedPreferences("graviton_prefs", Context.MODE_PRIVATE)
            ?.edit()?.putString("chat_retention", mode.name)?.apply()
        pruneExpired()
    }

    @Synchronized
    fun exportBackupJson(): String {
        val chatsArr = JSONArray()
        for (chat in _chats.value) {
            val msgs = loadChatMessagesRaw(chat.id)
            val msgArr = JSONArray()
            for (m in msgs) {
                msgArr.put(
                    JSONObject()
                        .put("id", m.id)
                        .put("sender", m.sender)
                        .put("text", m.text)
                        .put("timestamp", m.timestamp)
                        .put("epochMs", m.epochMs)
                        .put("fileId", m.fileId ?: "")
                        .put("fileName", m.fileName ?: "")
                        .put("mimeType", m.mimeType ?: "")
                        .put("senderType", resolveSenderType(m.sender, m.senderType))
                )
            }
            chatsArr.put(
                JSONObject()
                    .put("id", chat.id)
                    .put("title", chat.title)
                    .put("createdAt", chat.createdAt)
                    .put("updatedAt", chat.updatedAt)
                    .put("peerKey", chat.peerKey ?: "")
                    .put("deviceType", chat.deviceType)
                    .put("messages", msgArr)
            )
        }
        return JSONObject()
            .put("app", "GravitonDrop")
            .put("version", 2)
            .put("exportedAt", System.currentTimeMillis())
            .put("retention", _retention.value.name)
            .put("chats", chatsArr)
            .toString(2)
    }

    @Synchronized
    fun importBackupJson(rawJson: String): ChatRestoreStats {
        val root = JSONObject(rawJson)
        val chatsArr = root.optJSONArray("chats")
            ?: throw IllegalArgumentException("Not a valid Graviton Drop backup file")

        val existingMap = _chats.value.associateBy { it.id }.toMutableMap()
        val wasSingleEmptyMain = _chats.value.size == 1 &&
            _chats.value.first().title == "Main Chat" &&
            _messages.value.isEmpty()

        var restoredChats = 0
        var addedMessages = 0
        var newestRestoredId: String? = null
        var newestRestoredTs = -1L

        for (i in 0 until chatsArr.length()) {
            val cObj = chatsArr.optJSONObject(i) ?: continue
            val cid = cObj.optString("id", "").ifBlank { UUID.randomUUID().toString().take(8) }
            val title = cObj.optString("title", "Restored Chat").ifBlank { "Restored Chat" }
            val now = System.currentTimeMillis()
            val createdAt = cObj.optLong("createdAt", now)
            val updatedAt = cObj.optLong("updatedAt", createdAt)
            val peerKey = cObj.optString("peerKey", "").ifBlank { null }
            val deviceType = cObj.optString("deviceType", "GENERAL").ifBlank { "GENERAL" }

            val incomingMsgs = mutableListOf<ChatMessage>()
            val mArr = cObj.optJSONArray("messages")
            if (mArr != null) {
                for (j in 0 until mArr.length()) {
                    val mObj = mArr.optJSONObject(j) ?: continue
                    val sender = mObj.optString("sender", "PHONE")
                    incomingMsgs.add(
                        ChatMessage(
                            id = mObj.optString("id", "").ifBlank { UUID.randomUUID().toString().take(8) },
                            sender = sender,
                            text = mObj.optString("text", ""),
                            timestamp = mObj.optString("timestamp", ""),
                            epochMs = mObj.optLong("epochMs", updatedAt),
                            fileId = mObj.optString("fileId", "").ifEmpty { null },
                            fileName = mObj.optString("fileName", "").ifEmpty { null },
                            mimeType = mObj.optString("mimeType", "").ifEmpty { null },
                            senderType = resolveSenderType(sender, mObj.optString("senderType", ""))
                        )
                    )
                }
            }

            val existing = existingMap[cid]
            if (existing != null) {
                val localMsgs = loadChatMessagesRaw(cid)
                val seenIds = localMsgs.map { it.id }.toHashSet()
                val fresh = incomingMsgs.filter { seenIds.add(it.id) }
                if (fresh.isNotEmpty()) {
                    val merged = (localMsgs + fresh).sortedBy { it.epochMs }
                    saveChatMessages(cid, merged)
                    addedMessages += fresh.size
                }
                existingMap[cid] = existing.copy(
                    updatedAt = maxOf(existing.updatedAt, updatedAt),
                    peerKey = existing.peerKey ?: peerKey,
                    deviceType = if (existing.deviceType == "GENERAL") deviceType else existing.deviceType
                )
            } else {
                val sorted = incomingMsgs.sortedBy { it.epochMs }
                saveChatMessages(cid, sorted)
                existingMap[cid] = ChatSummary(cid, title, createdAt, updatedAt, peerKey, deviceType)
                addedMessages += sorted.size
            }

            restoredChats++
            if (updatedAt >= newestRestoredTs) {
                newestRestoredTs = updatedAt
                newestRestoredId = cid
            }
        }

        if (wasSingleEmptyMain && restoredChats > 0) {
            val oldMainId = _chats.value.first().id
            if (oldMainId != newestRestoredId && loadChatMessagesRaw(oldMainId).isEmpty()) {
                existingMap.remove(oldMainId)
                chatFile(oldMainId)?.delete()
            }
        }

        val finalChats = existingMap.values.sortedByDescending { it.updatedAt }
        _chats.value = finalChats
        saveIndex()

        val targetId = when {
            wasSingleEmptyMain && newestRestoredId != null -> newestRestoredId
            finalChats.any { it.id == _activeChatId.value } -> _activeChatId.value
            else -> finalChats.firstOrNull()?.id
        }
        if (targetId != null) {
            switchChat(targetId)
        }

        return ChatRestoreStats(chatsCount = restoredChats, addedMessages = addedMessages)
    }

    private fun resolveSenderType(sender: String, explicit: String): String {
        val clean = explicit.trim().uppercase(Locale.US)
        if (clean == "SELF" || clean == "LAPTOP" || clean == "PHONE") return clean
        return when (sender.trim().uppercase(Locale.US)) {
            "PHONE", "YOU", "ME" -> "SELF"
            "LAPTOP", "PC", "BROWSER" -> "LAPTOP"
            else -> "PHONE"
        }
    }

    private fun chatsDir(): File? = appContext?.let { File(it.filesDir, "chats").apply { mkdirs() } }
    private fun indexFile(): File? = chatsDir()?.let { File(it, "chats_index.json") }
    private fun chatFile(id: String): File? = chatsDir()?.let { File(it, "$id.json") }

    private fun saveActivePref(id: String) {
        appContext?.getSharedPreferences("graviton_prefs", Context.MODE_PRIVATE)
            ?.edit()?.putString("active_chat_id", id)?.apply()
    }

    private fun loadIndexAndPrune() {
        val file = indexFile() ?: return
        if (!file.exists()) return
        try {
            val arr = JSONArray(file.readText())
            val list = mutableListOf<ChatSummary>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list.add(
                    ChatSummary(
                        id = o.getString("id"),
                        title = o.optString("title", "Chat"),
                        createdAt = o.optLong("createdAt", 0L),
                        updatedAt = o.optLong("updatedAt", 0L),
                        peerKey = o.optString("peerKey", "").ifBlank { null },
                        deviceType = o.optString("deviceType", "GENERAL").ifBlank { "GENERAL" }
                    )
                )
            }
            _chats.value = list.sortedByDescending { it.updatedAt }
            pruneExpired()
        } catch (_: Exception) {
            _chats.value = emptyList()
        }
    }

    private fun pruneExpired() {
        val mode = _retention.value
        if (mode == ChatRetention.NEVER) return
        val cutoff = System.currentTimeMillis() - mode.maxAgeMs

        val kept = mutableListOf<ChatSummary>()
        for (chat in _chats.value) {
            if (chat.updatedAt < cutoff) {
                chatFile(chat.id)?.delete()
            } else {
                kept.add(chat)
            }
        }
        _chats.value = kept
        saveIndex()

        val activeId = _activeChatId.value
        if (activeId.isNotEmpty()) {
            if (kept.none { it.id == activeId }) {
                if (kept.isNotEmpty()) switchChat(kept.first().id) else createNewChat("Main Chat", notifyChange = false)
            } else {
                val freshMsgs = _messages.value.filter { it.epochMs >= cutoff }
                if (freshMsgs.size != _messages.value.size) {
                    _messages.value = freshMsgs
                    saveChatMessages(activeId, freshMsgs)
                }
            }
        }
    }

    private fun saveIndex() {
        val file = indexFile() ?: return
        val arr = JSONArray()
        _chats.value.forEach { c ->
            arr.put(
                JSONObject()
                    .put("id", c.id)
                    .put("title", c.title)
                    .put("createdAt", c.createdAt)
                    .put("updatedAt", c.updatedAt)
                    .put("peerKey", c.peerKey ?: "")
                    .put("deviceType", c.deviceType)
            )
        }
        runCatching { file.writeText(arr.toString()) }
    }

    private fun loadChatMessagesRaw(chatId: String): List<ChatMessage> {
        val file = chatFile(chatId) ?: return emptyList()
        if (!file.exists()) return emptyList()
        return try {
            val arr = JSONArray(file.readText())
            val list = mutableListOf<ChatMessage>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val sender = o.optString("sender", "PHONE")
                list.add(
                    ChatMessage(
                        id = o.optString("id", UUID.randomUUID().toString().take(8)),
                        sender = sender,
                        text = o.optString("text", ""),
                        timestamp = o.optString("timestamp", ""),
                        epochMs = o.optLong("epochMs", 0L),
                        fileId = o.optString("fileId", "").ifEmpty { null },
                        fileName = o.optString("fileName", "").ifEmpty { null },
                        mimeType = o.optString("mimeType", "").ifEmpty { null },
                        senderType = resolveSenderType(sender, o.optString("senderType", ""))
                    )
                )
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun loadChatMessages(chatId: String): List<ChatMessage> {
        val mode = _retention.value
        val cutoff = if (mode == ChatRetention.NEVER) 0L else System.currentTimeMillis() - mode.maxAgeMs
        return loadChatMessagesRaw(chatId).filter { mode == ChatRetention.NEVER || it.epochMs >= cutoff }
    }

    private fun saveChatMessages(chatId: String, list: List<ChatMessage>) {
        val file = chatFile(chatId) ?: return
        val arr = JSONArray()
        list.forEach { m ->
            arr.put(
                JSONObject()
                    .put("id", m.id)
                    .put("sender", m.sender)
                    .put("text", m.text)
                    .put("timestamp", m.timestamp)
                    .put("epochMs", m.epochMs)
                    .put("fileId", m.fileId ?: "")
                    .put("fileName", m.fileName ?: "")
                    .put("mimeType", m.mimeType ?: "")
                    .put("senderType", resolveSenderType(m.sender, m.senderType))
            )
        }
        runCatching { file.writeText(arr.toString()) }
    }
}