package org.deepmatcha.mad

import android.app.Application
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.deepmatcha.mad.backend.CanvasAccountSession
import org.deepmatcha.mad.backend.CanvasSchoolBackend
import org.deepmatcha.mad.backend.SchoolBackend
import org.deepmatcha.mad.contract.MadDependencies
import org.deepmatcha.mad.demo.DemoMadDependencies

class MadApplication : Application() {
    internal val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val accountSession by lazy { CanvasAccountSession(this, applicationScope) }
    private val demo = MutableStateFlow(false)
    val inDemo = demo.asStateFlow()
    internal var demoDependencies: MadDependencies = DemoMadDependencies.create()
        private set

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
        applicationScope.launch { accountSession.restore() }
    }

    internal suspend fun enterLocalDemo() {
        val local = SchoolBackend.openSynthetic(applicationContext)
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

    internal fun enterDemo() { demo.value = true }

    internal fun exitDemo() {
        demo.value = false
        demoDependencies = DemoMadDependencies.create()
    }
}
