package ma.amin.aisearch.core.data

import java.io.File

/**
 * Scores how well the question parser understands the independent benchmark (eval/understanding/questions80.json).
 * No database: only the column titles matter, exactly as in the app, where the parser sees column names, not records.
 */
object UnderstandingEval {
  class Schema(val name: String, val headers: List<String>, val numeric: Set<Int>)

  val FRENCH = Schema(
    "FR headers",
    listOf("Numéro de compteur", "Numéro de contrat", "Client", "Téléphone", "CIN", "Secteur", "Adresse", "Type", "Consommation"),
    setOf(0, 1, 3, 8),
  )
  val ARABIC = Schema(
    "AR headers",
    listOf("رقم العداد", "رقم العقد", "الزبون", "الهاتف", "رقم البطاقة الوطنية", "القطاع", "العنوان", "نوع العداد", "الاستهلاك"),
    setOf(0, 1, 3, 8),
  )

  fun columns(s: Schema): List<ColumnInfo> = s.headers.mapIndexed { i, h ->
    ColumnInfo(h, MeterText.key(h), MeterField.detect(h), if (i in s.numeric) 1.0 else 0.0)
  }

  class Item(
    val id: Int, val lang: String, val question: String, val intent: Intent, val show: List<String>, val groupBy: String?,
    val conditions: List<Cond>,
  )
  class Cond(val field: String, val op: String, val value: String?)

  fun load(file: File): List<Item> {
    val root = MiniJson.parse(file.readText()) as List<*>
    return root.map { r ->
      val o = r as Map<*, *>
      val e = o["expect"] as Map<*, *>
      Item(
        (o["id"] as Double).toInt(), o["lang"] as String, o["question"] as String,
        Intent.valueOf(e["intent"] as String),
        (e["show"] as? List<*>).orEmpty().map { it as String },
        e["groupBy"] as? String,
        (e["conditions"] as? List<*>).orEmpty().map { c -> c as Map<*, *>; Cond(c["field"] as String, c["op"] as String, c["valueContains"] as? String) },
      )
    }
  }

  private val CONSUMPTION_KEYS = listOf("consommation", "استهلاك")

  private fun isConsumption(c: ColumnRef): Boolean = c.field == null && !c.nameKey.isNullOrEmpty() && CONSUMPTION_KEYS.any { c.nameKey!!.contains(it) }

  private fun refIs(field: String, c: ColumnRef): Boolean = when (field) {
    "consumption" -> isConsumption(c)
    "any" -> true
    else -> c.field != null && c.field == MeterField.fromKey(field)
  }

  private fun opOk(op: String, actual: CondOp): Boolean = when (op) {
    "contains" -> actual in setOf(CondOp.CONTAINS, CondOp.CONTAINS_ANY, CondOp.EQUALS, CondOp.ANY_OF, CondOp.STARTS_WITH, CondOp.CONTAINS_WORD)
    "equals" -> actual in setOf(CondOp.EQUALS, CondOp.ANY_OF, CondOp.CONTAINS_WORD)
    "empty" -> actual == CondOp.EMPTY
    "not_empty" -> actual == CondOp.NOT_EMPTY
    "greater" -> actual == CondOp.GREATER || actual == CondOp.GREATER_OR_EQUAL
    "less" -> actual == CondOp.LESS || actual == CondOp.LESS_OR_EQUAL
    "between" -> actual == CondOp.BETWEEN
    else -> false
  }

  private fun valueOk(expected: String?, c: Condition): Boolean {
    if (expected == null) return true
    val have = (listOf(c.value, c.value2) + c.values).map { MeterText.key(it) }.filter { it.isNotEmpty() }
    return expected.split(',').map { MeterText.key(it) }.filter { it.isNotEmpty() }.all { p -> have.any { it.contains(p) } }
  }

  /** The columns the answer will display: asked-for columns, the duplicate column and the aggregated column. */
  private fun shown(q: ParsedQuestion): List<ColumnRef> = q.show + listOfNotNull(q.duplicateColumn, q.aggregateColumn)

  class Verdict(
    val item: Item, val intentOk: Boolean, val showOk: Boolean, val groupOk: Boolean, val condOk: Boolean, val noJunk: Boolean,
    val functionalCondOk: Boolean, val parsed: String,
  ) {
    /** Everything right: intent, shown fields, grouping, each condition on the right column, nothing invented. */
    val strict get() = intentOk && showOk && groupOk && condOk && noJunk
    /** Same, but a condition left on "any column" still counts when it holds the right value (the search finds the row anyway). */
    val functional get() = intentOk && showOk && groupOk && functionalCondOk && noJunk
  }

  private fun describe(q: ParsedQuestion): String {
    fun r(c: ColumnRef) = c.field?.key ?: c.nameKey?.ifEmpty { null } ?: "any"
    val conds = q.conditions.joinToString("; ") { "${r(it.column)} ${it.op.name.lowercase()} '${(listOf(it.value, it.value2) + it.values).filter { v -> v.isNotEmpty() }.joinToString("|")}'" }
    return "intent=${q.intent} show=${q.show.map(::r)} group=${q.groupBy?.let(::r)} dup=${q.duplicateColumn?.let(::r)} agg=${q.aggregateColumn?.let(::r)} conds=[$conds]"
  }

  fun judge(item: Item, q: ParsedQuestion): Verdict {
    val intentOk = q.intent == item.intent
    val sh = shown(q)
    val showOk = item.show.all { f -> sh.any { refIs(f, it) } }
    val groupOk = item.groupBy == null || (q.groupBy != null && refIs(item.groupBy, q.groupBy!!))
    val used = HashSet<Int>()
    fun match(strictCol: Boolean): Boolean = item.conditions.all { e ->
      val idx = q.conditions.indices.firstOrNull { i ->
        val c = q.conditions[i]
        val colOk = refIs(e.field, c.column) || (!strictCol && c.column.isAny && e.op != "empty" && e.op != "not_empty")
        i !in used && colOk && opOk(e.op, c.op) && valueOk(e.value, c)
      }
      if (idx != null) used += idx
      idx != null
    }
    val strictCond = match(true)
    used.clear()
    val functionalCond = match(false)
    val noJunk = q.conditions.size <= item.conditions.size
    return Verdict(item, intentOk, showOk, groupOk, strictCond, noJunk, functionalCond, describe(q))
  }

  class Report(val schema: Schema, val verdicts: List<Verdict>)

  fun run(items: List<Item>, schemas: List<Schema>, parse: (String, List<ColumnInfo>) -> ParsedQuestion): List<Report> =
    schemas.map { s ->
      val cols = columns(s)
      Report(s, items.map { judge(it, runCatching { parse(it.question, cols) }.getOrElse { e -> ParsedQuestion(it.question, Intent.LIST, emptyList(), unplaced = listOf("ERROR ${e.message}")) }) })
    }

  private fun pct(n: Int, d: Int) = if (d == 0) "-" else "%.1f%%".format(100.0 * n / d)

  /** Plain text report: totals, per language, per intent, per component and every failure with what was understood. */
  fun render(label: String, reports: List<Report>): String = buildString {
    appendLine("=== UNDERSTANDING REPORT: $label ===")
    val all = reports.flatMap { it.verdicts }
    appendLine("TOTAL strict     : ${all.count { it.strict }}/${all.size} (${pct(all.count { it.strict }, all.size)})")
    appendLine("TOTAL functional : ${all.count { it.functional }}/${all.size} (${pct(all.count { it.functional }, all.size)})")
    for (r in reports) {
      appendLine("  ${r.schema.name}: strict ${r.verdicts.count { it.strict }}/${r.verdicts.size}, functional ${r.verdicts.count { it.functional }}/${r.verdicts.size}")
    }
    appendLine("-- by language (strict / functional)")
    for ((lang, vs) in all.groupBy { it.item.lang }.toSortedMap()) {
      appendLine("  %-8s %3d/%-3d  %3d/%-3d".format(lang, vs.count { it.strict }, vs.size, vs.count { it.functional }, vs.size))
    }
    appendLine("-- by intent (strict / functional)")
    for ((intent, vs) in all.groupBy { it.item.intent }.toSortedMap()) {
      appendLine("  %-12s %3d/%-3d  %3d/%-3d".format(intent, vs.count { it.strict }, vs.size, vs.count { it.functional }, vs.size))
    }
    appendLine("-- components: intent ${pct(all.count { it.intentOk }, all.size)}, show ${pct(all.count { it.showOk }, all.size)}, group ${pct(all.count { it.groupOk }, all.size)}, conditions ${pct(all.count { it.condOk }, all.size)}, no-junk ${pct(all.count { it.noJunk }, all.size)}")
    for (r in reports) {
      appendLine("-- ${r.schema.name}: per question (P = understood strictly, f = only functionally, X = failed)")
      for (v in r.verdicts) {
        val mark = if (v.strict) "P" else if (v.functional) "f" else "X"
        appendLine("  [$mark] #${v.item.id} (${v.item.lang}) ${v.item.question}")
        if (!v.strict) appendLine("        got: ${v.parsed}")
      }
    }
    appendLine("=== END REPORT ===")
  }

  /** Machine-readable ids: question ids understood strictly per schema, for before/after comparison. */
  fun passedIds(reports: List<Report>): Map<String, List<Int>> =
    reports.associate { it.schema.name to it.verdicts.filter { v -> v.strict }.map { v -> v.item.id } }
}
