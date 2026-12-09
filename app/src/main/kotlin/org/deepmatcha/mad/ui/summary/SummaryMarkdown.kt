package org.deepmatcha.mad.ui.summary

import android.content.Context
import android.net.Uri
import android.util.TypedValue
import android.widget.TextView
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import io.noties.markwon.AbstractMarkwonPlugin
import io.noties.markwon.LinkResolverDef
import io.noties.markwon.Markwon
import io.noties.markwon.MarkwonConfiguration
import io.noties.markwon.ext.tables.TablePlugin

internal fun summaryMarkdownRenderer(context: Context): Markwon = Markwon.builder(context)
    .usePlugin(TablePlugin.create(context))
    .usePlugin(object : AbstractMarkwonPlugin() {
        override fun configureConfiguration(builder: MarkwonConfiguration.Builder) {
            val resolver = LinkResolverDef()
            builder.linkResolver { view, destination ->
                val uri = Uri.parse(destination)
                if (uri.scheme in listOf("http", "https") && !uri.host.isNullOrBlank()) {
                    resolver.resolve(view, destination)
                }
            }
        }
    })
    .build()

@Composable
internal fun SummaryMarkdown(answer: String) {
    val context = LocalContext.current
    val renderer = remember(context) { summaryMarkdownRenderer(context) }
    val formatted = remember(renderer, answer) { renderer.toMarkdown(answer) }
    val color = LocalContentColor.current.toArgb()
    val fontSize = with(LocalDensity.current) { LocalTextStyle.current.fontSize.toPx() }
    AndroidView(
        factory = { viewContext ->
            TextView(viewContext).apply {
                includeFontPadding = false
                setTextIsSelectable(true)
            }
        },
        modifier = Modifier.fillMaxWidth(),
        update = { view ->
            view.setTextColor(color)
            view.setTextSize(TypedValue.COMPLEX_UNIT_PX, fontSize)
            if (view.tag !== formatted) {
                renderer.setParsedMarkdown(view, formatted)
                view.tag = formatted
            }
        },
    )
}
