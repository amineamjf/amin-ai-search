package ma.amin.aisearch.core.data

import ma.amin.aisearch.core.db.Db
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream

/**
 * Local Skills & Training: knowledge prepared outside the app (with any assistant, or by hand) and imported as a versioned
 * JSON file, or a ZIP holding `skills.json`. A pack is pure data, never code:
 *  - synonyms: words that mean the same in addresses and names ("imm" = "immeuble"),
 *  - field mappings: extra column headers and everyday question words for a field ("cpt" = meter),
 *  - search rules: a word in the question adds a filter ("mono" → type contains "monophas"),
 *  - examples: questions with what they must be understood as; they are the pack's own tests.
 *
 * A pack never makes a numeric identifier approximate: synonyms are never applied to words containing digits, and rules on the
 * meter, contract, phone, ID or coordinate fields may only compare exactly.
 */
data class SkillPack(
  val id: String,
  val name: String,
  val version: String,
  val author: String = "",
  val description: String = "",
  val synonyms: List<SynonymGroup> = emptyList(),
  val fieldMappings: List<FieldMapping> = emptyList(),
  val rules: List<SearchRule> = emptyList(),
  val examples: List<SkillExample> = emptyList(),
) {
  companion object {
    const val FORMAT = "amin-skills-pack"
    const val SCHEMA = 1
  }
}

data class SynonymGroup(val terms: List<String>, val note: String = "")

data class FieldMapping(val field: MeterField, val headers: List<String> = emptyList(), val questionWords: List<String> = emptyList())

/** When any of [anyWords] is in the question, [column] [op] [value] is added; the trigger word is then no longer searched as text. */
data class SearchRule(val id: String, val anyWords: List<String>, val field: MeterField?, val columnName: String?, val op: CondOp, val value: String)

data class SkillExample(val question: String, val expect: SkillExpectation = SkillExpectation())

data class SkillExpectation(
  val intent: Intent? = null,
  val groupBy: MeterField? = null,
  val show: List<MeterField> = emptyList(),
  val conditions: List<ExpectedCondition> = emptyList(),
)

data class ExpectedCondition(val field: MeterField?, val op: CondOp?, val valueContains: String?)

class SkillException(val problems: List<String>) : Exception(problems.joinToString("; "))

object SkillPackCodec {
  const val MAX_CHARS = 2_000_000
  private const val MAX_STRING = 300
  internal val NUMERIC_FIELDS = setOf(MeterField.METER, MeterField.CONTRACT, MeterField.PHONE, MeterField.ID_NUMBER, MeterField.LATITUDE, MeterField.LONGITUDE)
  private val RULE_OPS = setOf(
    CondOp.EQUALS, CondOp.NOT_EQUALS, CondOp.CONTAINS, CondOp.NOT_CONTAINS, CondOp.STARTS_WITH, CondOp.ENDS_WITH,
    CondOp.GREATER, CondOp.GREATER_OR_EQUAL, CondOp.LESS, CondOp.LESS_OR_EQUAL, CondOp.EMPTY, CondOp.NOT_EMPTY,
  )
  /** Operators that match part of a value: refused on numeric identifier fields. */
  private val PARTIAL_OPS = setOf(CondOp.CONTAINS, CondOp.NOT_CONTAINS, CondOp.STARTS_WITH, CondOp.ENDS_WITH)

  /** Reads a pack from JSON text. Throws [SkillException] with every problem found. */
  fun parse(text: String): SkillPack {
    val problems = ArrayList<String>()
    if (text.length > MAX_CHARS) throw SkillException(listOf("file too large (max $MAX_CHARS characters)"))
    val root = try {
      MiniJson.parse(text.removePrefix("﻿"))
    } catch (e: IllegalArgumentException) {
      throw SkillException(listOf("not valid JSON: ${e.message}"))
    }
    val o = root as? Map<*, *> ?: throw SkillException(listOf("the file must contain one JSON object"))
    if (o["format"] != SkillPack.FORMAT) problems += "\"format\" must be \"${SkillPack.FORMAT}\""
    val schema = (o["schema"] as? Double)?.toInt()
    if (schema == null || schema < 1 || schema > SkillPack.SCHEMA) problems += "\"schema\" must be a number from 1 to ${SkillPack.SCHEMA} (this app reads up to ${SkillPack.SCHEMA})"
    fun str(m: Map<*, *>, k: String, what: String, required: Boolean = false): String {
      val v = m[k]
      if (v == null) { if (required) problems += "$what: \"$k\" is missing"; return "" }
      if (v !is String) { problems += "$what: \"$k\" must be text"; return "" }
      if (v.length > MAX_STRING) { problems += "$what: \"$k\" is too long"; return "" }
      return v.trim()
    }
    fun strings(m: Map<*, *>, k: String, what: String, max: Int): List<String> {
      val v = m[k] ?: return emptyList()
      val l = v as? List<*> ?: run { problems += "$what: \"$k\" must be a list"; return emptyList() }
      if (l.size > max) { problems += "$what: \"$k\" has more than $max items"; return emptyList() }
      return l.mapNotNull { x ->
        if (x is String && x.isNotBlank() && x.length <= MAX_STRING) x.trim() else { problems += "$what: \"$k\" must hold short non-empty texts"; null }
      }
    }
    fun objects(k: String, max: Int): List<Map<*, *>> {
      val v = o[k] ?: return emptyList()
      val l = v as? List<*> ?: run { problems += "\"$k\" must be a list"; return emptyList() }
      if (l.size > max) { problems += "\"$k\" has more than $max items"; return emptyList() }
      return l.mapNotNull { it as? Map<*, *> ?: run { problems += "\"$k\" must hold objects"; null } }
    }
    val id = str(o, "id", "pack", true)
    if (id.isNotEmpty() && !Regex("[A-Za-z0-9._-]{1,60}").matches(id)) problems += "pack: \"id\" may only use letters, digits, . _ - (max 60)"
    val name = str(o, "name", "pack", true)
    val version = str(o, "version", "pack", true)
    if (version.isNotEmpty() && !Regex("\\d{1,6}(\\.\\d{1,6}){0,2}").matches(version)) problems += "pack: \"version\" must look like 1, 1.2 or 1.2.3"

    val synonyms = objects("synonyms", 2000).mapIndexedNotNull { i, g ->
      val terms = strings(g, "terms", "synonyms[$i]", 20)
      if (terms.size < 2) { problems += "synonyms[$i]: needs at least two terms"; return@mapIndexedNotNull null }
      if (terms.any { t -> t.any { it.isDigit() } }) { problems += "synonyms[$i]: terms with digits are refused (numbers are never approximate)"; return@mapIndexedNotNull null }
      SynonymGroup(terms, str(g, "note", "synonyms[$i]"))
    }
    val mappings = objects("fieldMappings", 200).mapIndexedNotNull { i, m ->
      val f = MeterField.fromKey(str(m, "field", "fieldMappings[$i]", true))
      if (f == null) { problems += "fieldMappings[$i]: unknown \"field\" (use ${MeterField.entries.joinToString { it.key }})"; return@mapIndexedNotNull null }
      FieldMapping(f, strings(m, "headers", "fieldMappings[$i]", 50), strings(m, "questionWords", "fieldMappings[$i]", 50))
    }
    val rules = objects("searchRules", 500).mapIndexedNotNull { i, r ->
      val what = "searchRules[$i]"
      val words = strings(r, "anyWords", what, 20)
      if (words.isEmpty()) problems += "$what: \"anyWords\" is needed"
      val fieldKey = str(r, "field", what)
      val field = if (fieldKey.isEmpty()) null else MeterField.fromKey(fieldKey).also { if (it == null) problems += "$what: unknown \"field\"" }
      val column = str(r, "column", what).ifEmpty { null }
      if (field == null && column == null) problems += "$what: give \"field\" or \"column\""
      val opName = str(r, "op", what, true).uppercase().replace('-', '_')
      val op = RULE_OPS.firstOrNull { it.name == opName }
      if (op == null) problems += "$what: \"op\" must be one of ${RULE_OPS.joinToString { it.name.lowercase() }}"
      val value = str(r, "value", what)
      if (op != null && op != CondOp.EMPTY && op != CondOp.NOT_EMPTY && value.isEmpty()) problems += "$what: \"value\" is needed"
      if (op != null && field in NUMERIC_FIELDS && op in PARTIAL_OPS) problems += "$what: numeric identifiers (${field?.key}) can only be compared exactly (equals), never partially"
      if (words.isEmpty() || op == null || (field == null && column == null)) return@mapIndexedNotNull null
      SearchRule(str(r, "id", what).ifEmpty { "rule${i + 1}" }, words, field, column, op, value)
    }
    val examples = objects("examples", 1000).mapIndexedNotNull { i, e ->
      val what = "examples[$i]"
      val q = str(e, "question", what, true)
      val ex = e["expect"] as? Map<*, *> ?: emptyMap<String, Any?>()
      val intentName = str(ex, "intent", what).uppercase()
      val intent = if (intentName.isEmpty()) null else Intent.entries.firstOrNull { it.name == intentName }.also { if (it == null) problems += "$what: unknown intent \"$intentName\"" }
      val gb = str(ex, "groupBy", what).let { if (it.isEmpty()) null else MeterField.fromKey(it).also { f -> if (f == null) problems += "$what: unknown groupBy field" } }
      val show = strings(ex, "show", what, 20).mapNotNull { MeterField.fromKey(it).also { f -> if (f == null) problems += "$what: unknown show field \"$it\"" } }
      val conds = (ex["conditions"] as? List<*>).orEmpty().mapNotNull { c ->
        val cm = c as? Map<*, *> ?: return@mapNotNull null
        val f = str(cm, "field", what).let { if (it.isEmpty()) null else MeterField.fromKey(it) }
        val opName2 = str(cm, "op", what).uppercase().replace('-', '_')
        ExpectedCondition(f, CondOp.entries.firstOrNull { it.name == opName2 }, str(cm, "valueContains", what).ifEmpty { null })
      }
      if (q.isEmpty()) null else SkillExample(q, SkillExpectation(intent, gb, show, conds))
    }
    if (problems.isNotEmpty()) throw SkillException(problems.distinct().take(25))
    return SkillPack(id, name, version, str(o, "author", "pack"), str(o, "description", "pack"), synonyms, mappings, rules, examples)
  }

  /** Reads a pack from a ZIP: `skills.json` (or the only `.json` file) at the top level. Other entries are ignored, never extracted. */
  fun parseZip(bytes: ByteArray): SkillPack {
    var found: String? = null
    var count = 0
    ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
      while (true) {
        val e = z.nextEntry ?: break
        if (++count > 50) throw SkillException(listOf("the ZIP has too many entries"))
        val name = e.name
        if (e.isDirectory || name.contains("..") || name.startsWith("/") || name.contains('\\')) continue
        if (name == "skills.json" || (found == null && !name.contains('/') && name.endsWith(".json"))) {
          val data = z.readNBytes(MAX_CHARS + 1)
          if (data.size > MAX_CHARS) throw SkillException(listOf("skills.json is too large"))
          found = data.toString(Charsets.UTF_8)
          if (name == "skills.json") break
        }
      }
    }
    return parse(found ?: throw SkillException(listOf("the ZIP has no skills.json")))
  }

  /** Detects ZIP (PK header) or JSON. */
  fun parseAny(bytes: ByteArray): SkillPack =
    if (bytes.size > 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) parseZip(bytes) else parse(bytes.toString(Charsets.UTF_8))

  /** The pack as pretty JSON (for export and for the editor). */
  fun toJson(p: SkillPack): String {
    val o = LinkedHashMap<String, Any?>()
    o["format"] = SkillPack.FORMAT
    o["schema"] = SkillPack.SCHEMA.toDouble()
    o["id"] = p.id; o["name"] = p.name; o["version"] = p.version
    if (p.author.isNotEmpty()) o["author"] = p.author
    if (p.description.isNotEmpty()) o["description"] = p.description
    if (p.synonyms.isNotEmpty()) o["synonyms"] = p.synonyms.map { g -> linkedMapOf<String, Any?>("terms" to g.terms).also { if (g.note.isNotEmpty()) it["note"] = g.note } }
    if (p.fieldMappings.isNotEmpty()) o["fieldMappings"] = p.fieldMappings.map { m ->
      linkedMapOf<String, Any?>("field" to m.field.key, "headers" to m.headers, "questionWords" to m.questionWords)
    }
    if (p.rules.isNotEmpty()) o["searchRules"] = p.rules.map { r ->
      linkedMapOf<String, Any?>("id" to r.id, "anyWords" to r.anyWords).also {
        if (r.field != null) it["field"] = r.field.key
        if (r.columnName != null) it["column"] = r.columnName
        it["op"] = r.op.name.lowercase(); it["value"] = r.value
      }
    }
    if (p.examples.isNotEmpty()) o["examples"] = p.examples.map { e ->
      val ex = LinkedHashMap<String, Any?>()
      e.expect.intent?.let { ex["intent"] = it.name }
      e.expect.groupBy?.let { ex["groupBy"] = it.key }
      if (e.expect.show.isNotEmpty()) ex["show"] = e.expect.show.map { it.key }
      if (e.expect.conditions.isNotEmpty()) ex["conditions"] = e.expect.conditions.map { c ->
        linkedMapOf<String, Any?>().also { m -> c.field?.let { m["field"] = it.key }; c.op?.let { m["op"] = it.name.lowercase() }; c.valueContains?.let { m["valueContains"] = it } }
      }
      linkedMapOf<String, Any?>("question" to e.question).also { if (ex.isNotEmpty()) it["expect"] = ex }
    }
    return MiniJson.write(o)
  }

  /** True when [a] is a newer version than [b] (1.10 > 1.9). */
  fun isNewer(a: String, b: String): Boolean {
    val x = a.split('.').map { it.toIntOrNull() ?: 0 }
    val y = b.split('.').map { it.toIntOrNull() ?: 0 }
    for (i in 0 until maxOf(x.size, y.size)) {
      val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }
      if (d != 0) return d > 0
    }
    return false
  }
}

/** The active packs together: reads questions with their terminology. Pure; never touches the data. */
class SkillSet(val packs: List<SkillPack>) {
  private val groups: List<Set<String>> = packs.flatMap { it.synonyms }.map { g -> g.terms.map { MeterText.key(it) }.filter { it.isNotEmpty() }.toSet() }.filter { it.size > 1 }
  private val questionWords: Map<String, MeterField> = buildMap {
    for (p in packs) for (m in p.fieldMappings) for (w in m.questionWords) MeterText.key(w).takeIf { it.isNotEmpty() }?.let { putIfAbsent(it, m.field) }
  }
  private val rules: List<SearchRule> = packs.flatMap { it.rules }

  val isEmpty: Boolean get() = groups.isEmpty() && questionWords.isEmpty() && rules.isEmpty()

  /** Extra column headers for [MeterField.extraHeaders] (folded header → field). */
  fun headerAliases(): Map<String, MeterField> = buildMap {
    for (p in packs) for (m in p.fieldMappings) for (h in m.headers) MeterText.key(h).takeIf { it.isNotEmpty() }?.let { putIfAbsent(it, m.field) }
  }

  /** The question with the pack's everyday words for a field replaced by the word the parser knows ("cpt" → "compteur"). */
  fun rewrite(text: String): String {
    if (questionWords.isEmpty()) return text
    return TOKEN.replace(text) { m ->
      val f = questionWords[MeterText.key(m.value)]
      if (f == null) m.value else (CANONICAL[f] ?: m.value)
    }
  }

  fun parse(text: String, columns: List<ColumnInfo>): ParsedQuestion {
    val parsed = QuestionParser(columns).parse(rewrite(text))
    return apply(parsed.copy(text = text), text)
  }

  /** Adds the rules' filters and widens text values with synonyms. Numeric words are never touched. */
  fun apply(q: ParsedQuestion, originalText: String = q.text): ParsedQuestion {
    if (isEmpty) return q
    val words = MeterText.tokens(originalText).toSet()
    var conditions = q.conditions
    for (r in rules) {
      val triggers = r.anyWords.map { MeterText.key(it) }.filter { it.isNotEmpty() }
      val hit = triggers.firstOrNull { it in words } ?: continue
      conditions = conditions.filterNot { c -> c.op in TEXTUAL && MeterText.key(c.value) == hit }
      val column = r.field?.let { ColumnRef.of(it) } ?: ColumnRef.named(r.columnName.orEmpty())
      val c = Condition(column, r.op, r.value)
      if (c !in conditions) conditions = conditions + c
    }
    if (groups.isNotEmpty()) {
      conditions = conditions.flatMap { c ->
        if (c.op != CondOp.CONTAINS && c.op != CondOp.EQUALS) return@flatMap listOf(c)
        if (c.column.field in SkillPackCodec.NUMERIC_FIELDS) return@flatMap listOf(c)
        val tokens = MeterText.tokens(c.value)
        if (tokens.isEmpty() || tokens.any { t -> t.any { it.isDigit() } }) return@flatMap listOf(c)
        var changed = false
        val out = tokens.map { t ->
          val group = groups.firstOrNull { t in it }
          if (group == null) {
            Condition(c.column, CondOp.CONTAINS, t)
          } else {
            changed = true
            Condition(c.column, CondOp.CONTAINS_ANY, t, values = (listOf(t) + group.filter { it != t }))
          }
        }
        if (changed) out else listOf(c)
      }
    }
    return if (conditions == q.conditions) q else q.copy(conditions = conditions)
  }

  companion object {
    private val TOKEN = Regex("[\\p{L}\\p{N}]+")
    private val TEXTUAL = setOf(CondOp.EQUALS, CondOp.CONTAINS, CondOp.CONTAINS_WORD)

    /** The word the parser surely knows for each field. */
    private val CANONICAL = mapOf(
      MeterField.METER to "compteur", MeterField.CONTRACT to "contrat", MeterField.CUSTOMER to "client", MeterField.PHONE to "telephone",
      MeterField.ID_NUMBER to "cin", MeterField.ADDRESS to "adresse", MeterField.REGION to "quartier",
    )
  }
}

data class SkillTestResult(val example: SkillExample, val passed: Boolean, val problems: List<String>)

object SkillTests {
  /** Runs the pack's examples through the parser with the pack applied. Needs only the column list, not records. */
  fun run(pack: SkillPack, columns: List<ColumnInfo>): List<SkillTestResult> {
    val set = SkillSet(listOf(pack))
    return pack.examples.map { ex ->
      val problems = ArrayList<String>()
      val q = runCatching { set.parse(ex.question, columns) }.getOrElse { problems += "error: ${it.message}"; null }
      if (q != null) {
        val e = ex.expect
        if (e.intent != null && q.intent != e.intent) problems += "intent is ${q.intent}, expected ${e.intent}"
        if (e.groupBy != null && q.groupBy?.field != e.groupBy) problems += "grouped by ${q.groupBy?.field?.key ?: q.groupBy?.label ?: "nothing"}, expected ${e.groupBy.key}"
        for (f in e.show) if (q.show.none { it.field == f }) problems += "does not show ${f.key}"
        for (c in e.conditions) {
          val ok = q.conditions.any { x ->
            (c.field == null || x.column.field == c.field) && (c.op == null || x.op == c.op) &&
              (c.valueContains == null || (listOf(x.value) + x.values).any { v -> MeterText.key(v).contains(MeterText.key(c.valueContains)) })
          }
          if (!ok) problems += "no condition like ${c.field?.key ?: "any column"} ${c.op?.name?.lowercase() ?: ""} ${c.valueContains ?: ""}".trim()
        }
      }
      SkillTestResult(ex, problems.isEmpty(), problems)
    }
  }
}

data class SkillPackInfo(val id: String, val name: String, val version: String, val active: Boolean, val installedMs: Long, val description: String)

/** Packs kept on the phone (their own tables, outside the imported-data schema, so nothing here is ever erased by an upgrade). */
class SkillStore(private val db: Db) {
  fun ensure() {
    db.exec("CREATE TABLE IF NOT EXISTS skill_pack(id TEXT PRIMARY KEY, name TEXT NOT NULL, version TEXT NOT NULL, body TEXT NOT NULL, active INTEGER NOT NULL DEFAULT 0, installed_ms INTEGER NOT NULL, updated_ms INTEGER NOT NULL)")
    db.exec("CREATE TABLE IF NOT EXISTS skill_pack_history(id TEXT NOT NULL, version TEXT NOT NULL, body TEXT NOT NULL, saved_ms INTEGER NOT NULL, PRIMARY KEY(id, version, saved_ms)) WITHOUT ROWID")
  }

  /**
   * Saves a pack. A pack with the same id replaces the old one (the old text goes to the history); an older version than the one
   * installed is refused unless [allowOlder]. New packs start inactive: the person tests and activates them.
   */
  fun install(pack: SkillPack, allowOlder: Boolean = false, now: Long = System.currentTimeMillis()) {
    ensure()
    val existing = body(pack.id)?.let { runCatching { SkillPackCodec.parse(it) }.getOrNull() }
    if (existing != null && !allowOlder && !SkillPackCodec.isNewer(pack.version, existing.version) && pack.version != existing.version) {
      throw SkillException(listOf("version ${pack.version} is older than the installed ${existing.version}"))
    }
    val json = SkillPackCodec.toJson(pack)
    db.transaction {
      if (existing != null) db.run("INSERT OR REPLACE INTO skill_pack_history(id, version, body, saved_ms) VALUES(?, ?, ?, ?)", existing.id, existing.version, SkillPackCodec.toJson(existing), now)
      val wasActive = (db.long("SELECT active FROM skill_pack WHERE id = ?", pack.id) ?: 0L) == 1L
      db.run(
        "INSERT INTO skill_pack(id, name, version, body, active, installed_ms, updated_ms) VALUES(?, ?, ?, ?, ?, ?, ?) ON CONFLICT(id) DO UPDATE SET name = excluded.name, version = excluded.version, body = excluded.body, updated_ms = excluded.updated_ms",
        pack.id, pack.name, pack.version, json, if (wasActive) 1 else 0, now, now,
      )
    }
  }

  fun list(): List<SkillPackInfo> {
    ensure()
    val out = ArrayList<SkillPackInfo>()
    db.query("SELECT id, name, version, active, installed_ms, body FROM skill_pack ORDER BY name") {
      val desc = runCatching { SkillPackCodec.parse(it.getText(5)).description }.getOrDefault("")
      out += SkillPackInfo(it.getText(0), it.getText(1), it.getText(2), it.getLong(3) == 1L, it.getLong(4), desc)
    }
    return out
  }

  fun body(id: String): String? { ensure(); return db.text("SELECT body FROM skill_pack WHERE id = ?", id) }

  fun get(id: String): SkillPack? = body(id)?.let { runCatching { SkillPackCodec.parse(it) }.getOrNull() }

  fun setActive(id: String, active: Boolean) {
    ensure()
    db.run("UPDATE skill_pack SET active = ? WHERE id = ?", if (active) 1 else 0, id)
  }

  fun delete(id: String) {
    ensure()
    db.transaction {
      body(id)?.let { b -> db.run("INSERT OR REPLACE INTO skill_pack_history(id, version, body, saved_ms) VALUES(?, ?, ?, ?)", id, "deleted", b, System.currentTimeMillis()) }
      db.run("DELETE FROM skill_pack WHERE id = ?", id)
    }
  }

  fun history(id: String): List<String> {
    ensure()
    val out = ArrayList<String>()
    db.query("SELECT version FROM skill_pack_history WHERE id = ? ORDER BY saved_ms DESC", id) { out += it.getText(0) }
    return out
  }

  /** The active packs together. Packs that no longer parse are skipped. */
  fun activeSet(): SkillSet {
    ensure()
    val packs = ArrayList<SkillPack>()
    db.query("SELECT body FROM skill_pack WHERE active = 1 ORDER BY name") { st -> runCatching { SkillPackCodec.parse(st.getText(0)) }.getOrNull()?.let { packs += it } }
    return SkillSet(packs)
  }
}

/** Just enough JSON for skill packs: objects, lists, text, numbers, true/false/null. No dependency. */
internal object MiniJson {
  fun parse(text: String): Any? {
    val p = Reader(text)
    p.ws()
    val v = p.value(0)
    p.ws()
    if (p.i != text.length) throw IllegalArgumentException("unexpected text at position ${p.i}")
    return v
  }

  private class Reader(val s: String) {
    var i = 0

    fun fail(msg: String): Nothing = throw IllegalArgumentException("$msg at position $i")

    fun ws() { while (i < s.length && s[i].isWhitespace()) i++ }

    fun value(depth: Int): Any? {
      if (depth > 40) fail("nesting too deep")
      ws()
      if (i >= s.length) fail("unexpected end")
      return when (s[i]) {
        '{' -> obj(depth)
        '[' -> arr(depth)
        '"' -> str()
        't' -> lit("true", true)
        'f' -> lit("false", false)
        'n' -> lit("null", null)
        else -> num()
      }
    }

    private fun lit(word: String, v: Any?): Any? {
      if (!s.startsWith(word, i)) fail("unexpected text")
      i += word.length
      return v
    }

    private fun num(): Double {
      val start = i
      while (i < s.length && (s[i].isDigit() || s[i] in "+-.eE")) i++
      return s.substring(start, i).toDoubleOrNull() ?: fail("invalid number")
    }

    private fun obj(depth: Int): Map<String, Any?> {
      val m = LinkedHashMap<String, Any?>()
      i++
      ws()
      if (i < s.length && s[i] == '}') { i++; return m }
      while (true) {
        ws()
        if (i >= s.length || s[i] != '"') fail("expected a name")
        val k = str()
        ws()
        if (i >= s.length || s[i] != ':') fail("expected ':'")
        i++
        m[k] = value(depth + 1)
        ws()
        if (i >= s.length) fail("unexpected end")
        if (s[i] == ',') { i++; continue }
        if (s[i] == '}') { i++; return m }
        fail("expected ',' or '}'")
      }
    }

    private fun arr(depth: Int): List<Any?> {
      val l = ArrayList<Any?>()
      i++
      ws()
      if (i < s.length && s[i] == ']') { i++; return l }
      while (true) {
        l += value(depth + 1)
        ws()
        if (i >= s.length) fail("unexpected end")
        if (s[i] == ',') { i++; continue }
        if (s[i] == ']') { i++; return l }
        fail("expected ',' or ']'")
      }
    }

    private fun str(): String {
      i++
      val sb = StringBuilder()
      while (true) {
        if (i >= s.length) fail("unterminated text")
        val c = s[i++]
        when {
          c == '"' -> return sb.toString()
          c == '\\' -> {
            if (i >= s.length) fail("unterminated text")
            when (val e = s[i++]) {
              '"', '\\', '/' -> sb.append(e)
              'b' -> sb.append('\b'); 'f' -> sb.append('\u000C'); 'n' -> sb.append('\n'); 'r' -> sb.append('\r'); 't' -> sb.append('\t')
              'u' -> {
                if (i + 4 > s.length) fail("bad \\u escape")
                sb.append(s.substring(i, i + 4).toIntOrNull(16)?.toChar() ?: fail("bad \\u escape"))
                i += 4
              }
              else -> fail("bad escape")
            }
          }
          c < ' ' -> fail("control character in text")
          else -> sb.append(c)
        }
      }
    }
  }

  fun write(v: Any?, indent: Int = 0): String = StringBuilder().also { put(it, v, indent) }.toString()

  private fun put(sb: StringBuilder, v: Any?, indent: Int) {
    val pad = "  ".repeat(indent + 1)
    val end = "  ".repeat(indent)
    when (v) {
      null -> sb.append("null")
      is Boolean -> sb.append(v)
      is Double -> sb.append(if (v == Math.floor(v) && Math.abs(v) < 1e15) v.toLong().toString() else v.toString())
      is Number -> sb.append(v.toString())
      is String -> quote(sb, v)
      is Map<*, *> -> {
        if (v.isEmpty()) { sb.append("{}"); return }
        sb.append("{\n")
        var first = true
        for ((k, x) in v) {
          if (!first) sb.append(",\n")
          first = false
          sb.append(pad); quote(sb, k.toString()); sb.append(": "); put(sb, x, indent + 1)
        }
        sb.append("\n").append(end).append("}")
      }
      is List<*> -> {
        if (v.isEmpty()) { sb.append("[]"); return }
        if (v.all { it is String }) {
          sb.append("[")
          v.forEachIndexed { i, x -> if (i > 0) sb.append(", "); quote(sb, x as String) }
          sb.append("]")
          return
        }
        sb.append("[\n")
        v.forEachIndexed { i, x -> if (i > 0) sb.append(",\n"); sb.append(pad); put(sb, x, indent + 1) }
        sb.append("\n").append(end).append("]")
      }
      else -> quote(sb, v.toString())
    }
  }

  private fun quote(sb: StringBuilder, s: String) {
    sb.append('"')
    for (c in s) when {
      c == '"' -> sb.append("\\\"")
      c == '\\' -> sb.append("\\\\")
      c == '\n' -> sb.append("\\n")
      c == '\r' -> sb.append("\\r")
      c == '\t' -> sb.append("\\t")
      c < ' ' -> sb.append("\\u%04x".format(c.code))
      else -> sb.append(c)
    }
    sb.append('"')
  }
}
