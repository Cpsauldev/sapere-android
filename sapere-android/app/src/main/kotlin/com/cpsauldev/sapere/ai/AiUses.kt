package com.cpsauldev.sapere.ai

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.cpsauldev.sapere.R

/** How to use the AI. Each icon is the one of the button to look for. */
@Composable
fun AiUses() = Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
    val ask = stringResource(R.string.ask_ai)
    Use(R.drawable.ic_lasso_select, stringResource(R.string.ai_use_select, stringResource(R.string.select)))
    Use(R.drawable.ic_star_shine, stringResource(R.string.ai_use_ask, ask))
    Use(R.drawable.ic_abc, stringResource(R.string.ai_use_handwriting, stringResource(R.string.convert_to_text)))
    Use(R.drawable.ic_auto_stories, stringResource(R.string.ai_use_books, ask))
}

@Composable
private fun Use(@DrawableRes icon: Int, text: String) = Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
    Icon(painterResource(icon), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
    Text(text, style = MaterialTheme.typography.bodyMedium)
}
