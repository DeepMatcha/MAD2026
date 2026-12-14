package org.deepmatcha.mad

import android.app.Activity
import android.app.Application
import android.os.Bundle
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import org.deepmatcha.mad.backend.CanvasAccountSession
import org.deepmatcha.mad.backend.CanvasAccountSessionOwner
import org.deepmatcha.mad.backend.CanvasAccountState
import org.deepmatcha.mad.backend.CanvasSchoolBackend
import org.deepmatcha.mad.backend.SchoolBackend
import org.deepmatcha.mad.backend.ai.PersonalAiSettings
import org.deepmatcha.mad.backend.ai.PersonalAiWorkspace
import org.deepmatcha.mad.contract.MadDependencies
import org.deepmatcha.mad.demo.DemoMadDependencies
import org.deepmatcha.mad.ondevice.litert.GemmaModelStore

class MadApplication : Application(), CanvasAccountSessionOwner {
    internal val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val schoolBroker by lazy {
        BuildConfig.SCHOOL_OAUTH_BASE_URL.takeIf { it.isNotBlank() }?.let { org.deepmatcha.mad.backend.SchoolOAuthBroker(it) }
    }
    override val accountSession by lazy {
        val broker = schoolBroker
        CanvasAccountSession(this, applicationScope, broker?.baseUrl, broker?.let { it::refresh })
    }
    internal val schoolLogin by lazy { SchoolBrowserLogin(this, schoolBroker) { accountSession } }
    private val demo = MutableStateFlow(false)
    val inDemo = demo.asStateFlow()
    internal var demoDependencies: MadDependencies = DemoMadDependencies.create()
        private set

    private val signedInDemo = MutableStateFlow<NoticeSession?>(null)
    private val foreground = MutableStateFlow(false)
    private val noticeRevision = MutableStateFlow(0)
    private val noticeStore by lazy { NoticeSummaryStore(this) }
    private val canvasRevision = MutableStateFlow(0)
    internal val canvasSettingsRevision = canvasRevision.asStateFlow()
    private val personalAi by lazy { PersonalAiWorkspace(this) }
    private val mutableAiUsage by lazy { MutableStateFlow(noticeStore.usage()) }
    internal val aiUsage: StateFlow<AiUsage> by lazy { mutableAiUsage.asStateFlow() }
    private val noticeController by lazy {
        val sessions = accountSession.state.onEach { account ->
            if (account.backend != null && demo.value) exitDemo()
        }.combine(signedInDemo, ::noticeSession)
        NoticeEntryController(applicationScope, sessions, foreground, noticeRevision) { session ->
            flow {
                val account = accountSession.state.value
                val syncIdle = if (account.backend != null) {
                    // Let the normal startup sync finish before choosing among all courses.
                    accountSession.restore()
                    accountSession.state.map { current ->
                        !current.syncing && current.backend === account.backend &&
                            current.authenticatedAccountKey == account.authenticatedAccountKey
                    }.distinctUntilChanged()
                } else flowOf(true)
                if (noticeOwner != session.owner) return@flow
                val revision = noticeRevision.value
                val provider = aiUsage.value.activeProvider
                val approved = if (provider == SummaryProvider.SERVER) noticeServerFor(session.owner) else null
                val engine = NoticeOneLineEngine(this@MadApplication, provider, approved)
                fun stillCurrent() = revision == noticeRevision.value && aiUsage.value.activeProvider == provider &&
                    noticeSession(accountSession.state.value, signedInDemo.value) == session &&
                    (provider != SummaryProvider.SERVER || noticeServerFor(session.owner) == approved)
                val summary = LatestNoticeSummary(session.school, noticeStore, { resource ->
                    if (foreground.value && !accountSession.state.value.syncing && stillCurrent()) {
                        engine.generate(resource, ::stillCurrent).takeIf { stillCurrent() }
                    } else null
                }, engine.profile, engine.readyProvider)
                emitAll(summary.observe(session.owner, foreground, syncIdle))
            }
        }
    }

    /** Home UI can collect this without starting a second summary request. */
    internal val latestNoticeSummary: StateFlow<LatestNoticeState> get() = noticeController.state
    internal val noticeOwner: String? get() = noticeSession(accountSession.state.value, signedInDemo.value)?.owner

    internal val canvasSession get() = combine(accountSession.state, signedInDemo, inDemo) { _, _, _ ->
        noticeOwner to activeDependencies
    }.distinctUntilChanged()

    internal fun setAiEnabled(enabled: Boolean) = setUsage(aiUsage.value.copy(enabled = enabled))

    internal fun selectAiMode(mode: AiMode) = setUsage(aiUsage.value.select(mode))

    private fun setUsage(next: AiUsage) {
        val previous = aiUsage.value
        if (previous == next) return
        noticeStore.setUsage(next)
        mutableAiUsage.value = next
        if (previous.activeProvider != next.activeProvider) noticeSettingsChanged()
    }

    private fun noticeSession(account: CanvasAccountState, demoSession: NoticeSession?): NoticeSession? {
        if (account.restoring) return null
        val backend = account.backend ?: return demoSession
        val key = account.authenticatedAccountKey ?: return null
        return NoticeSession("canvas-$key", backend.school)
    }

    internal fun noticeServerFor(owner: String): PersonalAiSettings? {
        if (noticeOwner != owner) return null
        val approved = noticeStore.serverFor(owner) ?: return null
        val saved = personalAi.settings() ?: return null
        return approved.takeIf { it.baseUrl == saved.baseUrl && it.modelId == saved.modelId }
    }

    internal fun canvasServerFor(owner: String): PersonalAiSettings? {
        if (owner != noticeOwner) return null
        val saved = personalAi.settings() ?: return null
        return noticeStore.canvasServerFor(owner, saved)
    }

    internal fun setCanvasServer(owner: String, server: PersonalAiSettings?) {
        if (owner != noticeOwner) return
        if (server != null && server.copy(hasCredential = false) != personalAi.settings()?.copy(hasCredential = false)) return
        noticeStore.allowCanvasQuestions(owner, server)
        canvasRevision.value++
    }

    internal fun setNoticeServer(owner: String, server: PersonalAiSettings?) {
        if (noticeOwner != owner) return
        if (server != null) {
            val saved = personalAi.settings() ?: return
            if (server.baseUrl != saved.baseUrl || server.modelId != saved.modelId) return
        }
        noticeStore.allowServer(owner, server)
        noticeSettingsChanged()
    }

    internal fun noticeSettingsChanged() { noticeRevision.value++ }

    val schoolBackend: CanvasSchoolBackend? get() = accountSession.state.value.backend

    val activeDependencies: MadDependencies?
        get() = schoolBackend ?: demoDependencies.takeIf { demo.value }

    // Planner screens are composed only after a real or demo session has been selected.
    val dependencies: MadDependencies get() = checkNotNull(activeDependencies)

    suspend fun awaitActiveDependencies(): MadDependencies? {
        accountSession.state.first { !it.restoring }
        return activeDependencies
    }

    override fun onCreate() {
        super.onCreate()
        applicationScope.launch { accountSession.restore(refreshOnRestore = false) }
        noticeController
        applicationScope.launch {
            GemmaModelStore.get(this@MadApplication).state.map { it.selected }
                .distinctUntilChanged().drop(1).collect {
                    if (aiUsage.value.activeProvider == SummaryProvider.DEVICE) noticeSettingsChanged()
                }
        }
        registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            private var started = 0
            private var restored = false

            override fun onActivityStarted(activity: Activity) {
                if (!restored) {
                    restored = true
                    applicationScope.launch { accountSession.restore() }
                }
                started++
                foreground.value = true
            }

            override fun onActivityStopped(activity: Activity) {
                started--
                foreground.value = started > 0
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }

    internal suspend fun enterLocalDemo() {
        val local = SchoolBackend.openSynthetic(applicationContext)
        signedInDemo.value = null
        demoDependencies = local
        demo.value = true
        applicationScope.launch {
            try {
                local.sync.startSync()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Offline notes and timetable editing remain available.
            }
        }
    }

    internal fun enterDemo(studentId: String) {
        val digest = MessageDigest.getInstance("SHA-256").digest(studentId.toByteArray(Charsets.UTF_8))
        val key = digest.joinToString("") { "%02x".format(it) }
        signedInDemo.value = NoticeSession("demo-$key", demoDependencies.school)
        demo.value = true
    }

    internal fun exitDemo() {
        // Exit resets sample assignments and their generated brief, but keeps server preferences.
        signedInDemo.value?.let { noticeStore.clearDemoResult(it.owner) }
        signedInDemo.value = null
        demo.value = false
        demoDependencies = DemoMadDependencies.create()
    }
}
