package ma.amin.aisearch.core.data

/** The answer to one question, with the query it was understood as. */
sealed class Answer {
  abstract val question: ParsedQuestion

  /** Matching records. [relaxed] means nothing matched as asked, so column-specific words were looked for in any column. */
  data class Records(
    override val question: ParsedQuestion,
    val page: RecordPage,
    val relaxed: Boolean = false,
    /** The search as [SearchMemory] knows it; null when choices cannot be remembered for it. */
    val memoryKey: String? = null,
    /** What the person said before about the records of [page], by row id. */
    val verdicts: Map<Long, Verdict> = emptyMap(),
    /** Why specific records matched, when the conditions alone do not say (for example a Police number). Keyed by row id. */
    val matchOverride: Map<Long, List<MatchInfo>> = emptyMap(),
  ) : Answer()
  /** Spelling-similar records, offered only because nothing matched exactly. Never exact matches. */
  data class Approximate(override val question: ParsedQuestion, val result: NameMatch.Result) : Answer()
  data class Count(override val question: ParsedQuestion, val count: Int, val relaxed: Boolean = false) : Answer()
  data class Groups(override val question: ParsedQuestion, val report: GroupReport) : Answer()
  /** Records near a GPS position, nearest first, each with its distance (see [Gps]). */
  data class Nearby(
    override val question: ParsedQuestion,
    val center: Gps.Point,
    val radiusMeters: Double,
    val results: List<Gps.Nearby>,
    val memoryKey: String? = null,
    val verdicts: Map<Long, Verdict> = emptyMap(),
  ) : Answer()
  /** A glossary term the person asked about, answered from an approved skills pack rather than from the records. */
  data class Glossary(override val question: ParsedQuestion, val definition: Definition) : Answer()
  data class Duplicates(override val question: ParsedQuestion, val result: DuplicateResult) : Answer()
  data class Aggregate(override val question: ParsedQuestion, val result: AggregateResult) : Answer()
}

/**
 * Runs a [ParsedQuestion] against the imported records. With a [memory], records the person confirmed for the same search
 * come first and rejected ones last; which records match, and their number, never change.
 */
class QuestionAnswerer(private val engine: RecordQueryEngine, private val memory: SearchMemory? = null) {

  fun answer(question: ParsedQuestion, importIds: Set<Long> = emptySet(), pageSize: Int = 50): Answer {
    val memoryKey = memory?.let { SearchMemory.queryKey(question) }
    // "police 14588 sidi kacem": the police number sits inside the meter number, per commune (see [Police]).
    // A map link may name a place holding the word "police": its digits are not a police number.
    Police.parse(question.text).takeIf { MapLink.find(question.text) == null }?.let { q ->
      val rows = Police.find(engine, q, importIds)
      val conds = listOf(Condition(ColumnRef.of(MeterField.METER), CondOp.CONTAINS, q.police))
      // Every candidate is already here (all communes), so remembered choices only reorder this list.
      val picks = picks(memoryKey)
      val ordered = order(rows, emptyList(), picks)
      return Answer.Records(
        question.copy(conditions = conds, intent = Intent.LIST), RecordPage(ordered, ordered.size, 0),
        memoryKey = memoryKey, verdicts = verdicts(ordered, picks),
        matchOverride = ordered.associate { r ->
          val meter = r.cells.firstOrNull { it.field == MeterField.METER && it.value.isNotBlank() }
          r.rowId to listOf(MatchInfo(MatchKind.POLICE, meter?.columnName, meter?.value, q.police, detail = r.valueOf(MeterField.REGION)))
        },
      )
    }
    Gps.parse(question.text)?.let { q ->
      // Never reordered: nearest first is the point. A remembered choice is only marked.
      // A typed distance is respected; without one, the closest meters are shown however far they are.
      val near = if (q.radiusGiven) Gps.nearest(engine, q, importIds) else Gps.closest(engine, q.center, importIds).results
      val radius = if (q.radiusGiven) q.radiusMeters else kotlin.math.ceil(near.lastOrNull()?.meters ?: q.radiusMeters)
      return Answer.Nearby(
        question.copy(conditions = emptyList(), intent = Intent.LIST), q.center, radius, near,
        memoryKey, verdicts(near.map { it.record }, picks(memoryKey)),
      )
    }
    // A column guessed from "de X" / "f X" never hides a record: when it finds nothing, the words are searched everywhere.
    if (question.conditions.any { it.inferred } && engine.count(RecordFilter(question.conditions, importIds)) == 0) {
      val anywhere = question.conditions.map { if (it.inferred) it.copy(column = ColumnRef.ANY, inferred = false) else it }
      return answer(question.copy(conditions = anywhere), importIds, pageSize)
    }
    val filter = RecordFilter(question.conditions, importIds)
    return when (question.intent) {
      Intent.COUNT -> {
        val n = engine.count(filter)
        if (n == 0) relax(question)?.let { r -> engine.count(RecordFilter(r.conditions, importIds)).takeIf { it > 0 }?.let { return Answer.Count(r, it, true) } }
        Answer.Count(question, n)
      }
      Intent.GROUP_COUNT -> Answer.Groups(question, engine.groups(question.groupBy ?: ColumnRef.ANY, filter))
      Intent.DUPLICATES -> Answer.Duplicates(question, engine.duplicates(question.duplicateColumn ?: ColumnRef.of(MeterField.METER), filter))
      Intent.AGGREGATE -> Answer.Aggregate(
        question,
        engine.aggregate(question.aggregate ?: AggregateFn.SUM, question.aggregateColumn ?: ColumnRef.ANY, filter),
      )
      Intent.LIST -> {
        val limit = (question.limit ?: pageSize).coerceIn(1, 5000)
        val page = engine.page(filter, question.sort, 0, limit)
        val capped = if (question.limit != null) page.copy(total = minOf(page.total, question.limit)) else page
        if (capped.total == 0) {
          val r = relax(question)
          if (r != null) {
            val p = engine.page(RecordFilter(r.conditions, importIds), r.sort, 0, limit)
            if (p.total > 0) {
              return records(r, if (r.limit != null) p.copy(total = minOf(p.total, r.limit)) else p, true, memoryKey, importIds, limit)
            }
          }
          // Last resort: similar spellings, shown as approximate and never as exact matches.
          NameMatch.search(engine, question.conditions, importIds)?.takeIf { it.hits.isNotEmpty() }?.let { return Answer.Approximate(question, it) }
        }
        records(question, capped, false, memoryKey, importIds, limit)
      }
    }
  }

  private fun records(
    question: ParsedQuestion, page: RecordPage, relaxed: Boolean, memoryKey: String?, importIds: Set<Long>, limit: Int,
  ): Answer.Records {
    val picks = picks(memoryKey)
    if (picks.isEmpty()) return Answer.Records(question, page, relaxed, memoryKey)
    // An order the person asked for ("sorted by name", "the 5 highest") is kept as it is.
    val rows = if (question.sort.isEmpty() && question.limit == null) {
      val filter = RecordFilter(question.conditions, importIds)
      // A confirmed record may be far down a long result: look it up among the matches, so it can never be a non-match.
      val preferred = picks.filter { it.verdict == Verdict.CONFIRMED }.flatMap { find(filter, it) }
      order(page.rows, preferred, picks).take(limit)
    } else {
      page.rows
    }
    return Answer.Records(question, page.copy(rows = rows), relaxed, memoryKey, verdicts(rows, picks))
  }

  private fun picks(memoryKey: String?): List<MemoryPick> = if (memoryKey == null) emptyList() else memory?.picks(memoryKey).orEmpty()

  private fun find(filter: RecordFilter, pick: MemoryPick): List<MeterRowRecord> {
    val column = pick.lookupField?.let { ColumnRef.of(it) } ?: ColumnRef.ANY
    val narrowed = filter.copy(conditions = filter.conditions + Condition(column, CondOp.EQUALS, pick.lookupValue))
    return engine.page(narrowed, emptyList(), 0, 50).rows.filter { SearchMemory.recordKey(it) == pick.recordKey }
  }

  /** Confirmed records first (in the order of [picks]), rejected ones last, the others as they were. */
  private fun order(rows: List<MeterRowRecord>, extra: List<MeterRowRecord>, picks: List<MemoryPick>): List<MeterRowRecord> {
    if (picks.isEmpty()) return rows
    val rank = picks.withIndex().associate { (i, p) -> p.recordKey to if (p.verdict == Verdict.CONFIRMED) i - picks.size else 1 }
    return (extra + rows).distinctBy { it.rowId }.sortedBy { rank[SearchMemory.recordKey(it)] ?: 0 }
  }

  private fun verdicts(rows: List<MeterRowRecord>, picks: List<MemoryPick>): Map<Long, Verdict> {
    if (picks.isEmpty()) return emptyMap()
    val byKey = picks.associate { it.recordKey to it.verdict }
    return rows.mapNotNull { r -> byKey[SearchMemory.recordKey(r)]?.let { r.rowId to it } }.toMap()
  }

  /**
   * A looser reading when the strict one finds nothing: words tied to a column are looked for in any column, exact values
   * become "contains". Returns null when there is nothing to loosen.
   */
  fun relax(question: ParsedQuestion): ParsedQuestion? {
    var changed = false
    // With words in the question ("Saada 407") a short number is a house number: whole word only, never inside 1407 or 4071.
    val hasWords = question.conditions.any { c -> MeterText.key(c.value).any { it.isLetter() } }
    val loosened = question.conditions.map { c ->
      when {
        c.op == CondOp.CONTAINS && !c.column.isAny -> { changed = true; c.copy(column = ColumnRef.ANY) }
        hasWords && c.op == CondOp.EQUALS && c.column.isAny && c.value.length <= 5 && MeterText.isAllDigits(MeterText.key(c.value)) -> {
          changed = true
          c.copy(op = CondOp.CONTAINS_WORD)
        }
        c.op == CondOp.EQUALS && c.column.isAny -> { changed = true; c.copy(op = CondOp.CONTAINS) }
        c.op == CondOp.EQUALS && !c.column.isAny && MeterText.key(c.value).any { it.isLetter() } -> {
          changed = true
          c.copy(op = CondOp.CONTAINS)
        }
        else -> c
      }
    }
    if (!changed) return null
    // A column whose value was not found may have been what the person wanted to see ("عنوان محمد العلوي").
    val shown = question.show + question.conditions.filter { it.op == CondOp.CONTAINS && !it.column.isAny }.map { it.column }
    return question.copy(conditions = loosened, show = shown.distinct())
  }
}
