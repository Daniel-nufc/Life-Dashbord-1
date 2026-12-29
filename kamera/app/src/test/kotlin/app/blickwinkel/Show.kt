package app.blickwinkel

import androidx.compose.runtime.Composable
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.junit4.ComposeContentTestRule

/** Wie in der App: mit eigener Schrift und eigenen Farben. */
internal fun ComposeContentTestRule.show(content: @Composable () -> Unit) = setContent { BlickwinkelTheme(content) }

/**
 * Wie `waitUntil`, meldet Compose aber jede Änderung an einem `mutableStateOf` selbst. Sonst tut das ein Dienst, den sich alle Tests teilen;
 * nach vielen Tests im selben Lauf bleibt er manchmal stehen, dann bemerkt die Seite nichts und der Test wartet umsonst.
 */
internal fun ComposeContentTestRule.await(ms: Long, what: () -> Boolean) = waitUntil(ms) {
    Snapshot.sendApplyNotifications()
    what()
}
