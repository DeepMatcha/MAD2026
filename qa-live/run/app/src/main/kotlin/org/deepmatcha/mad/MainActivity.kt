package org.deepmatcha.mad

import android.content.Intent
import android.os.Bundle
import kotlinx.coroutines.launch
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import org.deepmatcha.mad.ui.MoaApp
import org.deepmatcha.mad.ui.theme.MoaTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) receiveSchoolLogin(intent)

        setContent {
            MoaTheme {
                MoaApp()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        receiveSchoolLogin(intent)
    }

    private fun receiveSchoolLogin(intent: Intent) {
        if (intent.action != Intent.ACTION_VIEW) return
        val callback = intent.data ?: return
        if (callback.scheme != "mad2026" || callback.host != "school-login") return
        val app = application as MadApplication
        app.applicationScope.launch { app.schoolLogin.complete(callback) }
    }
}
