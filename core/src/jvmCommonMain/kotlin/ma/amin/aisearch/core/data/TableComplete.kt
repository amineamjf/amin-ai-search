package ma.amin.aisearch.core.data

/**
 * Completes a table the person attached (Excel, CSV or a photographed table) with the database. Every row and every column of the
 * table is kept, in its order. Empty cells are filled from the database; a value that differs from it is kept and marked, or replaced
 * when the person asked to correct (the old value is then written in the observation). Numbers are never matched approximately, and a
 * line with several candidates is left as it is.
 */
object TableCompleter {
  /** Headers people type that the database's own names do not cover (folded). */
  private val ALIASES: Map<String, ExportColumn> = buildMap {
    fun add(c: ExportColumn, vararg h: String) = h.forEach { put(MeterText.key(it), c) }
    add(ExportColumn.CUSTOMER, "nom client", "nom du client", "abonné", "nom et prénom", "الزبون", "الاسم", "اسم الزبون", "الإسم")
    add(ExportColumn.CONTRACT, "n° contrat", "num contrat", "numéro de contrat", "police", "رقم العقد", "العقد")
    add(ExportColumn.METER, "num compteur", "numéro de compteur", "n° de compteur", "n° série", "رقم العداد", "العداد")
    add(ExportColumn.PHONE, "tél", "gsm", "portable", "mobile", "الهاتف", "رقم الهاتف")
    add(ExportColumn.ADDRESS, "العنوان")
    add(ExportColumn.COMMUNE, "الجماعة")
    add(ExportColumn.SECTOR, "القطاع")
    add(ExportColumn.TOUR, "tournée", "التورني")
  }

  private val BY_FIELD = mapOf(
    MeterField.METER to ExportColumn.METER, MeterField.CONTRACT to ExportColumn.CONTRACT, MeterField.CUSTOMER to ExportColumn.CUSTOMER,
    MeterField.PHONE to ExportColumn.PHONE, MeterField.ADDRESS to ExportColumn.ADDRESS, MeterField.LATITUDE to ExportColumn.LATITUDE,
    MeterField.LONGITUDE to ExportColumn.LONGITUDE,
  )

  private val DEFAULT_ADDED = listOf(ExportColumn.CONTRACT, ExportColumn.METER, ExportColumn.CUSTOMER, ExportColumn.ADDRESS, ExportColumn.COMMUNE)

  /** The database column a header of an attached table stands for, or null (the column is then kept as it is). */
  fun columnOf(header: String): ExportColumn? {
    val k = MeterText.key(header)
    if (k.isEmpty()) return null
    ALIASES[k]?.let { return it }
    for (c in ExportColumn.entries) if (ExportPlanner.resolve(c, listOf(header))?.nameKey == k) return c
    return MeterField.detect(header)?.let { BY_FIELD[it] }
  }

  private class Table(val labels: List<String>, val columns: List<ExportColumn?>, val data: List<IndexedValue<List<String>>>)

  private fun table(rows: List<List<String>>): Table? {
    val filled = rows.withIndex().filter { r -> r.value.any { it.isNotBlank() } }
    if (filled.isEmpty()) return null
    var header = -1
    var columns: List<ExportColumn?> = emptyList()
    for ((i, row) in filled.take(10).map { it.value }.withIndex()) {
      val seen = HashSet<ExportColumn>()
      val found = row.map { h -> columnOf(h)?.takeIf { seen.add(it) } }
      if (ExportColumn.METER in seen || ExportColumn.CONTRACT in seen) { header = i; columns = found; break }
    }
    val data = filled.drop(header + 1)
    if (data.isEmpty()) return null
    val width = maxOf(data.maxOf { it.value.size }, if (header >= 0) filled[header].value.size else 0)
    if (header < 0) {
      // no header: the column of meter numbers is recognised from its values
      val layout = FileMatcher.layout(filled.map { it.value }) ?: return null
      val body = filled.drop(layout.firstDataRow)
      val cols = List(width) { if (it == layout.keyColumn) ExportColumn.METER else null }
      return Table(List(width) { cols[it]?.let(ExportLook::label) ?: "Colonne ${it + 1}" }, cols, body)
    }
    val labels = List(width) { filled[header].value.getOrNull(it)?.trim().orEmpty().ifEmpty { "Colonne ${it + 1}" } }
    return Table(labels, List(width) { columns.getOrNull(it) }, data)
  }

  private val NUMERIC = setOf(ExportColumn.CONTRACT, ExportColumn.METER, ExportColumn.PHONE, ExportColumn.DN, ExportColumn.LATITUDE, ExportColumn.LONGITUDE)

  /** Tidies a typed value: single spaces, and Latin digits in the columns of numbers. */
  private fun tidy(value: String, column: ExportColumn?): String {
    val v = value.trim().replace(Regex("\\s+"), " ")
    if (column !in NUMERIC) return v
    return v.map { ch -> if (ch.isDigit()) '0' + Character.digit(ch, 10) else ch }.joinToString("")
  }

  private fun same(c: ExportColumn, a: String, b: String): Boolean = when (c) {
    ExportColumn.PHONE -> a.filter { it.isDigit() }.takeLast(9) == b.filter { it.isDigit() }.takeLast(9)
    ExportColumn.LATITUDE, ExportColumn.LONGITUDE, ExportColumn.DN -> {
      val x = a.replace(',', '.').toDoubleOrNull()
      val y = b.replace(',', '.').toDoubleOrNull()
      if (x != null && y != null) Math.abs(x - y) < 1e-6 else MeterText.key(a) == MeterText.key(b)
    }
    ExportColumn.ADDRESS -> MeterText.key(AddressClean.clean(a)) == MeterText.key(b)
    ExportColumn.UR -> MeterText.key(a).removePrefix("bour") == MeterText.key(b).removePrefix("bour")
    else -> MeterText.key(a) == MeterText.key(b)
  }

  /** A contract or meter number that only lost its leading zeros (what Excel does to numbers): the database's form is safe. */
  private fun lostZeros(c: ExportColumn, mine: String, base: String) =
    (c == ExportColumn.METER || c == ExportColumn.CONTRACT) && mine != base && base.all { it.isDigit() } && mine.all { it.isDigit() } &&
      mine.trimStart('0') == base.trimStart('0') && base.length > mine.length

  fun build(engine: RecordQueryEngine, store: MeterWorkbookStore, plan: ExportPlan, importIds: Set<Long>, attached: List<List<String>>): ExportOutcome {
    val spec = plan.spec
    val table = table(attached) ?: return ExportOutcome.NoKeyColumn(spec)
    val meterAt = table.columns.indexOf(ExportColumn.METER)
    val contractAt = table.columns.indexOf(ExportColumn.CONTRACT)
    if (meterAt < 0 && contractAt < 0) return ExportOutcome.NoKeyColumn(spec)

    val refs = LinkedHashMap<ExportColumn, ColumnRef>()
    fun resolve(c: ExportColumn): Boolean {
      if (c in refs) return true
      refs[c] = ExportPlanner.resolve(c, plan.headers) ?: return false
      return true
    }
    val present = table.columns.filterNotNull()
    val skipped = ArrayList<ExportColumn>()
    val added = ArrayList<ExportColumn>()
    for (c in (if (spec.columns.isEmpty() && !spec.only) DEFAULT_ADDED else spec.columns)) {
      if (c in present || c == ExportColumn.MAPS_LINK) continue
      if (resolve(c)) added += c else if (spec.columns.isNotEmpty()) skipped += c
    }
    present.forEach { resolve(it) }
    val phones = if (ExportColumn.PHONE in refs) {
      ExportPlan(spec, refs, emptyList(), false, emptyList(), emptyList(), plan.headers).phoneRefs()
    } else emptyList()

    fun cell(row: List<String>, at: Int) = if (at < 0) "" else tidy(row.getOrNull(at).orEmpty(), table.columns[at])
    fun keys(at: Int) = table.data.map { MeterText.key(cell(it.value, at)) }.filter { it.isNotEmpty() }
    val byMeter = if (meterAt >= 0 && resolve(ExportColumn.METER)) FileMatcher.lookup(engine, store, refs.getValue(ExportColumn.METER), importIds, keys(meterAt)) else emptyMap()
    val byContract = if (contractAt >= 0 && resolve(ExportColumn.CONTRACT)) FileMatcher.lookup(engine, store, refs.getValue(ExportColumn.CONTRACT), importIds, keys(contractAt)) else emptyMap()

    val extra = AttachmentRequest.extraHeaders(spec, plan.headers, (present + added).mapNotNull { refs[it] })
    var matched = 0
    var verify = 0
    var notFound = 0
    var duplicates = 0
    var completed = 0
    var differences = 0
    val seen = HashMap<String, Int>()
    val width = table.labels.size
    val rows = ArrayList<ReportRow>()
    val missed = ArrayList<ReportRow>()
    for ((i, entry) in table.data.withIndex()) {
      val row = entry.value
      val meter = MeterText.key(cell(row, meterAt))
      val contract = MeterText.key(cell(row, contractAt))
      val notes = ArrayList<String>()
      val identity = meter.ifEmpty { contract }
      if (identity.isNotEmpty()) seen.put(identity, i + 1)?.let { duplicates++; notes += "Doublon (deja ligne $it)" }

      val fromMeter = byMeter[meter].orEmpty()
      val fromContract = byContract[contract].orEmpty()
      // both numbers of the line point at one record: that is the line, even when one of them is shared
      val both = fromMeter.filter { m -> fromContract.any { it.rowId == m.rowId } }
      val records = both.ifEmpty { fromMeter.ifEmpty { fromContract } }
      val record = records.singleOrNull()
      // the meter written on the line is not the one that led to the record
      val onlyByContract = fromMeter.isEmpty() && fromContract.isNotEmpty() && meter.isNotEmpty()

      val cells = MutableList(width + added.size + extra.size) { "" }
      val fills = HashMap<Int, String>()
      for (c in 0 until width) cells[c] = cell(row, c)
      val tone: Int
      when {
        record == null && records.isEmpty() -> { notFound++; tone = 2; notes.add(0, "Introuvable dans la base") }
        record == null -> { verify++; tone = 1; notes.add(0, "A verifier: ${records.size} candidats dans la base, rien n'est rempli") }
        else -> {
          if (onlyByContract) { verify++; tone = 1; notes.add(0, "A verifier: trouve par le contrat, pas par le compteur") } else { matched++; tone = 0 }
          for (c in 0 until width + added.size) {
            val column = (if (c < width) table.columns[c] else added[c - width]) ?: continue
            if (column !in refs) continue
            val values = if (column == ExportColumn.PHONE) {
              phones.map { engine.valueIn(record, it).orEmpty().trim() }.filter { it.isNotEmpty() }
            } else listOf(ExportRunner.valueOf(engine, refs, record, column)).filter { it.isNotEmpty() }
            val base = values.firstOrNull() ?: continue
            val mine = cells[c]
            when {
              mine.isEmpty() -> { cells[c] = base; fills[c] = ReportColors.COMPLETED; completed++ }
              lostZeros(column, mine, base) -> { cells[c] = base; fills[c] = ReportColors.COMPLETED; notes += "${table.labels.getOrElse(c) { "" }}: zeros retablis" }
              values.none { same(column, it, mine) } -> {
                differences++
                fills[c] = ReportColors.DIFFERENT
                val label = if (c < width) table.labels[c] else ExportLook.label(column)
                if (spec.correct && !onlyByContract && (entry.index to c) !in spec.keep) { cells[c] = base; notes += "$label corrige (ancien: $mine)" } else notes += "$label: base = $base"
              }
            }
          }
        }
      }
      if (record != null) for ((j, header) in extra.withIndex()) {
        val value = engine.valueIn(record, ColumnRef.named(header)).orEmpty()
        if (value.isNotEmpty()) { cells[width + added.size + j] = value; fills[width + added.size + j] = ReportColors.COMPLETED; completed++ }
      }
      val line = ReportRow(
        cells + notes.joinToString(" - "),
        fill = when (tone) { 1 -> ReportColors.VERIFY; 2 -> ReportColors.PROBLEM; else -> null },
        redText = if (tone == 2) setOf(cells.size) else emptySet(),
        cellFills = fills,
        source = entry.index,
      )
      if (tone == 2 && spec.notFoundLastRed) missed += line else rows += line
    }
    rows += missed
    check(rows.size == table.data.size) { "rows lost while completing" }

    val columns = table.labels.mapIndexed { i, label ->
      val c = table.columns[i]
      if (c == null) ReportColumn(label, ColKind.TEXT, 18, false) else ReportColumn(label, ExportLook.kind(c), ExportLook.width(c), ExportLook.centered(c))
    } + added.map(ExportLook::column) + extra.map { ReportColumn(ColumnView.current.show(it), ColKind.TEXT, 18, false) } + ExportLook.OBSERVATION
    val title = "Tableau complete - ${rows.size} lignes : $completed cases remplies, $differences differences"
    val result = ExportResult(
      spec = spec, fileBase = "Tableau_complete", title = title, sheets = listOf(ReportSheet("Tableau", title, columns, rows.size, rows.asSequence())),
      rowCount = rows.size, selectedRows = table.data.size, previewHeader = columns.map { it.label }, previewRows = rows.take(6).map { it.cells },
      counts = FileMatchCounts(table.data.size, rows.size, matched, verify, notFound, duplicates, completed, differences), skippedColumns = skipped,
      editable = List(width) { it } + List(added.size + extra.size + 1) { null },
    )
    return ExportOutcome.Ready(result)
  }
}
