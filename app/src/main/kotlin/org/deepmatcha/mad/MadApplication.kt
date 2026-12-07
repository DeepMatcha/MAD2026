package org.deepmatcha.mad

import android.app.Application
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.deepmatcha.mad.backend.SchoolBackend
import org.deepmatcha.mad.contract.MadDependencies
import org.deepmatcha.mad.demo.DemoMadDependencies

/** The UI only reads [dependencies] after [backendState] reaches [BackendState.Ready]. */
sealed interface BackendState {
    data object Loading : BackendState
    data class Ready(val services: MadDependencies) : BackendState
    data object Failed : BackendState
}

class MadApplication : Application() {
    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutableBackendState = MutableStateFlow<BackendState>(BackendState.Loading)
    val backendState: StateFlow<BackendState> = mutableBackendState.asStateFlow()

    // The synthetic school source uses a persistent on-device file. It does NOT
    // provide student authentication or access to a real LearningX account.
    val isLocalBackendMode: Boolean get() = BuildConfig.DEBUG

    val dependencies: MadDependencies
        get() = (backendState.value as? BackendState.Ready)?.services
            ?: error("MOA backend has not finished initializing")

    override fun onCreate() {
        super.onCreate()
        if (isLocalBackendMode) {
            startLocalBackend()
        } else {
            // Release still follows the existing demo path until the team ships
            // approved school authentication. Do not treat it as production-ready.
            mutableBackendState.value = BackendState.Ready(DemoMadDependencies.create())
        }
    }

    fun retryLocalBackend() {
        if (isLocalBackendMode && backendState.value == BackendState.Failed) {
            startLocalBackend()
        }
    }

    private fun startLocalBackend() {
        mutableBackendState.value = BackendState.Loading
        applicationScope.launch {
            val backend = try {
                SchoolBackend.openSynthetic(applicationContext)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                mutableBackendState.value = BackendState.Failed
                return@launch
            }

            // All screens use the same initialized instance and its file-backed
            // Notes, Timetable, School and Calendar repositories.
            mutableBackendState.value = BackendState.Ready(backend)

            // A first incremental sync populates the bundled sample assignments.
            // Failure must not block local notes or the rest of the app.
            try {
                backend.sync.startSync()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // A subsequent sync may be requested explicitly by the UI.
            }
        }
    }
}
