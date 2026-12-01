/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package com.benbrowser.android.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.dp

/**
 * A plain slider. Material's value-and-callback Slider is retired in the
 * Compose version Firefox uses, so Ben draws its own: a track, a filled part
 * and a thumb, with tap and drag, and slider semantics for TalkBack.
 */
@Composable
fun BenSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
) {
    val color = MaterialTheme.colorScheme.primary
    val trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.2f)
    val callback = rememberUpdatedState(onValueChange)
    val span = (valueRange.endInclusive - valueRange.start).takeIf { it > 0f } ?: 1f
    val fraction = ((value - valueRange.start) / span).coerceIn(0f, 1f)

    fun valueAt(x: Float, width: Float): Float =
        valueRange.start + (x / width.coerceAtLeast(1f)).coerceIn(0f, 1f) * span

    Canvas(
        modifier
            .fillMaxWidth()
            .height(40.dp)
            .semantics {
                progressBarRangeInfo = ProgressBarRangeInfo(value, valueRange)
                setProgress { target -> callback.value(target.coerceIn(valueRange.start, valueRange.endInclusive)); true }
            }
            .pointerInput(valueRange) {
                detectTapGestures { offset -> callback.value(valueAt(offset.x, size.width.toFloat())) }
            }
            .pointerInput(valueRange) {
                detectDragGestures { change, _ ->
                    change.consume()
                    callback.value(valueAt(change.position.x, size.width.toFloat()))
                }
            },
    ) {
        val y = size.height / 2
        val thumb = 10.dp.toPx()
        val x = thumb + (size.width - 2 * thumb) * fraction
        drawLine(trackColor, Offset(thumb, y), Offset(size.width - thumb, y), strokeWidth = 4.dp.toPx(), cap = StrokeCap.Round)
        drawLine(color, Offset(thumb, y), Offset(x, y), strokeWidth = 4.dp.toPx(), cap = StrokeCap.Round)
        drawCircle(color, radius = thumb, center = Offset(x, y))
    }
}
