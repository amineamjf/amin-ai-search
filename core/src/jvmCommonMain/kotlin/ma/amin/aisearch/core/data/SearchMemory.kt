package ma.amin.aisearch.core.data

import ma.amin.aisearch.core.db.Db
import java.security.MessageDigest
import java.util.Locale

/** What the person said about one record for one search. */
enum class Verdict(val value: Int) { CONFIRMED(1), REJECTED(-1) }

/** A remembered choice: which record ([recordKey]) and how to find it again after the files are imported anew. */
data class MemoryPick(
  val recordKey: String,
  val lookupField: MeterField?,
  val lookupValue: String,
  val verdict: Verdict,
  val confirmations: Int,
)

/**
 * Local Adaptive Learning Memory: what the person confirmed or corrected, used only to order later results of the same
 * search. It lives in its own table beside the imported copies (so it never leaves the phone and is never backed up), and it
 * never writes to the imported records or to the original files.
 *
 * The search and the record are stored as SHA-256 fingerprints; the only value kept as text is the contract or meter number
 * (or, without either, one value of the row) needed to find the record again. Row ids are not used because they change when
 * a file is imported again.
 */
class SearchMemory(private val db: Db, private val now: () -> Long = System::currentTimeMillis) {

  fun ensureSchema() {
    // Its own table, outside MeterWorkbookStore's schema version: an upgrade of the imported copies never erases it.
    db.exec(
      """
      CREATE TABLE IF NOT EXISTS search_memory(
        query_key TEXT NOT NULL,
        record_key TEXT NOT NULL,
        lookup_field TEXT,
        lookup_value TEXT NOT NULL,
        verdict INTEGER NOT NULL,
        confirmations INTEGER NOT NULL,
        updated_at_ms INTEGER NOT NULL,
        PRIMARY KEY(query_key, record_key)
      ) WITHOUT ROWID
      """.trimIndent(),
    )
  }

  /** "This is the right one." Confirming again counts again; confirming a rejected record replaces the rejection. */
  fun confirm(queryKey: String, record: MeterRowRecord) = save(queryKey, record, Verdict.CONFIRMED)

  /** "Not this one." Replaces any confirmation of this record for this search. */
  fun reject(queryKey: String, record: MeterRowRecord) = save(queryKey, record, Verdict.REJECTED)

  /** Takes back what was said about this record for this search. */
  fun forget(queryKey: String, record: MeterRowRecord) {
    ensureSchema()
    db.run("DELETE FROM search_memory WHERE query_key = ? AND record_key = ?", queryKey, recordKey(record))
  }

  fun clear() {
    ensureSchema()
    db.run("DELETE FROM search_memory")
  }

  /** Number of remembered choices. */
  fun size(): Int {
    ensureSchema()
    return db.long("SELECT COUNT(*) FROM search_memory")?.toInt() ?: 0
  }

  /** The choices for one search, the most often (then most recently) confirmed first. */
  fun picks(queryKey: String): List<MemoryPick> {
    ensureSchema()
    val out = ArrayList<MemoryPick>()
    db.query(
      """
      SELECT record_key, lookup_field, lookup_value, verdict, confirmations FROM search_memory
      WHERE query_key = ? ORDER BY verdict DESC, confirmations DESC, updated_at_ms DESC LIMIT 100
      """.trimIndent(),
      queryKey,
    ) {
      out += MemoryPick(
        recordKey = it.getText(0),
        lookupField = if (it.isNull(1)) null else MeterField.fromKey(it.getText(1)),
        lookupValue = it.getText(2),
        verdict = if (it.getLong(3) > 0) Verdict.CONFIRMED else Verdict.REJECTED,
        confirmations = it.getLong(4).toInt(),
      )
    }
    return out
  }

  private fun save(queryKey: String, record: MeterRowRecord, verdict: Verdict) {
    ensureSchema()
    val (field, value) = lookup(record) ?: return
    val key = recordKey(record)
    db.transaction {
      val before = db.long("SELECT confirmations FROM search_memory WHERE query_key = ? AND record_key = ?", queryKey, key) ?: 0L
      db.run(
        "INSERT OR REPLACE INTO search_memory(query_key, record_key, lookup_field, lookup_value, verdict, confirmations, updated_at_ms) " +
          "VALUES(?, ?, ?, ?, ?, ?, ?)",
        queryKey, key, field?.key, value, verdict.value, if (verdict == Verdict.CONFIRMED) before + 1 else 0L, now(),
      )
    }
  }

  companion object {
    private val TEXT_MATCH = setOf(
      CondOp.EQUALS, CondOp.CONTAINS, CondOp.CONTAINS_WORD, CondOp.STARTS_WITH, CondOp.ENDS_WITH, CondOp.ANY_OF, CondOp.CONTAINS_ANY,
    )

    /**
     * The identity of a search: what is looked for, not how it was asked. "Karim Bennani", "téléphone de Karim Bennani" and
     * "Bennani Karim" are one search. Null for questions that are not a record search (counts, groups, duplicates...).
     */
    fun queryKey(question: ParsedQuestion): String? {
      Police.parse(question.text).takeIf { MapLink.find(question.text) == null }?.let { return sha256("police|${it.police}|${it.communeKey.orEmpty()}") }
      // About 11 m: standing at the same door again is the same search.
      Gps.parse(question.text)?.let { return sha256(String.format(Locale.ROOT, "gps|%.4f|%.4f", it.center.lat, it.center.lon)) }
      if (question.intent != Intent.LIST) return null
      val terms = question.conditions.flatMap { c ->
        val values = c.values.ifEmpty { listOf(c.value) }
        if (c.op in TEXT_MATCH) {
          values.flatMap { MeterText.tokens(it) }.map { t -> if (MeterText.isAllDigits(t)) t.trimStart('0').ifEmpty { "0" } else t }
        } else {
          // "not Zirara" or "more than 500" must never be mixed up with a search for Zirara or 500.
          val column = c.column.field?.key ?: c.column.nameKey.orEmpty()
          listOf("${c.op}:$column:${MeterText.key(c.value)}:${MeterText.key(c.value2)}")
        }
      }
      if (terms.isEmpty()) return null
      return sha256(terms.distinct().sorted().joinToString(" "))
    }

    /**
     * The identity of a record across imports: contract and meter; without a contract, meter, customer and address; without
     * either, every value of the row.
     */
    fun recordKey(record: MeterRowRecord): String {
      fun key(f: MeterField) = MeterText.key(record.valueOf(f).orEmpty())
      val contract = key(MeterField.CONTRACT)
      val meter = key(MeterField.METER)
      return sha256(
        when {
          contract.isNotEmpty() -> "c|$contract|$meter"
          meter.isNotEmpty() -> "m|$meter|${key(MeterField.CUSTOMER)}|${key(MeterField.ADDRESS)}"
          else -> "r|" + record.cells.map { MeterText.key(it.value) }.filter { it.isNotEmpty() }.joinToString("|")
        },
      )
    }

    /** The indexed value used to find a remembered record again. */
    private fun lookup(record: MeterRowRecord): Pair<MeterField?, String>? {
      for (f in listOf(MeterField.CONTRACT, MeterField.METER)) {
        val k = MeterText.key(record.valueOf(f).orEmpty())
        if (k.isNotEmpty()) return f to k
      }
      val longest = record.cells.map { MeterText.key(it.value) }.maxByOrNull { it.length }
      return if (longest.isNullOrEmpty()) null else null to longest
    }

    private fun sha256(text: String): String =
      MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(Locale.ROOT, it) }
  }
}
