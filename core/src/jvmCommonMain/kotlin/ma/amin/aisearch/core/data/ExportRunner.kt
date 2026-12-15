package ma.amin.aisearch.core.data

/**
 * Runs an [ExportSpec] (what [ExportInterpreter] understood) on the imported records, with the existing query engine, and builds the
 * sheets of the report. Nothing is written here: the caller previews the result and writes it with [ReportXlsx] (or CSV, PDF, Word).
 * Rows are never dropped silently: a sheet always says how many rows it holds, and the counts of a grouping add up to the selection.
 */
object ExportRunner {
  private const val PREVIEW_ROWS = 6
  private const val MAX_SHEETS = 150
  private const val EMPTY_VALUE = "(vide)"

  fun build(
    engine: RecordQueryEngine,
    store: MeterWorkbookStore,
    spec: ExportSpec,
    importIds: Set<Long> = emptySet(),
    attached: List<List<String>>? = null,
  ): ExportOutcome {
    val headers = store.columnNames(2000)
    val plan = ExportPlanner.plan(spec, headers)
    if (plan.missing.isNotEmpty()) return ExportOutcome.MissingColumns(plan.missing, ExportPlanner.nearest(plan.missing.first(), headers))

    if (spec.kind == "match_attached_file" || spec.kind == "complete_attached_file") {
      if (attached == null) return ExportOutcome.NeedsFile(spec)
      return if (spec.kind == "complete_attached_file") TableCompleter.build(engine, store, plan, importIds, attached)
      else RemplacementBuilder.build(engine, store, plan, importIds, attached) ?: FileMatcher.build(engine, store, plan, importIds, attached)
    }

    val filter = RecordFilter(plan.conditions(), importIds)
    val selected = engine.count(filter)
    val sheets = ArrayList<ReportSheet>()
    var truncated = 0
    val title: String
    val splitBy = spec.splitSheetsBy

    if (splitBy != null) {
      val splitRef = plan.ref(splitBy)
      val values = engine.groups(splitRef, filter, 10_000).groups.map { it.value }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it })
      if (values.size > MAX_SHEETS) return ExportOutcome.TooManySheets(values.size)
      val label = ExportLook.label(splitBy)
      val bySheet = ArrayList<Triple<String, Int, ReportSheet>>()
      for (v in values) {
        val f = filter.copy(conditions = filter.conditions + Condition(splitRef, CondOp.EQUALS, v))
        val n = engine.count(f)
        bySheet += Triple(v, n, sheetFor(engine, store, plan, f, "$label $v - $n lignes", v))
      }
      // Rows with no value for the split column still belong somewhere: a sheet of their own, so none is lost.
      val emptyFilter = filter.copy(conditions = filter.conditions + Condition(splitRef, CondOp.EMPTY))
      val emptyCount = engine.count(emptyFilter)
      if (emptyCount > 0) bySheet += Triple(EMPTY_VALUE, emptyCount, sheetFor(engine, store, plan, emptyFilter, "$label $EMPTY_VALUE - $emptyCount lignes", EMPTY_VALUE))
      val summaryRows = bySheet.map { (v, n, _) -> ReportRow(listOf(v, n.toString())) }
      val total = bySheet.sumOf { it.second }
      val summary = ReportSheet(
        "Resume", "Resume par ${label.lowercase()} - ${bySheet.size} feuilles, $total lignes",
        listOf(ReportColumn(label, ColKind.TEXT, 22, false), ReportColumn("Nombre", ColKind.NUMBER, 12, true)),
        summaryRows.size, summaryRows.asSequence(), total = ReportRow(listOf("Total", total.toString()), bold = true),
      )
      sheets += summary
      bySheet.forEach { sheets += it.third }
      title = summary.title
    } else {
      val main = when (spec.intent) {
        Intent.DUPLICATES -> (if (spec.duplicateColumn == null) sheetFor(engine, store, plan, filter, null, null) to 0 else duplicatesSheet(engine, plan, filter)).also { truncated = it.second }.first
        else -> sheetFor(engine, store, plan, filter, null, null)
      }
      sheets += main
      title = main.title
    }

    val first = sheets.first()
    val result = ExportResult(
      spec = spec, fileBase = fileBase(spec, plan), title = title, sheets = sheets, rowCount = first.rowCount, selectedRows = selected,
      previewHeader = first.columns.map { it.label }, previewRows = first.rows.take(PREVIEW_ROWS).map { it.cells }.toList(),
      skippedColumns = plan.skipped, truncatedGroups = truncated,
    )
    return ExportOutcome.Ready(result)
  }

  /** One sheet for the filter: a list, or the counts per group when the request is a count. */
  private fun sheetFor(engine: RecordQueryEngine, store: MeterWorkbookStore, plan: ExportPlan, filter: RecordFilter, forcedTitle: String?, name: String?): ReportSheet =
    when (plan.spec.intent) {
      Intent.GROUP_COUNT -> if (plan.spec.groupBy != null) groupSheet(engine, plan, filter, forcedTitle, name) else listSheet(engine, store, plan, filter, forcedTitle, name)
      else -> listSheet(engine, store, plan, filter, forcedTitle, name)
    }

  private fun listSheet(engine: RecordQueryEngine, store: MeterWorkbookStore, plan: ExportPlan, filter: RecordFilter, forcedTitle: String?, name: String?): ReportSheet {
    val spec = plan.spec
    val cols = plan.outputColumns
    val ids = engine.ids(filter, plan.sort())
    val total = ids.size
    val yellowEmpty = spec.highlightEmpty != null
    val rows = sequence {
      for (batch in ids.chunked(500)) {
        for (r in store.rows(batch)) {
          val cells = cols.map { valueOf(engine, plan.refs, r, it) }
          yield(ReportRow(cells, yellow = if (yellowEmpty) cells.indices.filter { cells[it].isEmpty() }.toSet() else emptySet()))
        }
      }
    }
    val totalRow = if (spec.totalRow) ReportRow(if (cols.size > 1) listOf("Total", total.toString()) else listOf("Total: $total"), bold = true) else null
    val title = forcedTitle ?: listTitle(plan, total)
    val subtitle = summaryLine(engine, plan, filter, total)
    return ReportSheet(name ?: sheetName(plan), title, cols.map(ExportLook::column), total, rows, totalRow, subtitle)
  }

  /** "12 lignes   |   3 tournees   |   9 avec GPS   |   14/12/2026": the counts of a list, with its date. */
  private fun summaryLine(engine: RecordQueryEngine, plan: ExportPlan, filter: RecordFilter, total: Int): String {
    val parts = ArrayList<String>()
    parts += "$total lignes"
    ExportPlanner.resolve(ExportColumn.TOUR, plan.headers)?.let { parts += "${engine.groups(it, filter, 10_000).groups.size} tournees" }
    ExportPlanner.resolve(ExportColumn.LATITUDE, plan.headers)?.let {
      parts += "${engine.count(filter.copy(conditions = filter.conditions + Condition(it, CondOp.NOT_EMPTY)))} avec GPS"
    }
    parts += java.text.SimpleDateFormat("dd/MM/yyyy", java.util.Locale.ROOT).format(java.util.Date())
    return parts.joinToString("   |   ")
  }

  private fun groupSheet(engine: RecordQueryEngine, plan: ExportPlan, filter: RecordFilter, forcedTitle: String?, name: String?): ReportSheet {
    val spec = plan.spec
    val by = spec.groupBy!!
    val report = engine.groups(plan.ref(by), filter, 10_000)
    val selected = engine.count(filter)
    val rows = ArrayList<ReportRow>()
    for (g in report.groups) rows += ReportRow(listOf(g.value, g.count.toString()))
    // Rows without a value in the grouped column are counted too, so the total is the whole selection.
    val withoutValue = selected - report.totalRows
    if (withoutValue > 0) rows += ReportRow(listOf(EMPTY_VALUE, withoutValue.toString()))
    val total = rows.sumOf { it.cells[1].toInt() }
    val label = ExportLook.label(by)
    val title = forcedTitle ?: "Nombre de lignes par ${label.lowercase()}${scope(plan)} - ${rows.size} valeurs, $total lignes"
    return ReportSheet(
      name ?: "Par ${label.lowercase()}", title,
      listOf(ReportColumn(label, ColKind.TEXT, 24, false), ReportColumn("Nombre", ColKind.NUMBER, 12, true)),
      rows.size, rows.asSequence(), total = ReportRow(listOf("Total", total.toString()), bold = true),
    )
  }

  /** Every row that shares a value, with the value and a colour per group, and the number of groups left out. */
  private fun duplicatesSheet(engine: RecordQueryEngine, plan: ExportPlan, filter: RecordFilter): Pair<ReportSheet, Int> {
    val spec = plan.spec
    val by = spec.duplicateColumn!!
    val result = engine.duplicates(plan.ref(by), filter, maxGroups = 5000, maxRowsPerGroup = 50)
    val cols = plan.outputColumns
    val fewGroups = result.groups.size <= ReportColors.GROUPS.size
    val rows = ArrayList<ReportRow>()
    for ((g, group) in result.groups.withIndex()) {
      val fill = if (fewGroups) ReportColors.GROUPS[g].let { it to it } else (if (g % 2 == 0) ReportColors.GROUPS[0] to ReportColors.GROUPS[0] else ReportColors.GROUPS[1] to ReportColors.GROUPS[1])
      val note = "Doublon: ${group.count} lignes" + if (group.differingColumns.isNotEmpty()) " - differences: " + group.differingColumns.joinToString(", ") else ""
      for (r in group.rows) {
        val cells = listOf(group.value) + cols.map { valueOf(engine, plan.refs, r, it) } + note
        rows += ReportRow(cells, fill = fill, yellow = if (spec.highlightEmpty != null) cells.indices.filter { cells[it].isEmpty() }.toSet() else emptySet())
      }
    }
    val label = ExportLook.label(by)
    val header = listOf(ReportColumn("$label duplique", ColKind.TEXT, 22, true)) + cols.map(ExportLook::column) + ExportLook.OBSERVATION
    val title = "Doublons de ${label.lowercase()}${scope(plan)} - ${result.groups.size} valeurs, ${rows.size} lignes"
    val total = if (spec.totalRow) ReportRow(listOf("Total", rows.size.toString()), bold = true) else null
    return ReportSheet("Doublons", title, header, rows.size, rows.asSequence(), total) to (result.totalGroups - result.groups.size).coerceAtLeast(0)
  }

  /** The value a record shows in [column] of the report. Identifiers stay text; the address loses its trailing zone code. */
  internal fun valueOf(engine: RecordQueryEngine, refs: Map<ExportColumn, ColumnRef>, r: MeterRowRecord, column: ExportColumn): String {
    if (column == ExportColumn.MAPS_LINK) return mapsUrl(refs[ExportColumn.LATITUDE]?.let { engine.valueIn(r, it) }, refs[ExportColumn.LONGITUDE]?.let { engine.valueIn(r, it) })
    val v = (refs[column]?.let { engine.valueIn(r, it) }).orEmpty().trim()
    return when (column) {
      ExportColumn.ADDRESS -> AddressClean.clean(v)
      ExportColumn.UR -> if (v.isNotEmpty() && !v.startsWith("BO-UR", ignoreCase = true)) "BO-UR $v" else v
      else -> v
    }
  }

  /** `https://maps.google.com/?q=lat,lon`, or nothing when the record has no valid position. */
  fun mapsUrl(lat: String?, lon: String?): String {
    if (Gps.point(lat, lon) == null) return ""
    return "https://maps.google.com/?q=${lat!!.trim().replace(',', '.')},${lon!!.trim().replace(',', '.')}"
  }

  private fun sheetName(plan: ExportPlan): String = when (plan.spec.intent) {
    Intent.GROUP_COUNT -> "Comptage"
    else -> "Liste"
  }

  private fun listTitle(plan: ExportPlan, total: Int): String = "Liste${scope(plan)} - $total lignes"

  /** " - Sidi Kacem - sans telephone": what the request selected, in French. */
  private fun scope(plan: ExportPlan): String {
    val parts = plan.spec.conditions.map { c ->
      val label = ExportLook.label(c.column)
      when {
        c.op == "empty" -> if (c.column == ExportColumn.PHONE) "sans telephone" else "$label vide"
        c.op == "not_empty" -> if (c.column == ExportColumn.PHONE) "avec telephone" else "$label renseigne"
        c.column == ExportColumn.COMMUNE -> c.value.orEmpty()
        c.column == ExportColumn.DN -> "DN ${c.value}"
        c.column == ExportColumn.BRAND -> "marque ${c.value}"
        else -> "$label ${c.value}"
      }
    }
    return if (parts.isEmpty()) "" else " - " + parts.joinToString(" - ")
  }

  /** A French file name without spaces: letters, digits and underscores. */
  fun fileBase(spec: ExportSpec, plan: ExportPlan): String {
    val head = when {
      spec.kind == "match_attached_file" -> "Correspondance_compteurs"
      spec.intent == Intent.GROUP_COUNT -> "Comptage_par_" + ExportLook.label(spec.groupBy ?: ExportColumn.COMMUNE)
      spec.intent == Intent.DUPLICATES -> "Doublons_" + ExportLook.label(spec.duplicateColumn ?: ExportColumn.METER)
      spec.splitSheetsBy != null -> "Export_par_" + ExportLook.label(spec.splitSheetsBy)
      else -> "Export_liste"
    }
    val places = spec.conditions.filter { it.column == ExportColumn.COMMUNE }.mapNotNull { it.value }
    return safeName((listOf(head) + places).joinToString("_"))
  }

  internal fun safeName(s: String): String {
    val folded = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).filter { it.code < 0x300 || it.code > 0x36F }
    return folded.map { if (it.isLetterOrDigit() && it.code < 0x250) it else '_' }.joinToString("").replace(Regex("_+"), "_").trim('_').ifEmpty { "Export" }.take(60)
  }
}
