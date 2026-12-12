package ma.amin.aisearch.core.data

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Excel and Word exports: text direction flags and Arabic/French text survive (UTF-8), checked on the written files. */
class ExportDirectionTest {
  private val header = listOf("Fichier", "Client", "Adresse", "العنوان")
  private val rows = listOf(listOf("clients.csv", "Hélène Ça-Va d'Été", "Rue de l'Église 12", "حي السلام 407"))

  private fun parts(bytes: ByteArray): Map<String, String> {
    val out = HashMap<String, String>()
    ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
      while (true) {
        val e = z.nextEntry ?: break
        out[e.name] = z.readBytes().toString(Charsets.UTF_8)
      }
    }
    return out
  }

  private fun xlsx(rtl: Boolean) = parts(
    ByteArrayOutputStream().also {
      MeterExport.writeXlsxSheets(listOf(MeterExportSheet("Résultats", header, rows.size, rows.asSequence())), it, rtl)
    }.toByteArray(),
  ).getValue("xl/worksheets/sheet1.xml")

  private fun docx(rtl: Boolean) = parts(
    ByteArrayOutputStream().also {
      MeterExport.writeDocxRows("Rapport", header, rows.size, rows.asSequence(), it, MeterExportLabels(rtl = rtl), "12/12/2026", false)
    }.toByteArray(),
  ).getValue("word/document.xml")

  @Test fun excelRightToLeftOnlyForArabic() {
    assertTrue(xlsx(true).contains("rightToLeft=\"1\""))
    assertFalse(xlsx(false).contains("rightToLeft"))
  }

  @Test fun excelKeepsFrenchAndArabicText() {
    val x = xlsx(false)
    assertTrue(x.contains("Hélène Ça-Va d&apos;Été") || x.contains("Hélène Ça-Va d'Été"))
    assertTrue(x.contains("Rue de l'Église 12") || x.contains("Rue de l&apos;Église 12"))
    assertTrue(x.contains("حي السلام 407"))
  }

  @Test fun wordRightToLeftOnlyForArabic() {
    assertTrue(docx(true).contains("<w:bidi/>"))
    assertTrue(docx(true).contains("<w:rtl/>"))
    assertFalse(docx(false).contains("<w:bidi/>"))
    assertFalse(docx(false).contains("<w:rtl/>"))
  }

  @Test fun wordKeepsFrenchAndArabicText() {
    val d = docx(false)
    assertTrue(d.contains("Hélène"))
    assertTrue(d.contains("Église"))
    assertTrue(d.contains("حي السلام 407"))
  }

  @Test fun csvKeepsAccentsWithBom() {
    val bytes = ByteArrayOutputStream().also { MeterExport.writeCsvRows(header, rows.asSequence(), it) }.toByteArray()
    val text = bytes.toString(Charsets.UTF_8)
    assertTrue(text.startsWith("﻿"))
    assertTrue(text.contains("Hélène") && text.contains("حي السلام 407"))
  }
}
