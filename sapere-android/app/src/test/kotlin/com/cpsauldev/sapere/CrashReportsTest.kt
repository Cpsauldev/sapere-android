package com.cpsauldev.sapere

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.sentry.Hint
import io.sentry.Sentry
import io.sentry.SentryEvent
import io.sentry.android.core.SentryAndroid
import io.sentry.android.core.SentryAndroidOptions
import io.sentry.protocol.Device
import io.sentry.protocol.Mechanism
import io.sentry.protocol.Message
import io.sentry.protocol.SentryException
import io.sentry.protocol.SentryStackTrace
import io.sentry.protocol.User
import java.time.Instant
import java.util.TimeZone
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okio.GzipSource
import okio.buffer
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

private const val PRIVATE = "Diario de Ana"

@RunWith(AndroidJUnit4::class)
class CrashReportsTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()

    @Test
    fun `is off until the person turns it on`() {
        assertFalse(Settings.of(context).sendsCrashes)
        CrashReports.start(context)
        assertFalse(Sentry.isEnabled())
    }

    @Test
    fun `removes what could say something of the person`() {
        val event = SentryEvent().apply {
            user = User().apply { id = "1234" }
            message = Message().apply { formatted = PRIVATE }
            setExtra("note", PRIVATE)
            exceptions = listOf(
                exception("IllegalArgumentException", "Key \"/$PRIVATE.sbn2\" was already used"),
                exception("IndexOutOfBoundsException", "Index 5 out of bounds for length 5"),
                exception("SIGABRT", "Abort").apply { mechanism = Mechanism().apply { type = "tombstone" } },
            )
            contexts.setDevice(Device().apply {
                id = "1234"
                name = PRIVATE
                timezone = TimeZone.getDefault()
                model = "TB-X"
            })
        }
        val clean = CrashReports.clean(event)
        assertNull(clean.user)
        assertNull(clean.message)
        assertNull(clean.extras)
        assertEquals(
            listOf(null, "Index 5 out of bounds for length 5", "Abort"),
            clean.exceptions!!.map { it.value },
        )
        assertTrue(clean.exceptions!!.all { it.stacktrace!!.registers == null })
        with(clean.contexts.device!!) {
            assertNull(id)
            assertNull(name)
            assertNull(timezone)
            assertEquals("TB-X", model)
        }
    }

    private fun exception(type: String, value: String) = SentryException().apply {
        this.type = type
        this.value = value
        stacktrace = SentryStackTrace().apply { registers = mapOf("x0" to "0x41") }
    }

    @Test
    fun `keeps the last crashes without the name of the note`() {
        val diagnostics = Diagnostics(context)
        assertTrue("None" in diagnostics.report())
        for (day in 1L..7) {
            val error = IllegalStateException("Couldn't open $PRIVATE", NullPointerException("day $day"))
            diagnostics.save(error, Instant.ofEpochSecond(day * 86_400))
        }
        val report = diagnostics.report()
        assertFalse(report, "Diario" in report)
        assertTrue(report, "java.lang.IllegalStateException\n    at com.cpsauldev.sapere.CrashReportsTest" in report)
        assertEquals(listOf(7, 6, 5, 4, 3), Regex("NullPointerException: day (\\d)").findAll(report).map { it.groupValues[1].toInt() }.toList())
    }

    @Test
    fun `sends a crash without the name of the note`() = MockWebServer().use { server ->
        server.start()
        server.enqueue(MockResponse())
        SentryAndroid.init(context) {
            CrashReports.configure(it, "http://key@${server.hostName}:${server.port}/1")
        }
        try {
            Sentry.addBreadcrumb(PRIVATE)
            Sentry.captureException(IllegalStateException("Couldn't open $PRIVATE"), Hint())
            val request = server.takeRequest(20, TimeUnit.SECONDS)
            assertNotNull(request)
            val body = okio.Buffer().write(request!!.body!!)
            val text = GzipSource(body).buffer().readUtf8()
            assertTrue(text, "IllegalStateException" in text && "CrashReportsTest" in text)
            assertFalse(text, "Diario" in text)
        } finally {
            Sentry.close()
        }
    }
}
