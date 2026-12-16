package ma.amin.aisearch.core.data

import org.junit.Assert.assertEquals
import org.junit.Test

class TypedNumbersTest {
  @Test fun numbersWrittenInTheRequestAreFound() {
    assertEquals(listOf("4S2A181458802", "1255067", "5031204"), TypedNumbers.extract("اعطيني ملف اكسل للعدادات 4S2A181458802 و 1255067، 5031204"))
  }
  @Test fun aCodeLikeATourOrAShortNumberIsNotANumberToLookUp() {
    assertEquals(emptyList<String>(), TypedNumbers.extract("ملف اكسل tournée 4yk0fp28 DN 15"))
  }
  @Test fun arabicDigitsAreTheSameNumbers() {
    assertEquals(listOf("1255067"), TypedNumbers.extract("ملف للعداد ١٢٥٥٠٦٧"))
  }
}
