/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import re.muwmix.yuma.R
import re.muwmix.yuma.ui.theme.zeroPillShape
import re.muwmix.yuma.utils.PerformanceSnapshot
import re.muwmix.yuma.utils.PerformanceTelemetry
import java.util.Locale

private const val LIVE_INTERVAL_MS = 3_000L

/** Última medição de desempenho, atualizada enquanto a aba estiver aberta. */
@Composable
internal fun PerformanceLiveCard(
    onMeasure: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val snapshot by PerformanceTelemetry.latest.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        PerformanceTelemetry.start(context)
        while (true) {
            delay(LIVE_INTERVAL_MS)
            try {
                PerformanceTelemetry.measure(context, record = false)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Sem medição agora: o cartão continua com a anterior.
            }
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.perf_live_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            FilledTonalButton(onClick = onMeasure, shape = zeroPillShape()) {
                Text(stringResource(R.string.perf_measure_now))
            }
        }
        performanceTiles(snapshot).chunked(2).forEach { pair ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                pair.forEach { (icon, label, value) ->
                    NerdStatChip(
                        icon = icon,
                        label = stringResource(label),
                        value = value,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

/** Ícone, rótulo e valor de cada bloco; "—" quando o aparelho não informa. */
internal fun performanceTiles(snapshot: PerformanceSnapshot?): List<Triple<Int, Int, String>> {
    fun value(format: PerformanceSnapshot.() -> String) = snapshot?.format() ?: "—"

    fun decimal(
        pattern: String,
        vararg args: Any,
    ) = String.format(Locale.getDefault(), pattern, *args)

    return listOf(
        Triple(R.drawable.speed, R.string.perf_cpu, value { decimal("%.1f%%", cpuPercent) }),
        Triple(
            R.drawable.graphic_eq,
            R.string.perf_fps,
            value { if (totalFrames == 0) decimal("— / %.0f Hz", refreshRateHz) else decimal("%.0f / %.0f Hz", fps, refreshRateHz) },
        ),
        Triple(R.drawable.stats, R.string.perf_janks, value { "$jankFrames / $totalFrames" }),
        Triple(R.drawable.timer, R.string.perf_worst_frame, value { if (totalFrames == 0) "—" else decimal("%.1f ms", maxFrameMs) }),
        Triple(R.drawable.token, R.string.perf_heap, value { "$heapUsedMb / $heapMaxMb MB" }),
        Triple(R.drawable.token, R.string.perf_native_pss, value { "$nativeHeapMb / $pssMb MB" }),
        Triple(
            R.drawable.bolt,
            R.string.perf_battery,
            value { (if (batteryPct >= 0) "$batteryPct%" else "—") + decimal(" · %.1f °C", batteryTempC) },
        ),
        Triple(
            R.drawable.bolt,
            R.string.perf_power,
            value {
                listOfNotNull(
                    batteryCurrentMa?.let { decimal("%.0f mA", it) },
                    batteryPowerW?.let { decimal("%.2f W", it) },
                ).joinToString(" · ").ifEmpty { "—" }
            },
        ),
    )
}
