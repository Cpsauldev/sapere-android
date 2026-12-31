package com.cpsauldev.sapere

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** A thin line with a small circle, in place of the thick track and the bar of Material. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CompactSlider(
    value: Float,
    onChange: (Float) -> Unit,
    range: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    onFinish: (() -> Unit)? = null,
) {
    val state = remember(range) { SliderState(value, trackRange = range) }
    state.value = value
    Slider(
        state,
        onChange,
        modifier,
        onValueChangeFinished = onFinish,
        thumb = {
            // Taller than the circle, so that a finger can reach it
            Box(Modifier.size(16.dp, 36.dp), Alignment.Center) {
                Box(Modifier.size(16.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
            }
        },
        track = {
            SliderDefaults.Track(
                it,
                Modifier.height(4.dp),
                drawStopIndicator = null,
                thumbTrackGapSize = 0.dp,
                trackInsideCornerSize = 0.dp,
            )
        },
    )
}
