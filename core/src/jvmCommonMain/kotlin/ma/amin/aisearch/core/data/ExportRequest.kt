package ma.amin.aisearch.core.data

/** The columns of the contract database the person names in an export request, whatever the language they use. */
enum class ExportColumn(val key: String) {
  CONTRACT("contract"), METER("meter"), CUSTOMER("customer"), UR("ur"), ADDRESS("address"), CATEGORY("category"), DN("dn"),
  BRAND("brand"), MODEL("model"), AGENCY("agency"), COMMUNE("commune"), SECTOR("sector"), TOUR("tour"),
  LATITUDE("latitude"), LONGITUDE("longitude"), PHONE("phone"),
  /** Not a database column: a Google Maps link built from latitude and longitude. */
  MAPS_LINK("maps_link"),
}

/** [op] is "equals" (the value, any spelling listed in [ExportInterpreter]), "empty" or "not_empty". */
data class ExportCondition(val column: ExportColumn, val op: String, val value: String? = null)

/**
 * What an export request asks for. It is the result of reading ONE message, applied on top of the previous request when the message
 * is a follow-up ("now only Zirara", "add the address", "same list but without coordinates"). Pure data: nothing is executed or saved
 * before the person has seen the preview.
 */
data class ExportSpec(
  /** "export" (rows, counts, duplicates) or "match_attached_file" (look up the numbers of a file the person attached). */
  val kind: String = "export",
  val intent: Intent? = Intent.LIST,
  /** Columns the person named, in order. Empty = the default columns. */
  val columns: List<ExportColumn> = emptyList(),
  /** Only the named columns, nothing else. */
  val only: Boolean = false,
  val conditions: List<ExportCondition> = emptyList(),
  val sort: List<Pair<ExportColumn, Boolean>> = emptyList(),
  val groupBy: ExportColumn? = null,
  val duplicateColumn: ExportColumn? = null,
  val splitSheetsBy: ExportColumn? = null,
  val summarySheet: Boolean = false,
  val totalRow: Boolean = false,
  val extraColumns: List<ExportColumn> = emptyList(),
  val removeColumns: List<ExportColumn> = emptyList(),
  /** Fill colour of empty cells (soft yellow FFF2CC), or null. */
  val highlightEmpty: String? = null,
  /** For a matched file: the column the file's numbers are looked up in. */
  val key: ExportColumn? = null,
  val notFoundLastRed: Boolean = false,
  val reason: Boolean = false,
  /** "xlsx" (the default), "csv", "pdf" or "docx": only when the person named one. */
  val format: String? = null,
  /** Completing an attached table: replace the values that differ from the database (otherwise they are only marked). */
  val correct: Boolean = false,
  /** Cells the person typed by hand (line of the attached table to column): correcting never replaces them. */
  val keep: Set<Pair<Int, Int>> = emptySet(),
  /** For an attached file: database columns named or ticked by their own header, and "every column". */
  val headers: List<String> = emptyList(),
  val allColumns: Boolean = false,
  /** Remplacements file: only the rows of this month (1-12), and only those after this ISO date (the last delivery). */
  val month: Int? = null,
  val newerThan: String? = null,
)

/**
 * Reads export requests written in Arabic, Darija or French (and a little English) with fixed rules, like the rest of the engine:
 *  - command words (export, Excel, give me, file) are never search words;
 *  - "ghir" / "غير" is "only": columns when it follows or precedes column names, a filter when it is followed by "of <place>";
 *  - "one sheet per X", "count per X", "same list but...", "add the address" are structure, not words to look for.
 * Places are recognised from [PLACES]; any other Latin name that follows "de / à / dans / ديال / في" is kept as typed.
 * Never guesses a number or an identifier: values are only words the person typed.
 */
object ExportInterpreter {
  private val EXPORT_WORDS = setOf(
    "export", "exporte", "exporter", "exportez", "excel", "xlsx", "اكسل", "اكسيل", "csv", "pdf", "fichier", "file", "ملف", "لايحه", "قايمه", "liste", "list",
    "feuille", "feuilles", "sheet", "sheets", "ورقه", "اوراق", "ورقات", "download", "telecharge",
  )
  private val ONLY = setOf("غير", "فقط", "seulement", "uniquement", "only", "ghir", "ghayr")
  private val NEG = setOf("بلا", "بدون", "sans", "without", "bla", "ليس", "ما", "ماعندهمش", "عندهمش", "no", "pas", "حيد", "enleve", "retire", "remove")
  private val FOLLOW_CUES = setOf("دابا", "دبا", "دلوقتي", "maintenant", "now", "زيد", "زيدو", "زيدي", "ajoute", "ajouter", "add", "نفس", "meme", "same", "حيد", "enleve", "retire", "remove")
  private val SORT_CUES = setOf("مرتبين", "مرتبه", "رتب", "رتبهم", "رتبو", "ترتيب", "tries", "triee", "triees", "trie", "trier", "tri", "sorted", "sort", "order", "ordre", "ordonne")
  private val FORMATS: List<Pair<String, Set<String>>> = listOf(
    "csv" to setOf("csv"), "pdf" to setOf("pdf"), "docx" to setOf("word", "docx", "doc", "ورد", "وورد"),
    "xlsx" to setOf("xlsx", "excel", "اكسل", "اكسيل"),
  )
  private val UNDO = setOf("annule", "annuler", "undo", "rajje3", "rajja3", "rajae3", "رجع", "رجعو", "رجعها", "تراجع", "الغاء", "الغي", "الغ")
  private val EACH = setOf("كل", "par", "per", "chaque", "each", "every")
  private val COUNT = setOf("شحال", "كم", "combien", "nombre", "عدد", "count", "how", "many", "compte", "comptes", "compter", "calcule")
  private val TOTAL = setOf("مجموع", "total", "totaux", "somme", "sum")
  private val DUP = setOf("مكرر", "مكرره", "مكررين", "مرتين", "doublon", "doublons", "duplicate", "duplicates", "twice", "dupliques", "dedouble", "fois")
  private val RED = setOf("احمر", "rouge", "red")
  private val YELLOW = setOf("اصفر", "jaune", "yellow")
  private val EMPTY = setOf("فارغ", "فارغه", "vide", "vides", "empty", "blank")
  private val LAST = setOf("اخر", "fin", "last", "end", "dernier", "derniere")
  private val WHY = setOf("علاش", "لماذا", "raison", "pourquoi", "why", "reason")
  private val SHEET = setOf("ورقه", "ورقات", "اوراق", "feuille", "feuilles", "sheet", "sheets", "onglet")
  private val FILE_THIS = setOf("هاد", "هذا", "ce", "cette", "this", "attached")
  private val ENTITY = setOf("زبناء", "زبائن", "clients", "client", "عدادات", "compteurs", "meters", "contrats", "عقود", "customers")
  private val PLACE_PREP = setOf("de", "du", "d", "a", "dans", "in", "of", "at", "ديال", "في", "ف", "من")
  private val STOP = setOf(
    "la", "le", "les", "des", "un", "une", "mes", "mon", "ceux", "celles", "tout", "tous", "liste", "fichier", "excel", "meme", "chacun",
    "ce", "cette", "the", "my", "all", "that", "those",
  )

  /** Known places and every spelling people use (folded). The value written in the condition is the first Latin name. */
  private val PLACES: List<Pair<String, List<List<String>>>> = listOf(
    "Sidi Kacem" to listOf(listOf("sidi", "kacem"), listOf("sidi", "kassem"), listOf("sidi", "qasim"), listOf("sidikacem"), listOf("سيدي", "قاسم"), listOf("سيديقاسم")),
    "Zirara" to listOf(listOf("zirara"), listOf("zerara"), listOf("زيراره"), listOf("زراره")),
    "Zaggota" to listOf(listOf("zaggota"), listOf("zagota"), listOf("zagouta"), listOf("زاكوطه"), listOf("زاگوطه"), listOf("زاغوطه"), listOf("زقوطه")),
    "Selfat" to listOf(listOf("selfat"), listOf("سلفات")),
    "Tekna" to listOf(listOf("tekna"), listOf("تكنه")),
  )

  private val COLUMN_WORDS: List<Pair<ExportColumn, Set<String>>> = listOf(
    ExportColumn.CUSTOMER to setOf("اسم", "nom", "noms", "name", "titulaire"),
    ExportColumn.ADDRESS to setOf("عنوان", "adresse", "adresses", "address"),
    ExportColumn.CONTRACT to setOf("عقد", "contrat", "police", "contract"),
    ExportColumn.METER to setOf("عداد", "compteur", "meter"),
    ExportColumn.PHONE to setOf("هاتف", "تيليفون", "telephone", "tel", "phone", "gsm", "portable"),
    ExportColumn.TOUR to setOf("تورني", "جوله", "tournee", "tour", "trn", "tourne"),
    ExportColumn.BRAND to setOf("ماركه", "علامه", "marque", "brand", "mrq"),
    ExportColumn.MODEL to setOf("موديل", "modele", "model"),
    ExportColumn.DN to setOf("قطر", "dn", "diametre", "calibre"),
    ExportColumn.COMMUNE to setOf("بلديه", "جماعه", "commune", "communes", "municipalite"),
    ExportColumn.SECTOR to setOf("قطاع", "secteur", "secteurs", "sector"),
    ExportColumn.AGENCY to setOf("وكاله", "agence", "agency"),
    ExportColumn.UR to setOf("ur"),
    ExportColumn.CATEGORY to setOf("فئه", "categorie", "category"),
  )
  private val COORDS = setOf("احداثيات", "احداثيه", "coordonnees", "coordonnee", "gps", "coordinates", "coords", "اسقاطات")
  private val MAPS = setOf("maps", "map", "خرائط", "خريطه", "ماب", "ماپ")
  private val CODE_COLUMNS = setOf(ExportColumn.TOUR, ExportColumn.SECTOR, ExportColumn.AGENCY, ExportColumn.CONTRACT, ExportColumn.METER)
  private val LINK = setOf("رابط", "lien", "link", "liens")

  /** The forms of a token once Arabic one-letter prefixes (و ف ب ل ك) and "ال" are removed. */
  private fun forms(t: String): Set<String> {
    val out = linkedSetOf(t)
    var cur = listOf(t)
    repeat(3) {
      val next = cur.flatMap { s ->
        buildList {
          if (s.length > 2 && s[0] in "وفبلك") add(s.substring(1))
          if (s.startsWith("ال") && s.length > 3) add(s.substring(2))
        }
      }
      out += next
      cur = next
    }
    return out
  }

  private fun inSet(t: String, set: Set<String>) = forms(t).any { it in set }
  /** The word is one of the built-in words for a column, or the person's own name for a column of their files ("taught" in the settings). */
  private fun colOf(t: String): ExportColumn? = COLUMN_WORDS.firstOrNull { inSet(t, it.second) }?.first ?: taughtColumn(t)

  private fun taughtColumn(t: String): ExportColumn? {
    if (t.length < 2) return null
    val header = ColumnView.current.names.entries.firstOrNull { (_, name) -> name.isNotBlank() && MeterText.key(name) == MeterText.key(t) }?.key ?: return null
    return ExportPlanner.HEADERS.entries.firstOrNull { header in it.value }?.key
  }
  private fun isNumber(t: String) = t.isNotEmpty() && t.all { it in '0'..'9' }

  private val COMPLETE_VERBS = setOf(
    "كمل", "كملي", "كملو", "كمللي", "اكمل", "اكملي", "تكمل", "تكمللي", "عمر", "عمرلي", "نظم", "نظملي", "نضم", "تنظم",
    "complete", "completes", "completer", "completez", "remplis", "remplir", "remplissez", "organise", "organiser", "organisez",
  )
  private val CORRECT_VERBS = setOf("صحح", "صححي", "صححلي", "تصحح", "تصححلي", "صلح", "صلحلي", "corrige", "corriger", "corrigez", "correct", "fix")
  private val TABLE_WORDS = setOf("جدول", "ملف", "صوره", "تصويره", "اكسل", "اكسيل", "tableau", "table", "fichier", "file", "image", "photo", "excel")

  /** "complete / correct / organise this table": returns the request, or null. The verb comes before the thing it acts on. */
  private fun completion(tok: List<String>, previous: ExportSpec?): ExportSpec? {
    val verb = tok.indices.firstOrNull { inSet(tok[it], COMPLETE_VERBS) || inSet(tok[it], CORRECT_VERBS) } ?: return null
    val onAttached = previous != null && previous.kind != "export"
    if (!onAttached && (verb + 1 until tok.size).none { inSet(tok[it], TABLE_WORDS) }) return null
    val named = ArrayList<ExportColumn>()
    for (t in tok) {
      val cols = if (inSet(t, COORDS)) listOf(ExportColumn.LATITUDE, ExportColumn.LONGITUDE) else listOfNotNull(colOf(t))
      for (c in cols) if (c !in named) named += c
    }
    val before = previous?.takeIf { it.kind == "complete_attached_file" }
    return ExportSpec(
      kind = "complete_attached_file", intent = null, columns = ((before?.columns ?: emptyList()) + named).distinct(),
      format = formatOf(tok.filter { !inSet(it, setOf("excel", "اكسل", "اكسيل")) }) ?: before?.format,
      correct = before?.correct == true || tok.any { inSet(it, CORRECT_VERBS) },
      keep = before?.keep ?: emptySet(),
    )
  }

  private class Place(val name: String, val start: Int, val end: Int)

  private fun findPlaces(tok: List<String>): List<Place> {
    val out = ArrayList<Place>()
    var i = 0
    while (i < tok.size) {
      var hit: Place? = null
      for ((name, spellings) in PLACES) for (s in spellings) {
        for (offset in 0..1) { // the first word may carry a one-letter prefix: "فسيدي"
          if (i + s.size > tok.size) continue
          val first = if (offset == 0) tok[i] else if (tok[i].length > 3 && tok[i][0] in "وفبل") tok[i].substring(1) else continue
          if (first == s[0] && (1 until s.size).all { tok[i + it] == s[it] }) { if (hit == null || s.size > hit.end - hit.start) hit = Place(name, i, i + s.size) }
        }
      }
      if (hit != null) { out += hit; i = hit.end } else i++
    }
    return out
  }

  /** The columns named in a text, in order. */
  fun columnsIn(text: String): List<ExportColumn> = MeterText.tokens(text).flatMap { t ->
    if (inSet(t, COORDS)) listOf(ExportColumn.LATITUDE, ExportColumn.LONGITUDE) else listOfNotNull(colOf(t))
  }.distinct()

  /** "undo" / "annule" / "rajje3 kif kan": put the last export back as it was before the last change. */
  fun isUndo(text: String): Boolean {
    val tok = MeterText.tokens(text)
    if (tok.isEmpty() || tok.size > 6) return false
    val kifKan = tok.contains("kif") && tok.contains("kan") || (tok.contains("كيف") && tok.contains("كان"))
    return tok.any { inSet(it, UNDO) } && (tok.size <= 3 || kifKan || tok.any { it in setOf("annule", "undo", "annuler") })
  }

  private fun formatOf(tok: List<String>): String? {
    for ((name, words) in FORMATS) if (tok.any { inSet(it, words) }) {
      // "excel" is also what a request says to say "a file": it names the format only when no other format is named
      if (name == "xlsx" && FORMATS.any { it.first != "xlsx" && tok.any { t -> inSet(t, it.second) } }) continue
      return name
    }
    return null
  }

  /** Reads one message. Returns null when it is not an export request (the normal question parser takes it). */
  fun understand(text: String, previous: ExportSpec? = null): ExportSpec? {
    val tok = MeterText.tokens(text)
    if (tok.isEmpty()) return null
    // same word boundaries as MeterText.tokens, so position i is the same word in both lists
    val original = text.split(Regex("[^\\p{L}\\p{N}\\p{M}]+")).filter { it.isNotEmpty() }

    completion(tok, previous)?.let { return it }

    val only = tok.indices.filter { tok[it] in ONLY }
    val followCue = tok.any { it in FOLLOW_CUES } || tok.any { inSet(it, FOLLOW_CUES) }
    // A message with no export word and no "the clients / the meters" noun that only sorts or colours is a change to the last export;
    // one that names its own rows is a new request, even when an export exists.
    val ownRequest = tok.any { inSet(it, ENTITY) || inSet(it, EXPORT_WORDS) || it.startsWith("صدر") || it.startsWith("export") }
    val deltaOnly = !ownRequest && (tok.any { inSet(it, SORT_CUES) } || (tok.any { inSet(it, YELLOW) } && tok.any { inSet(it, EMPTY) }))
    val isFollowUp = previous != null && (followCue || deltaOnly)
    val places = findPlaces(tok)

    // --- the file the person attached: numbers to look up -------------------------------------------------------------
    val wantsFileMatch = tok.any { it in FILE_THIS } && tok.any { inSet(it, setOf("ملف", "fichier", "file")) } &&
      tok.any { inSet(it, setOf("ارقام", "numeros", "numero", "numbers")) } && tok.any { inSet(it, setOf("عدادات", "compteur", "compteurs", "meter", "meters")) }

    val used = HashSet<Int>()
    val conditions = ArrayList<ExportCondition>()
    var removeColumns = ArrayList<ExportColumn>()
    val extra = ArrayList<ExportColumn>()
    var groupBy: ExportColumn? = null
    var split: ExportColumn? = null
    var sort = ArrayList<Pair<ExportColumn, Boolean>>()

    // --- structure words that look like column names ------------------------------------------------------------------
    // "one sheet per X" / "count per X"
    val sheetAt = tok.indices.firstOrNull { inSet(tok[it], SHEET) }
    for (i in tok.indices) {
      if (!inSet(tok[i], EACH)) continue
      // "per X" is structure only next to a sheet word or a count word; "for each one" is just words
      if (!(tok.indices.any { it in maxOf(0, i - 3)..i && inSet(tok[it], SHEET) } || tok.any { inSet(it, COUNT) })) continue
      val col = (i + 1..minOf(i + 2, tok.size - 1)).firstOrNull { colOf(tok[it]) != null } ?: continue
      val c = colOf(tok[col])!!
      val sheetBefore = tok.indices.any { it in maxOf(0, i - 3)..i && inSet(tok[it], SHEET) }
      if (sheetBefore && split == null) split = c else if (groupBy == null && split != c) groupBy = c
      used += i; used += col
    }
    if (sheetAt != null) tok.indices.filter { inSet(tok[it], SHEET) }.forEach { used += it }

    val countCue = tok.any { inSet(it, COUNT) }
    val aggregate = groupBy != null && countCue
    val dupCue = tok.any { inSet(it, DUP) }

    // --- sort ---------------------------------------------------------------------------------------------------------
    val sortAt = tok.indices.firstOrNull { inSet(tok[it], SORT_CUES) }
    if (sortAt != null) {
      val col = (sortAt + 1 until minOf(sortAt + 5, tok.size)).firstOrNull { colOf(tok[it]) != null }
      if (col != null) {
        val descending = tok.any { inSet(it, setOf("تنازلي", "decroissant", "desc", "descending")) }
        sort += colOf(tok[col])!! to descending
        used += col; used += sortAt
      }
    }

    // --- places, brand and DN as filters ------------------------------------------------------------------------------
    for (p in places) {
      conditions += ExportCondition(ExportColumn.COMMUNE, "equals", p.name)
      (p.start until p.end).forEach { used += it }
    }
    // an unknown place after "de / à / dans / ديال / في": kept as typed
    if (places.isEmpty() && !aggregate) {
      for (i in tok.indices) {
        if (tok[i] !in PLACE_PREP && !(tok[i].length > 2 && tok[i][0] in "فل" && forms(tok[i]).any { it in PLACE_PREP })) continue
        val j = i + 1
        if (j >= tok.size || j in used) continue
        val w = original.getOrNull(j) ?: continue
        // only a capitalised Latin name is taken as an unknown place ("de Selfat"); "numéro" or "liste" never are
        if (w.length >= 4 && w[0].isUpperCase() && w.all { it.isLetter() && it.code < 0x250 } && colOf(tok[j]) == null && tok[j] !in STOP && tok[j] !in ENTITY && !inSet(tok[j], EXPORT_WORDS)) {
          conditions += ExportCondition(ExportColumn.COMMUNE, "equals", w)
          used += j
          break
        }
      }
    }
    for (i in tok.indices) {
      val c = colOf(tok[i])
      if ((c == ExportColumn.BRAND || c == ExportColumn.DN) && i + 1 < tok.size && (i + 1) !in used) {
        val v = original.getOrNull(i + 1) ?: continue
        val isValue = if (c == ExportColumn.DN) isNumber(tok[i + 1]) else colOf(tok[i + 1]) == null && tok[i + 1] !in ONLY && tok[i + 1] !in STOP && tok[i + 1] !in PLACE_PREP && !inSet(tok[i + 1], EACH) && v.any { it.isLetterOrDigit() } && v.any { it.isDigit() || it.isUpperCase() }
        if (isValue && !inSet(tok[i + 1], LINK)) {
          conditions += ExportCondition(c, "equals", if (c == ExportColumn.DN) tok[i + 1] else v)
          used += i; used += i + 1
        }
      }
    }
    // "tournée 4yk0fp28", "contrat 1255067": a code written right after a column name is a filter on that column (contains), never lost
    for (i in tok.indices) {
      val c = colOf(tok[i]) ?: continue
      if (c !in CODE_COLUMNS || i in used || i + 1 >= tok.size || (i + 1) in used) continue
      val v = original.getOrNull(i + 1) ?: continue
      if (v.length >= 3 && v.any { it.isDigit() } && v.all { it.code < 0x250 && it.isLetterOrDigit() } && colOf(tok[i + 1]) == null && tok[i + 1] !in STOP) {
        conditions += ExportCondition(c, "contains", v)
        used += i; used += i + 1
      }
    }
    // a DN written first: "15 DN" is not supported on purpose (never guess)

    // --- phone: a filter after "without", a column otherwise --------------------------------------------------------------
    // --- duplicates --------------------------------------------------------------------------------------------------------
    var duplicateColumn: ExportColumn? = null
    if (dupCue && !aggregate) {
      val dupAt = tok.indices.first { inSet(tok[it], DUP) }
      val i = tok.indices.filter { colOf(tok[it]) != null && it !in used }.minByOrNull { Math.abs(it - dupAt) }
      if (i != null) { duplicateColumn = colOf(tok[i]); used += i }
      tok.indices.filter { inSet(tok[it], DUP) }.forEach { used += it }
    }

    // --- Maps link ---------------------------------------------------------------------------------------------------------
    for (i in tok.indices) if (inSet(tok[i], MAPS)) {
      extra += ExportColumn.MAPS_LINK; used += i
      (maxOf(0, i - 2)..minOf(tok.size - 1, i + 2)).filter { inSet(tok[it], LINK) }.forEach { used += it }
    }

    // --- columns named (and the phone / remove cases) ----------------------------------------------------------------------
    val named = ArrayList<ExportColumn>()
    for (i in tok.indices) {
      if (i in used) continue
      val cols: List<ExportColumn> = when {
        inSet(tok[i], COORDS) -> listOf(ExportColumn.LATITUDE, ExportColumn.LONGITUDE)
        else -> listOfNotNull(colOf(tok[i]))
      }
      if (cols.isEmpty()) continue
      val negBefore = (maxOf(0, i - 3) until i).any { inSet(tok[it], NEG) || tok[it] in NEG }
      if (cols == listOf(ExportColumn.PHONE) && negBefore && !isFollowUp) {
        conditions += ExportCondition(ExportColumn.PHONE, "empty"); used += i
      } else if (negBefore && (isFollowUp || previous != null)) {
        removeColumns += cols; used += i
      } else {
        for (c in cols) if (c !in named) named += c
        used += i
      }
    }
    // singular "compteur" in "liste des compteurs de X" is the entity; it is a column only when a column list is given
    val columns = named

    val redWord = tok.any { inSet(it, RED) }
    val yellowWord = tok.any { inSet(it, YELLOW) }
    val emptyWord = tok.any { inSet(it, EMPTY) }
    val highlight = if (yellowWord && emptyWord) "FFF2CC" else null

    // --- matching an attached file ------------------------------------------------------------------------------------------
    if (wantsFileMatch) {
      val cols = named.filter { it != ExportColumn.METER }
      return ExportSpec(
        kind = "match_attached_file", intent = null, columns = cols, key = ExportColumn.METER,
        notFoundLastRed = redWord && tok.any { inSet(it, LAST) }, reason = tok.any { inSet(it, WHY) },
      )
    }

    val exportWord = tok.any { inSet(it, EXPORT_WORDS) || it.startsWith("صدر") || forms(it).any { f -> f.startsWith("صدر") } || it.startsWith("export") }
    val hasOnlyCols = only.isNotEmpty() && named.isNotEmpty() && !(isFollowUp && named.isEmpty())
    val looksLikeExport = exportWord || hasOnlyCols || sort.isNotEmpty() || extra.isNotEmpty() || isFollowUp || split != null || (aggregate && tok.any { inSet(it, TOTAL) })
    if (!looksLikeExport) return null

    // "only X of <place>" in a follow-up is a filter, not a column list
    val filterOnly = isFollowUp && conditions.any { it.column == ExportColumn.COMMUNE }
    var spec = ExportSpec(
      kind = "export",
      intent = when {
        aggregate -> Intent.GROUP_COUNT
        duplicateColumn != null -> Intent.DUPLICATES
        else -> Intent.LIST
      },
      columns = if (aggregate) emptyList() else columns,
      only = !aggregate && hasOnlyCols && !filterOnly,
      conditions = conditions,
      sort = sort,
      groupBy = if (aggregate) groupBy else null,
      duplicateColumn = duplicateColumn,
      splitSheetsBy = split,
      summarySheet = split != null,
      totalRow = tok.any { inSet(it, TOTAL) },
      extraColumns = extra.distinct(),
      removeColumns = removeColumns.distinct(),
      highlightEmpty = highlight,
      format = formatOf(tok),
    )
    // "export them as PDF": a message that only names a format changes the format of the last export and nothing else
    if (previous != null && !isFollowUp && spec.format != null && spec.columns.isEmpty() && spec.conditions.isEmpty() && spec.extraColumns.isEmpty() &&
      spec.sort.isEmpty() && split == null && groupBy == null && duplicateColumn == null && !tok.any { inSet(it, ENTITY) } && !wantsFileMatch
    ) return previous.copy(format = spec.format)
    if (!isFollowUp) return spec

    // --- follow-up: keep the previous request, change only what was named ------------------------------------------------------
    val p = previous!!
    val mergedConditions = p.conditions.filter { old -> spec.conditions.none { it.column == old.column } } + spec.conditions
    val adding = tok.any { inSet(it, setOf("زيد", "زيدو", "ajoute", "ajouter", "add")) }
    val mergedColumns = when {
      spec.columns.isEmpty() -> p.columns
      adding || p.columns.isNotEmpty() && !spec.only -> p.columns + spec.columns.filter { it !in p.columns }
      else -> spec.columns
    }.filter { it !in spec.removeColumns }
    spec = p.copy(
      conditions = mergedConditions,
      columns = mergedColumns,
      only = p.only || spec.only,
      sort = if (spec.sort.isNotEmpty()) spec.sort else p.sort,
      extraColumns = (p.extraColumns + spec.extraColumns).distinct(),
      // a column the person adds back is no longer removed
      removeColumns = (p.removeColumns + spec.removeColumns).distinct().filter { it !in spec.columns },
      highlightEmpty = spec.highlightEmpty ?: p.highlightEmpty,
      format = spec.format ?: p.format,
      totalRow = p.totalRow || spec.totalRow,
    )
    return spec
  }
}
