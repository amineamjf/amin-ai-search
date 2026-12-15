package ma.amin.aisearch.ui

import android.content.Context
import ma.amin.aisearch.R
import ma.amin.aisearch.core.data.AddressClean
import ma.amin.aisearch.core.data.ColumnView
import ma.amin.aisearch.core.data.ExportColumn
import ma.amin.aisearch.core.data.ExportPlanner
import ma.amin.aisearch.core.data.MeterRowRecord
import ma.amin.aisearch.core.data.MeterText

/** The words of a card picture that do not come from the database, in the app's language. */
data class CardWords(val name: String, val meter: String, val contract: String, val address: String, val commune: String,
  val brand: String, val dn: String, val tour: String, val phone: String, val coords: String, val missing: String)

fun cardWords(c: Context) = CardWords(
  name = c.getString(R.string.field_customer), meter = c.getString(R.string.field_meter), contract = c.getString(R.string.field_contract),
  address = c.getString(R.string.field_address), commune = c.getString(R.string.field_region), brand = c.getString(R.string.card_brand),
  dn = c.getString(R.string.card_dn), tour = c.getString(R.string.card_tour), phone = c.getString(R.string.field_phone),
  coords = c.getString(R.string.card_coords), missing = c.getString(R.string.not_recorded),
)

@androidx.compose.runtime.Composable
fun cardItemName(item: CardItem, headers: List<String>, view: ColumnView): String {
  fun named(c: ExportColumn) = columnName(c, headers, view)
  return when (item) {
    CardItem.NAME -> named(ExportColumn.CUSTOMER)
    CardItem.METER -> named(ExportColumn.METER)
    CardItem.CONTRACT -> named(ExportColumn.CONTRACT)
    CardItem.ADDRESS -> named(ExportColumn.ADDRESS)
    CardItem.COMMUNE -> named(ExportColumn.COMMUNE)
    CardItem.PHONE -> named(ExportColumn.PHONE)
    CardItem.CHIPS -> androidx.compose.ui.res.stringResource(R.string.card_chips)
    CardItem.COORDS -> androidx.compose.ui.res.stringResource(R.string.card_coords)
    CardItem.SOURCE -> androidx.compose.ui.res.stringResource(R.string.card_source)
  }
}

/**
 * The picture of one record, from the chosen items. A column the files do not have, or one the person hid, is left out; an empty
 * value says "not recorded". Returns null when the record has nothing of this kind (the caller then draws what its card shows).
 */
fun recordCardContent(record: MeterRowRecord, settings: ReportSettings, view: ColumnView, words: CardWords, source: String): CardContent? {
  val headers = record.cells.map { it.columnName }

  /** Label and value of a column, or null when it is absent or hidden. */
  fun read(column: ExportColumn, fallbackLabel: String): Pair<String, String>? {
    val ref = ExportPlanner.resolve(column, headers) ?: return null
    val cells = record.cells.filter { if (ref.field != null) it.field == ref.field else MeterText.key(it.columnName) == ref.nameKey }
    val cell = cells.firstOrNull { it.value.isNotBlank() } ?: cells.firstOrNull() ?: return null
    if (!view.isShown(cell.columnName)) return null
    // the person's own name for the column, else the app's plain word for it
    val label = view.names[MeterText.key(cell.columnName)]?.takeIf { it.isNotBlank() } ?: fallbackLabel
    val value = cell.value.trim().let { if (column == ExportColumn.ADDRESS) AddressClean.clean(it) else it }
    return label to value
  }

  fun on(item: CardItem) = item !in settings.cardOff
  val name = if (on(CardItem.NAME)) read(ExportColumn.CUSTOMER, words.name) else null
  val meter = if (on(CardItem.METER)) read(ExportColumn.METER, words.meter) else null
  val blocks = ArrayList<CardBlock>()
  var found = name != null || meter != null
  var showSource = false
  fun line(v: Pair<String, String>?) {
    if (v == null) return
    found = true
    blocks += CardBlock.Line(v.first, v.second.ifEmpty { words.missing })
  }
  for (item in settings.cardOrder) {
    if (!on(item)) continue
    when (item) {
      CardItem.NAME, CardItem.METER -> Unit
      CardItem.CONTRACT -> line(read(ExportColumn.CONTRACT, words.contract))
      CardItem.ADDRESS -> line(read(ExportColumn.ADDRESS, words.address))
      CardItem.COMMUNE -> line(read(ExportColumn.COMMUNE, words.commune))
      CardItem.PHONE -> {
        // a landline and a mobile column: the first one filled
        val main = read(ExportColumn.PHONE, words.phone)
        val other = record.cells.firstOrNull { MeterText.key(it.columnName) == "portable" && it.value.isNotBlank() && view.isShown(it.columnName) }
        line(if (main != null && main.second.isEmpty() && other != null) main.first to other.value.trim() else main)
      }
      CardItem.CHIPS -> {
        val chips = listOfNotNull(
          read(ExportColumn.BRAND, words.brand), read(ExportColumn.DN, words.dn), read(ExportColumn.TOUR, words.tour),
        ).map { it.first to it.second.ifEmpty { "—" } }
        if (chips.isNotEmpty()) { found = true; blocks += CardBlock.Chips(chips) }
      }
      CardItem.COORDS -> {
        val lat = read(ExportColumn.LATITUDE, words.coords)
        val lon = read(ExportColumn.LONGITUDE, words.coords)
        if (lat != null && lon != null) {
          line(words.coords to if (lat.second.isEmpty() || lon.second.isEmpty()) "" else "${lat.second}, ${lon.second}")
        }
      }
      CardItem.SOURCE -> showSource = true
    }
  }
  if (!found) return null
  return CardContent(
    titleLabel = name?.first.orEmpty(), title = name?.let { it.second.ifEmpty { words.missing } }.orEmpty(),
    meterLabel = meter?.first.orEmpty(), meter = meter?.let { it.second.ifEmpty { words.missing } }.orEmpty(),
    blocks = blocks, source = if (showSource) source else "", scale = settings.cardSize.scale, theme = settings.theme,
  )
}

/** Made-up values, to show in the settings what the picture will look like. */
@androidx.compose.runtime.Composable
fun sampleCard(settings: ReportSettings, headers: List<String>, view: ColumnView): CardContent {
  val words = cardWords(androidx.compose.ui.platform.LocalContext.current)
  val shown = settings.cardOrder.filter { it !in settings.cardOff }
  val blocks = ArrayList<CardBlock>()
  for (item in shown) {
    val label = cardItemName(item, headers, view)
    when (item) {
      CardItem.CONTRACT -> blocks += CardBlock.Line(label, "100001")
      CardItem.ADDRESS -> blocks += CardBlock.Line(label, "12 RUE EXEMPLE 1")
      CardItem.COMMUNE -> blocks += CardBlock.Line(label, "Sidi Kacem")
      CardItem.PHONE -> blocks += CardBlock.Line(label, words.missing)
      CardItem.CHIPS -> blocks += CardBlock.Chips(listOf(words.brand to "MARQUE1", words.dn to "15", words.tour to "101"))
      CardItem.COORDS -> blocks += CardBlock.Line(label, "34.000000, -5.000000")
      CardItem.NAME, CardItem.METER, CardItem.SOURCE -> Unit
    }
  }
  val name = if (CardItem.NAME in shown) cardItemName(CardItem.NAME, headers, view) else ""
  val meter = if (CardItem.METER in shown) cardItemName(CardItem.METER, headers, view) else ""
  return CardContent(
    titleLabel = name, title = if (name.isEmpty()) "" else "CLIENT EXEMPLE A", meterLabel = meter, meter = if (meter.isEmpty()) "" else "4S2A0000101",
    blocks = blocks, source = "", scale = settings.cardSize.scale, theme = settings.theme,
  )
}
