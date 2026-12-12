package ma.amin.aisearch

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

/**
 * The app's language: the system's, or Arabic, French or English chosen in Tools. No library: the choice is kept in a small
 * preferences file and applied by wrapping the activity's and service's context, which works on every supported Android version.
 *
 * Arabic always uses Latin digits (0-9), so meter, contract and phone numbers, dates and coordinates read the same in every
 * language and match what is stored in the files.
 */
object AppLanguage {
  const val SYSTEM = "system"
  const val ARABIC = "ar"
  const val FRENCH = "fr"
  const val ENGLISH = "en"

  /** In the order shown to the person. */
  val choices = listOf(SYSTEM, ARABIC, FRENCH, ENGLISH)

  private const val PREFS = "amin_language"
  private const val KEY = "code"

  fun stored(context: Context): String {
    val code = runCatching { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, SYSTEM) }.getOrNull() ?: SYSTEM
    return if (code in choices) code else SYSTEM
  }

  fun save(context: Context, code: String) {
    if (code !in choices) return
    runCatching { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, code).apply() }
  }

  /** The locale for a stored [code]; [system] is the device's current one. Arabic is pinned to Latin digits. */
  fun localeFor(code: String, system: Locale): Locale {
    val base = if (code == SYSTEM || code !in choices) system else Locale.forLanguageTag(code)
    return latinDigits(base)
  }

  fun latinDigits(locale: Locale): Locale =
    if (locale.language == "ar") Locale.Builder().setLocale(locale).setUnicodeLocaleKeyword("nu", "latn").build() else locale

  /** [base] with the chosen language, text direction and number formats; the process default locale follows it. */
  fun wrap(base: Context): Context {
    val config = Configuration(base.resources.configuration)
    val locale = localeFor(stored(base), config.locales[0])
    Locale.setDefault(locale)
    config.setLocale(locale)
    return base.createConfigurationContext(config)
  }
}
