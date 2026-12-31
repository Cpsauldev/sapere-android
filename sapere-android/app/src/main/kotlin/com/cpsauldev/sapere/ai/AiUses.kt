package com.cpsauldev.sapere.ai

import androidx.compose.runtime.Composable
import com.cpsauldev.sapere.R
import com.cpsauldev.sapere.library.Group

/** How to use the AI, in short. Each icon is the one of the button to look for. */
@Composable
fun AiUses() = Group {
    note(R.drawable.ic_lasso_select, R.string.ai_use_select)
    note(R.drawable.ic_auto_stories, R.string.ai_use_books)
    note(R.drawable.ic_star_shine, R.string.ai_use_ask)
}
