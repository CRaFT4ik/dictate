package ru.er_log.dictate.feature.home.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.runtime.getValue
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import ru.er_log.dictate.R
import ru.er_log.dictate.feature.stats.domain.Period
import java.text.NumberFormat

@Composable
fun StatsCard(selectedPeriod: Period, wordsForPeriod: Long, onPeriodChange: (Period) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.stats), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            AnimatedContent(wordsForPeriod, transitionSpec = {
                val direction = if (targetState > initialState) 1 else -1
                slideInVertically(tween(320)) { it * direction } togetherWith
                    slideOutVertically(tween(320)) { -it * direction }
            }, label = "Word count") { words ->
                Text(NumberFormat.getIntegerInstance().format(words),
                    style = MaterialTheme.typography.headlineSmall, color = colors.primary)
            }
        }
        val periods = listOf(Period.Week to R.string.home_stats_week, Period.Month to R.string.home_stats_month,
            Period.Year to R.string.home_stats_year)
        val position by animateFloatAsState(periods.indexOfFirst { it.first == selectedPeriod }.toFloat(),
            spring(.7f, 450f), label = "Period indicator")
        Box(Modifier.fillMaxWidth().background(colors.surfaceContainerHigh, MaterialTheme.shapes.large).padding(4.dp)) {
            Box(Modifier.matchParentSize().drawWithContent {
                val width = size.width / periods.size
                val x = if (layoutDirection == androidx.compose.ui.unit.LayoutDirection.Ltr) position
                    else periods.lastIndex - position
                drawRoundRect(colors.surfaceContainer, Offset(width * x, 0f), Size(width, size.height),
                    CornerRadius(12.dp.toPx()))
            })
            Row(Modifier.fillMaxWidth().selectableGroup()) {
                periods.forEach { (period, label) ->
                    val selected = selectedPeriod == period
                    val textColor by animateColorAsState(if (selected) colors.primary else colors.onSurfaceVariant,
                        label = "Period label")
                    Box(Modifier.weight(1f).clip(MaterialTheme.shapes.medium)
                        .selectable(selected, role = Role.Tab) { onPeriodChange(period) }
                        .heightIn(min = 46.dp), contentAlignment = Alignment.Center) {
                        Text(stringResource(label), style = MaterialTheme.typography.labelLarge, color = textColor)
                    }
                }
            }
        }
    }
}
