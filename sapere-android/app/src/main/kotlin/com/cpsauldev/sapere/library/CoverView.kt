package com.cpsauldev.sapere.library

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cpsauldev.sapere.core.Cover
import com.cpsauldev.sapere.core.CoverDesign
import com.cpsauldev.sapere.inGrays
import kotlin.math.ceil

/** The part of the width that looks like the spine of a notebook. */
private const val SPINE = 0.08f

/** Fills its space with a cover. Without a [title], it doesn't have a label. */
@Composable
fun CoverView(cover: Cover, title: String?, photo: ImageBitmap?, modifier: Modifier = Modifier) {
    Box(modifier.inGrays()) {
        if (cover.design == CoverDesign.Photo && photo != null) {
            Image(photo, contentDescription = null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        Canvas(Modifier.fillMaxSize()) {
            if (cover.design != CoverDesign.Photo || photo == null) paint(cover.design, Color(cover.color))
            paintSpine()
        }
        if (cover.showsTitle && title != null) {
            Text(
                title,
                Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 12.dp, top = 24.dp)
                    // The same in the dark theme, because the cover is too
                    .background(Color(0xFFFFFBF2), RoundedCornerShape(4.dp))
                    .padding(8.dp, 10.dp),
                color = Color(0xFF2B2925),
                style = MaterialTheme.typography.titleSmall,
                textAlign = TextAlign.Center,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun DrawScope.paintSpine() {
    val width = size.width * SPINE
    drawRect(Color.Black.copy(alpha = 0.18f), size = Size(width, size.height))
    drawRect(Color.White.copy(alpha = 0.25f), Offset(width, 0f), Size(size.width * 0.008f, size.height))
}

private fun DrawScope.paint(design: CoverDesign, color: Color) = clipRect {
    val light = lerp(color, Color.White, 0.35f)
    val dark = lerp(color, Color.Black, 0.25f)
    val unit = size.width / 8
    val rows = ceil(size.height / unit).toInt()
    drawRect(color)
    when (design) {
        CoverDesign.Plain, CoverDesign.Photo -> {}
        CoverDesign.Band -> drawRect(dark, Offset(0f, size.height * 0.68f), Size(size.width, size.height * 0.14f))
        CoverDesign.Stripes -> rotate(45f) {
            for (index in -8..16 step 2) {
                drawRect(light, Offset(index * unit, -size.height), Size(unit, 3 * size.height))
            }
        }
        CoverDesign.Dots -> for (row in 0..rows) for (column in 0..8) {
            val shift = if (row % 2 == 0) 0f else unit / 2
            drawCircle(light, unit * 0.18f, Offset(column * unit + shift, row * unit))
        }
        CoverDesign.Squares -> {
            for (column in 0..8 step 2) drawRect(light.copy(alpha = 0.5f), Offset(column * unit, 0f), Size(unit, size.height))
            for (row in 0..rows step 2) drawRect(light.copy(alpha = 0.5f), Offset(0f, row * unit), Size(size.width, unit))
        }
        CoverDesign.Waves -> for (row in 0..rows) {
            val wave = Path().apply {
                moveTo(-unit, row * unit)
                for (column in 0..5) relativeQuadraticTo(unit / 2, if (column % 2 == 0) -unit * 0.8f else unit * 0.8f, unit * 2, 0f)
            }
            drawPath(wave, light, style = Stroke(unit * 0.16f))
        }
        CoverDesign.Triangles -> for (row in 0..rows / 2) for (column in 0..4) {
            val corner = Offset(column * unit * 2, row * unit * 2)
            val triangle = Path().apply {
                moveTo(corner.x, corner.y)
                lineTo(corner.x + unit * 2, corner.y)
                if ((row + column) % 2 == 0) lineTo(corner.x, corner.y + unit * 2) else lineTo(corner.x + unit * 2, corner.y + unit * 2)
                close()
            }
            drawPath(triangle, if ((row * 3 + column) % 4 < 2) light else dark)
        }
        CoverDesign.Leaves -> for (row in 0..rows / 2) for (column in 0..4) {
            val corner = Offset(column * unit * 2, row * unit * 2)
            rotate(if ((row + column) % 2 == 0) 0f else 90f, corner + Offset(unit, unit)) {
                // Where two circles meet
                val leaf = Path().apply {
                    moveTo(corner.x, corner.y)
                    arcTo(Rect(corner - Offset(unit * 2, 0f), Size(unit * 4, unit * 4)), 270f, 90f, false)
                    arcTo(Rect(corner - Offset(0f, unit * 2), Size(unit * 4, unit * 4)), 90f, 90f, false)
                    close()
                }
                drawPath(leaf, if (column % 2 == 0) light else dark)
            }
        }
    }
}
