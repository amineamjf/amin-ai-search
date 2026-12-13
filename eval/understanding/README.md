# Independent understanding benchmark

`questions80.json` holds 80 questions (Darija in Arabic and Latin script, Modern Standard Arabic, French, English, mixed and
composite requests, with typos). They were written by a separate agent that was given **only a description of the app's
fields and intents and never saw the source code**, so they measure what a technician would really type, not what the parser
was built to read.

Each item has `expect`: the intent, the fields to show, the grouping field and the conditions (field, operator, value) the
question must be understood as. `consumption` stands for the numeric consumption column; `any` means the person did not say
which column.

Run: `./gradlew :core:jvmTest --tests '*UnderstandingEvalTest*'`. The test prints the report and CI keeps it. A question
counts as understood only when intent, shown fields, grouping and every condition are right and no extra condition was invented.
Two header sets are used (French and Arabic) so each question is judged twice.

Results of each stage are saved in `results/`. Do not edit the questions to make a stage pass.

## Independence note (2026-12-13, stage 6)
While checking the saved results before stage 6, the first lines of `results/after-heldout60.txt` were displayed by accident: held-out
questions #1–#3 and how they had been parsed. They were not used to tune the vocabulary or to decide anything; the stage 6 rules come
only from the failures of `questions80.json`. The other held-out questions were not read; only totals and pass/fail marks by id are
compared. Questions #1–#3 can no longer be called unseen, so read the held-out figure with that in mind. `heldout60.json` is unchanged.
