package com.cpsauldev.sapere.core

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlurMaskFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import androidx.core.graphics.createBitmap
import java.nio.ByteBuffer
import kotlin.math.floor

/** Of the side of the picture that is repeated over the page, in pixels and on the page. */
private const val PIXELS = 512
private const val SIDE = 128f

/** How many grains fit in it. They are taller than wide. */
private const val COLUMNS = 90
private const val ROWS = 45
private const val OCTAVES = 5

private const val MAX_OPACITY = 0.7f

/** The grain of the paper that graphite leaves without color. */
object PencilTexture {
    private val shader by lazy {
        BitmapShader(paintGrain(), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT).apply {
            setLocalMatrix(Matrix().apply { setScale(SIDE / PIXELS, SIDE / PIXELS) })
        }
    }

    /** Painting it takes a moment, so it's better before it's needed. */
    fun prepare() {
        shader
    }

    /** The color of [paint] stays. */
    fun applyTo(paint: Paint, size: Float) {
        paint.shader = shader
        // Soft edges
        val sigma = minOf(size * 0.2f, 3f)
        val radius = (sigma - 0.5f) / 0.57735f
        if (radius > 0) paint.maskFilter = BlurMaskFilter(radius, BlurMaskFilter.Blur.NORMAL)
    }

    /** The shader needs a picture that is only opacity to use the color of the paint. */
    private fun paintGrain(): Bitmap {
        val bitmap = createBitmap(PIXELS, PIXELS, Bitmap.Config.ALPHA_8)
        val row = bitmap.rowBytes
        val opacities = ByteArray(row * PIXELS)
        for (y in 0 until PIXELS) for (x in 0 until PIXELS) {
            val noise = noise(x.toFloat() / PIXELS, y.toFloat() / PIXELS) / 2 + 0.5f
            opacities[y * row + x] = (easeInOut(noise) * MAX_OPACITY * 255).toInt().toByte()
        }
        bitmap.copyPixelsFromBuffer(ByteBuffer.wrap(opacities))
        return bitmap
    }

    private fun noise(x: Float, y: Float): Float {
        var sum = 0f
        var weight = 0.5f
        for (octave in 0 until OCTAVES) {
            val columns = COLUMNS shl octave
            val rows = ROWS shl octave
            sum += weight * smoothNoise(x * columns, y * rows, columns, rows, octave)
            weight /= 2
        }
        return sum
    }

    /** Between random values at each whole number, which repeat so that the picture has no seams. */
    private fun smoothNoise(x: Float, y: Float, columns: Int, rows: Int, seed: Int): Float {
        val left = floor(x).toInt()
        val top = floor(y).toInt()
        fun at(column: Int, row: Int) = random(column % columns, row % rows, seed)
        fun smooth(t: Float) = t * t * (3 - 2 * t)
        fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t
        val u = smooth(x - left)
        val v = smooth(y - top)
        return mix(mix(at(left, top), at(left + 1, top), u), mix(at(left, top + 1), at(left + 1, top + 1), u), v)
    }

    private fun random(x: Int, y: Int, seed: Int): Float {
        var hash = x * 374761393 + y * 668265263 + seed * 1274126177
        hash = (hash xor (hash ushr 13)) * 1103515245
        hash = hash xor (hash ushr 16)
        return (hash and 0xFFFF) / 65535f
    }

    private fun easeInOut(x: Float) = if (x < 0.5f) 2 * x * x else 1 - (2 - 2 * x) * (2 - 2 * x) / 2
}
