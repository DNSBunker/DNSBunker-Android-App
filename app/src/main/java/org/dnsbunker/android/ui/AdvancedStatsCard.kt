package org.dnsbunker.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.dnsbunker.android.R
import org.dnsbunker.android.core.AdvancedStats
import org.dnsbunker.android.core.AdvancedStatsSource
import org.dnsbunker.android.core.PersistenceStatus
import java.text.NumberFormat

@Composable
internal fun AdvancedStatsCard(enabled: Boolean, setEnabled: (Boolean) -> Unit) {
    BunkerCard {
        SwitchRow(stringResource(R.string.advanced_stats_title), stringResource(R.string.advanced_stats_privacy), enabled, setEnabled)
        val persistence by AdvancedStats.persistence.collectAsStateWithLifecycle()
        if (persistence == PersistenceStatus.ERROR) {
            Hint(stringResource(R.string.stats_persist_error), warning())
            androidx.compose.material3.OutlinedButton(onClick = { AdvancedStats.setPersistent(false) }) {
                Text(stringResource(R.string.stats_persist_delete))
            }
        } else if (persistence == PersistenceStatus.BUSY) {
            Hint(stringResource(R.string.stats_persist_busy))
            androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth())
        } else if (enabled && android.os.Build.VERSION.SDK_INT >= 23) {
            SwitchRow(stringResource(R.string.stats_persist_title), stringResource(R.string.stats_persist_body),
                persistence == PersistenceStatus.ON, AdvancedStats::setPersistent)
        } else if (enabled) {
            Hint(stringResource(R.string.stats_persist_unsupported))
        }
        if (!enabled) return@BunkerCard
        val stats by AdvancedStats.snapshot.collectAsStateWithLifecycle()
        if (!stats.enabled || stats.successful == 0L && stats.failures == 0L) {
            Hint(stringResource(R.string.advanced_stats_empty))
            return@BunkerCard
        }
        val configuration = LocalConfiguration.current
        val count = remember(configuration) { NumberFormat.getIntegerInstance() }
        val percent = remember(configuration) { NumberFormat.getPercentInstance().apply { maximumFractionDigits = 1 } }
        HorizontalDivider(color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.16f))
        Text(
            stringResource(R.string.advanced_stats_totals, count.format(stats.successful), count.format(stats.failures)),
            fontWeight = FontWeight.SemiBold,
            fontSize = 15.sp,
        )
        if (stats.successful == 0L) return@BunkerCard
        Hint(stringResource(R.string.advanced_stats_share))
        for (row in stats.rows) {
            val label = when (row.source) {
                AdvancedStatsSource.UPSTREAM -> row.transport ?: "DNSBunker"
                AdvancedStatsSource.CACHE -> stringResource(R.string.advanced_stats_cache)
                AdvancedStatsSource.FALLBACK -> stringResource(R.string.advanced_stats_fallback)
                AdvancedStatsSource.ROUTER -> stringResource(R.string.advanced_stats_router)
                AdvancedStatsSource.RULES -> stringResource(R.string.advanced_stats_own)
            }
            val color = when (row.source) {
                AdvancedStatsSource.UPSTREAM -> MaterialTheme.colorScheme.primary
                AdvancedStatsSource.CACHE, AdvancedStatsSource.RULES -> MaterialTheme.colorScheme.secondary
                AdvancedStatsSource.FALLBACK, AdvancedStatsSource.ROUTER -> warning()
            }
            val share = (row.queries.toDouble() / stats.successful).coerceIn(0.0, 1.0)
            Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(label, Modifier.weight(1f), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Text(percent.format(share), fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
                Box(Modifier.fillMaxWidth().height(7.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant)) {
                    Box(Modifier.fillMaxWidth(share.toFloat()).height(7.dp).background(color, CircleShape))
                }
                Hint(stringResource(R.string.advanced_stats_counts, count.format(row.queries), count.format(row.blocked)))
                if (row.source != AdvancedStatsSource.CACHE && row.source != AdvancedStatsSource.RULES) {
                    Hint(stringResource(R.string.advanced_stats_times,
                        stringResource(R.string.latency_value, row.averageMillis),
                        stringResource(R.string.latency_value, row.maxMillis)))
                }
            }
        }
    }
}
