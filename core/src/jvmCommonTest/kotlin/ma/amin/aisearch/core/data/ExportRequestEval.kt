package ma.amin.aisearch.core.data

import java.io.File

/**
 * Step 1 of the export plan: the realistic export and follow-up requests R1-R10 (eval/exports/requests.json) written BEFORE the
 * feature. Only column titles of a synthetic contract database are used (the same layout as "Liste des contrats"), never real data.
 *
 * Two scores are reported for every request:
 *  - query part: what the current rule-based parser already understands (filters, shown columns, grouping, sorting);
 *  - export part: what the export feature must add (command words removed, "only these columns", sheets, totals, Maps link,
 *    follow-up on the previous request, matching an attached file, highlights). [understandExport] is the hook step 2 fills in;
 *    until then it returns null and the export part is 0 by definition.
 */
object ExportRequestEval {
  /** Logical name -> header of the synthetic contract database (field mapping of the handoff). */
  val HEADERS: Map<String, List<String>> = linkedMapOf(
    "contract" to listOf("Num Cta Abt"), "customer" to listOf("Titulaire"), "ur" to listOf("Libelle Lot Releve"),
    "address" to listOf("Adresse Liv"), "category" to listOf("Cat Abt"), "dn" to listOf("Dia Fac Abt"),
    "brand" to listOf("Mrq Cpt"), "model" to listOf("Mdl Apt"), "agency" to listOf("Agence"), "commune" to listOf("Commune"),
    "sector" to listOf("Code Secteur"), "tour" to listOf("Trn"), "meter" to listOf("Sdm Actu"),
    "latitude" to listOf("Coord X"), "longitude" to listOf("Coord Y"), "phone" to listOf("No Tel 1 Cli", "Portable"),
  )
  private val NUMERIC = setOf("Dia Fac Abt", "Coord X", "Coord Y")

  fun columns(): List<ColumnInfo> = HEADERS.values.flatten().map { h ->
    ColumnInfo(h, MeterText.key(h), MeterField.detect(h), if (h in NUMERIC) 1.0 else 0.0)
  }

  /** What step 2 must produce for a request (after applying a follow-up to the previous one). */
  class ExportUnderstanding(
    val kind: String, val columns: List<String>, val only: Boolean, val intent: Intent?, val conditions: List<Cond>,
    val sort: List<Pair<String, Boolean>>, val groupBy: String?, val duplicateColumn: String?, val splitSheetsBy: String?,
    val summarySheet: Boolean, val totalRow: Boolean, val extraColumns: List<String>, val removeColumns: List<String>,
    val highlightEmpty: String?, val key: String?, val notFoundLastRed: Boolean, val reason: Boolean,
  )
  class Cond(val col: String, val op: String, val value: String?)

  /** Step 2 replaces this body. Returns null while the export request is not understood. */
  fun understandExport(question: String, previous: ExportUnderstanding?): ExportUnderstanding? = null

  class Item(val id: String, val lang: String, val after: String?, val question: String, val expect: Map<*, *>)

  fun load(file: File): List<Item> = (MiniJson.parse(file.readText()) as List<*>).map { r ->
    val o = r as Map<*, *>
    Item(o["id"] as String, o["lang"] as String, o["after"] as String?, o["question"] as String, o["expect"] as Map<*, *>)
  }

  private fun resolve(ref: ColumnRef, cols: List<ColumnInfo>): Set<String> = when {
    ref.field != null -> cols.filter { it.field == ref.field }.map { it.name }.toSet()
    !ref.nameKey.isNullOrEmpty() -> cols.filter { it.nameKey == ref.nameKey }.map { it.name }.toSet()
    else -> emptySet()
  }

  private fun expectedSet(logical: String): Set<String> = HEADERS[logical]?.toSet() ?: emptySet()

  private fun opOk(op: String, actual: CondOp): Boolean = when (op) {
    "equals" -> actual in setOf(CondOp.EQUALS, CondOp.ANY_OF, CondOp.CONTAINS_WORD, CondOp.CONTAINS, CondOp.CONTAINS_ANY)
    "empty" -> actual == CondOp.EMPTY
    "not_empty" -> actual == CondOp.NOT_EMPTY
    else -> false
  }

  private fun valueKeys(c: Condition) = (listOf(c.value, c.value2) + c.values).map { MeterText.key(it) }.filter { it.isNotEmpty() }

  class Verdict(
    val item: Item, val intentOk: Boolean, val showOk: Boolean, val groupOk: Boolean, val condOk: Boolean, val sortOk: Boolean,
    val noJunk: Boolean, val exportOk: Boolean, val parsed: String,
  ) {
    val query get() = intentOk && showOk && groupOk && condOk && sortOk && noJunk
    val overall get() = query && exportOk
  }

  private fun describe(q: ParsedQuestion, cols: List<ColumnInfo>): String {
    fun r(c: ColumnRef) = resolve(c, cols).joinToString("+").ifEmpty { "any" }
    val conds = q.conditions.joinToString("; ") { "${r(it.column)} ${it.op.name.lowercase()} '${(listOf(it.value, it.value2) + it.values).filter { v -> v.isNotEmpty() }.joinToString("|")}'" }
    return "intent=${q.intent} show=${q.show.map(::r)} sort=${q.sort.map { r(it.column) + if (it.descending) "-" else "+" }} group=${q.groupBy?.let(::r)} dup=${q.duplicateColumn?.let(::r)} conds=[$conds]"
  }

  fun judge(item: Item, q: ParsedQuestion, cols: List<ColumnInfo>, previous: ExportUnderstanding?): Verdict {
    val e = item.expect
    val kind = e["kind"] as String
    val expIntent = (e["intent"] as String?)?.let { Intent.valueOf(it) }
    val intentOk = expIntent != null && q.intent == expIntent && kind != "match_attached_file"
    val expCols = (e["columns"] as List<*>?).orEmpty().map { it as String }
    val shown = (q.show + listOfNotNull(q.duplicateColumn)).flatMap { resolve(it, cols) }.toSet()
    val showOk = expCols.all { l -> expectedSet(l).all { it in shown } } && (kind != "match_attached_file")
    val expGroup = e["groupBy"] as String?
    val groupOk = expGroup == null || (q.groupBy != null && resolve(q.groupBy!!, cols) == expectedSet(expGroup))
    val expDup = e["duplicateColumn"] as String?
    val dupOk = expDup == null || (q.duplicateColumn != null && resolve(q.duplicateColumn!!, cols) == expectedSet(expDup))
    val used = HashSet<Int>()
    var condOk = true
    for (c in (e["conditions"] as List<*>?).orEmpty()) {
      c as Map<*, *>
      val want = expectedSet(c["col"] as String)
      val value = c["value"] as String?
      val idx = q.conditions.indices.firstOrNull { i ->
        val x = q.conditions[i]
        i !in used && resolve(x.column, cols) == want && opOk(c["op"] as String, x.op) &&
          (value == null || valueKeys(x).any { k -> k.contains(MeterText.key(value)) })
      }
      if (idx == null) condOk = false else used += idx
    }
    val noJunk = used.size == q.conditions.size && condOk
    val sortOk = (e["sort"] as List<*>?).orEmpty().all { s ->
      s as Map<*, *>
      q.sort.any { resolve(it.column, cols) == expectedSet(s["col"] as String) && it.descending == (s["desc"] as Boolean) }
    }
    val exportOk = understandExport(item.question, previous) != null
    return Verdict(item, intentOk, showOk, groupOk && dupOk, condOk, sortOk, noJunk, exportOk, describe(q, cols))
  }

  fun run(items: List<Item>, parse: (String, List<ColumnInfo>) -> ParsedQuestion): List<Verdict> {
    val cols = columns()
    return items.map { it0 ->
      val q = runCatching { parse(it0.question, cols) }.getOrElse { ParsedQuestion(it0.question, Intent.LIST, emptyList(), unplaced = listOf("ERROR ${it.message}")) }
      judge(it0, q, cols, null)
    }
  }

  private fun pct(n: Int, d: Int) = "%.1f%%".format(100.0 * n / d)

  fun render(label: String, vs: List<Verdict>): String = buildString {
    appendLine("=== EXPORT REQUESTS REPORT: $label ===")
    appendLine("requests: ${vs.size} (R1-R10 in Darija, French and Arabic wording)")
    appendLine("query part  (current parser)     : ${vs.count { it.query }}/${vs.size} (${pct(vs.count { it.query }, vs.size)})")
    appendLine("export part (feature of step 2) : ${vs.count { it.exportOk }}/${vs.size} (${pct(vs.count { it.exportOk }, vs.size)})")
    appendLine("overall (both)                  : ${vs.count { it.overall }}/${vs.size} (${pct(vs.count { it.overall }, vs.size)})")
    appendLine("-- components: intent ${pct(vs.count { it.intentOk }, vs.size)}, shown columns ${pct(vs.count { it.showOk }, vs.size)}, group/dup ${pct(vs.count { it.groupOk }, vs.size)}, conditions ${pct(vs.count { it.condOk }, vs.size)}, sort ${pct(vs.count { it.sortOk }, vs.size)}, no invented condition ${pct(vs.count { it.noJunk }, vs.size)}")
    appendLine("-- per request (Q = query part ok, E = export part ok)")
    for (v in vs) {
      appendLine("  %-3s %-6s %s%s%s  %s".format(v.item.id, v.item.lang, if (v.query) "Q" else "-", if (v.exportOk) "E" else "-", if (v.item.after != null) " (follow-up of ${v.item.after})" else "", v.parsed))
    }
  }
}
