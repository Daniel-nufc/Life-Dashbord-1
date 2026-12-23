package app.blickwinkel

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.ComposeContentTestRule

/** Wie in der App: mit eigener Schrift und eigenen Farben. */
internal fun ComposeContentTestRule.show(content: @Composable () -> Unit) = setContent { BlickwinkelTheme(content) }
