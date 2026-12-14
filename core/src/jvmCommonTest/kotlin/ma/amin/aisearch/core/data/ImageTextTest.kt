package ma.amin.aisearch.core.data

import org.junit.Assert.assertEquals
import org.junit.Test

class ImageTextTest {
  @Test fun keepsMeterAndContractNumbersInOrderOnce() {
    val lines = listOf("Contrat : 0001001", "Compteur 4S2A181458802", "Date 12-03-2026", "Montant 1 250,00", "Contrat 0001001")
    assertEquals(listOf("0001001", "4S2A181458802"), ImageText.candidates(lines))
  }

  @Test fun repairsLookalikesOnlyInMostlyNumericTokens() {
    assertEquals(listOf("0012345"), ImageText.candidates(listOf("N° O0l2345")))
    assertEquals(listOf("4S2A181458802"), ImageText.candidates(listOf("4S2A181458802")))
  }

  @Test fun ignoresShortWordsDatesAndAmounts() {
    assertEquals(emptyList<String>(), ImageText.candidates(listOf("Facture", "2026", "15.03.2026", "1234,50", "Total 99")))
  }

  @Test fun tableHasAHeaderAndOneRowPerNumber() {
    val t = ImageText.asTable(listOf("0001001", "0001002"))
    assertEquals(3, t.size)
    assertEquals("0001002", t[2][0])
  }
}
