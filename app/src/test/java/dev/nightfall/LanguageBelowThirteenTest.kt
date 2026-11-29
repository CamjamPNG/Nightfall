// SPDX-License-Identifier: MIT
package dev.nightfall

import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The Language row where the platform cannot honour it: Android 11.
 *
 * Below Android 13 there is no per-app language — no API, and nothing in the system's Settings — and
 * adding AppCompat just for this would be a second UI toolkit in an app that has one. So the row is
 * not drawn at all rather than drawn and inert, and the rest of the Appearance section still is:
 * the assertion that the reduced-motion row is on screen is what proves this is Settings and not an
 * empty screen. `docs/LOCALIZATION.md` and the README say the same thing in words.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [30], qualifiers = "w411dp-h914dp-420dpi")
class LanguageBelowThirteenTest : PlaybackHarness() {

    @Test
    fun theRowIsAbsentAndTheAppFollowsThePhone() {
        compose
            .onAllNodesWithText(app.getString(R.string.nav_settings), useUnmergedTree = true)
            .onFirst()
            .performClick()
        compose.waitForIdle()

        assertTrue("this scenario is not running below Android 13", !perAppLanguageSupported())
        compose
            .onNodeWithText(app.getString(R.string.settings_reduced_motion), useUnmergedTree = true)
            .assertExists()
        assertTrue(
            "the language row is drawn on an Android that cannot act on it",
            compose
                .onAllNodes(hasContentDescription(app.getString(R.string.settings_language)))
                .fetchSemanticsNodes()
                .isEmpty(),
        )

        // And the setter is inert rather than a crash or a silent lie: there is nowhere for the
        // choice to go, so the app still reports that it follows the phone.
        assertEquals(AppLanguage.SYSTEM, applicationLanguage(app))
        setApplicationLanguage(app, AppLanguage.SPANISH)
        assertEquals(AppLanguage.SYSTEM, applicationLanguage(app))
    }
}
