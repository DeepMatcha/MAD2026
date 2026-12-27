package org.deepmatcha.mad.ui

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import org.deepmatcha.mad.MadApplication
import org.deepmatcha.mad.SummaryActivity
import org.deepmatcha.mad.ui.login.LoginScreen
import org.deepmatcha.mad.ui.login.SchoolConnectionScreen

@Composable
fun MoaApp() {
    val context = LocalContext.current
    val app = context.applicationContext as MadApplication
    val account by app.accountSession.state.collectAsState()
    val inDemo by app.inDemo.collectAsState()
    var demoLogin by rememberSaveable { mutableStateOf(false) }
    var manageAccount by rememberSaveable { mutableStateOf(false) }
    val openAi = { context.startActivity(Intent(context, SummaryActivity::class.java)) }

    BackHandler(enabled = demoLogin || manageAccount) {
        demoLogin = false
        manageAccount = false
    }
    when {
        account.restoring -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        (account.backend != null || inDemo) && !manageAccount -> key(account.backend, inDemo) {
            MoaMainScreen(
                isDemo = inDemo && account.backend == null,
                onOpenAi = openAi,
                onAccount = { manageAccount = true }
            )
        }
        demoLogin && account.backend == null && !inDemo -> LoginScreen(onLoggedIn = { studentId ->
            demoLogin = false
            app.enterDemo(studentId)
        }, onBack = { demoLogin = false })
        else -> SchoolConnectionScreen(
            app = app,
            account = account,
            inDemo = inDemo,
            onDemoLogin = { demoLogin = true },
            onOpenAi = openAi,
            onBack = if (inDemo || account.backend != null) ({ manageAccount = false }) else null,
            onExitDemo = {
                manageAccount = false
                app.exitDemo()
            },
            onAccountChanged = { manageAccount = false }
        )
    }
}
