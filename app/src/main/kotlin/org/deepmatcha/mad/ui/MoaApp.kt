package org.deepmatcha.mad.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.map
import org.deepmatcha.mad.BackendState
import org.deepmatcha.mad.MadApplication
import org.deepmatcha.mad.contract.AuthState
import org.deepmatcha.mad.contract.MadDependencies
import org.deepmatcha.mad.contract.Provider
import org.deepmatcha.mad.ui.login.LoginScreen

/** Wait for the file-backed repository to open before composing any screen. */
@Composable
fun MoaApp() {
    val context = LocalContext.current
    val app = remember(context.applicationContext) {
        context.applicationContext as MadApplication
    }
    val backendState by app.backendState.collectAsState()

    when (val state = backendState) {
        BackendState.Loading -> Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator()
        }

        BackendState.Failed -> Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text("Couldn't load local data.")
            Spacer(Modifier.height(16.dp))
            Button(onClick = app::retryLocalBackend) {
                Text("Try again")
            }
        }

        is BackendState.Ready -> {
            if (app.isLocalBackendMode) {
                // Development-only: test actual local file persistence without
                // pretending that the synthetic source authenticates students.
                MoaMainScreen()
            } else {
                SchoolLoginGate(state.services)
            }
        }
    }
}

/** Existing school login is kept for the non-synthetic application path. */
@Composable
private fun SchoolLoginGate(dependencies: MadDependencies) {
    val schoolConnected by remember(dependencies) {
        dependencies.integrations.observeIntegrations().map { statuses ->
            statuses.any { status ->
                status.provider == Provider.SCHOOL &&
                    status.authState == AuthState.AUTHENTICATED
            }
        }
    }.collectAsState(initial = null)

    // "Continue with demo data"로 들어온 경우. 토큰 없이 예시 데이터로 둘러본다.
    // 앱을 완전히 종료하면 다시 로그인 화면부터 시작한다
    var demoMode by rememberSaveable { mutableStateOf(false) }

    when (if (demoMode) true else schoolConnected) {
        true -> MoaMainScreen()

        // 로그인에 성공하면 연결 상태가 바뀌어 메인 화면으로 넘어간다
        false -> LoginScreen(
            onLoggedIn = {},
            onContinueDemo = { demoMode = true }
        )

        null -> Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
        )
    }
}
