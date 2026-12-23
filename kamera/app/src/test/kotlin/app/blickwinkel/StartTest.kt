package app.blickwinkel

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import android.content.pm.PackageManager
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class StartTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    @Test
    fun `startet ohne Kamera-Erlaubnis mit Erklärung`() {
        rule.onNodeWithText("Den Ausschnitt finde ich.", substring = true).assertExists()
        rule.onNodeWithText("Kamera erlauben und los").performClick()
        rule.onNodeWithText("Ohne Kamera geht es nicht").assertExists()
    }

    @Test
    fun `App kann nicht ins Internet`() {
        val info = rule.activity.packageManager.getPackageInfo(rule.activity.packageName, PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong()))
        assertFalse("android.permission.INTERNET" in info.requestedPermissions.orEmpty())
    }
}
