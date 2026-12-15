package ma.amin.aisearch.core.data

/**
 * The "Remplacements" file: the list the field app exports (old meter, index, new meter, date...) rebuilt in one fixed, clean layout,
 * with what the file lacks (contract, name, address, brand, model, GPS...) taken from the contracts database.
 *  - one output row per input row of the chosen month / newer than the last delivery; nothing else is dropped;
 *  - the contract is the file's own when it has one, otherwise found from the old meter number (said in the Observation);
 *  - several candidates: orange, "to verify"; none: red, with the reason; rows sorted by date then time.
 */
object RemplacementBuilder {
  private val COLUMNS = listOf(
    ReportColumn("N°", ColKind.NUMBER, 6, true), ReportColumn("Contrat", ColKind.TEXT, 11, true), ReportColumn("Nom client", ColKind.TEXT, 28, false),
    ReportColumn("UR", ColKind.TEXT, 16, true), ReportColumn("Adresse", ColKind.TEXT, 38, false), ReportColumn("Categorie", ColKind.TEXT, 24, false),
    ReportColumn("Commune", ColKind.TEXT, 13, true), ReportColumn("Agence", ColKind.TEXT, 16, true), ReportColumn("Ancien compteur", ColKind.TEXT, 22, true),
    ReportColumn("Index depose", ColKind.NUMBER, 12, true), ReportColumn("Nouveau compteur", ColKind.TEXT, 18, true), ReportColumn("Index initial", ColKind.NUMBER, 12, true),
    ReportColumn("Marque", ColKind.TEXT, 13, true), ReportColumn("Modele", ColKind.TEXT, 22, false), ReportColumn("DN", ColKind.NUMBER, 7, true),
    ReportColumn("Plomb", ColKind.TEXT, 8, true), ReportColumn("Date", ColKind.TEXT, 12, true), ReportColumn("Heure", ColKind.TEXT, 9, true),
    ReportColumn("Latitude", ColKind.COORD, 14, true), ReportColumn("Longitude", ColKind.COORD, 14, true), ReportColumn("Position", ColKind.LINK, 12, true),
    ExportLook.OBSERVATION,
  )

  private class Cols(val header: Int, val index: Map<String, Int>)

  private fun key(v: String) = MeterText.key(v)

  /** The header row and the position of each named column, when the file is a Remplacements export (an old and a new meter column). */
  private fun layout(rows: List<List<String>>): Cols? {
    for ((i, row) in rows.take(10).withIndex()) {
      val index = HashMap<String, Int>()
      for ((c, h) in row.withIndex()) {
        val k = key(h)
        val name = when {
          "serie" in k -> null
          "ancien" in k && ("compteur" in k) -> "old"
          "nouveau" in k && "compteur" in k -> "new"
          k in setOf("numerocontrat", "contrat", "ncontrat") -> "contract"
          k in setOf("nomclient", "nom", "client", "titulaire") -> "name"
          k == "adresse" -> "address"
          k == "commune" -> "commune"
          k in setOf("indexdepose", "indexancien") -> "indexOld"
          k in setOf("indexinitial", "indexnouveau") -> "indexNew"
          k == "dn" || k == "diametre" -> "dn"
          k == "plomb" -> "seal"
          k == "latitude" -> "lat"
          k == "longitude" -> "lon"
          k == "date" -> "date"
          k == "heure" -> "time"
          else -> null
        }
        if (name != null && name !in index) index[name] = c
      }
      if ("old" in index && "new" in index) return Cols(i, index)
    }
    return null
  }

  fun looksLikeOne(rows: List<List<String>>) = layout(rows) != null

  /** "2026-11-11", "11/11/2026" or "11/11/26" as a sortable ISO date, or null. */
  internal fun isoDate(v: String): String? {
    val t = v.trim().take(10)
    Regex("""(\d{4})-(\d{1,2})-(\d{1,2})""").matchEntire(t)?.let { return "%04d-%02d-%02d".format(it.groupValues[1].toInt(), it.groupValues[2].toInt(), it.groupValues[3].toInt()) }
    Regex("""(\d{1,2})[/.-](\d{1,2})[/.-](\d{2,4})""").matchEntire(t)?.let {
      val y = it.groupValues[3].toInt().let { n -> if (n < 100) 2000 + n else n }
      return "%04d-%02d-%02d".format(y, it.groupValues[2].toInt(), it.groupValues[1].toInt())
    }
    return null
  }

  private fun shown(iso: String?, raw: String) = iso?.let { "${it.substring(8, 10)}/${it.substring(5, 7)}/${it.substring(0, 4)}" } ?: raw

  fun build(engine: RecordQueryEngine, store: MeterWorkbookStore, plan: ExportPlan, importIds: Set<Long>, attached: List<List<String>>): ExportOutcome? {
    val cols = layout(attached) ?: return null
    val spec = plan.spec
    fun cell(row: List<String>, name: String) = cols.index[name]?.let { row.getOrNull(it) }.orEmpty().trim()

    class Input(val row: List<String>, val iso: String?, val time: String, val order: Int)
    val inputs = attached.withIndex().drop(cols.header + 1).filter { it.value.any { c -> c.isNotBlank() } }
      .map { (i, r) -> Input(r, isoDate(cell(r, "date")), cell(r, "time"), i) }
    val sourceCount = inputs.size
    val chosen = inputs.filter { r ->
      (spec.month == null || r.iso?.substring(5, 7)?.toInt() == spec.month) &&
        (spec.newerThan == null || (r.iso != null && r.iso > spec.newerThan))
    }.sortedWith(compareBy<Input>({ it.iso == null }, { it.iso }, { it.time }, { it.order }))

    val refs = LinkedHashMap<ExportColumn, ColumnRef>()
    for (c in ExportColumn.entries) ExportPlanner.resolve(c, plan.headers)?.let { refs[c] = it }
    val contractRef = refs[ExportColumn.CONTRACT]
    val meterRef = refs[ExportColumn.METER] ?: return ExportOutcome.MissingColumns(listOf(ExportColumn.METER), ExportPlanner.nearest(ExportColumn.METER, plan.headers))

    // One batch lookup: by the contract the file gives, else by the old meter number.
    val byContract = if (contractRef == null) emptyMap() else FileMatcher.lookup(engine, store, contractRef, importIds, chosen.map { key(cell(it.row, "contract")) }.filter { it.isNotEmpty() })
    val byMeter = FileMatcher.lookup(engine, store, meterRef, importIds, chosen.map { key(cell(it.row, "old")) }.filter { it.length >= 6 })

    class Line(val cells: List<String>, val tone: Int, val note: String)
    var matched = 0; var verify = 0; var notFound = 0
    val lines = ArrayList<Line>()
    for ((n, r) in chosen.withIndex()) {
      val fileContract = cell(r.row, "contract")
      val old = cell(r.row, "old")
      val viaContract = key(fileContract).takeIf { it.isNotEmpty() }?.let { byContract[it] }
      val viaMeter = if (viaContract == null) byMeter[key(old)] else null
      val records = viaContract ?: viaMeter
      val notes = ArrayList<String>()
      var tone = 0
      val record = records?.singleOrNull()
      when {
        records == null -> {
          tone = 2; notFound++
          notes += when {
            fileContract.isNotEmpty() -> "Contrat absent de la base"
            old.length in 3..5 && old.all { it in '0'..'9' } -> "Numero court (police): la commune est necessaire pour le chercher"
            old.isEmpty() -> "Ancien compteur vide dans le fichier"
            else -> "Introuvable dans la base"
          }
        }
        records.size > 1 -> { tone = 1; verify++; notes += "A verifier: ${records.size} candidats dans la base" }
        else -> {
          matched++
          if (viaMeter != null) notes += "Contrat retrouve via le compteur"
        }
      }
      fun db(c: ExportColumn) = record?.let { ExportRunner.valueOf(engine, refs, it, c) }.orEmpty()
      fun pick(file: String, c: ExportColumn) = file.ifEmpty { db(c) }
      val lat = cell(r.row, "lat").ifEmpty { db(ExportColumn.LATITUDE) }
      val lon = cell(r.row, "lon").ifEmpty { db(ExportColumn.LONGITUDE) }
      if (record != null && cell(r.row, "lat").isEmpty() && lat.isNotEmpty()) notes += "GPS issu de la base"
      val address = AddressClean.clean(cell(r.row, "address")).ifEmpty { db(ExportColumn.ADDRESS) }
      val cells = listOf(
        (n + 1).toString(), fileContract.ifEmpty { db(ExportColumn.CONTRACT) }, pick(cell(r.row, "name"), ExportColumn.CUSTOMER), db(ExportColumn.UR), address,
        db(ExportColumn.CATEGORY), pick(cell(r.row, "commune"), ExportColumn.COMMUNE), db(ExportColumn.AGENCY), old, cell(r.row, "indexOld"),
        cell(r.row, "new"), cell(r.row, "indexNew"), db(ExportColumn.BRAND), db(ExportColumn.MODEL), pick(cell(r.row, "dn"), ExportColumn.DN),
        cell(r.row, "seal"), shown(r.iso, cell(r.row, "date")), r.time, lat, lon, ExportRunner.mapsUrl(lat, lon), notes.joinToString(" - "),
      )
      lines += Line(cells, tone, notes.joinToString(" - "))
    }
    check(matched + verify + notFound == chosen.size) { "counts do not add up" }

    val last = COLUMNS.size - 1
    val rows = lines.map { l ->
      ReportRow(l.cells, fill = when (l.tone) { 1 -> ReportColors.VERIFY; 2 -> ReportColors.PROBLEM; else -> null }, redText = if (l.tone == 2) setOf(last) else emptySet())
    }
    val dates = chosen.mapNotNull { it.iso }
    val period = if (dates.isEmpty()) "" else " - du ${shown(dates.min(), "")} au ${shown(dates.max(), "")}"
    val title = "Remplacements$period - ${rows.size} compteurs"
    val counts = FileMatchCounts(source = sourceCount, output = rows.size, matched = matched, toVerify = verify, notFound = notFound, duplicates = 0)
    val sheet = ReportSheet("Remplacements", title, COLUMNS, rows.size, rows.asSequence(), subtitle = "${rows.size} compteurs   |   $matched complets   |   $verify a verifier   |   $notFound introuvables")
    return ExportOutcome.Ready(
      ExportResult(
        spec = spec, fileBase = "Remplacements", title = title, sheets = listOf(sheet), rowCount = rows.size, selectedRows = chosen.size,
        previewHeader = COLUMNS.map { it.label }, previewRows = rows.take(6).map { it.cells }, counts = counts, skippedColumns = emptyList(),
        editable = List(COLUMNS.size) { null }, newestDate = dates.maxOrNull().orEmpty(),
        diagnosis = "Remplacements file: ${attached.size} lines, ${inputs.size} rows, kept ${chosen.size}" +
          (spec.month?.let { ", month $it" } ?: "") + (spec.newerThan?.let { ", newer than $it" } ?: "") + ". Old meter: column ${cols.index["old"]!! + 1}.",
      ),
    )
  }
}

/** The newest date delivered in the last Remplacements file, to answer "only what is newer than my last file". Kept by the app. */
object RemplacementMemory {
  @Volatile var newest: String = ""
}
