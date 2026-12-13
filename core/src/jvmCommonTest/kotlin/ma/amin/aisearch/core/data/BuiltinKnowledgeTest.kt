package ma.amin.aisearch.core.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The knowledge that ships with the app must be a valid pack, pass its own examples and never make numbers approximate. */
class BuiltinKnowledgeTest {
  @After fun reset() {
    MeterField.extraHeaders = emptyMap()
  }

  @Test fun packIsValidAndRoundTrips() {
    val pack = BuiltinKnowledge.pack
    assertEquals(pack, SkillPackCodec.parse(SkillPackCodec.toJson(pack)))
    assertTrue("long numbers in the built-in pack: ${pack.suspiciousNumbers()}", pack.suspiciousNumbers().isEmpty())
    assertTrue(pack.glossary.size >= 30 && pack.synonyms.size >= 50 && pack.examples.size >= 60)
  }

  @Test fun ownExamplesPass() {
    MeterField.extraHeaders = BuiltinKnowledge.headerAliases(null)
    for (schema in listOf(UnderstandingEval.FRENCH, UnderstandingEval.ARABIC)) {
      val failed = SkillTests.run(BuiltinKnowledge.pack, UnderstandingEval.columns(schema)).filter { !it.passed }
      assertTrue("${schema.name}: " + failed.joinToString { "${it.example.question} ${it.problems}" }, failed.isEmpty())
    }
  }

  @Test fun numbersAreNeverWidenedOrReplaced() {
    val cols = UnderstandingEval.columns(UnderstandingEval.FRENCH)
    val q = BuiltinKnowledge.skillSet(null).parse("compteur 000201", cols)
    val c = q.conditions.single()
    assertEquals(CondOp.EQUALS, c.op)
    assertEquals("000201", c.value)
    assertTrue(c.values.isEmpty())
  }

  @Test fun glossaryAnswersDefinitions() {
    val d = BuiltinKnowledge.skillSet(null).define("c'est quoi un doublon")
    assertTrue(d != null && d.entry.term == "doublon")
  }
}
