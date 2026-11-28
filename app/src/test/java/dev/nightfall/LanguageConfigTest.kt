// SPDX-License-Identifier: MIT
package dev.nightfall

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/**
 * The locale config against the res trees it describes and the manifest that points at it.
 *
 * `app/src/main/res/xml/locales_config.xml` is what the system's per-app language screen reads, so a
 * locale missing from it is invisible to that screen even though the strings ship, and a locale in it
 * with no strings behind it offers a choice that changes nothing. AGP 8.10.1 can generate this file
 * (`androidResources.generateLocaleConfig`, from the `values-*` trees and a `resources.properties`
 * default), and that would make drift impossible by construction — but a generated file can never
 * disagree with the tree, so the guard below could not fail, and a guard that has only been seen to
 * pass is a guess. Written by hand it is one line per locale, reviewable in the diff, and this test
 * is the thing that bites when the two disagree. Everything here reads source files, so it needs
 * neither the Android SDK nor an emulator.
 */
class LanguageConfigTest {

    private val root: File =
        generateSequence(File("").absoluteFile) { it.parentFile }
            .firstOrNull { File(it, "settings.gradle.kts").isFile }
            ?: error("no settings.gradle.kts above ${File("").absolutePath}")

    private val android = "http://schemas.android.com/apk/res/android"

    private fun parse(file: File) =
        DocumentBuilderFactory.newInstance()
            .apply { isNamespaceAware = true }
            .newDocumentBuilder()
            .parse(file)

    private fun configured(): Set<String> {
        val document = parse(File(root, "app/src/main/res/xml/locales_config.xml"))
        val locales = document.getElementsByTagName("locale")
        return (0 until locales.length)
            .map { (locales.item(it) as Element).getAttributeNS(android, "name") }
            .toSet()
    }

    private fun defaultLocale(): String {
        val document = parse(File(root, "app/src/main/res/xml/locales_config.xml"))
        return (document.getElementsByTagName("locale-config").item(0) as Element)
            .getAttributeNS(android, "defaultLocale")
    }

    /**
     * Every locale the app ships strings for: `values/` is the default (English), and each other
     * `values-*` tree contributes its qualifier. A qualifier is read as a locale when its first
     * segment is a two- or three-letter language subtag — `car` is the one such Android qualifier
     * that is not a language, and a `values-b+sr+Latn` tree names `sr-Latn`.
     */
    private fun shipped(): Set<String> {
        val locales = sortedSetOf("en")
        File(root, "app/src").listFiles().orEmpty().filter { it.isDirectory }.forEach { source ->
            File(source, "res").listFiles().orEmpty()
                .filter { it.isDirectory && it.name.startsWith("values-") }
                .forEach { tree ->
                    val qualifiers = tree.name.removePrefix("values-")
                    val first = qualifiers.substringBefore('-')
                    when {
                        qualifiers.startsWith("b+") -> locales += qualifiers.removePrefix("b+").replace('+', '-')
                        first in NOT_A_LANGUAGE -> Unit
                        LANGUAGE.matches(first) -> locales += first
                    }
                }
        }
        return locales
    }

    @Test
    fun configListsExactlyTheLocalesTheResTreesShip() {
        assertEquals(
            "the locale config and the res trees disagree: add or remove a <locale> in " +
                "app/src/main/res/xml/locales_config.xml beside the values-* tree",
            shipped(),
            configured(),
        )
    }

    @Test
    fun manifestPointsAtTheLocaleConfig() {
        val manifest = parse(File(root, "app/src/main/AndroidManifest.xml"))
        val application = manifest.getElementsByTagName("application").item(0) as Element
        assertEquals(
            "the application must declare android:localeConfig, or Android 13 never offers the " +
                "per-app language screen",
            "@xml/locales_config",
            application.getAttributeNS(android, "localeConfig"),
        )
        assertTrue(
            "the manifest points at a resource that is not there",
            File(root, "app/src/main/res/xml/locales_config.xml").isFile,
        )
    }

    /**
     * The default is the unqualified tree, which is what the system falls back to and what a phone
     * with no matching locale gets. A `values-en` tree beside it would shadow `values/` and make the
     * declared default a lie.
     */
    @Test
    fun theDefaultLocaleIsTheUnqualifiedTree() {
        assertEquals("en", defaultLocale())
        assertTrue("the declared default must be one of the shipped locales", "en" in configured())
        assertTrue(
            "values/ is the English tree, so a values-en tree would shadow it",
            !File(root, "app/src/main/res/values-en").exists(),
        )
    }

    /**
     * The picker is drawn exactly where the platform can act on it, which is Android 13: the version
     * check is arithmetic, so the boundary is checked at the boundary rather than at whichever level
     * a sandbox happens to be.
     */
    @Test
    fun thePickerIsOfferedFromAndroidThirteenOnly() {
        assertTrue(!perAppLanguageSupported(26))
        assertTrue(!perAppLanguageSupported(32))
        assertTrue(perAppLanguageSupported(33))
        assertTrue(perAppLanguageSupported(36))
    }

    private companion object {
        val LANGUAGE = Regex("^[a-z]{2,3}$")
        val NOT_A_LANGUAGE = setOf("car")
    }
}
