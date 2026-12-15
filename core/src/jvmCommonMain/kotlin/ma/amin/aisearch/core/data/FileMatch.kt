package ma.amin.aisearch.core.data

/**
 * Looks up the meter numbers of a file the person attached ("this file has meter numbers, I want the contract, the name and the
 * commune of each"). One output row per input row, nothing dropped, nothing guessed:
 *  - exactly one record: matched;
 *  - several records, or a number found only as a contract number: orange, "to verify", with the reason;
 *  - none: red, with the reason, and at the end of the file when the person asked for it.
 * Numbers are never matched approximately; a short police number needs its commune and is reported as not found with that reason.
 */
object FileMatcher {
  class Layout(val keyColumn: Int, val firstDataRow: Int, val contract: Boolean = false)

  private val METERISH = Regex("[A-Za-z0-9]{5,}")

  /** Finds the column of meter numbers and where the data starts, from a header named like a meter or from the values themselves. */
  fun layout(rows: List<List<String>>): Layout? {
    for ((i, row) in rows.take(10).withIndex()) {
      val c = row.indexOfFirst { h ->
        val k = MeterText.key(h)
        k.isNotEmpty() && (MeterField.detect(h) == MeterField.METER || k in setOf("compteur", "ncompteur", "numerocompteur", "meter", "عداد", "رقمالعداد"))
      }
      if (c >= 0) return Layout(c, i + 1)
    }
    // no meter column: a header naming the contract is the key (a list of contracts)
    for ((i, row) in rows.take(10).withIndex()) {
      val c = row.indexOfFirst { h -> val k = MeterText.key(h); k.isNotEmpty() && (MeterField.detect(h) == MeterField.CONTRACT || k in setOf("contrat", "ncontrat", "numctaabt", "numerocontrat", "contract", "عقد", "رقمالعقد")) }
      if (c >= 0) return Layout(c, i + 1, contract = true)
    }
    val sample = rows.take(200)
    val width = sample.maxOfOrNull { it.size } ?: return null
    fun meterish(v: String) = METERISH.matches(v.trim()) && v.any { it.isDigit() }
    var best = -1
    var bestCount = 0
    for (c in 0 until width) {
      val n = sample.count { meterish(it.getOrNull(c).orEmpty()) }
      if (n > bestCount) { best = c; bestCount = n }
    }
    val nonBlank = sample.count { r -> r.any { it.isNotBlank() } }
    if (best < 0 || bestCount * 2 < nonBlank) return null
    // a first line that is not a meter number is a title or a header
    val first = rows.firstOrNull()?.getOrNull(best).orEmpty()
    return Layout(best, if (meterish(first)) 0 else 1)
  }

  /** Records whose [ref] cell equals one of [keys] (leading zeros and phone formats folded like everywhere else), by the key typed. */
  internal fun lookup(engine: RecordQueryEngine, store: MeterWorkbookStore, ref: ColumnRef, importIds: Set<Long>, keys: Collection<String>): Map<String, List<MeterRowRecord>> {
    val index = HashMap<String, MutableList<MeterRowRecord>>()
    for (batch in keys.distinct().chunked(200)) {
      val ids = engine.ids(RecordFilter(listOf(Condition(ref, CondOp.ANY_OF, values = batch)), importIds))
      for (r in store.rows(ids)) {
        val cells = r.cells.filter { it.value.isNotBlank() && matches(it, ref) }
        for (k in cells.map { MeterText.key(it.value) }.distinct()) {
          val list = index.getOrPut(k) { ArrayList() }
          if (list.none { it.rowId == r.rowId }) list += r
        }
      }
    }
    val out = HashMap<String, List<MeterRowRecord>>()
    for (k in keys) {
      val found = MeterText.numberVariants(k).flatMap { index[it].orEmpty() }.distinctBy { it.rowId }
      if (found.isNotEmpty()) out[k] = found
    }
    return out
  }

  private fun matches(cell: MeterRowCell, ref: ColumnRef): Boolean = when {
    ref.field != null -> cell.field == ref.field
    !ref.nameKey.isNullOrEmpty() -> MeterText.key(cell.columnName) == ref.nameKey
    else -> true
  }

  /**
   * Finds the key column by what its VALUES are in the database, whatever its header says (or when it has none): the column whose
   * values hit the most meter numbers (or contract numbers). Returns null when no column hits anything.
   */
  private fun detectByData(engine: RecordQueryEngine, store: MeterWorkbookStore, plan: ExportPlan, importIds: Set<Long>, rows: List<List<String>>): Layout? {
    val meterRef = ExportPlanner.resolve(ExportColumn.METER, plan.headers)
    val contractRef = ExportPlanner.resolve(ExportColumn.CONTRACT, plan.headers)
    val sample = rows.filter { r -> r.any { it.isNotBlank() } }.take(60)
    val width = sample.maxOfOrNull { it.size } ?: return null
    var best: Layout? = null
    var bestHits = 0
    for (c in 0 until minOf(width, 30)) {
      val keys = sample.map { MeterText.key(it.getOrNull(c).orEmpty()) }.filter { it.length >= 3 }.distinct()
      if (keys.isEmpty()) continue
      for ((ref, isContract) in listOf(meterRef to false, contractRef to true)) {
        if (ref == null) continue
        val hits = lookup(engine, store, ref, importIds, keys).size
        if (hits > bestHits) {
          bestHits = hits
          // the first line is a header when its cell in this column is not a hit
          val firstKey = MeterText.key(sample.first().getOrNull(c).orEmpty())
          val firstHit = firstKey.isNotEmpty() && lookup(engine, store, ref, importIds, listOf(firstKey)).isNotEmpty()
          val start = rows.indexOf(sample.first()) + if (firstHit) 0 else 1
          best = Layout(c, start, isContract)
        }
      }
    }
    return best
  }

  fun build(engine: RecordQueryEngine, store: MeterWorkbookStore, plan: ExportPlan, importIds: Set<Long>, attached: List<List<String>>): ExportOutcome {
    val spec = plan.spec
    // The header names are only a hint: when the named column finds nothing in the database, the data decides.
    val byHeader = layout(attached)
    val headerHits = byHeader?.let { l ->
      val ref = if (l.contract) ExportPlanner.resolve(ExportColumn.CONTRACT, plan.headers) else ExportPlanner.resolve(ExportColumn.METER, plan.headers)
      val keys = attached.drop(l.firstDataRow).take(60).map { MeterText.key(it.getOrNull(l.keyColumn).orEmpty()) }.filter { it.length >= 3 }.distinct()
      if (ref == null || keys.isEmpty()) 0 else lookup(engine, store, ref, importIds, keys).size
    } ?: 0
    val layout = (if (headerHits == 0) detectByData(engine, store, plan, importIds, attached) else null) ?: byHeader ?: return ExportOutcome.NoKeyColumn(spec)
    val contractRef = ExportPlanner.resolve(ExportColumn.CONTRACT, plan.headers)
    val keyColumn = if (layout.contract) ExportColumn.CONTRACT else ExportColumn.METER
    val meterRef = (if (layout.contract) contractRef else plan.refs[ExportColumn.METER] ?: ExportPlanner.resolve(ExportColumn.METER, plan.headers))
      ?: return ExportOutcome.MissingColumns(listOf(keyColumn), ExportPlanner.nearest(keyColumn, plan.headers))

    // Wholly blank lines are not rows of the file; every other line is one output row.
    val entries = attached.withIndex().drop(layout.firstDataRow).filter { r -> r.value.any { it.isNotBlank() } }
    val data = entries.map { it.value }
    val values = data.map { it.getOrNull(layout.keyColumn).orEmpty().trim() }
    val keys = values.map { MeterText.key(it) }.filter { it.isNotEmpty() }

    val byMeter = lookup(engine, store, meterRef, importIds, keys)
    // A long number that is no meter may be a contract number: reported to verify, never taken for granted.
    val rest = keys.filter { it !in byMeter && it.length >= 6 && it.all { c -> c in '0'..'9' } }
    val byContract = if (!layout.contract && contractRef != null && rest.isNotEmpty()) lookup(engine, store, contractRef, importIds, rest) else emptyMap()

    val requested = (spec.columns.filter { it != keyColumn && it != ExportColumn.MAPS_LINK }.ifEmpty { if (spec.only) emptyList() else ExportDefaults.columns.ifEmpty { ExportPlanner.DEFAULT_COLUMNS }.filter { it != keyColumn } })
    val refs = LinkedHashMap<ExportColumn, ColumnRef>()
    val shown = ArrayList<ExportColumn>()
    val skipped = ArrayList<ExportColumn>()
    for (c in requested) {
      val r = ExportPlanner.resolve(c, plan.headers)
      if (r == null) skipped += c else { refs[c] = r; shown += c }
    }
    val extra = AttachmentRequest.extraHeaders(spec, plan.headers, refs.values + meterRef)
    if (shown.isEmpty() && extra.isEmpty()) return ExportOutcome.MissingColumns(requested, plan.headers.take(6))
    val blanks = List(shown.size + extra.size) { "" }

    class Line(val cells: List<String>, val tone: Int, val note: String, var source: Int = -1) // tone 0 ok, 1 verify, 2 not found

    val seen = HashMap<String, Int>()
    var matched = 0
    var verify = 0
    var notFound = 0
    var duplicates = 0
    val lines = ArrayList<Line>()
    for ((i, value) in values.withIndex()) {
      val k = MeterText.key(value)
      val line: Line
      if (k.isEmpty()) {
        notFound++
        line = Line(listOf(value) + blanks, 2, "Valeur vide dans le fichier")
      } else {
        val dupOf = seen[k]
        if (dupOf == null) seen[k] = i + 1 else duplicates++
        val dupNote = if (dupOf != null) "Doublon dans le fichier (deja ligne $dupOf)" else ""
        val found = byMeter[k]
        val viaContract = if (found == null) byContract[k] else null
        val records = found ?: viaContract
        if (records == null) {
          notFound++
          val reason = if (k.length in 3..5 && k.all { it in '0'..'9' }) "Numero court (police): la commune est necessaire pour le chercher" else "Introuvable dans la base"
          line = Line(listOf(value) + blanks, 2, listOf(reason, dupNote).filter { it.isNotEmpty() }.joinToString(" - "))
        } else {
          val cells = shown.map { c -> records.map { ExportRunner.valueOf(engine, refs, it, c) }.filter { it.isNotEmpty() }.distinct().joinToString(" | ") }
          val more = extra.map { h -> records.map { engine.valueIn(it, ColumnRef.named(h)).orEmpty() }.filter { it.isNotEmpty() }.distinct().joinToString(" | ") }
          val tone: Int
          val note: String
          when {
            records.size > 1 -> { verify++; tone = 1; note = "A verifier: ${records.size} candidats dans la base" }
            viaContract != null -> { verify++; tone = 1; note = "A verifier: trouve comme numero de contrat, pas comme compteur" }
            else -> { matched++; tone = 0; note = "" }
          }
          line = Line(listOf(value) + cells + more, tone, listOf(note, dupNote).filter { it.isNotEmpty() }.joinToString(" - "))
        }
      }
      line.source = entries[i].index
      lines += line
    }
    check(lines.size == data.size) { "rows lost while matching" }
    check(matched + verify + notFound == data.size) { "counts do not add up" }

    val ordered = if (spec.notFoundLastRed) lines.filter { it.tone != 2 } + lines.filter { it.tone == 2 } else lines
    val rows = ordered.map { l ->
      val observation = l.cells.size
      ReportRow(
        l.cells + l.note,
        fill = when (l.tone) { 1 -> ReportColors.VERIFY; 2 -> ReportColors.PROBLEM; else -> null },
        redText = if (l.tone == 2) setOf(observation) else emptySet(),
        source = l.source,
        yellow = if (spec.highlightEmpty != null) (0 until l.cells.size).filter { l.cells[it].isEmpty() }.toSet() else emptySet(),
      )
    }
    val counts = FileMatchCounts(source = data.size, output = rows.size, matched = matched, toVerify = verify, notFound = notFound, duplicates = duplicates)
    val columns = listOf(ReportColumn(if (layout.contract) "N° Contrat (fichier)" else "N° Compteur (fichier)", ColKind.TEXT, 24, true)) + shown.map(ExportLook::column) + extra.map { ReportColumn(ColumnView.current.show(it), ColKind.TEXT, 18, false) } + ExportLook.OBSERVATION
    val title = "Recherche ${if (layout.contract) "des contrats" else "des compteurs"} - ${data.size} lignes : $matched trouves, $verify a verifier, $notFound introuvables"
    val sheet = ReportSheet("Compteurs", title, columns, rows.size, rows.asSequence())
    val result = ExportResult(
      spec = spec, fileBase = "Correspondance_compteurs", title = title, sheets = listOf(sheet), rowCount = rows.size, selectedRows = data.size,
      previewHeader = columns.map { it.label }, previewRows = rows.take(6).map { it.cells }, counts = counts, skippedColumns = skipped,
      editable = listOf<Int?>(layout.keyColumn) + List(columns.size - 1) { null },
      diagnosis = "File: ${attached.size} lines x ${attached.maxOfOrNull { it.size } ?: 0} columns. Key: column ${layout.keyColumn + 1} " +
        "(${attached.getOrNull(layout.firstDataRow - 1)?.getOrNull(layout.keyColumn).orEmpty().take(20).ifEmpty { "no header" }}) as ${if (layout.contract) "contract" else "meter"}, " +
        "${if (headerHits == 0 && byHeader != null) "found from its values (the header matched nothing)" else if (byHeader == null) "found from its values" else "from its header"}. " +
        "Data starts at line ${layout.firstDataRow + 1}. Columns: ${shown.size + extra.size}.",
    )
    return ExportOutcome.Ready(result)
  }
}
