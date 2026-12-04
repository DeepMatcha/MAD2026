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
import org.deepmatcha.mad.ui.login.SchoolConnectionScreen
import org.deepmatcha.mad.ui.login.TokenLoginScreen

@Composable
fun MoaApp() {
    val context = LocalContext.current
    val app = context.applicationContext as MadApplication
    val account by app.accountSession.state.collectAsState()
    val inDemo by app.inDemo.collectAsState()
    var manageAccount by rememberSaveable { mutableStateOf(false) }
    val openAi = { context.startActivity(Intent(context, SummaryActivity::class.java)) }
    val enterSampleDemo = {
        manageAccount = false
        app.enterDemo("built-in-demo")
    }

    BackHandler(enabled = manageAccount) { manageAccount = false }
    when {
        account.restoring -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        manageAccount -> SchoolConnectionScreen(
            app = app,
            account = account,
            inDemo = inDemo,
            onDemoLogin = enterSampleDemo,
            onOpenAi = openAi,
            onBack = { manageAccount = false },
            onExitDemo = {
                app.exitDemo()
                manageAccount = false
            },
            onAccountChanged = { manageAccount = false }
        )
        account.backend != null || inDemo -> key(account.backend, inDemo) {
            MoaMainScreen(
                isDemo = inDemo && account.backend == null,
                onOpenAi = openAi,
                onAccount = { manageAccount = true },
                onQuickSummary = { notice ->
                    context.startActivity(SummaryActivity.quickIntent(context, notice))
                },
            )
        }
        else -> TokenLoginScreen(
            onSubmitToken = app.accountSession::connectToken,
            onLoggedIn = { manageAccount = false },
            onContinueDemo = enterSampleDemo,
            onConnectionOptions = { manageAccount = true },
            connectionError = account.error,
        )
    }
}
