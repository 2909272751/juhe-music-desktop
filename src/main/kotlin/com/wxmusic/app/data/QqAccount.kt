package com.wxmusic.app.data

import com.wxmusic.app.core.QqCodec
import com.wxmusic.app.core.QqCredential
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * QQ 音乐账号登录态管理（桌面端对应 Android QqAccount）：
 * - Android 用 Keystore 加密存 SharedPreferences；桌面端用本机随机 256-bit 密钥做 AES-GCM 加密后存 qq_account.json（仅本机私有文件，不写日志、不上传）
 * - 提供 保存 / 退出登录 / 过期自动刷新（单飞）/ 失效标记 / 导出与导入 Cookie，接口与 Android 版一致
 */
class QqAccount(private val client: QqClient) {
    companion object {
        private const val KEY_BLOB = "cred_blob"
        private const val KEY_SECRET = "secret"
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    }

    private val file = File(AppPaths.filesDir, "qq_account.json")
    private val _credential = MutableStateFlow<QqCredential?>(null)
    val credential: StateFlow<QqCredential?> = _credential.asStateFlow()
    private val _status = MutableStateFlow("")
    val status: StateFlow<String> = _status.asStateFlow()
    private val refreshMutex = Mutex()

    init { _credential.value = load() }

    val isLoggedIn: Boolean get() = _credential.value?.isValid == true

    // ---------------------------------------------------------------- secure store

    private fun loadMap(): MutableMap<String, String> {
        val raw = runCatching { if (file.exists()) file.readText() else null }.getOrNull() ?: return mutableMapOf()
        return runCatching { Json.parseToJsonElement(raw).let { el -> (el as? kotlinx.serialization.json.JsonObject)?.mapValues { it.value.toString().trim('"') }?.toMutableMap() ?: mutableMapOf() } }
            .getOrDefault(mutableMapOf())
    }

    private fun saveMap(map: Map<String, String>) {
        runCatching { file.writeText(JsonObjectOf(map)) }
    }

    private fun JsonObjectOf(map: Map<String, String>): String =
        kotlinx.serialization.json.buildJsonObject { for ((k, v) in map) put(k, kotlinx.serialization.json.JsonPrimitive(v)) }.toString()

    private fun secretKey(): SecretKeySpec {
        val map = loadMap()
        var b64 = map[KEY_SECRET]
        if (b64.isNullOrBlank()) {
            val rnd = ByteArray(32).also { SecureRandom().nextBytes(it) }
            b64 = java.util.Base64.getEncoder().encodeToString(rnd)
            map[KEY_SECRET] = b64
            saveMap(map)
        }
        return SecretKeySpec(java.util.Base64.getDecoder().decode(b64), "AES")
    }

    private fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val iv = cipher.iv
        val ct = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        val enc = java.util.Base64.getEncoder()
        return enc.encodeToString(iv) + ":" + enc.encodeToString(ct)
    }

    private fun decrypt(blob: String): String? = try {
        val parts = blob.split(":")
        if (parts.size != 2) null else {
            val dec = java.util.Base64.getDecoder()
            val iv = dec.decode(parts[0])
            val ct = dec.decode(parts[1])
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(ct), Charsets.UTF_8)
        }
    } catch (e: Exception) { null }

    private fun load(): QqCredential? {
        val blob = loadMap()[KEY_BLOB] ?: return null
        val plain = decrypt(blob) ?: return null
        return runCatching { json.decodeFromString(QqCredential.serializer(), plain) }.getOrNull()?.takeIf { it.isValid }
    }

    private fun persist(c: QqCredential?) {
        val map = loadMap()
        if (c == null || !c.isValid) {
            map.remove(KEY_BLOB)
        } else {
            val blob = runCatching { encrypt(json.encodeToString(QqCredential.serializer(), c)) }.getOrNull()
            if (blob != null) map[KEY_BLOB] = blob else map.remove(KEY_BLOB)
        }
        saveMap(map)
        _credential.value = c?.takeIf { it.isValid }
    }

    // ---------------------------------------------------------------- public ops

    @Synchronized fun save(cred: QqCredential) { _status.value = ""; persist(cred) }
    @Synchronized fun logout() { _status.value = ""; persist(null) }

    fun markExpired(reason: String = "QQ 音乐登录已过期，请到「设置 → QQ 音乐账号」重新登录") { _status.value = reason }

    suspend fun ensureFresh(): QqCredential? {
        val cur = _credential.value ?: return null
        val now = System.currentTimeMillis() / 1000
        if (!cur.isExpiring(now)) return cur
        return refreshMutex.withLock {
            val again = _credential.value ?: return@withLock null
            if (!again.isExpiring(System.currentTimeMillis() / 1000)) return@withLock again
            val refreshed = withContext(Dispatchers.IO) { client.refresh(again) }
            if (refreshed != null && refreshed.isValid) {
                persist(refreshed.copy(nickname = again.nickname, vipText = again.vipText))
                return@withLock refreshed
            }
            markExpired("QQ 音乐登录已过期且自动刷新失败，请重新登录")
            null
        }
    }

    suspend fun verifyAndEnrich(): Boolean {
        val cur = ensureFresh() ?: return false
        val (ok, nick, vip) = withContext(Dispatchers.IO) { client.checkLogin(cur) }
        if (ok) {
            val merged = cur.copy(nickname = nick.ifBlank { cur.nickname }, vipText = vip.ifBlank { cur.vipText })
            if (merged != cur) persist(merged)
            _status.value = "登录有效"
            return true
        }
        markExpired("登录态已失效，请重新登录")
        return false
    }

    fun exportCookie(): String? {
        val c = _credential.value?.takeIf { it.isValid } ?: return null
        return QqCodec.exportCookie(c)
    }

    fun importCookie(text: String): String? {
        val c = QqCodec.parseCookie(text) ?: return "没有识别到 uin 和 qqmusic_key（或 p_skey / skey）。请在 y.qq.com 登录后，从开发者工具 Application → Cookies 复制完整 Cookie。"
        save(c)
        return null
    }
}
