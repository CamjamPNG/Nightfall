// SPDX-License-Identifier: MIT
package dev.nightfall

import android.app.LocaleManager
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParser

/**
 * The Language row on the real Settings screen, and what choosing a language does to the system.
 *
 * The per-app locale is system state, not app state: Nightfall stores no copy of it, so what these
 * tests can prove is that the row reads the system's own value, that a choice reaches
 * `LocaleManager`, and that the row then reads the new value back. They cannot prove that the
 * activity the platform recreates comes back in Spanish — that is the platform's job and no device
 * has shown it, which is why the README keeps it in the unverified table.
 *
 * A restart is the same fact from the other side: nothing in this app's storage holds the choice, so
 * a second process reads it from `LocaleManager` or not at all.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h914dp-420dpi")
class LanguageSettingsTest : PlaybackHarness() {

    private val manager: LocaleManager
        get() = compose.activity.getSystemService(LocaleManager::class.java)

    /**
     * The row is a lazy list item, so it is scrolled to before it is touched. It is found by its
     * description rather than by its text, because the current choice is drawn as text too and a
     * search for "Language" would have to guess which of the two it got.
     */
    private fun languageRow(): SemanticsNodeInteraction {
        val matcher = hasContentDescription(app.getString(R.string.settings_language))
        compose.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(matcher)
        compose.waitForIdle()
        return compose.onNode(matcher)
    }

    private fun openSettings() {
        compose
            .onAllNodesWithText(app.getString(R.string.nav_settings), useUnmergedTree = true)
            .onFirst()
            .performClick()
        compose.waitForIdle()
    }

    private fun state(node: SemanticsNodeInteraction): String? =
        node.fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription)

    @Test
    fun theRowNamesItselfAndStatesTheCurrentChoice() {
        openSettings()
        val row = languageRow()

        row.assert(hasClickAction())
        row.assert(
            SemanticsMatcher.expectValue(
                SemanticsProperties.ContentDescription,
                listOf(app.getString(R.string.settings_language)),
            )
        )
        assertEquals(
            "the row does not state the choice, so a screen reader cannot say what it is set to",
            app.getString(R.string.settings_language_system),
            state(row),
        )
        // A finger hits the node's touch bounds, which a component may inflate past what it draws.
        val scale = compose.density.density
        val height = row.fetchSemanticsNode().touchBoundsInRoot.height / scale
        assertTrue("the language row is ${height}dp tall, under the 48dp target", height >= 48f)
    }

    @Test
    fun everyShippedLanguageIsOfferedAndTheCurrentOneIsSelected() {
        openSettings()
        languageRow().performClick()
        compose.waitForIdle()

        AppLanguage.entries.forEach { language ->
            val option =
                compose
                    .onNode(hasText(app.getString(language.label)) and isSelectable())
            option.assertExists()
            assertEquals(
                "the selected option is not the language the app is set to",
                language == AppLanguage.SYSTEM,
                option.fetchSemanticsNode().config.getOrNull(SemanticsProperties.Selected),
            )
        }
    }

    @Test
    fun choosingSpanishReachesTheSystemAndTheRowReadsItBack() {
        openSettings()
        languageRow().performClick()
        compose.waitForIdle()

        compose.onNodeWithText(app.getString(R.string.settings_language_spanish)).performClick()
        compose.waitForIdle()

        assertEquals(
            "the choice never reached the per-app locale, so Android's own Settings screen would " +
                "disagree with this one",
            "es",
            manager.applicationLocales.toLanguageTags(),
        )
        assertEquals(AppLanguage.SPANISH, applicationLanguage(app))
        assertEquals(
            "the row still states what it stated before the choice",
            app.getString(R.string.settings_language_spanish),
            state(languageRow()),
        )

        // Reopening reads the choice back from the system rather than from anything remembered:
        // the option marked as current is the one the manager now holds.
        languageRow().performClick()
        compose.waitForIdle()
        assertEquals(
            "the list does not mark the language the system now holds",
            true,
            compose
                .onNode(
                    hasText(app.getString(R.string.settings_language_spanish)) and isSelectable()
                )
                .fetchSemanticsNode()
                .config
                .getOrNull(SemanticsProperties.Selected),
        )

        // And back to following the phone: an empty locale list is "no per-app choice".
        compose.onNodeWithText(app.getString(R.string.settings_language_system)).performClick()
        compose.waitForIdle()
        assertEquals("", manager.applicationLocales.toLanguageTags())
        assertEquals(AppLanguage.SYSTEM, applicationLanguage(app))
    }

    /**
     * The config as the phone reads it: through the app's own resource table, which is the copy the
     * framework parses. A file in the source tree that never reaches `resources.arsc` would leave
     * Android 13's per-app screen empty.
     */
    @Test
    fun theLocaleConfigIsShippedAsAResource() {
        val parser = app.resources.getXml(R.xml.locales_config)
        val names = mutableListOf<String>()
        var default = ""
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                when (parser.name) {
                    "locale-config" ->
                        default = parser.getAttributeValue(ANDROID, "defaultLocale").orEmpty()
                    "locale" -> names += parser.getAttributeValue(ANDROID, "name").orEmpty()
                }
            }
            event = parser.next()
        }
        assertEquals(setOf("en", "es"), names.toSet())
        assertEquals("en", default)
    }

    private companion object {
        const val ANDROID = "http://schemas.android.com/apk/res/android"
    }
}
