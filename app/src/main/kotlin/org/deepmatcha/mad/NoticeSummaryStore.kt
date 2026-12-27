package org.deepmatcha.mad

import android.content.Context
import org.deepmatcha.mad.backend.ai.PersonalAiSettings
import org.json.JSONException
import org.json.JSONObject

internal class NoticeSummaryStore(context: Context) : LatestNoticeCache {
    private val preferences = context.applicationContext.getSharedPreferences(
        "latest-school-notice", Context.MODE_PRIVATE,
    )

    override suspend fun read(owner: String, noticeId: String, fingerprint: String): NoticeSummaryLine? {
        val item = readRecord(key(owner, "result")) ?: return null
        if (item.optString("id") != noticeId || item.optString("fingerprint") != fingerprint) return null
        val origin = NoticeSummaryOrigin.entries.find { it.name == item.optString("origin") } ?: return null
        val text = item.optString("text").takeIf { it.isNotBlank() } ?: return null
        return NoticeSummaryLine(text, origin)
    }

    override suspend fun write(owner: String, noticeId: String, fingerprint: String, line: NoticeSummaryLine) {
        if (!line.cacheable || line.origin == NoticeSummaryOrigin.EXCERPT) return
        val item = JSONObject()
            .put("id", noticeId)
            .put("fingerprint", fingerprint)
            .put("origin", line.origin.name)
            .put("text", line.text)
        preferences.edit().putString(key(owner, "result"), item.toString()).apply()
    }

    fun serverFor(owner: String): PersonalAiSettings? {
        val item = readRecord(key(owner, "server")) ?: return null
        val url = item.optString("url").takeIf { it.isNotBlank() } ?: return null
        return PersonalAiSettings(url, item.optString("model").ifEmpty { null }, hasCredential = false)
    }

    /** The workspace supplies a validated, normalized URL and model when consent is granted. */
    fun allowServer(owner: String, server: PersonalAiSettings?) {
        val serverKey = key(owner, "server")
        val editor = preferences.edit()
        if (server == null) {
            editor.remove(serverKey)
        } else {
            val item = JSONObject().put("url", server.baseUrl).put("model", server.modelId)
            editor.putString(serverKey, item.toString())
        }
        editor.apply()
    }

    fun isAiEnabled(): Boolean = preferences.getBoolean(AI_ENABLED_KEY, true)

    fun setAiEnabled(enabled: Boolean) {
        preferences.edit().putBoolean(AI_ENABLED_KEY, enabled).apply()
    }

    private fun key(owner: String, record: String): String {
        require(owner.isNotBlank())
        return "$record:$owner"
    }

    private fun readRecord(key: String): JSONObject? {
        val value = preferences.getString(key, null) ?: return null
        return try {
            JSONObject(value)
        } catch (_: JSONException) {
            null
        }
    }

    private companion object {
        const val AI_ENABLED_KEY = "ai_enabled"
    }
}
