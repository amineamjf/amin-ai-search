package ma.amin.aisearch.ui

import android.content.Context
import ma.amin.aisearch.core.data.ExportColumn
import ma.amin.aisearch.core.data.ExportDefaults
import ma.amin.aisearch.core.data.ExportPlanner
import ma.amin.aisearch.core.data.ReportTheme

/** What a card picture can hold. NAME and METER are the two big blocks on top; the others are rows, in the person's order. */
enum class CardItem { NAME, METER, CONTRACT, ADDRESS, COMMUNE, CHIPS, PHONE, COORDS, SOURCE }

enum class CardSize(val scale: Float) { SMALL(0.85f), MEDIUM(1f), LARGE(1.2f) }

/** The look of the Excel files and of the card picture, as chosen in the settings. */
data class ReportSettings(
  val theme: ReportTheme = ReportTheme.BLUE,
  /** Columns of an Excel list, in order, when the written request names none. */
  val excelColumns: List<ExportColumn> = ExportPlanner.DEFAULT_COLUMNS,
  val cardOrder: List<CardItem> = CardItem.entries,
  val cardOff: Set<CardItem> = setOf(CardItem.SOURCE),
  val cardSize: CardSize = CardSize.MEDIUM,
) {
  /** Hands the Excel choices to the engine that writes the files. */
  fun apply() {
    ReportTheme.current = theme
    ExportDefaults.columns = excelColumns
  }
}

val LocalReportSettings = androidx.compose.runtime.staticCompositionLocalOf { ReportSettings() }

/** Kept on this phone (choices only, no records), so it survives updates. */
object ReportPrefs {
  private fun prefs(c: Context) = c.getSharedPreferences("report", Context.MODE_PRIVATE)

  private inline fun <reified T : Enum<T>> list(text: String?): List<T>? =
    text?.split(',')?.mapNotNull { name -> enumValues<T>().firstOrNull { it.name == name } }

  fun load(c: Context): ReportSettings {
    val p = prefs(c)
    val d = ReportSettings()
    val order = list<CardItem>(p.getString("card_order", null)) ?: d.cardOrder
    return ReportSettings(
      theme = list<ReportTheme>(p.getString("theme", null))?.firstOrNull() ?: d.theme,
      excelColumns = list<ExportColumn>(p.getString("excel_columns", null))?.takeIf { it.isNotEmpty() } ?: d.excelColumns,
      cardOrder = order + CardItem.entries.filter { it !in order },
      cardOff = list<CardItem>(p.getString("card_off", null))?.toSet() ?: d.cardOff,
      cardSize = list<CardSize>(p.getString("card_size", null))?.firstOrNull() ?: d.cardSize,
    )
  }

  fun save(c: Context, s: ReportSettings) {
    prefs(c).edit()
      .putString("theme", s.theme.name)
      .putString("excel_columns", s.excelColumns.joinToString(",") { it.name })
      .putString("card_order", s.cardOrder.joinToString(",") { it.name })
      .putString("card_off", s.cardOff.joinToString(",") { it.name })
      .putString("card_size", s.cardSize.name)
      .apply()
  }
}
