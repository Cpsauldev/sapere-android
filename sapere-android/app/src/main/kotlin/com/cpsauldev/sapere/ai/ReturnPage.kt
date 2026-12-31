package com.cpsauldev.sapere.ai

import android.content.Context
import android.text.TextUtils
import com.cpsauldev.sapere.R

const val CHATGPT = "chatgpt"
const val DRIME = "drime"

/**
 * What the browser opens to come back from a service. They're also in the
 * manifest. Unique to this app, so that Android doesn't ask which one to open.
 */
internal fun returnAddress(context: Context, service: String) = "${context.packageName}://$service"

/** What the browser shows after signing in, for the person to know that they can come back. */
class ReturnPage(
    /** An address that opens the app. */
    private val address: String,
    private val language: String,
    private val isRightToLeft: Boolean,
    private val accepted: String,
    private val denied: String,
    private val button: String,
) {
    /** It tries to come back by itself, but some browsers only allow it when the person touches the button. */
    fun html(isAccepted: Boolean) = """
        <!DOCTYPE html>
        <html lang="${encode(language)}" dir="${if (isRightToLeft) "rtl" else "ltr"}">
        <head>
        <meta charset="utf-8">
        <meta name="viewport" content="width=device-width, initial-scale=1">
        <meta name="color-scheme" content="light dark">
        <meta http-equiv="refresh" content="1;url=${encode(address)}">
        <title>Sapere</title>
        <style>
        :root { --page: #fff; --text: #1b1b1f; --button: #1f2a5c; --label: #fff; }
        @media (prefers-color-scheme: dark) {
            :root { --page: #121316; --text: #e4e2e6; --button: #bac3ff; --label: #1b2559; }
        }
        body {
            align-items: center; background: var(--page); box-sizing: border-box; color: var(--text); display: flex;
            flex-direction: column; font: 1.125rem/1.5 system-ui, sans-serif; justify-content: center; margin: 0;
            min-height: 100vh; padding: 1.5rem; text-align: center;
        }
        h1 { font-size: 1.75rem; margin: 0; }
        p { margin: 1rem 0 2rem; max-width: 24rem; }
        a {
            background: var(--button); border-radius: 2rem; color: var(--label); font-weight: 600;
            padding: 1rem 2rem; text-decoration: none;
        }
        </style>
        </head>
        <body>
        <h1>Sapere</h1>
        <p>${encode(if (isAccepted) accepted else denied)}</p>
        <a href="${encode(address)}">${encode(button)}</a>
        </body>
        </html>
    """.trimIndent()

    private fun encode(text: String): String = TextUtils.htmlEncode(text)

    companion object {
        fun of(context: Context, service: String = CHATGPT): ReturnPage {
            val configuration = context.resources.configuration
            return ReturnPage(
                returnAddress(context, service),
                configuration.locales[0].toLanguageTag(),
                configuration.layoutDirection == android.view.View.LAYOUT_DIRECTION_RTL,
                context.getString(R.string.chatgpt_return),
                context.getString(R.string.chatgpt_return_denied),
                context.getString(R.string.chatgpt_return_button),
            )
        }
    }
}
