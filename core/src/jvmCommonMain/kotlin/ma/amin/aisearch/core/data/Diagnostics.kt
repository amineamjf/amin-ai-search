package ma.amin.aisearch.core.data

/** What kind of work a timing is for. */
enum class DiagKind { IMPORT, SEARCH, ADDRESS, POLICE, GPS, FUZZY }

/**
 * Timings of the work the app did, kept in memory only (last [capacity] entries, gone when the app closes). Nothing is sent
 * anywhere and no customer values are stored: only the kind, the time, the number of rows and the file name for imports.
 */
class Diagnostics(private val capacity: Int = 100) {
  data class Entry(val kind: DiagKind, val millis: Long, val rows: Int, val label: String = "", val atEpochMs: Long = System.currentTimeMillis())
  data class Summary(val kind: DiagKind, val count: Int, val lastMs: Long, val medianMs: Long, val maxMs: Long)

  private val entries = ArrayDeque<Entry>()

  @Synchronized fun add(entry: Entry) {
    entries.addLast(entry)
    while (entries.size > capacity) entries.removeFirst()
  }

  @Synchronized fun entries(): List<Entry> = entries.toList()

  @Synchronized fun clear() = entries.clear()

  inline fun <T> time(kind: DiagKind, label: String = "", rows: (T) -> Int = { 0 }, block: () -> T): T {
    val start = System.nanoTime()
    val result = block()
    add(Entry(kind, (System.nanoTime() - start) / 1_000_000, rows(result), label))
    return result
  }

  fun summary(): List<Summary> = entries().groupBy { it.kind }.map { (k, list) ->
    val sorted = list.map { it.millis }.sorted()
    Summary(k, list.size, list.last().millis, sorted[sorted.size / 2], sorted.last())
  }.sortedBy { it.kind.ordinal }

  companion object {
    /** The kind of search a typed question is, from its text alone. */
    fun classify(text: String): DiagKind {
      if (Police.parse(text) != null) return DiagKind.POLICE
      if (Gps.parse(text) != null) return DiagKind.GPS
      val words = MeterText.tokens(text)
      val hasLetters = words.any { w -> w.any { it.isLetter() } }
      val hasShortNumber = words.any { it.length <= 5 && MeterText.isAllDigits(it) }
      return if (hasLetters && hasShortNumber) DiagKind.ADDRESS else DiagKind.SEARCH
    }
  }
}
