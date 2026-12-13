package ma.amin.aisearch.ui

import android.content.Context
import androidx.compose.runtime.staticCompositionLocalOf
import ma.amin.aisearch.core.data.ColumnRef
import ma.amin.aisearch.core.data.MeterField

/** Which columns a result card shows, in the person's order (empty = the usual first ones), and how to change that. */
data class CardSetup(val fields: List<ColumnRef> = emptyList(), val choose: () -> Unit = {})

val LocalCardSetup = staticCompositionLocalOf { CardSetup() }

/** The column choices kept on this phone: card fields, and the columns of the last export. Column names only, no records. */
object ColumnPrefs {
  const val CARD = "card_fields"
  const val EXPORT = "export_columns"

  private fun prefs(c: Context) = c.getSharedPreferences("columns", Context.MODE_PRIVATE)

  private fun encode(ref: ColumnRef) = ref.field?.let { "f:" + it.name } ?: ("n:" + ref.nameKey.orEmpty())

  private fun decode(text: String): ColumnRef? = when {
    text.startsWith("f:") -> MeterField.entries.firstOrNull { it.name == text.substring(2) }?.let { ColumnRef.of(it) }
    text.startsWith("n:") && text.length > 2 -> ColumnRef(nameKey = text.substring(2))
    else -> null
  }

  fun load(c: Context, key: String): List<ColumnRef> = prefs(c).getString(key, null)?.split('\n')?.mapNotNull(::decode).orEmpty()

  fun save(c: Context, key: String, refs: List<ColumnRef>) {
    prefs(c).edit().putString(key, refs.joinToString("\n", transform = ::encode)).apply()
  }
}
