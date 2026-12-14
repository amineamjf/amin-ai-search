package ma.amin.aisearch.core.data

import ma.amin.aisearch.core.db.Db
import java.util.Locale

/**
 * Positions the person confirmed or added in the field. The new value is written into the local copy's latitude/longitude
 * cells (so search, nearby, map and export use it) and remembered here with the file's own value, so it can be undone and is
 * put back after the file is imported again. The source file is never changed.
 */
class PositionFixes(private val db: Db, private val store: MeterWorkbookStore) {
  /** The file's own values before the correction (null = the file had none). */
  data class Original(val lat: String?, val lon: String?)

  private fun ensureSchema() {
    store.ensureSchema()
    db.exec(
      "CREATE TABLE IF NOT EXISTS position_fixes(record_key TEXT PRIMARY KEY, lookup_value TEXT NOT NULL, " +
        "lat TEXT NOT NULL, lon TEXT NOT NULL, old_lat TEXT, old_lon TEXT)",
    )
  }

  /** Contract (or else meter) number with the address; null when the record has neither number. */
  private fun identity(record: MeterRowRecord): Pair<String, String>? {
    fun key(f: MeterField) = MeterText.key(record.valueOf(f).orEmpty())
    val contract = key(MeterField.CONTRACT)
    val number = contract.ifEmpty { key(MeterField.METER) }
    if (number.isEmpty()) return null
    val kind = if (contract.isEmpty()) "m" else "c"
    return "$kind|$number|${key(MeterField.ADDRESS)}" to number
  }

  private fun record(rowId: Long): MeterRowRecord? = store.rows(listOf(rowId)).firstOrNull()

  fun original(rowId: Long): Original? {
    ensureSchema()
    val key = record(rowId)?.let(::identity)?.first ?: return null
    var out: Original? = null
    db.query("SELECT old_lat, old_lon FROM position_fixes WHERE record_key = ?", key) {
      out = Original(if (it.isNull(0)) null else it.getText(0), if (it.isNull(1)) null else it.getText(1))
    }
    return out
  }

  /** False when the record has no contract or meter number to remember it by. */
  fun save(rowId: Long, point: Gps.Point): Boolean {
    ensureSchema()
    val record = record(rowId) ?: return false
    val (key, lookup) = identity(record) ?: return false
    // A second correction keeps the file's value as the original, not the first correction.
    val before = original(rowId) ?: Original(record.valueOf(MeterField.LATITUDE), record.valueOf(MeterField.LONGITUDE))
    val lat = String.format(Locale.ROOT, "%.6f", point.lat)
    val lon = String.format(Locale.ROOT, "%.6f", point.lon)
    db.transaction {
      db.run("INSERT OR REPLACE INTO position_fixes VALUES(?, ?, ?, ?, ?, ?)", key, lookup, lat, lon, before.lat, before.lon)
      write(rowId, MeterField.LATITUDE, lat)
      write(rowId, MeterField.LONGITUDE, lon)
    }
    return true
  }

  fun undo(rowId: Long) {
    val before = original(rowId) ?: return
    val key = record(rowId)?.let(::identity)?.first ?: return
    db.transaction {
      write(rowId, MeterField.LATITUDE, before.lat)
      write(rowId, MeterField.LONGITUDE, before.lon)
      db.run("DELETE FROM position_fixes WHERE record_key = ?", key)
    }
  }

  /** After an import: puts every remembered correction back on the rows it belongs to. */
  fun reapply() {
    ensureSchema()
    val fixes = ArrayList<List<String>>()
    db.query("SELECT record_key, lookup_value, lat, lon FROM position_fixes") {
      fixes += listOf(it.getText(0), it.getText(1), it.getText(2), it.getText(3))
    }
    for ((key, lookup, lat, lon) in fixes) {
      val ids = ArrayList<Long>()
      db.query("SELECT DISTINCT c.row_id FROM meter_cells c JOIN meter_rows r ON r.id = c.row_id WHERE c.value_key = ? AND r.kind = 0", lookup) {
        ids += it.getLong(0)
      }
      for (row in store.rows(ids).filter { identity(it)?.first == key }) {
        val oldLat = row.valueOf(MeterField.LATITUDE)
        val oldLon = row.valueOf(MeterField.LONGITUDE)
        if (oldLat == lat && oldLon == lon) continue
        db.transaction {
          db.run("UPDATE position_fixes SET old_lat = ?, old_lon = ? WHERE record_key = ?", oldLat, oldLon, key)
          write(row.rowId, MeterField.LATITUDE, lat)
          write(row.rowId, MeterField.LONGITUDE, lon)
        }
      }
    }
  }

  /** Writes the cell of the row's [field] column, adding the column to the sheet when the file had none; null removes it. */
  private fun write(rowId: Long, field: MeterField, value: String?) {
    val sheet = db.long("SELECT sheet_id FROM meter_rows WHERE id = ?", rowId) ?: return
    var column = db.long("SELECT MIN(column_index) FROM meter_columns WHERE sheet_id = ? AND field = ?", sheet, field.key)
    if (column == null) {
      if (value == null) return
      column = (db.long("SELECT MAX(column_index) FROM meter_columns WHERE sheet_id = ?", sheet) ?: -1L) + 1
      val name = if (field == MeterField.LATITUDE) "Latitude" else "Longitude"
      db.run(
        "INSERT INTO meter_columns(sheet_id, column_index, name, name_key, field) VALUES(?, ?, ?, ?, ?)",
        sheet, column, name, MeterText.key(name), field.key,
      )
    }
    if (value == null) {
      db.run("DELETE FROM meter_cells WHERE row_id = ? AND column_index = ?", rowId, column)
    } else {
      db.run(
        "INSERT OR REPLACE INTO meter_cells(row_id, column_index, cell_type, value, value_key, formula) VALUES(?, ?, ?, ?, ?, ?)",
        rowId, column, null, value, MeterText.key(value), null,
      )
    }
  }
}
