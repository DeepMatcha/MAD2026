package org.deepmatcha.mad.backend.ai

import android.content.Context
import org.deepmatcha.mad.backend.CanvasSchoolBackend
import org.deepmatcha.mad.contract.MadDependencies
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.deepmatcha.mad.contract.ApiErrorCode
import org.deepmatcha.mad.contract.ApiResult
import org.deepmatcha.mad.contract.ConnectionTestResult
import org.deepmatcha.mad.contract.SchoolRepository

data class PersonalAiSettings(val baseUrl: String, val modelId: String?, val hasCredential: Boolean)

/** User-initiated document summaries and read-only web research. */
class PersonalAiWorkspace(context: Context) {
    private val settings = context.applicationContext.getSharedPreferences("personal-ai-workspace", Context.MODE_PRIVATE)
    private val client = PersonalServerClient()

    fun settings(): PersonalAiSettings? = settings.all.publicSettings()

    /** An empty key saves a keyless connection. A null key keeps the credential for the same URL. */
    suspend fun save(baseUrl: String, modelId: String?, apiKey: String?): ApiResult<PersonalAiSettings> =
        withContext(Dispatchers.IO) {
            val key = when (val result = client.validate(baseUrl, apiKey.orEmpty(), modelId)) {
                is ApiResult.Failure -> return@withContext result
                is ApiResult.Success -> result.data
            }
            try {
                synchronized(settingsLock) {
                    val saved = settings.all
                    val retained = if (apiKey == null && key.baseUrl == saved["url"]) saved["credential"] as? String else null
                    val encrypted = retained ?: key.key.takeIf(String::isNotEmpty)?.let(AndroidAnalysisSecrets::seal)
                    if (!settings.edit().putString("url", key.baseUrl).putString("model", key.modelId)
                            .putString("credential", encrypted).commit()
                    ) {
                        return@withContext storageFailure()
                    }
                    ApiResult.Success(PersonalAiSettings(key.baseUrl, key.modelId, encrypted != null))
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                storageFailure()
            }
        }

    suspend fun testConnection(): ApiResult<ConnectionTestResult> = withConfig { client.test(it) }

    /** Automatic requests use the exact destination and model approved by this school account. */
    suspend fun summarizeNotice(approved: PersonalAiSettings, source: String, stillApproved: () -> Boolean = { true }): ApiResult<String> =
        summarizeNoticeWithEvidence(approved, source, stillApproved).summaryText()

    suspend fun summarizeNoticeWithEvidence(
        approved: PersonalAiSettings, source: String, stillApproved: () -> Boolean = { true },
    ): ApiResult<CitedSummary> =
        withConfig(approved) {
            client.summarizeNotice(it, source) {
                stillApproved() && settings()?.let(approved::matchesDestination) == true
            }
        }

    suspend fun summarize(source: String): ApiResult<String> {
        if (source.isBlank() || source.length > 32_000) {
            return ApiResult.Failure(ApiErrorCode.INVALID_ARGUMENT, false, "summary_input")
        }
        return withConfig {
            client.summarize(it, source, SummaryFormat.MATERIAL)
        }
    }

    suspend fun crawl(startUrl: String, goal: String, reader: DynamicPageReader): ApiResult<CrawlResult> =
        withConfig { DynamicCrawlAgent(client, reader).run(it, startUrl, goal) }

    /** Research only the supplied, currently signed-in account's local school repository. */
    suspend fun researchSchool(goal: String, school: SchoolRepository): ApiResult<SchoolResearchResult> =
        withConfig { runSchoolResearch(client, it, goal, school) }

    /** Explicit foreground question. A non-Canvas repository must be identified as demo by its caller. */
    suspend fun askCanvas(question: String, account: MadDependencies, demo: Boolean, approved: PersonalAiSettings,
        stillApproved: () -> Boolean): ApiResult<SchoolResearchResult> = withConfig(approved) { config ->
        val source = when {
            account is CanvasSchoolBackend -> account.questionSource
            demo -> DemoCanvasQuestionSource(account.school)
            else -> return@withConfig ApiResult.Failure(ApiErrorCode.FORBIDDEN, false)
        }
        answerCanvasQuestion(client, config, question, source, {
            stillApproved() && settings()?.let(approved::matchesDestination) == true
        })
    }

    /** Compare documents from this school account and PDFs explicitly selected for this request. */
    suspend fun compareSchoolSchedules(
        goal: String,
        school: SchoolRepository?,
        extraDocuments: List<ComparisonPdf> = emptyList(),
    ): ApiResult<SchoolResearchResult> = withConfig {
        runSchoolScheduleComparison(client, it, goal, school, extraDocuments)
    }

    private suspend fun <T> withConfig(
        approved: PersonalAiSettings? = null,
        action: suspend (PersonalServerConfig) -> ApiResult<T>,
    ): ApiResult<T> =
        withContext(Dispatchers.IO) {
            val config = try {
                val saved = settings.all
                val public = saved.publicSettings() ?: return@withContext ApiResult.Failure(
                    ApiErrorCode.INVALID_ARGUMENT, false, "ai_server_not_configured",
                )
                if (approved != null && !approved.matchesDestination(public)) {
                    return@withContext ApiResult.Failure(ApiErrorCode.FORBIDDEN, false, "notice_server_changed")
                }
                val key = (saved["credential"] as? String)?.let(AndroidAnalysisSecrets::unseal).orEmpty()
                client.validate(public.baseUrl, key, public.modelId)
            } catch (_: Exception) {
                return@withContext storageFailure()
            }
            when (config) {
                is ApiResult.Success -> action(config.data)
                is ApiResult.Failure -> config
            }
        }

    private fun storageFailure() = ApiResult.Failure(ApiErrorCode.INTERNAL, false, "ai_server_settings")

    private companion object {
        val settingsLock = Any()
    }
}

private fun Map<String, *>.publicSettings(): PersonalAiSettings? = (get("url") as? String)?.let { url ->
    PersonalAiSettings(url, get("model") as? String, get("credential") is String)
}

internal fun PersonalAiSettings.matchesDestination(saved: PersonalAiSettings): Boolean =
    baseUrl == saved.baseUrl && modelId == saved.modelId
