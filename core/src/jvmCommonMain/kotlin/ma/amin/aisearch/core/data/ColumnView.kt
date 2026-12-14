package ma.amin.aisearch.core.data

/**
 * How the person wants the file's columns: the name to show for each, the ones not shown, and the ones a free search skips.
 * Keys are folded headers ([MeterText.key]); the imported data is never changed. [language] null = no built-in names.
 */
data class ColumnView(
  val names: Map<String, String> = emptyMap(),
  val hidden: Set<String> = emptySet(),
  val notSearched: Set<String> = emptySet(),
  val language: String? = null,
) {
  fun isShown(header: String): Boolean = MeterText.key(header) !in hidden

  /** The person's name for this header, else a plain name for a known abbreviation, else the header itself. */
  fun show(header: String): String {
    val key = MeterText.key(header)
    names[key]?.takeIf { it.isNotBlank() }?.let { return it }
    val known = KNOWN[key] ?: return header
    return when (language) {
      "ar" -> known.first
      "fr" -> known.second
      "en" -> known.third
      else -> header
    }
  }

  companion object {
    /** The choices in force (set by the app; exports read it). */
    @Volatile var current: ColumnView = ColumnView()

    private val KNOWN: Map<String, Triple<String, String, String>> = mapOf(
      "numctaabt" to Triple("رقم العقد", "N° de contrat", "Contract number"),
      "titulaire" to Triple("اسم الزبون", "Nom du client", "Customer name"),
      "adresseliv" to Triple("العنوان الكامل", "Adresse complète", "Full address"),
      "catabt" to Triple("صنف الاشتراك", "Catégorie d'abonnement", "Subscription category"),
      "sdmactu" to Triple("رقم العداد", "N° de compteur", "Meter number"),
      "mrqcpt" to Triple("ماركة العداد", "Marque du compteur", "Meter brand"),
      "mdlapt" to Triple("طراز العداد", "Modèle du compteur", "Meter model"),
      "diafacabt" to Triple("قطر العداد", "Diamètre du compteur", "Meter diameter"),
      "agencecommune" to Triple("الوكالة / الجماعة", "Agence / Commune", "Agency / Commune"),
      "libellelotreleve" to Triple("مسار القراءة", "Tournée de relève", "Reading route"),
      "trn" to Triple("الجولة", "Tour", "Tour"),
      "coordx" to Triple("خط العرض", "Latitude", "Latitude"),
      "coordy" to Triple("خط الطول", "Longitude", "Longitude"),
      "notel1cli" to Triple("الهاتف", "Téléphone", "Phone"),
      "portable" to Triple("الهاتف المحمول", "Portable", "Mobile"),
    )
  }
}
