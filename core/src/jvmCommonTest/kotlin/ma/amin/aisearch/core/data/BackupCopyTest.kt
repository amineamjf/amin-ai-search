package ma.amin.aisearch.core.data

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import ma.amin.aisearch.core.db.Db
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The SQL behind Tools → Backup: VACUUM INTO makes a complete, valid copy that opens with the same schema and data (synthetic data). */
class BackupCopyTest {
  @Test fun backupCopyIsCompleteAndValid() {
    val dir = Files.createTempDirectory("backup").toFile()
    val db = Db(BundledSQLiteDriver().open(File(dir, "a.db").path))
    try {
      val store = MeterWorkbookStore(db)
      store.importCsv(File(dir, "c.csv").apply { writeText("Compteur;Client\n000001;Karim Bennani\n000002;Laila Chraibi\n") }, "test://c")
      val copy = File(dir, "copy.db")
      db.exec("VACUUM INTO '" + copy.absolutePath.replace("'", "''") + "'")
      val b = Db(BundledSQLiteDriver().open(copy.path))
      try {
        assertEquals(MeterWorkbookStore.SCHEMA_VERSION.toLong(), b.long("PRAGMA user_version"))
        assertEquals("ok", b.text("PRAGMA quick_check"))
        assertEquals(1L, b.long("SELECT COUNT(*) FROM meter_imports"))
        assertTrue((b.long("SELECT COUNT(*) FROM meter_cells") ?: 0L) >= 4L)
      } finally {
        b.close()
      }
    } finally {
      db.close()
      dir.deleteRecursively()
    }
  }
}
