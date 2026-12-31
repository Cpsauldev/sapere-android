package com.cpsauldev.sapere

import android.net.Uri
import androidx.core.net.toUri
import com.cpsauldev.sapere.ai.ReturnPage
import java.io.Closeable
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeoutOrNull

private const val SIGN_IN_TIME = 10 * 60_000L

/**
 * What the browser gives the answer to after the person signs in somewhere.
 * Only this device can reach it.
 */
class SignInServer(
    /** What the browser shows at the end. */
    private val returnPage: ReturnPage,
    private val path: String,
    preferredPort: Int = 0,
) : Closeable {
    private val server = open(preferredPort)

    /** Where the browser has to go with the answer. */
    val address = "http://127.0.0.1:${server.localPort}$path"

    private fun open(port: Int): ServerSocket {
        val address = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
        return try {
            ServerSocket(port, 0, address)
        } catch (_: IOException) {
            ServerSocket(0, 0, address)
        }
    }

    override fun close() = server.close()

    /** Null if the person takes too long. */
    suspend fun waitForAnswer(state: String): Uri? = coroutineScope {
        // Closing it is the only way to stop waiting
        val closing = launchClosing()
        try {
            withTimeoutOrNull(SIGN_IN_TIME) {
                runInterruptible(Dispatchers.IO) { accept(state) }
            }
        } finally {
            closing.cancel()
        }
    }

    /** Closes the server when the person cancels. */
    private fun CoroutineScope.launchClosing() = launch {
        try {
            awaitCancellation()
        } finally {
            server.close()
        }
    }

    private fun accept(state: String): Uri {
        while (true) {
            server.accept().use { socket ->
                socket.soTimeout = 10_000
                val uri = try {
                    readRequest(socket)
                } catch (_: IOException) {
                    null
                }
                if (uri != null && uri.path == path && uri.getQueryParameter("state") == state) {
                    try {
                        respond(socket, "200 OK", returnPage.html(isAccepted = uri.getQueryParameter("error") == null))
                    } catch (_: IOException) {
                        // The person can still come back to the app
                    }
                    return uri
                }
                try {
                    respond(socket, "404 Not Found", "")
                } catch (_: IOException) {
                    // Nobody important was asking
                }
            }
        }
    }

    private fun readRequest(socket: Socket): Uri? {
        val lines = socket.inputStream.bufferedReader()
        val (method, target) = lines.readLine()?.split(' ')?.takeIf { it.size == 3 } ?: return null
        while (!lines.readLine().isNullOrEmpty()) Unit
        return "http://127.0.0.1$target".toUri().takeIf { method == "GET" }
    }

    private fun respond(socket: Socket, status: String, page: String) {
        val body = page.toByteArray()
        val headers = listOf(
            "HTTP/1.1 $status", "Content-Type: text/html; charset=utf-8", "Content-Length: ${body.size}",
            "Cache-Control: no-store", "Referrer-Policy: no-referrer", "Connection: close",
        )
        socket.outputStream.run {
            write((headers.joinToString("\r\n") + "\r\n\r\n").toByteArray())
            write(body)
            flush()
        }
    }
}

/** The proof that whoever asks for the tokens is who opened the browser. */
internal fun signInChallenge(verifier: String): String = encode(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))

internal fun randomText(length: Int = 32): String = encode(ByteArray(length).also(SecureRandom()::nextBytes))

private fun encode(bytes: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
