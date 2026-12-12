package ma.amin.aisearch.core.data

/**
 * The ready-made message a person pastes into ChatGPT or Claude so that it writes a skills pack for them: the exact format
 * this app reads, its limits, and the column names of the person's files. Column names only: never a record.
 */
object SkillPrompt {
  /** The example shown inside the prompt. It must always be a pack this app accepts (see the tests). */
  val EXAMPLE: String = """
    {
      "format": "amin-skills-pack",
      "schema": 1,
      "id": "meter-knowledge",
      "name": "Meter knowledge",
      "version": "1.0",
      "description": "Field terms for meter work",
      "synonyms": [ { "terms": ["immeuble", "imm", "عمارة"] } ],
      "fieldMappings": [
        { "field": "meter", "headers": ["N° CPT"], "questionWords": ["cpt", "كونطور"], "meaning": "Number printed on the meter" }
      ],
      "glossary": [
        { "term": "disjoncteur", "definition": "Switch that cuts the supply on overload.", "equivalents": ["ديجونكتور", "قاطع التيار", "breaker"] }
      ],
      "intentWords": [ { "intent": "COUNT", "words": ["قداش"] } ],
      "searchRules": [
        { "id": "single-phase", "anyWords": ["mono", "أحادي الطور"], "field": "meter_type", "op": "contains", "value": "mono" }
      ],
      "examples": [
        { "question": "قداش من cpt", "expect": { "intent": "COUNT" } },
        { "question": "mono", "expect": { "conditions": [ { "field": "meter_type", "op": "contains", "valueContains": "mono" } ] } }
      ]
    }
  """.trimIndent()

  private const val MAX_COLUMNS = 200

  fun build(columnNames: List<String>): String = buildString {
    appendLine("You are preparing a knowledge package (\"skills pack\") for Amin AI Search, an offline Android app that searches")
    appendLine("electricity and water meter databases. The app understands questions in Arabic, Moroccan Darija, French and English.")
    appendLine("You do not get the database. Never invent or include customer data: no names, addresses, meter, contract or phone numbers.")
    appendLine()
    appendLine("First ask me, in my language, what knowledge I want to teach (terms, abbreviations, meter conditions, how I phrase")
    appendLine("questions), unless I already wrote it under MY KNOWLEDGE below. Then answer with ONE JSON object and nothing else.")
    appendLine()
    appendLine("RULES")
    appendLine("- \"format\" is \"amin-skills-pack\", \"schema\" is 1. \"id\": letters, digits, . _ - only. \"version\": like 1.0 (raise it on every update, keep the same id).")
    appendLine("- Field keys you may use: ${MeterField.entries.joinToString(", ") { it.key }}.")
    appendLine("- synonyms: two or more words meaning the same; no digits.")
    appendLine("- fieldMappings: headers = other column titles for the field; questionWords = everyday words for it; meaning = plain explanation.")
    appendLine("- glossary: term, definition, equivalents (other languages, abbreviations).")
    appendLine("- intentWords: intent is COUNT, GROUP_COUNT or DUPLICATES.")
    appendLine("- searchRules: when one of anyWords is asked, filter field (or \"column\": exact header) with op: equals, not_equals, contains,")
    appendLine("  not_contains, starts_with, ends_with, greater, greater_or_equal, less, less_or_equal, empty, not_empty.")
    appendLine("  On meter, contract, phone, id_number, latitude, longitude only exact comparisons are allowed (never contains/starts/ends).")
    appendLine("  Use a rule only for a condition you are sure the column really records; if unsure, ask me which column and which value.")
    appendLine("- examples: realistic questions with what they must mean (intent, groupBy, show, conditions). They are the app's tests,")
    appendLine("  so write at least one for every rule, question word and intent word, in Arabic, Darija, French and English when relevant.")
    appendLine()
    if (columnNames.isNotEmpty()) {
      appendLine("THE COLUMN TITLES IN MY FILES (titles only):")
      for (c in columnNames.take(MAX_COLUMNS)) appendLine("- $c")
      appendLine()
    }
    appendLine("EXAMPLE OF A VALID PACK")
    appendLine(EXAMPLE)
    appendLine()
    appendLine("MY KNOWLEDGE:")
  }
}
