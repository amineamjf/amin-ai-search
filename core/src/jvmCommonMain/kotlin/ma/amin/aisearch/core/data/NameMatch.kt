package ma.amin.aisearch.core.data

/**
 * Spelling-tolerant candidates for names and addresses. It is only a fallback: [QuestionAnswerer] uses it when the exact and the
 * relaxed readings of a question both find nothing, and its hits are always labelled approximate. It never changes exact results.
 *
 * Candidates come from the full-text index (rows having a word that starts like each long typed word), then are re-ranked in memory
 * by edit distance. Limits: the first three letters of a typed word must be right, and at most [MAX_CANDIDATES] rows are re-ranked.
 */
object NameMatch {
  const val MAX_CANDIDATES = 2000
  private const val PREFIX = 3

  data class Hit(val record: MeterRowRecord, val score: Double, val matches: List<MatchInfo>)
  data class Result(val hits: List<Hit>, val candidates: Int, val truncated: Boolean)

  /** Optimal-string-alignment distance (insert, delete, replace, swap of neighbours); returns > [max] when it exceeds [max]. */
  fun distance(a: String, b: String, max: Int = Int.MAX_VALUE): Int {
    if (a == b) return 0
    if (kotlin.math.abs(a.length - b.length) > max) return max + 1
    var prev2 = IntArray(b.length + 1)
    var prev = IntArray(b.length + 1) { it }
    var cur = IntArray(b.length + 1)
    for (i in 1..a.length) {
      cur[0] = i
      var rowMin = cur[0]
      for (j in 1..b.length) {
        val cost = if (a[i - 1] == b[j - 1]) 0 else 1
        var v = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost)
        if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) v = minOf(v, prev2[j - 2] + 1)
        cur[j] = v
        if (v < rowMin) rowMin = v
      }
      if (rowMin > max) return max + 1
      val t = prev2; prev2 = prev; prev = cur; cur = t
    }
    return prev[b.length]
  }

  /**
   * Edits allowed for a word of this length: none under 4 letters, one up to 6, two from 7. Cautious on purpose: two edits in a
   * six-letter word already make a different name (Alaoui / Alami), so that is not offered.
   */
  fun allowedEdits(length: Int): Int = when {
    length < 4 -> 0
    length <= 6 -> 1
    else -> 2
  }

  /** 1.0 for identical words, lower with each edit; 0 when [candidate] is further than the allowance. */
  fun similarity(typed: String, candidate: String): Double {
    val allowed = allowedEdits(typed.length)
    val d = distance(typed, candidate, allowed)
    return if (d > allowed) 0.0 else 1.0 - d.toDouble() / maxOf(typed.length, candidate.length)
  }

  fun wordsOf(conditions: List<Condition>): List<String> = conditions
    .filter { it.op == CondOp.EQUALS || it.op == CondOp.CONTAINS || it.op == CondOp.CONTAINS_WORD }
    .flatMap { MeterText.tokens(it.value) }
    .distinct()

  fun search(engine: RecordQueryEngine, conditions: List<Condition>, importIds: Set<Long> = emptySet(), limit: Int = 50): Result? {
    val words = wordsOf(conditions)
    val fuzzyWords = words.filter { w -> w.any { it.isLetter() } && w.length >= 4 }
    if (fuzzyWords.isEmpty()) return null // nothing a spelling mistake could be in
    val exactWords = words - fuzzyWords.toSet() // short words and numbers must be whole words, as in the exact search
    // Candidates are looked up by the start of ONE typed word (the longest first); every other word is checked in memory. So a
    // slip inside the first letters of one word does not hide a record as long as another word starts correctly.
    val order = fuzzyWords.sortedByDescending { it.length }
    var hits: List<Hit> = emptyList()
    var total = 0
    for (lead in order) {
      val filter = RecordFilter(
        listOf(Condition(ColumnRef.ANY, CondOp.CONTAINS, lead.take(PREFIX))) + exactWords.map { Condition(ColumnRef.ANY, CondOp.CONTAINS_WORD, it) },
        importIds,
      )
      total = engine.count(filter)
      if (total == 0) continue
      hits = rank(engine.page(filter, emptyList(), 0, MAX_CANDIDATES).rows, fuzzyWords)
      if (hits.isNotEmpty()) break
    }
    return Result(hits.sortedByDescending { it.score }.take(limit), total, total > MAX_CANDIDATES)
  }

  private fun rank(rows: List<MeterRowRecord>, fuzzyWords: List<String>): List<Hit> {
    val hits = ArrayList<Hit>()
    for (r in rows) {
      val tokens = r.cells.flatMapTo(HashSet()) { MeterText.tokens(it.value) }
      var sum = 0.0
      var approximate: MatchInfo? = null
      var ok = true
      for (w in fuzzyWords) {
        var best = 0.0
        var bestToken = ""
        for (t in tokens) {
          if (t.length < 2) continue
          val s = if (t == w) 1.0 else similarity(w, t)
          if (s > best) { best = s; bestToken = t }
        }
        if (best == 0.0) { ok = false; break }
        sum += best
        if (best < 1.0 && approximate == null) {
          val cell = r.cells.firstOrNull { bestToken in MeterText.tokens(it.value) }
          approximate = MatchInfo(MatchKind.APPROXIMATE, cell?.columnName, cell?.value, w, score = best)
        }
      }
      if (!ok || approximate == null) continue // all words exact would have been an ordinary match
      val score = sum / fuzzyWords.size
      hits += Hit(r, score, listOf(approximate.copy(score = score)))
    }
    return hits
  }
}
