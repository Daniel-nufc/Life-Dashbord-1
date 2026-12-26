package app.blickwinkel

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    @Test
    fun `geteilt wird nach dem gewählten Eintrag verstanden`() {
        val one = Uri.parse("content://fremd/1")
        fun sent(by: String, action: String = Intent.ACTION_SEND) = Intent(action).setClassName("app.blickwinkel", "app.blickwinkel.$by").putExtra(Intent.EXTRA_STREAM, one)
        with(Shared.of(sent("Momente"))!!) { assertTrue(film && !edit && images == listOf(one)) }
        with(Shared.of(sent("Bearbeiten"))!!) { assertTrue(edit && !film) }
        with(Shared.of(sent("MainActivity"))!!) { assertTrue(!edit && !film) }
        assertNull(Shared.of(Intent(Intent.ACTION_MAIN)))
        assertEquals(Door.CAMERA, Shared.of(Intent(android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))?.door)
        assertNull(Shared.of(Intent(Shared.OPEN).putExtra("ziel", "GIBTESNICHT")))
        assertNull(Shared.of(Intent(Intent.ACTION_SEND)))
        // Jeder Eintrag am App-Symbol führt an ein bekanntes Ziel
        val xml = rule.activity.resources.getXml(R.xml.shortcuts)
        val aims = generateSequence { xml.next().takeIf { it != org.xmlpull.v1.XmlPullParser.END_DOCUMENT } }.filter { it == org.xmlpull.v1.XmlPullParser.START_TAG && xml.name == "extra" }.map { xml.getAttributeValue("http://schemas.android.com/apk/res/android", "value") }.toList()
        assertEquals(listOf(Door.SELFIE, Door.POSES, Door.SORT), aims.map { Door.valueOf(it) })
        // Das Handy bietet „Beste Momente“ nur bei Videos an
        val pm = rule.activity.packageManager
        fun offered(type: String) = pm.queryIntentActivities(Intent(Intent.ACTION_SEND).setType(type), PackageManager.ResolveInfoFlags.of(0)).map { it.activityInfo.name.substringAfterLast('.') }
        assertEquals(listOf("Momente"), offered("video/mp4"))
        assertFalse("Momente" in offered("image/jpeg"))
    }
}
