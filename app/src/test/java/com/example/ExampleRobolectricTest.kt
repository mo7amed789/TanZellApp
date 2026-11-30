package com.example

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ApplicationProvider
import com.google.firebase.FirebaseApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun `manifest resolves MainActivity and app renders sign in screen without crashing`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("Tanzeel Enterprise", context.getString(R.string.app_name))
        assertNotNull(FirebaseApp.getInstance())

        val activityInfo = context.packageManager.getActivityInfo(
            ComponentName(context.packageName, MainActivity::class.java.name),
            PackageManager.MATCH_DEFAULT_ONLY
        )
        assertEquals("com.example.MainActivity", activityInfo.name)

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("google_sign_in_button").assertIsDisplayed()
    }
}
