package ma.amin.aisearch.core.data

/**
 * The built-in vocabulary of the question parser: everyday ways of asking in Moroccan Darija (Arabic letters and Latin "arabizi"
 * with digits such as 3, 7, 9), Modern Standard Arabic, French and English, plus common misspellings.
 *
 * It only adds words. The parser keeps every word it already knew; nothing here is ever applied to numbers, and no word here
 * makes a meter, contract, phone or ID number approximate. Words are written as people type them: the parser folds letters,
 * accents and Arabic variants before comparing, so "Téléphone", "telephone" and "تيليفون" need no separate spelling variants for case or accents.
 *
 * Fields are keyed by the app's field names ([MeterField.key]); keywords by the parser's own keyword kinds.
 */
object Lexicon {
  /** Parser keyword kind (the name of its internal enum) → phrases that mean it. */
  val KEYWORDS: Map<String, List<String>> = mapOf(
    // "how many"
    "COUNT" to listOf(
      "compter", "compte", "comptez", "compte moi", "calculer le nombre de",
      "chhal", "ch7al", "chal", "chhal men", "ch7al men", "chhal mn", "chhal dial", "9eddach", "9ddach", "qdach", "9edach", "kdach", "kaddach",
      "شحال من", "قداش", "قدّاش", "كم من", "كم هو عدد", "عدد",
      "number of", "total number of", "nombre de", "nombre d", "nbr de", "nb de", "nb", "combien de", "how many",
      "tally",
    ),
    // "per / by / for each"
    "GROUP" to listOf(
      "7asab", "hasab", "7sab", "hsab", "7asb", "selon", "repartition", "repartition par", "distribution", "ventilation", "ventile par", "breakdown",
      "break down", "group by", "grouped by", "grouper par", "groupe par", "regrouper par", "pour chaque", "chaque", "each", "for each", "fkol", "f kol",
      "فكل", "فـكل", "لكل", "تقسيم", "قسم حسب", "قسم لي حسب", "حسب", "موزعة حسب", "موزعين حسب", "توزيع",
    ),
    "DUPLICATE" to listOf(
      "mkarrar", "mkarar", "mkarra", "mkarrarin", "mtkarrar", "mtkarra", "mkarrin", "mkrrar", "mtkarrarin", "en double", "en doublon", "en doublons",
      "double", "doubles", "dupliques", "duplique", "dupliquee", "dupliquees", "dedouble", "repete", "repetes", "repetee", "repetees", "repeated",
      "repeat", "twice", "same", "nafs", "nefs", "نفس", "مكرر", "مكررة", "متكرر", "مكرّر", "مكرّرة", "كررو", "كرر", "duplicated", "dup", "dups",
      "doubled", "appear twice", "identiques", "identique", "memes", "meme", "meme numero",
    ),
    "SORT" to listOf(
      "tries par", "trie par", "triee par", "tries selon", "triés par", "trié par", "classes par", "classe par", "ordonnes par", "ordonne par",
      "sorted by", "ordered by", "order by", "sort them by", "ranked by", "rank by", "par ordre de", "rtb 7asab", "rtb", "rattab", "rattab 7asab",
      "رتب", "رتبهم", "رتبهم حسب", "رتبو حسب", "مرتبين حسب", "مرتبين", "مرتبه", "مرتبة",
    ),
    "DESC" to listOf("decroissant", "descendant", "du plus grand au plus petit", "plus grand au plus petit", "highest first", "tnazoli", "تنازلي", "من الاكبر الى الاصغر"),
    "ASC" to listOf("croissant", "ascendant", "du plus petit au plus grand", "lowest first", "tsa3odi", "تصاعدي", "من الاصغر الى الاكبر"),
    "TOP" to listOf(
      "top", "plus grands", "plus grand", "plus gros", "plus forts", "plus eleves", "plus eleve", "maximum", "max", "biggest", "largest", "kbar", "akbar",
      "lkbar", "a3la", "ا3لى", "أعلى", "اعلى", "اعلا", "اكبر", "الاكبر", "اكبر من", "اعلى",
    ),
    "BOTTOM" to listOf(
      "bottom", "plus petits", "plus petit", "plus faibles", "plus faible", "minimum", "min", "smallest", "lowest", "sghar", "asghar", "a9al", "اقل", "الاقل",
      "اصغر", "الاصغر", "ادنى",
    ),
    "SUM" to listOf(
      "majmou3", "majmoo3", "mjmou3", "majmouaa", "jami3", "المجموع", "مجموع", "الاجمالي", "اجمالي", "الجملة", "جملة", "totale", "totaux", "sum of",
      "cumul", "cumule", "somme des", "total des", "overall",
    ),
    "AVG" to listOf(
      "moyen", "moyenne", "moy", "mean", "avg", "mutawassit", "moutawassit", "motawassit", "mtawassit", "المتوسط", "متوسط", "المعدل", "معدل", "average of",
      "en moyenne", "on average",
    ),
    "GT" to listOf(
      "kbar men", "kber men", "kbir men", "akbar men", "kter men", "kter mn", "katar men", "katr men", "azid men", "ziyada 3la", "كتر من", "كبر من", "اكتر من", "ازيد من",
      "اكثر من", "اعلى من", "يزيد عن", "تزيد عن", "يفوق", "اكبر من", "فوق ال", "superieure a", "superieur a", "superieurs a", "superieures a",
      "strictement superieur a", "depasse", "depassent", "depassant", "au dessus de", "au dessus", "above", "higher than", "bigger than", "larger than",
      "exceeds", "exceeding", "greater than", "more than", "over", "plus que", "plus grand que", "plus grande que",
    ),
    "LT" to listOf(
      "sghar men", "sgher men", "sghir men", "a9al men", "9all men", "9al men", "qal men", "n9es men", "اقل من", "اصغر من", "اقل ب", "ينقص عن", "تحت", "ادنى من",
      "inferieure a", "inferieur a", "inferieurs a", "inferieures a", "strictement inferieur a", "en dessous de", "au dessous de", "au dessous", "below",
      "lower than", "smaller than", "less than", "under", "moins que", "moins de", "plus petit que", "plus petite que",
    ),
    "GTE" to listOf("au moins", "a partir de", "at least", "على الاقل", "على الاقل ب", "ما يقل عن", "7ta 3la lakal", "ل9al"),
    "LTE" to listOf("au maximum", "au plus", "jusqu a", "at most", "up to", "على الاكثر", "لا يزيد عن"),
    "BETWEEN" to listOf("entre", "between", "ما بين", "بين", "bin", "bin w"),
    "NOT" to listOf(
      "ni", "ne ni", "nor", "wla ma", "ولا ما", "ولا بدون",
      "ma 3ndhom", "ma 3ndhomch", "ma3ndhomch", "ma3ndhom", "ma 3ndouch", "ma 3ndouch", "ma3ndouch", "ma 3ndoch", "ma 3ndo", "ma 3ndha", "ma 3ndhach", "ma3ndhach",
      "ma 3ndna", "ma kayn", "ma kaynch", "makaynch", "ma fihch", "mafihch", "mafih", "ma fih", "ma3ndohom", "ma 3andhom", "ma 3andhomch", "ma 3andouch",
      "ma 3andou", "ma3andouch", "bla", "bdoun", "bidoun", "bila", "b-dun", "pas de", "n ont pas de", "ont pas de", "n a pas de", "a pas de", "aucun", "aucune", "sans",
      "with no", "have no", "has no", "having no", "don t have", "do not have", "doesn t have", "does not have", "dont have", "no", "without", "lacking", "lack",
      "sans aucun", "ما عندهومش", "ما عندهمش", "ماعندهمش", "ما عندوش", "ماعندوش", "ما عندهاش", "ماعندهاش", "ما كاين", "ما كايناش", "ما كاينش", "ماكاينش",
      "لا يملكون", "لا يملك", "لا تملك", "لا يمتلكون", "لا يمتلك", "ليس لديهم", "ليس لديه", "لا يتوفرون على", "لا يتوفر على", "بدون", "بلا", "من غير", "بلا ما",
      "ماعندهم", "ما عندهم", "ما عندو", "ماعندو", "ما عندها", "ما عندنا", "ما كيوجدش", "ما كاينش ليهم", "ما عندوش ليه",
    ),
    "EMPTY" to listOf(
      "vide", "vides", "videz", "blank", "null", "nul", "inconnu", "inconnus", "manquante", "manquantes", "manquants", "non renseigne", "non renseignee",
      "non renseignes", "pas renseigne", "not filled", "unfilled", "not provided", "blank", "khawi", "khaoui", "khawya", "خاوي", "خاوية", "ما مدخلش", "غير مدخل",
      "غير مدخلة", "ناقصين", "ناقصة", "فارغين", "غير مسجل", "غير مسجلة", "غير متوفر", "غير متوفرة", "بدون قيمة",
    ),
    "HAS" to listOf(
      "3ndhom", "3ndo", "3ndha", "3ndhum", "3andhom", "3andou", "3ando", "3andha", "3ndna", "3ndi", "3ndek", "3ndk", "3enhom", "3endhom", "3endo",
      "who have", "that have", "which have", "having", "who has", "that has", "possedent", "possede", "disposent de", "dispose de", "qui ont", "qui a", "ayant", "ont un", "ont une",
      "عندهم", "عندو", "عندها", "عندهوم", "لديهم", "لديه", "يملكون", "يملك", "يمتلكون", "اللي عندهم", "اللي عندو", "اللي عندها", "يتوفرون على", "يتوفر على",
    ),
    "ASK" to listOf(
      "wrini", "wrini lia", "wreni", "warini", "wari", "warrini", "wirini", "3tini", "3tini lia", "3atini", "3tni", "3attini", "3tiini", "3tina", "chno", "chnou", "chnu", "chno howa", "chno hiya", "chno houa",
      "chno hia", "chkoun", "chkoun li", "chkon", "chkoun hoa", "ach", "achno", "achnou", "achmen", "ache", "9ssem", "9ssem lia", "9assem", "qssem", "9essem",
      "jib", "jib lia", "jibli", "jibni", "bghit", "bghit nchouf", "bghit nchof", "nchouf", "nchof", "7ot", "7ot lia", "hat", "hat lia", "affichez", "affiche moi",
      "montre", "montre moi", "montrez", "montrez moi", "donne", "donnez", "donnez moi", "donne moi", "cherche", "cherchez", "trouve", "trouvez", "trouve moi", "liste",
      "listez", "liste moi", "list", "list all", "give me", "show me", "show", "display", "find", "find me", "get", "get me", "fetch", "search", "search for",
      "look up", "lookup", "what s", "what is", "what are", "which", "who", "whose", "quel", "quels", "quelle", "quelles", "quelle est", "quel est", "ou est", "qui est",
      "شكون", "شكون هو", "شكون هي", "شكون هوما", "شنو", "شنو هو", "شنو هي", "شنو هما", "اشنو", "ايش", "وريني", "ورّيني", "وريني ليا", "ورينا", "عطيني", "عطيني ليا", "عطينا",
      "عطني", "جيبلي", "جيب ليا", "جيب لي", "بغيت نشوف", "بغيت نعرف", "بغيت", "بغينا", "نشوف", "حط ليا", "حط لي", "اعطني", "أعطني", "اعطيني", "اريد", "ارني", "أرني", "اظهر",
      "اعرض", "اعرض لي", "اعرضلي", "اعرض علي", "ابحث", "ابحث لي", "دير لي", "دير ليا", "قلب لي", "قلب ليا", "قلب على", "قلب", "واش كاين", "هل يوجد", "هل توجد", "ما هو", "ما هي", "من هو", "من هم",
      "من هي", "ما هما",
    ),
    "IN" to listOf("f", "fi", "fil", "fel", "dans", "dans le", "dans la", "dans les", "en", "a", "au", "aux", "at", "within", "inside", "sur", "chez", "في", "داخل"),
    "OR" to listOf("wla", "wela", "ola", "ou bien", "ولا", "او", "أو", "or"),
    "AND" to listOf("w", "wa", "et", "and", "و", "ثم", "puis"),
    "EQ" to listOf("egal a", "egale a", "egal", "equal to", "equals", "exactly", "exactement", "bzzaf", "بالضبط", "يساوي", "تساوي"),
  )

  /** Everyday words for each recognised field (any language, spellings as typed). */
  val FIELD_WORDS: Map<MeterField, List<String>> = mapOf(
    MeterField.METER to listOf(
      "3dad", "3adad", "3dadat", "3adadat", "l3dad", "l3dadat", "3idad", "kontor", "kontour", "kontoor", "kuntur", "kountour", "kontur", "contour", "cont", "cptr", "cpt",
      "compteur", "compteurs", "conteur", "conteurs", "comteur", "cmpteur", "compter", "compters", "counter", "counters", "meter", "meters", "meeter", "metre", "metres",
      "water meter", "electricity meter", "elec meter", "numero de serie", "serial number", "serial", "serie", "n serie",
      "كونطور", "كونتور", "كونطر", "كونطورات", "كنطور", "كنتور", "كونطرات", "كونتورات", "عداد", "عدادات", "العداد", "العدادات", "عدّاد", "عدّادات", "رقم العداد", "رقم الكونطور",
      "الة القياس", "جهاز القياس", "رقم السلسلة", "الرقم التسلسلي",
    ),
    MeterField.CONTRACT to listOf(
      "contrat", "contrats", "contart", "contra", "contract", "contracts", "cntrat", "kontra", "kontrat", "kontrats", "contrat n", "n contrat", "police", "polices", "policy", "abonnement",
      "abonnements", "subscription", "abonement", "عقد", "عقود", "العقد", "العقود", "كونترا", "كونطرا", "كونتراة", "رقم العقد", "اشتراك", "الاشتراك", "اشتراكات", "بوليس", "رقم الاشتراك",
    ),
    MeterField.CUSTOMER to listOf(
      "kliyan", "klian", "kliyen", "clyan", "clian", "klyan", "kliyane", "kliane", "zbon", "zboun", "zbayn", "zbaine", "zabon", "client", "clients", "cliant", "clien", "clinet",
      "clientes", "cliente", "customer", "customers", "custmer", "costumer", "costumers", "abonne", "abonnes", "abonnee", "abonnees", "titulaire", "titulaires", "holder", "holders",
      "consumer", "consumers", "usager", "usagers", "user", "users", "owner", "owners", "proprietaire", "proprietaires", "nom", "noms", "name", "names", "nom client",
      "nom du client", "nom complet", "full name", "kliyan", "كليان", "الكليان", "كلاين", "كليون", "كليونات", "زبون", "زبناء", "الزبناء", "زبائن", "الزبائن", "الزبون", "زبونة", "مشترك",
      "مشتركين", "المشتركين", "المشترك", "عميل", "عملاء", "العملاء", "العميل", "صاحب", "اصحاب", "مالك", "المالك", "ملاك", "سميتهم", "سميته", "سميتو", "سميتها", "اسمه", "اسمها", "اسمهم", "سميتي",
      "الاسم", "اسم", "اسماء", "اسم الزبون", "اسم المشترك", "اسم العميل",
    ),
    MeterField.PHONE to listOf(
      "hatif", "l hatif", "lhatif", "hatiif", "telifon", "telephone", "telefone", "telefon", "telefono", "telephon", "tilifon", "tilifoun", "tilifun", "tilifone", "tlfon", "tlf",
      "telephones", "tel", "tele", "tels", "mobile", "mobiles", "portable", "portables", "gsm", "gsms", "phone", "phones", "phone number", "phone numbers", "cell", "cellphone",
      "cell phone", "mob", "num tel", "n tel", "numero de telephone", "numero telephone", "numero tel", "numro de telephone",
      "هاتف", "هواتف", "الهاتف", "الهواتف", "هاتفه", "هاتفها", "هاتفهم", "هاتفين", "تيليفون", "التيليفون", "تيليفونات", "تيلفون", "تلفون", "التلفون", "تليفون", "التليفون",
      "تلفونات", "موبايل", "الموبايل", "جوال", "الجوال", "محمول", "المحمول", "نمرة التلفون", "نمرة التيليفون", "نمرة الهاتف", "رقم الهاتف", "رقم هاتف", "رقم الجوال",
      "رقم التلفون", "رقم التيليفون", "رقم المحمول", "رقم الاتصال",
    ),
    MeterField.ID_NUMBER to listOf(
      "id", "ids", "id number", "id card", "identity", "identity card", "national id", "id no", "cin", "cins", "c i n", "cni", "carte nationale", "carte d identite", "carte identite",
      "carte nationale d identite", "piece d identite", "piece identite", "n cin", "num cin", "numero cin", "bitaka", "bitaqa", "bitaka watania", "بطاقة", "البطاقة", "بطاقات", "البطاقات",
      "بطاقة وطنية", "البطاقة الوطنية", "بطاقة التعريف", "البطاقة الوطنية", "بطاقة التعريف الوطنية", "رقم البطاقة", "رقم البطاقة الوطنية", "رقم بطاقة التعريف", "الهوية", "هوية",
      "الكارطة", "كارطة", "كارطا", "رقم الهوية",
    ),
    MeterField.ADDRESS to listOf(
      "3onwan", "3enwan", "3anwan", "3nwan", "l3onwan", "adrese", "adres", "adress", "adresse", "adresses", "addres", "address", "addresses", "adr", "adrs", "domicile", "domiciles",
      "bloc",
      "عنوان", "العنوان", "عناوين", "العناوين", "عنوانه", "عنوانها", "عنوانهم", "ساكن", "سكن", "السكن", "مسكن", "محل السكن",
    ),
    MeterField.REGION to listOf(
      "secteur", "secteurs", "sectur", "sector", "sectors", "quartier", "quartiers", "quatier", "quarter", "quarters", "district", "districts", "neighborhood", "neighbourhood",
      "neighborhoods", "zone", "zones", "area", "areas", "commune", "communes", "ville", "villes", "city", "cities", "town", "towns", "region", "regions", "agence", "agences",
      "agency", "agencies", "tournee", "tournees", "manti9a", "mantiqa", "mante9a", "mintaqa", "ma9ata3a", "9ita3", "9ita3at", "المنطقة", "منطقة", "مناطق",
      "المناطق", "حي", "الحي", "احياء", "الاحياء", "قطاع", "القطاع", "قطاعات", "جماعة", "الجماعة", "جماعات", "مدينة", "المدينة", "مدن", "ناحية", "النواحي", "دوار", "الدوار", "مقاطعة", "المقاطعة",
      "وكالة", "الوكالة", "جولة",
    ),
    MeterField.METER_TYPE to listOf(
      "type", "types", "tipe", "tpye", "typ", "kind", "kinds", "category", "categories", "categorie", "categories", "calibre", "calibres", "caliber", "gamme", "model", "modele",
      "sinf", "sanf", "naw3", "naw3 dyal", "نوع", "النوع", "انواع", "الانواع", "أنواع", "صنف", "الصنف", "اصناف", "نوعية", "عيار", "العيار", "نوع العداد", "نوع الكونطور",
    ),
  )

  /** Words that carry no condition. Digits never appear here. */
  val STOP: List<String> = listOf(
    // Darija, Latin
    "li", "lli", "men", "mn", "lia", "liya", "liya", "lih", "lihom", "dyal", "dial", "diyal", "dyalo", "dyalha", "dyalhom", "dyalhoum", "dyali", "dyalna", "dyl", "howa",
    "hiya", "houa", "hia", "houma", "kayn", "kayna", "kaynin", "kaynine", "kayn chi", "kayn chi wa7ed", "wach", "wash", "wesh", "chi", "chwiya", "bzaf", "kamlin", "kolchi", "kolhom",
    "nchouf", "3la", "3lach", "hadchi", "had", "hadi", "hada", "hadok", "hadou", "daba", "mazal", "ghir", "ghi", "gha", "fin", "fin kayn", "fin kayna", "kif", "kifach", "kifash", "7ta",
    "ll", "ila", "ila kan", "walakin", "lakin", "dik", "dak", "dakchi", "3ad", "3aad", "ana", "nta", "nti", "nta", "lil", "lel",
    // Darija / MSA Arabic
    "ديالهم", "ديالو", "ديالها", "ديالي", "ديالنا", "ديالك", "د", "دْيال", "دياولهم", "ديالهوم", "كاين", "كاينة", "كاينين", "كاينا", "واش", "شي", "شوية", "بزاف", "كلهم", "كلها", "كولشي", "كولهم", "ديال",
    "هادشي", "هاد", "هادي", "هادا", "هادوك", "دابا", "مازال", "غير", "فين", "كيفاش", "ايلا", "لكن", "ذاك", "داك", "انا", "نتا", "نتي", "اللي", "الي", "التي", "الذي", "الذين", "اللواتي", "لي",
    "ذات", "ذو", "ذوي", "لدى", "ارقام", "رقم", "نمرة", "نمر", "الرقم", "الارقام", "الخاص", "الخاصة", "الخاصين", "الخاصة ب", "المتعلق", "المتعلقة", "تخص", "يخص", "خاص", "خاصة", "بيانات", "معلومات",
    "كل", "جميع", "كافة", "بعض", "يوجد", "توجد", "موجود", "موجودة", "موجودين", "موجودات", "هناك", "هنا", "الان", "حاليا", "لو سمحت", "من فضلك", "عفاك", "عافاك", "الله يخليك", "لا تنسى",
    "يرجى", "يرجي", "ارجو", "اود", "ابغي", "نبغي", "نبغيو", "كنبغي", "غادي", "غادين", "كاينة", "اللائحة", "لائحة", "قائمة", "لائحة ديال", "المسجلين", "المسجلة", "المسجل", "المسجلات", "المتواجدين",
    "الموجودين", "الموجودة", "المتوفرين", "المتوفرة", "المتوفر", "المدخلة", "المدخلين", "المدخل", "التابعين", "التابعة", "التابع", "الحاليين", "الحالية", "الحالي", "يملكون", "يملك", "تملك", "يمتلك", "يمتلكون",
    "حاملي", "يحملون", "يحمل", "تحمل", "يوجد لديهم", "اللي كاينين", "اللي كاين", "اللي كاينة",
    // French
    "numero", "numeros", "numro", "num", "nums", "no", "nr", "ref", "reference", "references", "est", "sont", "ont", "etre", "avoir", "tous", "tout", "toute", "toutes", "ce", "cet", "cette", "ces", "ceux",
    "celles", "celui", "dont", "qui", "que", "quoi", "ou", "ca", "cela", "ici", "la", "les", "des", "du", "au", "aux",
    "nos", "tres", "bien", "svp", "stp", "merci", "s il vous plait", "s il te plait", "veuillez", "veux", "voudrais", "souhaite", "aimerais", "besoin", "voir", "savoir", "connaitre", "appartient",
    "appartiennent", "appartenant", "correspond", "correspondant", "correspondent", "concernant", "concerne", "concernent", "relatif", "relatifs", "relative", "relatives", "pour", "sur", "entre nous",
    "enregistre", "enregistres", "enregistree", "enregistrees", "existant", "existants", "existante", "existantes", "existe", "existent", "present", "presents", "presente", "presentes", "actuel", "actuels",
    "actuelle", "actuelles", "il", "elle", "ils", "elles", "on", "nous", "vous", "je", "tu", "y a", "il y a", "faire", "fait", "d apres", "alors", "donc", "aussi", "egalement", "quand",
    "ainsi", "que", "qu", "quel", "quelle", "quels", "quelles", "lequel", "laquelle", "lesquels", "lesquelles",
    // English
    "this", "that", "these", "those", "which", "who", "whom", "whose", "what", "where", "when", "how", "do", "does", "did", "have", "has", "had", "be", "been", "being", "was", "were", "am",
    "there", "here", "their", "its", "his", "her", "our", "your", "my", "me", "us", "them", "they", "he", "she", "it", "we", "you", "please", "pls", "plz", "thanks", "thank", "kindly", "can",
    "could", "would", "should", "will", "shall", "may", "might", "must", "want", "wanna", "need", "like", "get", "give", "tell", "know", "see", "look", "about", "regarding", "related", "belonging",
    "belongs", "registered", "recorded", "existing", "exist", "exists", "currently", "current", "available", "any", "some", "every", "each", "also", "too", "then", "than", "into", "onto", "by",
    "number", "numbers", "no.", "nb.", "num.", "digits", "info", "information", "details", "detail", "data", "record", "records", "entry", "entries", "row", "rows", "item", "items", "result", "results",
    "number of", "unit", "units", "file", "files", "database", "table", "sheet",
  )

  /** Words for numbers used with "top"/"bottom" ("les dix plus grands", "أكبر عشرة"). */
  val NUMBER_WORDS: Map<String, Int> = mapOf(
    "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6, "seven" to 7, "eight" to 8, "nine" to 9, "ten" to 10, "twenty" to 20, "fifty" to 50, "hundred" to 100,
    "un" to 1, "deux" to 2, "trois" to 3, "quatre" to 4, "cinq" to 5, "six" to 6, "sept" to 7, "huit" to 8, "neuf" to 9, "dix" to 10, "vingt" to 20, "cinquante" to 50, "cent" to 100,
    "واحد" to 1, "اثنين" to 2, "اثنان" to 2, "ثلاثة" to 3, "ثلاث" to 3, "اربعة" to 4, "اربع" to 4, "خمسة" to 5, "خمس" to 5, "ستة" to 6, "ست" to 6, "سبعة" to 7, "سبع" to 7, "ثمانية" to 8,
    "ثمان" to 8, "تسعة" to 9, "تسع" to 9, "عشرة" to 10, "عشر" to 10, "عشرين" to 20, "خمسين" to 50, "مية" to 100, "مائة" to 100, "ميا" to 100,
    "wa7ed" to 1, "juj" to 2, "tlata" to 3, "tlat" to 3, "rb3a" to 4, "rb3" to 4, "khamsa" to 5, "kamsa" to 5, "sta" to 6, "seb3a" to 7, "tmenya" to 8, "tmanya" to 8, "tes3a" to 9, "3chra" to 10, "3achra" to 10,
    "3ashra" to 10, "3ichrin" to 20, "khamsin" to 50, "mya" to 100, "miya" to 100,
  )

  /**
   * Columns with no fixed field (consumption, index, amount, date, status...) are still found by everyday words: when a file's
   * column title contains a word of a group, every word of the group names that column in questions. Words are compared folded.
   */
  val CONCEPTS: List<List<String>> = listOf(
    listOf("consommation", "consomation", "consomation", "conso", "consumption", "consumptions", "consumed", "istihlak", "istihlaak", "ista3mal", "استهلاك", "الاستهلاك", "استهلاكات", "استهلاكهم", "استهلاكه", "الاستهلاكات"),
    listOf("index", "indexes", "indices", "indice", "new index", "nouvel index", "ancien index", "releve", "releves", "reading", "readings", "reading value", "قراءة", "القراءة", "قراءات", "القراءات", "indeks"),
    listOf("montant", "montants", "amount", "amounts", "facture", "factures", "invoice", "invoices", "bill", "bills", "mablagh", "mabla8", "مبلغ", "المبلغ", "مبالغ", "فاتورة", "الفاتورة", "فواتير", "الفواتير", "somme due"),
    listOf("date", "dates", "tarikh", "ta9rikh", "تاريخ", "التاريخ", "تواريخ", "jour", "day"),
    listOf("statut", "status", "etat", "state", "hala", "حالة", "الحالة", "وضعية", "الوضعية"),
    listOf("remarque", "remarques", "observation", "observations", "comment", "comments", "note", "notes", "mola7ada", "mola7ada", "ملاحظة", "الملاحظة", "ملاحظات", "الملاحظات", "commentaire", "commentaires"),
    listOf("خط العرض"),
    listOf("خط الطول"),
    listOf("anomalie", "anomalies", "anomaly", "defaut", "defauts", "defect", "fault", "faults", "panne", "pannes", "breakdown", "3o6l", "3a6al", "عطب", "العطب", "اعطاب", "الاعطاب", "خلل", "اعطال", "عطل", "تعطل"),
    listOf("fuite", "fuites", "leak", "leaks", "leakage", "ta9sir", "tasarrob", "tasrib", "تسرب", "التسرب", "تسربات", "التسربات", "سرب"),
    listOf("intervention", "interventions", "tadakhol", "تدخل", "التدخل", "تدخلات", "التدخلات"),
    listOf("inventaire", "inventory", "jard", "جرد", "الجرد", "inventaires"),
    listOf("remplacement", "remplacements", "replacement", "replace", "changement", "change", "tabdil", "tghyir", "تبديل", "التبديل", "استبدال", "الاستبدال", "تغيير", "التغيير", "تغيير العداد"),
    listOf("technicien", "techniciens", "technician", "technicians", "tech", "agent", "agents", "releveur", "releveurs", "reader", "readers", "تقني", "التقني", "تقنيين", "التقنيين", "عون", "الاعوان", "مستخدم"),
    listOf("diametre", "diameter", "dn", "caliber", "calibre", "9otr", "قطر", "القطر"),
    listOf("marque", "marques", "brand", "brands", "make", "fabricant", "manufacturer", "ماركة", "الماركة", "علامة", "العلامة", "صانع"),
    listOf("annee", "year", "sana", "سنة", "السنة", "عام", "العام", "annee de pose", "pose", "installation", "install", "تركيب", "التركيب"),
  )

  /** Question words that ask for a person: the customer column is then shown ("qui a ...", "chkoun li ...", "who has"). */
  val WHO_WORDS: Set<String> = setOf("chkoun", "chkon", "shkoun", "qui", "who", "whose", "شكون", "من هو", "من هم", "من هي", "اش من زبون").map { MeterText.key(it) }.toSet()
}
