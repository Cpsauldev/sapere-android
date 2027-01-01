package com.cpsauldev.sapere

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.annotation.StringRes
import androidx.core.net.toUri

private const val WEBSITE = "https://sapere.cpsaul.com/"

/** The pages of the website that the app opens. They're in Spanish and in English. */
enum class WebPage(@StringRes val title: Int, private val spanish: String, private val english: String) {
    Privacy(R.string.privacy_policy, "privacidad.html", "privacy.html"),
    Legal(R.string.legal_notice, "aviso-legal.html", "legal.html");

    fun open(context: Context) {
        val page = if (currentLanguage(context.resources) == "es") spanish else english
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, "$WEBSITE$page".toUri()))
        } catch (_: ActivityNotFoundException) {
            // Without a browser there's nothing to open it with
        }
    }
}
