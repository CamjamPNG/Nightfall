// SPDX-License-Identifier: MIT
package dev.nightfall

import android.app.LocaleManager
import android.content.Context
import android.os.Build
import android.os.LocaleList
import androidx.annotation.StringRes

/**
 * The languages Nightfall ships, in the order the picker offers them.
 *
 * `SYSTEM` is not a locale: it is the absence of a per-app choice, which is what makes the app
 * follow the phone. The other two are the tags in `res/xml/locales_config.xml`, and their names are
 * `translatable="false"` because a language is written in its own language — "Español" reads the
 * same on an English phone as on a Spanish one.
 */
enum class AppLanguage(val tag: String?, @StringRes val label: Int) {
    SYSTEM(null, R.string.settings_language_system),
    ENGLISH("en", R.string.settings_language_english),
    SPANISH("es", R.string.settings_language_spanish);

    companion object {
        /** The choice a stored tag means, or [SYSTEM] when nothing is stored or the tag is unknown. */
        fun of(tag: String?): AppLanguage {
            val language = tag?.substringBefore('-')?.lowercase()
            return AppLanguage.entries.firstOrNull { it.tag != null && it.tag == language } ?: SYSTEM
        }
    }
}

/**
 * Whether the platform has a per-app language at all: the API and the Settings screen arrived in
 * Android 13 (API 33, `TIRAMISU`). The level is a parameter so the boundary can be checked as
 * arithmetic instead of at whichever level a test sandbox happens to run.
 */
fun perAppLanguageSupported(sdk: Int = Build.VERSION.SDK_INT): Boolean =
    sdk >= Build.VERSION_CODES.TIRAMISU

/**
 * The language this app is set to, read from the system rather than remembered here: the choice is
 * stored by the platform, so it survives a restart and an app update without this app keeping a copy
 * that could disagree with Android's own Settings screen.
 */
fun applicationLanguage(context: Context): AppLanguage {
    // Written as a version check rather than through [perAppLanguageSupported] because that is the
    // shape lint can follow: a helper it cannot see through would report this as an API-33 call on a
    // minSdk-26 app.
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return AppLanguage.SYSTEM
    val locales = context.getSystemService(LocaleManager::class.java)?.applicationLocales
    return AppLanguage.of(locales?.takeUnless { it.isEmpty }?.get(0)?.toLanguageTag())
}

/**
 * Sets the app's language. The system stores it, applies the configuration change and recreates the
 * activity, which is how the new strings reach the screen; nothing here needs to restart anything.
 *
 * Below Android 13 there is nowhere for this to go, so it does nothing — the picker is never drawn
 * there either, because a control that cannot change anything is worse than its absence.
 */
fun setApplicationLanguage(context: Context, language: AppLanguage) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val manager = context.getSystemService(LocaleManager::class.java) ?: return
    manager.applicationLocales =
        language.tag
            ?.let { LocaleList.forLanguageTags(it) }
            ?: LocaleList.getEmptyLocaleList()
}
