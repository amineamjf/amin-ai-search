# Skills Pack format (schema 1)

A Skills Pack is **data, never code**: a JSON file (or a ZIP holding `skills.json`) that teaches the app your terminology.
Import it in Tools → Skills. Imported packs start **inactive**: run their tests, then activate.

Sections (all optional except the identity fields):

* `format` = `"amin-skills-pack"`, `schema` = `1`, `id` (letters/digits/`._-`), `name`, `version` (`1`, `1.2`, `1.2.3`), `author`, `description`.
* `synonyms`: `[{ "terms": ["imm","immeuble"], "note": "" }]` — words that mean the same in names/addresses. Terms with digits are refused.
* `fieldMappings`: `[{ "field": "meter", "headers": ["N° CPT"], "questionWords": ["cpt"] }]` — extra column headers recognised at import
  (only files imported afterwards) and everyday question words. Fields: meter, contract, customer, phone, id_number, address, region, meter_type, latitude, longitude.
* `searchRules`: `[{ "id", "anyWords": ["mono"], "field" or "column", "op": "contains", "value": "monophas" }]`.
  Numeric identifier fields (meter, contract, phone, id_number, latitude, longitude) accept only `equals`-style rules.
* `examples`: `[{ "question": "...", "expect": { "intent", "groupBy", "show": [], "conditions": [{ "field", "op", "valueContains" }] } }]` — the pack's own tests.

Safety: numbers are never approximated or widened by a pack; a bad pack is rejected with the list of problems and nothing is changed.
Replacing a pack keeps the previous text in a history table; deleting keeps a history copy too. Skill tables are part of the whole-database backup.

## Alternative spellings in a rule value

For a rule with `"op": "contains"` on a text field (not meter, contract, phone, id_number, latitude, longitude), `value` may list several
spellings separated by `|`: `"value": "mono|monophase|single"` matches a record that contains any of them. The app's built-in
knowledge (`BuiltinKnowledge.kt`) uses this for meter types.
