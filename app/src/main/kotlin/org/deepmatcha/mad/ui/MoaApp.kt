package org.deepmatcha.mad.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.flow.map
import org.deepmatcha.mad.MadApplication
import org.deepmatcha.mad.contract.AuthState
import org.deepmatcha.mad.contract.Provider
import org.deepmatcha.mad.ui.login.LoginScreen

/**
 * 앱의 첫 화면을 고른다.
 * 학교 계정이 연결되어 있으면 메인 화면을, 아니면 로그인 화면을 보여 준다.
 */
@Composable
fun MoaApp() {
    val context = LocalContext.current
    val dependencies = remember(context.applicationContext) {
        (context.applicationContext as MadApplication).dependencies
    }

    // 연결 상태를 읽기 전에는 null. 그동안은 빈 화면을 두어 로그인 화면이 번쩍이지 않게 한다
    val schoolConnected by remember(dependencies) {
        dependencies.integrations.observeIntegrations().map { statuses ->
            statuses.any {
                it.provider == Provider.SCHOOL &&
                    it.authState == AuthState.AUTHENTICATED
            }
        }
    }.collectAsState(initial = null)

    when (schoolConnected) {
        true -> MoaMainScreen()

        // 로그인에 성공하면 연결 상태가 바뀌어 메인 화면으로 넘어간다
        false -> LoginScreen(onLoggedIn = {})

        null -> Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
        )
    }
}
