package com.cpsauldev.sapere.editor

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CameraTest {
    private val camera = Camera().apply {
        pages = List(3) { 1000f to 1400f }
        resize(800f, 700f)
    }

    @Test
    fun `the whole page fits and is centered`() {
        val bounds = camera.bounds(0)
        assertEquals(500f, bounds.width(), 0.01f)
        assertEquals(700f, bounds.height(), 0.01f)
        assertEquals(400f, bounds.centerX(), 0.01f)
        assertEquals(1200f, camera.bounds(1).centerX(), 0.01f)
    }

    @Test
    fun `zooming keeps the point under the fingers`() {
        val before = camera.pointOnPage(400f, 350f)
        camera.zoomTo(3f, 400f, 350f)
        val after = camera.pointOnPage(400f, 350f)
        assertEquals(before.first, after.first, 0.01f)
        assertEquals(before.second, after.second, 0.01f)
    }

    @Test
    fun `a page can't be moved past its edges`() {
        camera.zoomTo(3f, 400f, 350f)
        camera.pan(5000f, 5000f, turning = false)
        assertEquals(0f, camera.bounds(0).left, 0.01f)
        assertEquals(0f, camera.bounds(0).top, 0.01f)
        assertFalse(camera.canPan(1f, 0f))
        assertTrue(camera.canPan(-1f, 0f))

        camera.zoomTo(0.2f, 400f, 350f)
        assertEquals(1f, camera.zoom, 0f)
        assertEquals(400f, camera.bounds(0).centerX(), 0.01f)
    }

    @Test
    fun `dragging far or fast enough turns the page`() {
        camera.pan(-100f, 0f, turning = true)
        assertEquals(0, camera.pageAfterDrag(velocity = null))
        assertEquals(1, camera.pageAfterDrag(velocity = -2000f))
        assertEquals(0, camera.pageAfterDrag(velocity = 2000f))
        camera.pan(-150f, 0f, turning = true)
        assertEquals(1, camera.pageAfterDrag(velocity = null))
    }

    @Test
    fun `there is nothing before the first page or after the last`() {
        camera.pan(300f, 0f, turning = true)
        assertEquals(0f, camera.overscroll, 0f)
        camera.jumpTo(2)
        camera.pan(-300f, 0f, turning = true)
        assertEquals(0f, camera.overscroll, 0f)
        assertEquals(2, camera.pageAfterDrag(velocity = -2000f))
    }

    @Test
    fun `turning keeps the zoom and starts at the top`() {
        camera.zoomTo(3f, 400f, 350f)
        val left = camera.left
        camera.jumpTo(1)
        assertEquals(left, camera.left, 0.01f)
        assertEquals(0f, camera.top, 0f)
        assertEquals(3f, camera.zoom, 0f)
        camera.jumpTo(0, fromBottom = true)
        assertEquals(700f, camera.bounds(0).bottom, 0.01f)
    }

    @Test
    fun `the keyboard doesn't move the page`() {
        camera.zoomTo(3f, 300f, 200f)
        val before = camera.bounds(0)
        camera.resize(800f, 300f, fitHeight = 700f)
        assertEquals(before, camera.bounds(0))
        camera.resize(800f, 700f)
        assertEquals(before, camera.bounds(0))
    }

    @Test
    fun `a page a bit taller than the screen can use all of its width`() {
        camera.pages = listOf(1000f to 2200f, 1000f to 3000f)
        camera.resize(1000f, 1900f)
        assertEquals(1900f, camera.bounds(0).height(), 0.01f)
        camera.fitsWidth = { true }
        camera.refit()
        assertEquals(1000f, camera.bounds(0).width(), 0.01f)
        assertEquals(0f, camera.bounds(0).left, 0.01f)
        assertTrue(camera.canPan(0f, -1f))
        // This one would be too long
        camera.jumpTo(1)
        assertEquals(1900f, camera.bounds(1).height(), 0.01f)
    }

    @Test
    fun `turning the device keeps the middle of the page`() {
        camera.zoomTo(3f, 300f, 200f)
        val before = camera.pointOnPage(400f, 350f)
        camera.resize(700f, 800f)
        val after = camera.pointOnPage(350f, 400f)
        assertEquals(before.first, after.first, 0.01f)
        assertEquals(before.second, after.second, 0.01f)
    }

    /** Five pages on a wide screen, where 1 and 2 are together, then 3 and 4, and 5 is alone. */
    private fun openBook() = Camera().apply {
        allowsPairs = true
        pages = List(5) { 1000f to 1400f }
        resize(1200f, 700f)
    }

    @Test
    fun `two pages are together on a wide screen`() {
        val book = openBook()
        assertEquals(0..1, book.shownPages)
        assertEquals(100f, book.bounds(0).left, 0.01f)
        assertEquals(600f, book.bounds(0).right, 0.01f)
        assertEquals(600f, book.bounds(1).left, 0.01f)
        assertEquals(700f, book.bounds(1).height(), 0.01f)
        assertEquals(1300f, book.bounds(2).left, 0.01f)
        assertEquals(2, book.nextPage)
        assertEquals(null, book.previousPage)

        book.jumpTo(1)
        assertEquals(100f, book.bounds(0).left, 0.01f)
        assertEquals(1300f, book.bounds(2).left, 0.01f)
        assertEquals(0f, book.pointOnPage(600f, 0f).first, 0.01f)

        // The last one is alone
        book.jumpTo(4)
        assertEquals(4..4, book.shownPages)
        assertEquals(600f, book.bounds(4).centerX(), 0.01f)
        assertEquals(500f, book.bounds(4).width(), 0.01f)
        assertEquals(null, book.nextPage)
        assertEquals(2, book.previousPage)
    }

    @Test
    fun `two pages turn and zoom together`() {
        val book = openBook()
        book.pan(-400f, 0f, turning = true)
        assertEquals(2, book.pageAfterDrag(velocity = null))
        book.jumpTo(3)
        book.pan(400f, 0f, turning = true)
        assertEquals(0, book.pageAfterDrag(velocity = null))

        book.jumpTo(3)
        book.zoomTo(3f, 600f, 350f)
        assertEquals(600f, book.bounds(2).right, 0.01f)
        assertEquals(book.bounds(2).right, book.bounds(3).left, 0.01f)
        book.pan(5000f, 0f, turning = false)
        assertEquals(0f, book.bounds(2).left, 0.01f)
        book.pan(-5000f, 0f, turning = false)
        assertEquals(1200f, book.bounds(3).right, 0.01f)
    }

    @Test
    fun `there is one page if two don't fit well`() {
        val book = openBook()
        book.jumpTo(3)
        book.resize(700f, 1200f)
        assertEquals(3..3, book.shownPages)
        assertEquals(350f, book.bounds(3).centerX(), 0.01f)
        book.resize(1200f, 700f)
        assertEquals(2..3, book.shownPages)
        assertEquals(100f, book.bounds(2).left, 0.01f)

        book.pages = List(5) { 1600f to 900f }
        assertEquals(3..3, book.shownPages)
        book.pages = listOf(1000f to 1400f)
        assertEquals(0..0, book.shownPages)
        assertEquals(600f, book.bounds(0).centerX(), 0.01f)
    }

    @Test
    fun `pages of different sizes are side by side`() {
        val book = openBook()
        book.pages = listOf(1000f to 1400f, 500f to 700f)
        assertEquals(book.bounds(0).right, book.bounds(1).left, 0.01f)
        assertEquals(book.bounds(0).centerY(), book.bounds(1).centerY(), 0.01f)
        assertEquals(600f, (book.bounds(0).left + book.bounds(1).right) / 2, 0.01f)
    }
}
