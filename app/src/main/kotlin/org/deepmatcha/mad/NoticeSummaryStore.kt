package org.deepmatcha.mad

import android.content.Context
import android.content.SharedPreferences
import org.deepmatcha.mad.backend.ai.PersonalAiSettings
import org.json.JSONException
import org.json.JSONObject

internal class NoticeSummaryStore(private val preferences: SharedPreferences) : LatestNoticeCache {
    constructor(context: Context) : this(context.applicationContext.getSharedPreferences("latest-school-notice", Context.MODE_PRIVATE))

    override suspend fun read(owner: String, noticeId: String, fingerprint: String): NoticeSummaryLine? {
        val item = readRecord(key(owner, "result")) ?: return null
        if (item.optString("id") != noticeId || item.optString("fingerprint") != fingerprint) return null
        val origin = NoticeSummaryOrigin.entries.find { it.name == item.optString("origin") } ?: return null
        val text = item.optString("text").takeIf { it.isNotBlank() } ?: return null
        val start = item.optInt("evidenceStart", -1)
        val end = item.optInt("evidenceEnd", -1)
        return NoticeSummaryLine(text, origin, evidence = if (start >= 0 && end > start) start until end else null)
    }

    override suspend fun write(owner: String, noticeId: String, fingerprint: String, line: NoticeSummaryLine) {
        if (!line.cacheable || line.origin == NoticeSummaryOrigin.EXCERPT) return
        val item = JSONObject()
            .put("id", noticeId)
            .put("fingerprint", fingerprint)
            .put("origin", line.origin.name)
            .put("text", line.text)
        // The keyed fingerprint binds these offsets to the exact cleaned body. Never persist a second copy of it.
        line.evidence?.let { item.put("evidenceStart", it.first).put("evidenceEnd", it.last + 1) }
        preferences.edit().putString(key(owner, "result"), item.toString()).apply()
    }

    fun clearDemoResult(owner: String) {
        require(owner.startsWith("demo-"))
        preferences.edit().remove(key(owner, "result")).apply()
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

    /** Separate foreground permission, keyed by authenticated owner and normalized destination. */
    fun canvasServerFor(owner: String, saved: PersonalAiSettings): PersonalAiSettings? {
        val values = preferences.all
        if (values[key(owner, "canvas-url")] != saved.baseUrl || values[key(owner, "canvas-model")] != saved.modelId) return null
        return saved.copy(hasCredential = false)
    }

    fun allowCanvasQuestions(owner: String, server: PersonalAiSettings?) {
        preferences.edit().putString(key(owner, "canvas-url"), server?.baseUrl)
            .putString(key(owner, "canvas-model"), server?.modelId).apply()
    }

    fun usage(): AiUsage = AiUsage.restore(preferences.all)

    fun setUsage(usage: AiUsage) {
        preferences.edit().putBoolean(AiUsage.ENABLED_KEY, usage.enabled)
            .putString(AiUsage.PROVIDER_KEY, usage.provider.name)
            .putString(AiUsage.ADVANCED_MODE_KEY, usage.advancedMode.name).apply()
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
}
