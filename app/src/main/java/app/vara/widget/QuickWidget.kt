package app.vara.widget

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import app.vara.R
import app.vara.graph
import app.vara.share.ShareActivity
import app.vara.ui.MainActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate

/** Home screen widget: one tap to a new diary entry or a quick note. */
class QuickWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val count = withContext(Dispatchers.IO) { runCatching { context.graph.store.entryCountOn(LocalDate.now()) }.getOrDefault(0) }
        val newEntry = Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_NEW_ENTRY)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val quick = Intent(context, ShareActivity::class.java).setAction(ShareActivity.ACTION_QUICK_NOTE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        provideContent {
            GlanceTheme {
                Column(
                    GlanceModifier.fillMaxSize().background(GlanceTheme.colors.widgetBackground).cornerRadius(22.dp).padding(12.dp),
                ) {
                    Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Image(ImageProvider(R.drawable.ic_notification), null, GlanceModifier.size(20.dp))
                        Spacer(GlanceModifier.width(8.dp))
                        Text("Notary", style = TextStyle(fontWeight = FontWeight.Medium, color = GlanceTheme.colors.onSurface, fontSize = 15.sp))
                        Spacer(GlanceModifier.defaultWeight())
                        Text(
                            if (count == 1) "1 entry today" else "$count entries today",
                            style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 12.sp),
                        )
                    }
                    Spacer(GlanceModifier.height(10.dp))
                    Row(GlanceModifier.fillMaxWidth()) {
                        Button("Diary entry", GlanceModifier.defaultWeight().clickable(actionStartActivity(newEntry)), primary = true)
                        Spacer(GlanceModifier.width(8.dp))
                        Button("Quick note", GlanceModifier.defaultWeight().clickable(actionStartActivity(quick)), primary = false)
                    }
                }
            }
        }
    }

    @androidx.compose.runtime.Composable
    private fun Button(label: String, modifier: GlanceModifier, primary: Boolean) {
        Box(
            modifier.height(44.dp).cornerRadius(22.dp)
                .background(if (primary) GlanceTheme.colors.primary else GlanceTheme.colors.secondaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                label,
                style = TextStyle(
                    color = if (primary) GlanceTheme.colors.onPrimary else GlanceTheme.colors.onSecondaryContainer,
                    fontWeight = FontWeight.Medium, fontSize = 14.sp,
                ),
            )
        }
    }

    companion object {
        suspend fun refresh(context: Context) {
            runCatching { QuickWidget().updateAll(context) }
        }
    }
}

class QuickWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = QuickWidget()
}

