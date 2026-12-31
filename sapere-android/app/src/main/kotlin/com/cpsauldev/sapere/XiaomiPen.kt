package com.cpsauldev.sapere

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import android.util.Log
import android.view.InputDevice
import android.view.KeyEvent
import androidx.compose.runtime.staticCompositionLocalOf

/** What the fingers do on the body of a pen without buttons. */
enum class PenGesture { Squeeze, SlideUp, SlideDown }

/**
 * The gestures of the Xiaomi Focus Pen Pro. The pen sends them as keys, but HyperOS keeps most of
 * them unless the app in front has asked its pen service for them. Xiaomi doesn't document that
 * service, only a closed library that uses it, so without the expected answers nothing happens.
 *
 * Tapping the pen twice is left out, because the pen often misses it.
 */
class XiaomiPen(private val context: Context) {
    /** Gets the gestures while an open note wants them, and returns whether it used them. */
    private var listener: ((PenGesture) -> Boolean)? = null

    /** The service tells it about colors picked from the screen, which aren't used here. */
    private val callback = object : Binder() {
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (code != FIRST_CALL_TRANSACTION) return super.onTransact(code, data, reply, flags)
            reply?.writeNoException()
            return true
        }
    }.apply { attachInterface(null, "$SERVICE.IPencilEngineCallback") }

    private var isBound = false
    private var service: IBinder? = null
    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            service = binder
            if (!ask(binder)) Log.w(TAG, "The pen service doesn't give the gestures")
        }

        override fun onServiceDisconnected(name: ComponentName) {
            service = null
        }
    }

    fun start(onGesture: (PenGesture) -> Boolean) {
        stop()
        listener = onGesture
        if (!isSupported(context)) return
        // Even if it fails it has to be unbound
        isBound = true
        try {
            context.bindService(Intent().setClassName(PACKAGE, "$SERVICE.PencilEngineManagerService"), connection, Context.BIND_AUTO_CREATE)
        } catch (e: SecurityException) {
            Log.w(TAG, "The pen service can't be used", e)
        }
    }

    /** The system gets the gestures back. */
    fun stop() {
        listener = null
        if (!isBound) return
        isBound = false
        // The registration stays until the app closes, because the service may not accept a second one
        service?.let { setGestures(it, false) }
        service = null
        context.unbindService(connection)
    }

    /** Returns whether the key was a gesture that has been used. */
    fun use(event: KeyEvent): Boolean {
        val listener = listener ?: return false
        val gesture = gestureOf(event.keyCode, event.source) ?: return false
        // The key repeats while the pen is squeezed
        return event.action != KeyEvent.ACTION_DOWN || event.repeatCount > 0 || listener(gesture)
    }

    /** Older versions of the service don't have the registration with the name of the app. */
    private fun ask(service: IBinder) = setGestures(service, true) ||
        listOf(REGISTER_PACKAGE, REGISTER).any { code ->
            val isRegistered = call(service, code) {
                writeStrongBinder(callback)
                if (code == REGISTER_PACKAGE) writeString(context.packageName)
            } != null
            isRegistered && setGestures(service, true)
        }

    private fun setGestures(service: IBinder, areOn: Boolean) = call(service, SET_FEATURE) {
        writeInt(BODY_GESTURES)
        writeInt(if (areOn) 1 else 0)
    } == 0

    /** Returns what the service answers, which is 0 if there is nothing in the answer, or null if it fails. */
    private fun call(service: IBinder, code: Int, write: Parcel.() -> Unit): Int? {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken("$SERVICE.IPencilEngine")
            data.write()
            if (!service.transact(code, data, reply, 0)) return null
            reply.readException()
            reply.readInt()
        } catch (e: Exception) {
            // Another version of the service can fail in any way, and the notes have to keep working
            Log.w(TAG, "The pen service failed", e)
            null
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    companion object {
        private const val TAG = "XiaomiPen"
        private const val PACKAGE = "com.xiaomi.touchservice"
        private const val SERVICE = "$PACKAGE.pencilengine"

        // The calls of the service
        private const val REGISTER = 1
        private const val SET_FEATURE = 3
        private const val REGISTER_PACKAGE = 4

        private const val BODY_GESTURES = 2

        /** Whether this device has the pen service. */
        fun isSupported(context: Context) = try {
            context.packageManager.getPackageInfo(PACKAGE, 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }

        /** The same keys can come from the controller of a game. */
        private fun gestureOf(keyCode: Int, source: Int): PenGesture? {
            val controllers = listOf(InputDevice.SOURCE_GAMEPAD, InputDevice.SOURCE_JOYSTICK)
            if (controllers.any { source and it == it }) return null
            return when (keyCode) {
                KeyEvent.KEYCODE_BUTTON_7 -> PenGesture.Squeeze
                KeyEvent.KEYCODE_BUTTON_9 -> PenGesture.SlideUp
                KeyEvent.KEYCODE_BUTTON_10 -> PenGesture.SlideDown
                else -> null
            }
        }
    }
}

val LocalXiaomiPen = staticCompositionLocalOf<XiaomiPen?> { null }
