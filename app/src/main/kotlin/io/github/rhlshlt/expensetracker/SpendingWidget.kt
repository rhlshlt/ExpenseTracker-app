package io.github.rhlshlt.expensetracker

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.material3.ColorProviders
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import io.github.rhlshlt.expensetracker.data.DatabaseKeyLostException
import io.github.rhlshlt.expensetracker.data.PersonalRepository
import io.github.rhlshlt.expensetracker.domain.formatRupees
import io.github.rhlshlt.expensetracker.settings.AppLock
import io.github.rhlshlt.expensetracker.settings.ThemeSettings
import io.github.rhlshlt.expensetracker.ui.ThemeMode
import io.github.rhlshlt.expensetracker.ui.scheme
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.flow.first
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import io.github.rhlshlt.expensetracker.ui.R as UiR

/** Home screen widget: today's and this month's spending, and a button to add an entry. */
class SpendingWidget : GlanceAppWidget(), KoinComponent {

    private val repository: PersonalRepository by inject()
    private val lock: AppLock by inject()
    private val look: ThemeSettings by inject()

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val entries = try {
            // With the lock on, amounts must not be readable on the home screen either.
            if (lock.settings.value.isOn) null else repository.entries.first()
        } catch (_: DatabaseKeyLostException) {
            null // the app explains this when it is opened
        }
        val today = LocalDate.now()
        val spentToday = entries?.filter { it.date == today }?.sumOf { it.spendingPaise }
        val spentMonth = entries?.filter { YearMonth.from(it.date) == YearMonth.from(today) }?.sumOf { it.spendingPaise }

        provideContent {
            val choice by look.choice.collectAsState()
            // The home screen decides between the two, so a fixed choice is given as both.
            val light = choice.color.scheme(context, isDark = choice.mode == ThemeMode.Dark)
            val dark = choice.color.scheme(context, isDark = choice.mode != ThemeMode.Light)
            GlanceTheme(ColorProviders(light = light, dark = dark)) {
                val colors = GlanceTheme.colors
                Row(
                    modifier = GlanceModifier
                        .fillMaxSize()
                        .background(colors.widgetBackground)
                        .cornerRadius(20.dp)
                        .padding(16.dp)
                        .clickable(actionStartActivity(Intent(context, MainActivity::class.java))),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(GlanceModifier.defaultWeight()) {
                        Text(
                            context.getString(R.string.widget_today),
                            style = TextStyle(color = colors.onSurfaceVariant, fontSize = 13.sp),
                        )
                        Text(
                            spentToday?.let { formatRupees(it) } ?: "–",
                            maxLines = 1,
                            style = TextStyle(colors.onSurface, fontSize = 22.sp, fontWeight = FontWeight.Medium),
                        )
                        Text(
                            context.getString(R.string.widget_month, spentMonth?.let { formatRupees(it) } ?: "–"),
                            maxLines = 1,
                            style = TextStyle(color = colors.onSurfaceVariant, fontSize = 13.sp),
                        )
                    }
                    Box(
                        modifier = GlanceModifier
                            .size(48.dp)
                            .background(colors.primary)
                            .cornerRadius(24.dp)
                            .clickable(
                                actionStartActivity(
                                    Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_ADD_ENTRY),
                                ),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Image(
                            provider = ImageProvider(UiR.drawable.ic_add),
                            contentDescription = context.getString(R.string.add_expense),
                            colorFilter = ColorFilter.tint(colors.onPrimary),
                        )
                    }
                }
            }
        }
    }
}

class SpendingWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = SpendingWidget()
}
