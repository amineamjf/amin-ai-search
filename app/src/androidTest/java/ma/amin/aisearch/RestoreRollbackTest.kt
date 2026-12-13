package ma.amin.aisearch

import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import ma.amin.aisearch.data.AminRepository
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * Restore safety with synthetic data only: when the restored database fails its final check, the previous database
 * must come back untouched, and the app must keep working.
 */
class RestoreRollbackTest {
  private val context = InstrumentationRegistry.getInstrumentation().targetContext
  private val dir = File(context.cacheDir, "restore-test").apply { deleteRecursively(); mkdirs() }
  private lateinit var repo: AminRepository

  @Before fun setUp() {
    // The app's single repository (one connection behind one mutex). CI emulators start with empty storage; the test
    // still empties the imports before and after so it never disturbs the other on-device tests.
    repo = (context.applicationContext as AminApp).repository
    clearImports()
  }

  @After fun tearDown() {
    repo.restoredDatabaseCheck = { it.text("PRAGMA quick_check") == "ok" }
    clearImports()
    dir.deleteRecursively()
  }

  private fun clearImports() = runBlocking { repo.imports().forEach { repo.deleteImport(it.id) } }

  private fun csv(name: String, vararg rows: String): Uri {
    val file = File(dir, name)
    file.writeText("Num Cta Abt,Titulaire\n" + rows.joinToString("\n") + "\n")
    return Uri.fromFile(file)
  }

  @Test fun failedRestoreBringsTheOldDatabaseBack() = runBlocking {
    // Old database: one imported file.
    repo.import(csv("old.csv", "100001,Synthetic One", "100002,Synthetic Two")) { }
    val before = repo.imports().map { it.sourceName to it.rowCount }
    assertEquals(1, before.size)

    // A good backup that contains two imported files.
    repo.import(csv("extra.csv", "200001,Synthetic Three")) { }
    val backup = Uri.fromFile(File(dir, "backup.db"))
    repo.backup(backup)
    repo.deleteImport(repo.imports().first { it.sourceName == "extra.csv" }.id)
    val afterDelete = repo.imports().map { it.sourceName to it.rowCount }
    assertEquals(before, afterDelete)

    // Final check fails -> restore must throw and the database must be the one from before the restore.
    repo.restoredDatabaseCheck = { false }
    try {
      repo.restore(backup)
      fail("restore must fail when the restored database does not pass its check")
    } catch (expected: Exception) {
      // expected
    }
    assertEquals("old database must be back", before, repo.imports().map { it.sourceName to it.rowCount })

    // The repository still works and a normal restore still succeeds afterwards.
    repo.restoredDatabaseCheck = { it.text("PRAGMA quick_check") == "ok" }
    val files = repo.restore(backup)
    assertEquals(2, files)
    assertEquals(2, repo.imports().size)
    assertTrue(File(context.noBackupFilesDir, "database/amin.db.before-restore").isFile)
  }
}
