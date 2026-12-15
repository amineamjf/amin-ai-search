package ma.amin.aisearch.core.data

/**
 * What the person wrote (or ticked) for an attached file or photo: which columns of the database they want back, and whether to
 * correct the file. Columns are found by their usual words, by the file's own header, or by the name the person gave them.
 */
object AttachmentRequest {
  private fun words(vararg w: String) = w.flatMap { MeterText.tokens(it) }.map(::bare).toSet()
  private fun bare(t: String) = t.removePrefix("و").let { if (it.length > 3 && it.startsWith("ال")) it.substring(2) else it }

  private val ALL = words("جميع", "كلشي", "كولشي", "tous", "toutes", "tout", "all", "everything")
  private val EVERY = words("كل")
  private val DATA = words("المعلومات", "معلومات", "الأعمدة", "أعمدة", "البيانات", "شيء", "شي", "ما")
  private val CORRECT = words("صحح", "صححي", "صححلي", "تصحيح", "صلح", "صلحلي", "corrige", "corriger", "corrigez", "correct", "fix")
  private val COMPLETE = words("كمل", "كملي", "كملو", "اكمل", "عمر", "عمرلي", "complete", "completer", "remplis", "remplir")
  private val CUSTOMER = words("زبون", "الزبناء", "الزبائن", "صاحب", "مول", "client", "clients", "customer")
  private val ONLY = words("فقط", "غير", "ghir", "only", "seulement", "uniquement")
  private val ADD = words("زيد", "زيدي", "أضف", "اضف", "ajoute", "ajouter", "add")
  private val ASK = words("أعطني", "عطيني", "اعطيني", "أريد", "بغيت", "donne", "donnez", "veux", "give", "want") + ONLY + ADD + CORRECT + ALL
  private val FILLER = words(
    "لي", "ليا", "من", "في", "ديال", "مع", "معهم", "أيضا", "حتى", "هذا", "هاد", "الملف", "الجدول", "الصورة", "قاعدة", "رقم", "أرقام",
    "الكامل", "اسم", "je", "moi", "me", "le", "la", "les", "de", "des", "du", "et", "avec", "base", "fichier", "tableau", "colonnes",
  ) + DATA + EVERY

  private val MONTHS: Map<Int, Set<String>> = mapOf(
    1 to words("يناير", "جانفي", "janvier"), 2 to words("فبراير", "فيفري", "fevrier", "février"), 3 to words("مارس", "mars"),
    4 to words("أبريل", "ابريل", "avril"), 5 to words("ماي", "مايو", "mai"), 6 to words("يونيو", "يونيه", "juin"),
    7 to words("يوليوز", "يوليو", "juillet"), 8 to words("غشت", "أغسطس", "اغسطس", "aout", "août"), 9 to words("شتنبر", "سبتمبر", "septembre"),
    10 to words("أكتوبر", "اكتوبر", "octobre"), 11 to words("نونبر", "نوفمبر", "novembre"), 12 to words("دجنبر", "ديسمبر", "decembre", "décembre"),
  )
  private val NEWER = words("الأحدث", "الاحدث", "الأحدث", "الجديدة", "الجديد", "جديد", "récent", "recent", "recents", "nouveaux", "nouvelles", "newer", "latest")

  /** The month (1-12) a request names: "نونبر", "novembre", "شهر 11" or "11/2026"; null when none. */
  fun monthIn(text: String): Int? {
    val tok = tokens(text)
    MONTHS.entries.firstOrNull { (_, names) -> tok.any { it in names } }?.let { return it.key }
    Regex("""(?:شهر|mois|month)\s*(\d{1,2})""", RegexOption.IGNORE_CASE).find(text)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 1..12 }?.let { return it }
    return Regex("""(?<!\d)(\d{1,2})/(20\d{2})""").find(text)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 1..12 }
  }

  /** True when the person wants only the rows newer than the last delivery. */
  fun wantsNewer(text: String) = tokens(text).any { it in NEWER }

  private fun tokens(text: String) = MeterText.tokens(text).map(::bare)

  private fun allAsked(tok: List<String>) =
    tok.any { it in ALL } || tok.indices.any { tok[it] in EVERY && tok.getOrNull(it + 1) in DATA }

  /** The database headers whose own or given name is written in [tok] as a whole phrase. */
  private fun named(tok: List<String>, headers: List<String>, view: ColumnView): List<String> = headers.filter { header ->
    listOf(header, view.copy(language = view.language).show(header)).any { name ->
      val phrase = tokens(name)
      phrase.isNotEmpty() && phrase.joinToString("").length > 1 && tok.windowed(phrase.size).any { it == phrase }
    }
  }

  /**
   * The request for a file with these lines. [picked] are the headers the person ticked; they win over the words. A table is
   * completed (and corrected when asked); a list of numbers is looked up.
   */
  fun spec(text: String, picked: List<String>, headers: List<String>, view: ColumnView, isTable: Boolean): ExportSpec {
    val tok = tokens(text)
    val all = picked.isEmpty() && allAsked(tok)
    var columns = if (picked.isEmpty() && !all) ExportInterpreter.columnsIn(text) else emptyList()
    if (picked.isEmpty() && !all && tok.any { it in CUSTOMER } && ExportColumn.CUSTOMER !in columns) columns = columns + ExportColumn.CUSTOMER
    // A header the usual words already cover is not listed twice.
    val covered = columns.mapNotNull { ExportPlanner.resolve(it, headers)?.nameKey }.toSet()
    val extra = when {
      picked.isNotEmpty() -> picked
      all -> emptyList()
      else -> named(tok, headers, view).filter { MeterText.key(it) !in covered }
    }
    // A table is only completed or corrected in place when the person says so; otherwise a new, clean file is made from the database.
    val inPlace = isTable && tok.any { it in CORRECT || it in COMPLETE }
    return ExportSpec(
      kind = if (inPlace) "complete_attached_file" else "match_attached_file", intent = null,
      key = if (inPlace) null else ExportColumn.METER, columns = columns, headers = extra, allColumns = all,
      only = all || columns.isNotEmpty() || extra.isNotEmpty(), correct = inPlace && tok.any { it in CORRECT },
      month = monthIn(text), newerThan = if (wantsNewer(text)) RemplacementMemory.newest.ifEmpty { null } else null,
    )
  }

  /** "Add the address", "only the name", "all the information" right after a file: the changed request, or null for anything else. */
  fun followUp(text: String, headers: List<String>, view: ColumnView, previous: ExportSpec): ExportSpec? {
    if (previous.kind == "export") return null
    val tok = tokens(text)
    if (tok.isEmpty() || tok.none { it in ASK } || text.any { it.isDigit() }) return null
    val headerWords = headers.flatMap { tokens(it) + tokens(view.show(it)) }.toSet()
    fun known(t: String) = t in ASK || t in FILLER || t in CUSTOMER || t in headerWords || ExportInterpreter.columnsIn(t).isNotEmpty()
    if (!tok.all(::known)) return null
    val new = spec(text, emptyList(), headers, view, previous.kind == "complete_attached_file").copy(kind = previous.kind, key = previous.key)
    val correct = previous.correct || new.correct
    if (!new.only) return previous.copy(correct = correct)
    if (new.allColumns || tok.any { it in ONLY }) return new.copy(correct = correct, keep = previous.keep)
    return new.copy(
      columns = (previous.columns + new.columns).distinct(), headers = (previous.headers + new.headers).distinct(),
      correct = correct, keep = previous.keep,
    )
  }

  /** The database headers to add after the usual columns: the named ones, or every shown one when all were asked. */
  fun extraHeaders(spec: ExportSpec, headers: List<String>, covered: Collection<ColumnRef>): List<String> {
    val view = ColumnView.current
    val wanted = if (spec.allColumns) headers.filter(view::isShown) else spec.headers
    return wanted.distinctBy { MeterText.key(it) }.filter { header ->
      covered.none { ref -> if (ref.field != null) MeterField.detect(header) == ref.field else MeterText.key(header) == ref.nameKey }
    }
  }
}
