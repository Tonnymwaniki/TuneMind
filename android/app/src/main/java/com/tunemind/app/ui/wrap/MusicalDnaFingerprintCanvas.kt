package com.tunemind.app.ui.wrap

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tunemind.app.domain.wrap.MusicalDnaProfile
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Deterministic 6-axis Musical DNA radial geometric visual.
 * Uses pure Compose Canvas (zero external GPU shaders) for crisp, low-memory rendering.
 */
@Composable
fun MusicalDnaFingerprintCanvas(
    dna: MusicalDnaProfile,
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    val dims = dna.dimensionList()
    val seedHash = dna.fingerprintSeed.hashCode()
    val phaseShift = ((seedHash and 0xFF) / 255.0) * 0.25

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier.size(220.dp),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.size(210.dp)) {
                val cx = size.width / 2f
                val cy = size.height / 2f
                val maxR = min(size.width, size.height) * 0.44f

                // Concentric studio calibration rings
                listOf(0.33f, 0.66f, 1.0f).forEach { frac ->
                    drawCircle(
                        color = Color.White.copy(alpha = 0.14f),
                        radius = maxR * frac,
                        center = Offset(cx, cy),
                        style = Stroke(width = 1.5f),
                    )
                }

                // Subtle harmonic web ring driven by deterministic fingerprintSeed
                val harmonicPath = Path()
                val steps = 48
                for (i in 0..steps) {
                    val t = (2.0 * PI * i / steps)
                    val dimIdx = (i * dims.size / steps) % dims.size
                    val dimVal = (dims[dimIdx].second.coerceIn(15, 100) / 100.0)
                    val wave = 0.85 + 0.15 * sin(t * 6.0 + phaseShift * 10.0)
                    val r = (maxR * dimVal * wave * 0.82).toFloat()
                    val px = cx + (r * cos(t - PI / 2.0)).toFloat()
                    val py = cy + (r * sin(t - PI / 2.0)).toFloat()
                    if (i == 0) harmonicPath.moveTo(px, py) else harmonicPath.lineTo(px, py)
                }
                harmonicPath.close()
                drawPath(
                    path = harmonicPath,
                    color = accentColor.copy(alpha = 0.12f),
                )

                // 6-dimension polygon + spokes + nodes
                val poly = Path()
                val points = mutableListOf<Offset>()
                dims.forEachIndexed { idx, (_, score) ->
                    val angle = -PI / 2.0 + (2.0 * PI * idx / dims.size)
                    val cosA = cos(angle).toFloat()
                    val sinA = sin(angle).toFloat()
                    drawLine(
                        color = Color.White.copy(alpha = 0.18f),
                        start = Offset(cx, cy),
                        end = Offset(cx + maxR * cosA, cy + maxR * sinA),
                        strokeWidth = 1.5f,
                    )
                    val norm = (score.coerceIn(14, 100) / 100f)
                    val pt = Offset(cx + maxR * norm * cosA, cy + maxR * norm * sinA)
                    points.add(pt)
                    if (idx == 0) poly.moveTo(pt.x, pt.y) else poly.lineTo(pt.x, pt.y)
                }
                poly.close()

                drawPath(
                    path = poly,
                    brush = Brush.radialGradient(
                        colors = listOf(accentColor.copy(alpha = 0.45f), accentColor.copy(alpha = 0.16f)),
                        center = Offset(cx, cy),
                        radius = maxR,
                    ),
                )
                drawPath(
                    path = poly,
                    color = accentColor,
                    style = Stroke(width = 3.5f),
                )
                points.forEach { pt ->
                    drawCircle(color = Color.White, radius = 5.5f, center = pt)
                    drawCircle(color = accentColor, radius = 3.2f, center = pt)
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        // Compact 2-column 6-dimension score readout
        val rows = dims.chunked(2)
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            rows.forEach { pair ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    pair.forEach { (label, score) ->
                        Row(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = label,
                                color = Color.White.copy(alpha = 0.72f),
                                fontSize = 12.sp,
                            )
                            Text(
                                text = "$score",
                                color = accentColor,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }
        }
    }
}
