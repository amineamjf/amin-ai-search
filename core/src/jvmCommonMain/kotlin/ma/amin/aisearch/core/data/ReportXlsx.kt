package ma.amin.aisearch.core.data

import ma.amin.aisearch.core.xlsx.StructuredXlsxReader
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** How the values of a column are written: identifiers and words as text, measures as real numbers. */
enum class ColKind {
  /** Text (format "@"): leading zeros of contracts, meters, phones, codes survive. */
  TEXT,
  /** A measure (DN, counts): a real number whenever the value is one, text otherwise. */
  NUMBER,
  /** Latitude / longitude: a real number shown with 7 decimals. */
  COORD,
  /** The value is a URL, shown as a blue underlined "Ouvrir" link. */
  LINK,
}

class ReportColumn(val label: String, val kind: ColKind = ColKind.TEXT, val width: Int = 16, val center: Boolean = false)

/**
 * One data row. [fill] is the pair of colours of the row (even and odd data rows); null = the green zebra. [yellow] are the indices of
 * cells filled in soft yellow, [redText] the cells written in bold red (the reason of a problem row).
 */
class ReportRow(
  val cells: List<String>,
  val fill: Pair<String, String>? = null,
  val yellow: Set<Int> = emptySet(),
  val redText: Set<Int> = emptySet(),
  val bold: Boolean = false,
  /** Cells with a fill of their own (a completed or differing value), over the row's colour. */
  val cellFills: Map<Int, String> = emptyMap(),
  /** For a row built from an attached table: the index of its line there, so it can be corrected by hand. */
  val source: Int = -1,
)

/** The colours of the title band, the column names and the summary line. The person picks one in the settings. */
enum class ReportTheme(val title: String, val header: String, val soft: String) {
  BLUE("0F3D73", "1565D8", "EEF4FD"),
  GREEN("0B5D46", "12805F", "E8F5EF"),
  RED("6E2626", "9C3A3A", "FBEDED"),
  GRAY("2B3445", "475569", "EEF1F5");

  companion object {
    /** The choice in force (set by the app; every Excel file uses it). */
    @Volatile var current: ReportTheme = BLUE
  }
}

/** A sheet written row by row ([rows] is read once). [total] is an optional bold last row with a top border. */
class ReportSheet(
  val name: String,
  val title: String,
  val columns: List<ReportColumn>,
  val rowCount: Int,
  val rows: Sequence<ReportRow>,
  val total: ReportRow? = null,
  /** A summary line under the title (counts and date), or none. */
  val subtitle: String? = null,
)

/** The colours of the report look (one colour = one meaning). */
object ReportColors {
  val ZEBRA = "EAF6EF" to "F6FBF8"
  val VERIFY = "FFF1D6" to "FFF1D6"
  val NEWEST = "FDE9D2" to "FEF1E2"
  val PROBLEM = "FDE2E2" to "FFEFEF"
  const val YELLOW = "FFF2CC"
  /** A cell filled from the database. */
  const val COMPLETED = "DCEBFF"
  /** A cell that differs (or differed) from the database. */
  const val DIFFERENT = "FFD8A8"
  const val TITLE = "0F3D73"
  const val HEADER = "1565D8"
  const val BORDER = "D5DDEA"
  const val PROBLEM_TEXT = "B42318"

  /** Soft colours for groups of duplicates (at most 8 groups get their own colour). */
  val GROUPS = listOf("DCEBFA", "E4F5DF", "FBE9D6", "EBE0F7", "FFF3C4", "DDF3F0", "FBE0E8", "E6E6E6")
}

/**
 * Writes the professional report look of the style guide, with no third-party library: a merged blue title row, a header row, rows of
 * fixed height with borders and a green zebra (or a meaning colour), identifiers as text, measures as real numbers, only the header
 * frozen, an auto-filter, no wrapped text. Nothing here writes Arabic: every label comes from the caller.
 */
object ReportXlsx {
  private const val TITLE_ROW_HEIGHT = 34
  private const val SUBTITLE_ROW_HEIGHT = 24
  private const val HEADER_ROW_HEIGHT = 26
  private const val DATA_ROW_HEIGHT = 21

  private enum class Font { NORMAL, BOLD, RED_BOLD, LINK, TITLE, HEADER }
  private data class Xf(val font: Font, val fill: String?, val border: Int, val numFmt: Int, val align: String, val indent: Int = 0)

  /** The shared style table: every distinct look is registered once, in the order sheets are written. */
  private class Styles {
    val xfs = ArrayList<Xf>().also { it += Xf(Font.NORMAL, null, 0, 0, "left") }
    private val index = HashMap<Xf, Int>().also { it[xfs[0]] = 0 }
    fun id(x: Xf): Int = index.getOrPut(x) { xfs += x; xfs.size - 1 }
  }

  fun write(sheets: List<ReportSheet>, out: OutputStream, rtl: Boolean = false) {
    require(sheets.isNotEmpty()) { "nothing to export" }
    val zip = ZipOutputStream(out)
    fun entry(name: String, text: String) {
      zip.putNextEntry(ZipEntry(name))
      zip.write(text.toByteArray(Charsets.UTF_8))
      zip.closeEntry()
    }
    val names = MeterExport.sheetNames(sheets.map { it.name })
    entry(
      "[Content_Types].xml",
      """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>""" +
        sheets.indices.joinToString("") { """<Override PartName="/xl/worksheets/sheet${it + 1}.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>""" } +
        "</Types>",
    )
    entry(
      "_rels/.rels",
      """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>""",
    )
    entry(
      "xl/workbook.xml",
      """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets>""" +
        names.withIndex().joinToString("") { (i, n) -> """<sheet name="${xml(n)}" sheetId="${i + 1}" r:id="rId${i + 1}"/>""" } +
        "</sheets></workbook>",
    )
    entry(
      "xl/_rels/workbook.xml.rels",
      """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""" +
        sheets.indices.joinToString("") { """<Relationship Id="rId${it + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet${it + 1}.xml"/>""" } +
        """<Relationship Id="rId${sheets.size + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/></Relationships>""",
    )

    val theme = ReportTheme.current
    val styles = Styles()
    for ((i, sheet) in sheets.withIndex()) {
      zip.putNextEntry(ZipEntry("xl/worksheets/sheet${i + 1}.xml"))
      val w = OutputStreamWriter(zip, Charsets.UTF_8)
      writeSheet(w, sheet, styles, theme, rtl)
      w.flush()
      zip.closeEntry()
    }
    // The style table is complete only once every sheet has been written; a zip part can be written in any order.
    entry("xl/styles.xml", stylesXml(styles, theme))
    zip.finish()
  }

  /**
   * Opens the file that was just written and checks it: every sheet is there with the rows announced (title, header, data, total).
   * A file that fails this is never handed to the person.
   */
  fun verify(file: java.io.File, sheets: List<ReportSheet>, newParser: () -> org.xmlpull.v1.XmlPullParser) {
    val counts = LinkedHashMap<String, Int>()
    val book = StructuredXlsxReader.read(
      file = file, newParser = newParser, maxCells = Int.MAX_VALUE, maxChars = Int.MAX_VALUE, maxTotalChars = Long.MAX_VALUE,
      collectRows = false, limits = StructuredXlsxReader.Limits.LARGE_IMPORT,
      onRow = { sheet, _ -> counts[sheet] = (counts[sheet] ?: 0) + 1 },
    )
    check(!book.truncated) { "the written file could not be read back completely" }
    val names = MeterExport.sheetNames(sheets.map { it.name })
    check(counts.keys.toList() == names) { "sheets of the written file: ${counts.keys}, expected $names" }
    for ((i, sheet) in sheets.withIndex()) {
      val expected = headerRow(sheet) + sheet.rowCount + if (sheet.total != null) 1 else 0
      check(counts[names[i]] == expected) { "sheet '${names[i]}' has ${counts[names[i]]} rows, expected $expected" }
    }
  }

  /** The row of the column names: under the title, and under the summary line when there is one. */
  private fun headerRow(sheet: ReportSheet) = if (sheet.subtitle == null) 2 else 3

  private fun writeSheet(w: OutputStreamWriter, sheet: ReportSheet, styles: Styles, theme: ReportTheme, rtl: Boolean) {
    val cols = sheet.columns
    require(cols.isNotEmpty()) { "a sheet needs at least one column" }
    val last = StructuredXlsxReader.columnName(cols.size - 1)
    w.write("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
    w.write("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
    w.write("""<sheetPr><pageSetUpPr fitToPage="1"/></sheetPr>""")
    // Only the header (title, summary and column names) is frozen, never a column: the sheet stays easy to use on a phone.
    val head = headerRow(sheet)
    val direction = if (rtl) " rightToLeft=\"1\"" else ""
    w.write("""<sheetViews><sheetView workbookViewId="0"$direction><pane ySplit="$head" topLeftCell="A${head + 1}" activePane="bottomLeft" state="frozen"/></sheetView></sheetViews>""")
    w.write("""<sheetFormatPr defaultRowHeight="$DATA_ROW_HEIGHT" customHeight="1"/>""")
    w.write("<cols>")
    for ((c, col) in cols.withIndex()) w.write("<col min=\"${c + 1}\" max=\"${c + 1}\" width=\"${col.width}\" customWidth=\"1\"/>")
    w.write("</cols><sheetData>")

    // Row 1: the title, merged across every column.
    val titleStyle = styles.id(Xf(Font.TITLE, theme.title, 0, 0, "left", indent = 1))
    w.write("<row r=\"1\" ht=\"$TITLE_ROW_HEIGHT\" customHeight=\"1\"><c r=\"A1\" t=\"inlineStr\" s=\"$titleStyle\"><is><t xml:space=\"preserve\">${xml(sheet.title)}</t></is></c>")
    for (c in 1 until cols.size) w.write("<c r=\"${StructuredXlsxReader.columnName(c)}1\" s=\"$titleStyle\"/>")
    w.write("</row>")

    sheet.subtitle?.let { text ->
      val s = styles.id(Xf(Font.BOLD, theme.soft, 0, 0, "left", indent = 1))
      w.write("<row r=\"2\" ht=\"$SUBTITLE_ROW_HEIGHT\" customHeight=\"1\"><c r=\"A2\" t=\"inlineStr\" s=\"$s\"><is><t xml:space=\"preserve\">${xml(text)}</t></is></c>")
      for (c in 1 until cols.size) w.write("<c r=\"${StructuredXlsxReader.columnName(c)}2\" s=\"$s\"/>")
      w.write("</row>")
    }

    // The column names.
    val headerStyle = styles.id(Xf(Font.HEADER, theme.header, 1, 49, "center"))
    w.write("<row r=\"$head\" ht=\"$HEADER_ROW_HEIGHT\" customHeight=\"1\">")
    for ((c, col) in cols.withIndex()) w.write("<c r=\"${StructuredXlsxReader.columnName(c)}$head\" t=\"inlineStr\" s=\"$headerStyle\"><is><t xml:space=\"preserve\">${xml(col.label)}</t></is></c>")
    w.write("</row>")

    var rowNumber = head
    var written = 0
    for (row in sheet.rows) {
      rowNumber++
      writeRow(w, rowNumber, written, row, cols, styles, topBorder = false)
      written++
    }
    check(written == sheet.rowCount) { "sheet '${sheet.name}' announced ${sheet.rowCount} rows but wrote $written" }
    sheet.total?.let { writeRow(w, ++rowNumber, written, it, cols, styles, topBorder = true) }
    w.write("</sheetData>")
    w.write("<autoFilter ref=\"A$head:$last${maxOf(head + 1, head + sheet.rowCount)}\"/>")
    if (cols.size > 1) {
      val second = if (sheet.subtitle != null) "<mergeCell ref=\"A2:${last}2\"/>" else ""
      w.write("<mergeCells count=\"${head - 1}\"><mergeCell ref=\"A1:${last}1\"/>$second</mergeCells>")
    }
    w.write("""<pageMargins left="0.3" right="0.3" top="0.4" bottom="0.4" header="0.2" footer="0.2"/><pageSetup paperSize="9" orientation="landscape" fitToWidth="1" fitToHeight="0"/>""")
    w.write("</worksheet>")
  }

  private val NUMBER = Regex("-?\\d+([.,]\\d+)?")

  private fun writeRow(w: OutputStreamWriter, rowNumber: Int, index: Int, row: ReportRow, cols: List<ReportColumn>, styles: Styles, topBorder: Boolean) {
    val fills = row.fill ?: ReportColors.ZEBRA
    val rowFill = if (index % 2 == 0) fills.first else fills.second
    w.write("<row r=\"$rowNumber\" ht=\"$DATA_ROW_HEIGHT\" customHeight=\"1\">")
    for ((c, col) in cols.withIndex()) {
      val value = row.cells.getOrNull(c).orEmpty()
      val fill = row.cellFills[c] ?: if (c in row.yellow) ReportColors.YELLOW else rowFill
      val border = if (topBorder) 2 else 1
      val align = if (col.center) "center" else "left"
      val ref = StructuredXlsxReader.columnName(c) + rowNumber
      val font = when {
        c in row.redText -> Font.RED_BOLD
        col.kind == ColKind.LINK && value.isNotEmpty() -> Font.LINK
        row.bold || topBorder -> Font.BOLD
        else -> Font.NORMAL
      }
      when {
        value.isEmpty() -> w.write("<c r=\"$ref\" s=\"${styles.id(Xf(font, fill, border, 49, align))}\"/>")
        col.kind == ColKind.LINK -> {
          val s = styles.id(Xf(font, fill, border, 0, align))
          w.write("<c r=\"$ref\" s=\"$s\" t=\"str\"><f>HYPERLINK(&quot;${xml(value)}&quot;,&quot;Ouvrir&quot;)</f><v>Ouvrir</v></c>")
        }
        (col.kind == ColKind.NUMBER || col.kind == ColKind.COORD) && NUMBER.matches(value.trim()) -> {
          val fmt = if (col.kind == ColKind.COORD) COORD_FORMAT else 0
          val s = styles.id(Xf(font, fill, border, fmt, align))
          w.write("<c r=\"$ref\" s=\"$s\"><v>${value.trim().replace(',', '.')}</v></c>")
        }
        // An integer typed into a total row or a count column is a number too, whatever the column kind says.
        row.bold && NUMBER.matches(value.trim()) -> {
          val s = styles.id(Xf(font, fill, border, 0, "center"))
          w.write("<c r=\"$ref\" s=\"$s\"><v>${value.trim().replace(',', '.')}</v></c>")
        }
        else -> {
          val s = styles.id(Xf(font, fill, border, 49, align))
          w.write("<c r=\"$ref\" t=\"inlineStr\" s=\"$s\"><is><t xml:space=\"preserve\">${xml(value)}</t></is></c>")
        }
      }
    }
    w.write("</row>")
  }

  private const val COORD_FORMAT = 164

  private fun stylesXml(styles: Styles, theme: ReportTheme): String {
    val fills = ArrayList<String?>().also { it += null; it += null } // 0 = none, 1 = gray125 (both required by Excel)
    fun fillId(hex: String?): Int {
      if (hex == null) return 0
      val i = fills.indexOf(hex)
      if (i >= 0) return i
      fills += hex
      return fills.size - 1
    }
    val xfXml = StringBuilder()
    for (x in styles.xfs) {
      val fid = fillId(x.fill)
      val font = x.font.ordinal
      val align = "<alignment horizontal=\"${x.align}\" vertical=\"center\" wrapText=\"0\"${if (x.indent > 0) " indent=\"${x.indent}\"" else ""}/>"
      xfXml.append("<xf numFmtId=\"${x.numFmt}\" fontId=\"$font\" fillId=\"$fid\" borderId=\"${x.border}\" xfId=\"0\" applyNumberFormat=\"1\" applyFont=\"1\" applyFill=\"1\" applyBorder=\"1\" applyAlignment=\"1\">$align</xf>")
    }
    val fillXml = StringBuilder()
    for ((i, f) in fills.withIndex()) {
      fillXml.append(
        when {
          i == 0 -> "<fill><patternFill patternType=\"none\"/></fill>"
          i == 1 -> "<fill><patternFill patternType=\"gray125\"/></fill>"
          else -> "<fill><patternFill patternType=\"solid\"><fgColor rgb=\"FF$f\"/><bgColor indexed=\"64\"/></patternFill></fill>"
        },
      )
    }
    val side = { name: String, style: String, color: String -> "<$name style=\"$style\"><color rgb=\"FF$color\"/></$name>" }
    val thin = { n: String -> side(n, "thin", ReportColors.BORDER) }
    return """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><numFmts count="1"><numFmt numFmtId="$COORD_FORMAT" formatCode="0.0000000"/></numFmts><fonts count="6">""" +
      "<font><sz val=\"11\"/><name val=\"Calibri\"/></font>" +
      "<font><b/><sz val=\"11\"/><name val=\"Calibri\"/></font>" +
      "<font><b/><sz val=\"11\"/><color rgb=\"FF${ReportColors.PROBLEM_TEXT}\"/><name val=\"Calibri\"/></font>" +
      "<font><u/><sz val=\"11\"/><color rgb=\"FF${theme.header}\"/><name val=\"Calibri\"/></font>" +
      "<font><b/><sz val=\"15\"/><color rgb=\"FFFFFFFF\"/><name val=\"Calibri\"/></font>" +
      "<font><b/><sz val=\"11\"/><color rgb=\"FFFFFFFF\"/><name val=\"Calibri\"/></font>" +
      "</fonts><fills count=\"${fills.size}\">$fillXml</fills><borders count=\"3\">" +
      "<border><left/><right/><top/><bottom/><diagonal/></border>" +
      "<border>${thin("left")}${thin("right")}${thin("top")}${thin("bottom")}<diagonal/></border>" +
      "<border>${thin("left")}${thin("right")}${side("top", "medium", theme.title)}${thin("bottom")}<diagonal/></border>" +
      "</borders><cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs>" +
      "<cellXfs count=\"${styles.xfs.size}\">$xfXml</cellXfs><cellStyles count=\"1\"><cellStyle name=\"Normal\" xfId=\"0\" builtinId=\"0\"/></cellStyles></styleSheet>"
  }

  private fun xml(s: String): String {
    val sb = StringBuilder(s.length + 16)
    for (ch in s) {
      when (ch) {
        '&' -> sb.append("&amp;")
        '<' -> sb.append("&lt;")
        '>' -> sb.append("&gt;")
        '"' -> sb.append("&quot;")
        else -> if (ch.code < 0x20 && ch != '\t' && ch != '\n' && ch != '\r') Unit else sb.append(ch)
      }
    }
    return sb.toString()
  }
}
