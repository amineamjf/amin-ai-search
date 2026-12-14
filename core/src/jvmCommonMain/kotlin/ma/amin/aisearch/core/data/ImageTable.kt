package ma.amin.aisearch.core.data

/** A word the OCR read, with the box it sits in (pixels of the photo, already straightened). */
data class OcrWord(val text: String, val left: Float, val top: Float, val right: Float, val bottom: Float) {
  val midX get() = (left + right) / 2
  val midY get() = (top + bottom) / 2
}

/**
 * Rebuilds a photographed table from the positions of its words: lines, then cells, then the columns given by the header line.
 * Only used when a header naming a contract or meter column is found; otherwise the photo is read as a list of numbers.
 */
object ImageTable {
  private val REPAIRED = setOf(ExportColumn.CONTRACT, ExportColumn.METER, ExportColumn.PHONE)

  fun read(words: List<OcrWord>): List<List<String>>? {
    if (words.isEmpty()) return null
    val height = words.map { it.bottom - it.top }.sorted()[words.size / 2].coerceAtLeast(1f)

    val lines = ArrayList<MutableList<OcrWord>>()
    for (w in words.sortedBy { it.midY }) {
      val line = lines.lastOrNull()
      if (line != null && w.midY - line.map { it.midY }.average() < height * 0.6) line += w else lines += mutableListOf(w)
    }

    // words closer than a letter's height belong to one cell ("N° Compteur", "CLIENT ALPHA")
    val cells = lines.map { line ->
      val out = ArrayList<OcrWord>()
      for (w in line.sortedBy { it.left }) {
        val last = out.lastOrNull()
        if (last != null && w.left - last.right < height) {
          out[out.size - 1] = OcrWord(last.text + " " + w.text, last.left, minOf(last.top, w.top), w.right, maxOf(last.bottom, w.bottom))
        } else out += w
      }
      out
    }

    val headerAt = cells.indexOfFirst { line ->
      val found = line.mapNotNull { TableCompleter.columnOf(it.text) }
      line.size >= 2 && (ExportColumn.METER in found || ExportColumn.CONTRACT in found)
    }
    if (headerAt < 0) return null
    val header = cells[headerAt]
    val columns = header.map { TableCompleter.columnOf(it.text) }

    val rows = ArrayList<List<String>>()
    for (line in cells.drop(headerAt + 1)) {
      val row = MutableList(header.size) { "" }
      for (cell in line) {
        // left-aligned or centred: whichever edge agrees best with a header
        val c = header.indices.minByOrNull { minOf(Math.abs(cell.left - header[it].left), Math.abs(cell.midX - header[it].midX)) }!!
        row[c] = if (row[c].isEmpty()) cell.text else row[c] + " " + cell.text
      }
      for (c in row.indices) if (columns[c] in REPAIRED && row[c].isNotEmpty()) row[c] = ImageText.number(row[c])
      val hasKey = row.indices.any { (columns[it] == ExportColumn.METER || columns[it] == ExportColumn.CONTRACT) && row[it].any(Char::isDigit) }
      if (hasKey || row.count { it.isNotEmpty() } >= 2) rows += row
    }
    if (rows.isEmpty()) return null
    return listOf(header.map { it.text }) + rows
  }
}
