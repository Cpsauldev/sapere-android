package com.cpsauldev.sapere

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.util.Log
import android.view.View

enum class ScreenChoice { Automatic, Eink, Normal }

/** How the Lenovo Smart Paper shows what changes in a view. The numbers are the ones of its system. */
enum class ScreenMode(val number: Int) {
    /** With every gray. */
    Normal(0),

    /** The fastest one, only in black and white. For menus. */
    Quick(1),

    /** For what is moving. It imitates grays with dots. */
    Moving(5),
}

/** Recognizes the devices with an electronic ink screen, because Android doesn't tell. */
object Eink {
    /** Makers and brands that only have electronic ink screens. */
    private val MAKERS = listOf(
        "onyx", "boox", "boyue", "likebook", "haoqing", "meebook", "bigme", "hyread", "tolino", "ratta", "supernote",
        "viwoods", "artatech", "inkbook", "mobiscribe", "moaan", "pocketbook", "boeye", "topjoy", "linfiny", "crema",
        "fidibo", "ridi",
    )

    /** Devices from makers that also have other screens. */
    private val MODELS = listOf(
        "sp101fu", // Lenovo Smart Paper
        "bnrv", // Nook readers. The Nook tablets are bntv.
        "hitv205n", // Hisense Touch
        "dpt-", // Sony Digital Paper
        "ainote", "iflytek ebook", "inkpalm", "moaanmix",
    )

    val isDetected by lazy { isEink(Build.MANUFACTURER, Build.BRAND, Build.MODEL) || hasEinkManager() }

    val hasColors by lazy { hasColors(Build.MANUFACTURER, Build.BRAND, Build.MODEL) }

    /** Whether the system can draw what the pen writes in any app. Lenovo calls it Inking mode. */
    val hasInkingMode by lazy { Build.MODEL.lowercase().contains("sp101fu") }

    /** Whether the app knows how to remove what is left on the screen. The other devices do it on their own. */
    val canClean by lazy { hasInkingMode || hasMakerPen }

    fun isEink(maker: String, brand: String, model: String): Boolean {
        val makers = "$maker $brand".lowercase()
        return MAKERS.any { it in makers } || MODELS.any { it in model.lowercase() }
    }

    /** Going by the name, such as NoteAir3C, B751C or HiBreak Color. */
    fun hasColors(maker: String, brand: String, model: String): Boolean {
        val name = model.lowercase()
        val endsInC = listOf("onyx", "boox", "bigme").any { it in "$maker $brand".lowercase() } && name.endsWith("c")
        return isEink(maker, brand, model) && ("color" in name || endsInC)
    }

    /**
     * Redraws the whole screen to remove what is left from before, which flashes.
     *
     * It isn't part of Android. The call is the one that KOReader uses on the
     * Lenovo Smart Paper.
     */
    @SuppressLint("PrivateApi", "WrongConstant")
    fun refresh(context: Context) {
        if (!hasInkingMode) return
        try {
            val manager = context.getSystemService("eink") ?: return
            Class.forName("android.os.EinkManager")
                .getMethod("screenRefresh", Boolean::class.javaPrimitiveType, Int::class.javaPrimitiveType)
                .invoke(manager, true, 1)
        } catch (e: ReflectiveOperationException) {
            Log.w("Eink", "The screen couldn't be refreshed", e)
        }
    }

    /** Chooses between speed and quality for a view. Only the Lenovo Smart Paper has it. */
    @SuppressLint("PrivateApi", "WrongConstant")
    fun setMode(view: View, mode: ScreenMode) {
        if (!hasInkingMode) return
        try {
            View::class.java.getMethod("setEinkUpdateMode", Int::class.javaPrimitiveType).invoke(view, mode.number)
            if (mode == ScreenMode.Quick) return
            val manager = view.context.getSystemService("eink") ?: return
            Class.forName("android.os.EinkManager")
                .getMethod("enableFullUiAuto", Boolean::class.javaPrimitiveType)
                .invoke(manager, mode == ScreenMode.Moving)
        } catch (e: ReflectiveOperationException) {
            Log.w("Eink", "The mode of the screen couldn't be changed", e)
        }
    }

    /** Some of the systems made for these screens have this class, whatever the maker. */
    private fun hasEinkManager() = try {
        Class.forName("android.os.EinkManager")
        true
    } catch (_: ClassNotFoundException) {
        false
    }
}
