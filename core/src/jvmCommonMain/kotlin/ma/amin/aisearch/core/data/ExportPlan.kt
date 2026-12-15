package ma.amin.aisearch.core.data

/** Counts reported after matching an attached file (nothing is ever dropped: source = output). */
data class FileMatchCounts(
  val source: Int, val output: Int, val matched: Int, val toVerify: Int, val notFound: Int, val duplicates: Int,
  /** Completing a table: cells filled from the database, and cells that differ from it (kept, or corrected when asked). */
  val filled: Int = 0, val differences: Int = 0,
)

/**
 * A request turned into a file, ready to preview and to write. The sheets read the database lazily, so a result is only usable while
 * the connection that built it is open; [previewHeader] and [previewRows] are copied out for the screen.
 */
class ExportResult(
  val spec: ExportSpec,
  /** French file name without spaces and without extension. */
  val fileBase: String,
  val title: String,
  val sheets: List<ReportSheet>,
  /** Data rows of the first sheet (the list, the groups, the duplicate rows or the matched file). */
  val rowCount: Int,
  /** Rows of the database the request selected (before grouping). */
  val selectedRows: Int,
  val previewHeader: List<String>,
  val previewRows: List<List<String>>,
  val counts: FileMatchCounts? = null,
  /** Columns the person named that this database does not have: skipped, and said so. */
  val skippedColumns: List<ExportColumn> = emptyList(),
  /** Duplicate groups that exist beyond the ones written. */
  val truncatedGroups: Int = 0,
  /** For an attached table: per output column, the column of the attached table it comes from (null = not typed by the person). */
  val editable: List<Int?> = emptyList(),
  /** What was understood of an attached file: its size, the key column found and how, shown to the person. */
  val diagnosis: String = "",
  /** The latest date (ISO) of a Remplacements file, kept so the next file can ask for the newer rows only. */
  val newestDate: String = "",
) {
  val sheetCount: Int get() = sheets.size

  /** Every data row of the first sheet as plain text, for CSV, PDF and Word (which have no colours or sheets). */
  fun plainHeader(): List<String> = sheets.first().columns.map { it.label }
  fun plainRows(): Sequence<List<String>> = sheets.first().rows.map { it.cells }
}

/** What could be done with a request. Nothing is written in any case. */
sealed class ExportOutcome {
  data class Ready(val result: ExportResult) : ExportOutcome()

  /** The request is about a file the person attached, and none has been given yet. */
  data class NeedsFile(val spec: ExportSpec) : ExportOutcome()

  /** A column the request filters, sorts, groups or splits by does not exist in the imported files. */
  data class MissingColumns(val missing: List<ExportColumn>, val nearest: List<String>) : ExportOutcome()

  /** More sheets than a phone can handle were asked for. */
  data class TooManySheets(val count: Int) : ExportOutcome()

  /** The attached file has no column of meter numbers. */
  data class NoKeyColumn(val spec: ExportSpec) : ExportOutcome()
}

/** The columns of a list when the request names none (chosen in the settings; empty = the usual ones). */
object ExportDefaults {
  @Volatile var columns: List<ExportColumn> = emptyList()
}

/** Column labels, widths and kinds of the report look (French only: no Arabic text is ever written into a file). */
object ExportLook {
  /** The person's own name for the column when they gave one in the settings, else the French name of the reports. */
  fun label(c: ExportColumn): String = ExportPlanner.HEADERS[c].orEmpty()
    .firstNotNullOfOrNull { key -> ColumnView.current.names[key]?.takeIf { it.isNotBlank() } } ?: standardLabel(c)

  private fun standardLabel(c: ExportColumn): String = when (c) {
    ExportColumn.CONTRACT -> "Contrat"
    ExportColumn.METER -> "N° Compteur"
    ExportColumn.CUSTOMER -> "Nom"
    ExportColumn.UR -> "UR"
    ExportColumn.ADDRESS -> "Adresse"
    ExportColumn.CATEGORY -> "Categorie"
    ExportColumn.DN -> "DN"
    ExportColumn.BRAND -> "Marque"
    ExportColumn.MODEL -> "Modele"
    ExportColumn.AGENCY -> "Agence"
    ExportColumn.COMMUNE -> "Commune"
    ExportColumn.SECTOR -> "Secteur"
    ExportColumn.TOUR -> "Tournee"
    ExportColumn.LATITUDE -> "Latitude"
    ExportColumn.LONGITUDE -> "Longitude"
    ExportColumn.PHONE -> "Telephone"
    ExportColumn.MAPS_LINK -> "Position"
  }

  fun width(c: ExportColumn): Int = when (c) {
    ExportColumn.CONTRACT -> 12
    ExportColumn.METER -> 22
    ExportColumn.CUSTOMER -> 26
    ExportColumn.UR -> 16
    ExportColumn.ADDRESS -> 36
    ExportColumn.CATEGORY -> 24
    ExportColumn.DN -> 7
    ExportColumn.BRAND -> 13
    ExportColumn.MODEL -> 16
    ExportColumn.AGENCY -> 16
    ExportColumn.COMMUNE -> 14
    ExportColumn.SECTOR -> 12
    ExportColumn.TOUR -> 12
    ExportColumn.LATITUDE, ExportColumn.LONGITUDE -> 14
    ExportColumn.PHONE -> 14
    ExportColumn.MAPS_LINK -> 11
  }

  fun kind(c: ExportColumn): ColKind = when (c) {
    ExportColumn.LATITUDE, ExportColumn.LONGITUDE -> ColKind.COORD
    ExportColumn.DN -> ColKind.NUMBER
    ExportColumn.MAPS_LINK -> ColKind.LINK
    else -> ColKind.TEXT
  }

  /** Short fields (codes, numbers, DN, dates) are centred, long text (name, address, observation) is left. */
  fun centered(c: ExportColumn): Boolean = c !in setOf(
    ExportColumn.CUSTOMER, ExportColumn.ADDRESS, ExportColumn.CATEGORY, ExportColumn.AGENCY, ExportColumn.COMMUNE, ExportColumn.MODEL,
  )

  fun column(c: ExportColumn) = ReportColumn(label(c), kind(c), width(c), centered(c))

  val OBSERVATION = ReportColumn("Observation", ColKind.TEXT, 34, false)
}

/** Cleaning of an address for a report: only the trailing zone code goes, never the name of a street or a person. */
object AddressClean {
  // ", 16xxx EAU ..." and "16xxx EAU ..." at the end
  private val ZONE_WITH_CODE = Regex("""\s*,?\s*\b16\d{2,4}\b\s*EAU\b.*$""", RegexOption.IGNORE_CASE)
  // " EAU <zone>" at the end, but never "DE L EAU" / "L'EAU" inside a street name
  private val ZONE = Regex("""(?<!\bL)(?<!\bL')\s+EAU\s+\S.*$""", RegexOption.IGNORE_CASE)
  // a fragment like ", 16" left at the end
  private val FRAGMENT = Regex("""\s*,\s*16\s*$""")

  fun clean(address: String): String {
    var s = address.trim()
    s = ZONE_WITH_CODE.replace(s, "")
    s = ZONE.replace(s, "")
    s = FRAGMENT.replace(s, "")
    return s.trim().trimEnd(',').trim()
  }
}

/** The part of a request that names database columns, resolved against the headers of the imported files. */
class ExportPlan(
  val spec: ExportSpec,
  val refs: Map<ExportColumn, ColumnRef>,
  /** The columns of the file, in order (not the Maps link: see [mapsLink]). */
  val columns: List<ExportColumn>,
  val mapsLink: Boolean,
  /** Columns a filter, sort, group or split needs and the files do not have. */
  val missing: List<ExportColumn>,
  /** Columns that were only displayed and the files do not have. */
  val skipped: List<ExportColumn>,
  val headers: List<String>,
) {
  /** Every column of the sheet, in order, the Maps link last. */
  val outputColumns: List<ExportColumn> get() = columns + if (mapsLink) listOf(ExportColumn.MAPS_LINK) else emptyList()

  fun ref(c: ExportColumn): ColumnRef = refs.getValue(c)

  /** Every phone column of the files (a database often has a landline and a mobile column): "no phone" means all of them are empty. */
  internal fun phoneRefs(): List<ColumnRef> {
    val main = ref(ExportColumn.PHONE)
    val more = headers.filter {
      val k = MeterText.key(it)
      MeterField.detect(it) == MeterField.PHONE || k.contains("portable") || k.contains("mobile") || k.contains("gsm") || k.startsWith("notel")
    }.map { ColumnRef.named(it) }
    return (listOf(main) + more).distinct()
  }

  fun conditions(): List<Condition> = spec.conditions.flatMap { c ->
    val refsOf = if (c.column == ExportColumn.PHONE && c.op == "empty") phoneRefs() else listOf(ref(c.column))
    refsOf.map { r ->
      when (c.op) {
        "empty" -> Condition(r, CondOp.EMPTY)
        "not_empty" -> Condition(r, CondOp.NOT_EMPTY)
        "contains" -> Condition(r, CondOp.CONTAINS, c.value.orEmpty())
        else -> Condition(r, CondOp.EQUALS, c.value.orEmpty())
      }
    }
  }

  fun sort(): List<SortSpec> = spec.sort.map { (c, desc) -> SortSpec(ref(c), desc) }
}

/** Finds, for each column a person can name, the column of the imported files that holds it. */
object ExportPlanner {
  /** Exact folded headers first (a database has many columns of one kind: "Agence", "Commune" and "Code Secteur" are all places). */
  internal val HEADERS: Map<ExportColumn, List<String>> = mapOf(
    ExportColumn.CONTRACT to listOf("numctaabt", "numerocontrat", "contrat", "contract", "عقد"),
    ExportColumn.METER to listOf("sdmactu", "numeroserie", "ncompteur", "numerocompteur", "compteur", "meter", "عداد"),
    ExportColumn.CUSTOMER to listOf("titulaire", "nom", "client", "name", "اسم"),
    ExportColumn.ADDRESS to listOf("adresseliv", "adresse", "address", "عنوان"),
    ExportColumn.LATITUDE to listOf("coordx", "latitude", "lat"),
    ExportColumn.LONGITUDE to listOf("coordy", "longitude", "lon", "lng"),
    ExportColumn.COMMUNE to listOf("commune", "agencecommune", "جماعه", "بلديه"),
    ExportColumn.SECTOR to listOf("codesecteur", "secteur", "قطاع"),
    ExportColumn.TOUR to listOf("trn", "tournee", "tour", "تورني"),
    ExportColumn.BRAND to listOf("mrqcpt", "marque", "brand", "ماركه"),
    ExportColumn.MODEL to listOf("mdlapt", "modele", "model", "موديل"),
    ExportColumn.DN to listOf("diafacabt", "dn", "diametre", "calibre", "قطر"),
    ExportColumn.AGENCY to listOf("agence", "agency", "وكاله"),
    ExportColumn.UR to listOf("libellelotreleve", "ur", "lot"),
    ExportColumn.CATEGORY to listOf("catabt", "categorie", "category", "فئه"),
  )

  /** When no exact header exists, the recognised field of the column (phone has two columns, which the field covers together). */
  private val FIELDS: Map<ExportColumn, MeterField> = mapOf(
    ExportColumn.CONTRACT to MeterField.CONTRACT, ExportColumn.METER to MeterField.METER, ExportColumn.CUSTOMER to MeterField.CUSTOMER,
    ExportColumn.ADDRESS to MeterField.ADDRESS, ExportColumn.PHONE to MeterField.PHONE, ExportColumn.LATITUDE to MeterField.LATITUDE,
    ExportColumn.LONGITUDE to MeterField.LONGITUDE, ExportColumn.COMMUNE to MeterField.REGION, ExportColumn.BRAND to MeterField.METER_TYPE,
  )

  /** The columns of a list when the person does not choose (the order of the reference files). */
  val DEFAULT_COLUMNS = listOf(
    ExportColumn.CONTRACT, ExportColumn.METER, ExportColumn.CUSTOMER, ExportColumn.UR, ExportColumn.ADDRESS, ExportColumn.CATEGORY,
    ExportColumn.DN, ExportColumn.BRAND, ExportColumn.MODEL, ExportColumn.AGENCY, ExportColumn.COMMUNE,
  )

  fun resolve(column: ExportColumn, headers: List<String>): ColumnRef? {
    if (column == ExportColumn.MAPS_LINK) return null
    val byKey = headers.associateBy { MeterText.key(it) }
    for (k in HEADERS[column].orEmpty()) byKey[k]?.let { return ColumnRef.named(it) }
    FIELDS[column]?.let { f ->
      // A field is only a fallback when some header really is that field (otherwise a filter would silently match nothing).
      if (headers.any { MeterField.detect(it) == f }) return ColumnRef.of(f)
    }
    return null
  }

  fun plan(spec: ExportSpec, headers: List<String>): ExportPlan {
    val refs = LinkedHashMap<ExportColumn, ColumnRef>()
    fun need(c: ExportColumn): Boolean {
      if (c == ExportColumn.MAPS_LINK) return true
      if (c in refs) return true
      val r = resolve(c, headers) ?: return false
      refs[c] = r
      return true
    }
    val missing = LinkedHashSet<ExportColumn>()
    for (c in spec.conditions.map { it.column } + spec.sort.map { it.first } + listOfNotNull(spec.groupBy, spec.splitSheetsBy, spec.duplicateColumn, spec.key)) {
      if (!need(c)) missing += c
    }

    val wantsMaps = ExportColumn.MAPS_LINK in spec.extraColumns || ExportColumn.MAPS_LINK in spec.columns
    val named = spec.columns.filter { it != ExportColumn.MAPS_LINK }
    var chosen = if (spec.only) named else named + ExportDefaults.columns.ifEmpty { DEFAULT_COLUMNS }.filter { it !in named }
    // A Maps link comes with its latitude and longitude (unless the person removed them), the way the reference files have it.
    if (wantsMaps && !spec.only) chosen = chosen + listOf(ExportColumn.LATITUDE, ExportColumn.LONGITUDE).filter { it !in chosen }
    chosen = chosen.filter { it !in spec.removeColumns }.distinct()

    val skipped = ArrayList<ExportColumn>()
    val shown = ArrayList<ExportColumn>()
    for (c in chosen) {
      if (need(c)) shown += c else if (c in spec.columns) skipped += c // a default column the files lack is simply absent
    }
    // The link is built from coordinates, even when their columns were removed from the sheet.
    if (wantsMaps && (!need(ExportColumn.LATITUDE) || !need(ExportColumn.LONGITUDE))) skipped += ExportColumn.MAPS_LINK
    val maps = wantsMaps && ExportColumn.LATITUDE in refs && ExportColumn.LONGITUDE in refs
    return ExportPlan(spec, refs, shown, maps, missing.toList(), skipped.distinct(), headers)
  }

  /** The headers closest to the name of a missing column, for the message. */
  fun nearest(c: ExportColumn, headers: List<String>): List<String> {
    val words = HEADERS[c].orEmpty().filter { it.all { ch -> ch.isLetter() } && it.length >= 3 }
    val near = headers.filter { h -> val k = MeterText.key(h); words.any { w -> k.contains(w) || w.contains(k) } }
    return (near.ifEmpty { headers }).take(6)
  }
}

/** What the screen needs of a result: copied out of the database, so it can live in the UI state. */
data class ExportPreview(
  val title: String,
  val header: List<String>,
  val rows: List<List<String>>,
  /** Data rows of the first sheet. */
  val rowCount: Int,
  val selectedRows: Int,
  val sheetCount: Int,
  val fileBase: String,
  /** "xlsx", "csv", "pdf" or "docx". */
  val format: String,
  val counts: FileMatchCounts? = null,
  val skipped: List<String> = emptyList(),
  val truncatedGroups: Int = 0,
  /** Every line of an attached table's result (up to [REVIEW_ROWS]), to look through and correct before saving. */
  val review: List<ReviewRow> = emptyList(),
  val editable: List<Int?> = emptyList(),
  val diagnosis: String = "",
)

const val REVIEW_ROWS = 1000

/** [tone]: 0 found, 1 to verify, 2 not found. [fills]: the colour of completed or differing cells, as written in the file. */
data class ReviewRow(val source: Int, val cells: List<String>, val tone: Int, val fills: Map<Int, String>) {
  /** Something the person should look at: not a sure match, a difference, or an empty value (the observation column aside). */
  val needsAttention get() = tone != 0 || ReportColors.DIFFERENT in fills.values || cells.dropLast(1).any { it.isEmpty() }
}

/** The state of a request on the screen. */
sealed class ExportView {
  data class Ready(val preview: ExportPreview) : ExportView()
  /** The request is about a file to attach. */
  object NeedsFile : ExportView()
  data class Missing(val columns: List<String>, val nearest: List<String>) : ExportView()
  data class TooManySheets(val count: Int) : ExportView()
  object NoKey : ExportView()
}

fun ExportOutcome.toView(): ExportView = when (this) {
  is ExportOutcome.Ready -> ExportView.Ready(
    ExportPreview(
      title = result.title, header = result.previewHeader, rows = result.previewRows, rowCount = result.rowCount, selectedRows = result.selectedRows,
      sheetCount = result.sheetCount, fileBase = result.fileBase, format = result.spec.format ?: "xlsx", counts = result.counts,
      skipped = result.skippedColumns.map(ExportLook::label), truncatedGroups = result.truncatedGroups,
      editable = result.editable, diagnosis = result.diagnosis,
      review = if (result.counts == null) emptyList() else result.sheets.first().rows.take(REVIEW_ROWS).map {
        ReviewRow(it.source, it.cells, if (it.fill == ReportColors.PROBLEM) 2 else if (it.fill == ReportColors.VERIFY) 1 else 0, it.cellFills)
      }.toList(),
    ),
  )
  is ExportOutcome.NeedsFile -> ExportView.NeedsFile
  is ExportOutcome.MissingColumns -> ExportView.Missing(missing.map(ExportLook::label), nearest)
  is ExportOutcome.TooManySheets -> ExportView.TooManySheets(count)
  is ExportOutcome.NoKeyColumn -> ExportView.NoKey
}
