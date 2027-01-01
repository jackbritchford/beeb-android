package org.beebplayer.android
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CancellationException

class CatalogueSearchTest {
 @Test fun tvKeyboardApostrophesMatchBothSpellingsAndOmittedPunctuation() {
  val index = CatalogueSearch.index(listOf(
   Programme("title", "Ardal O’Hanlon"),
   Programme("summary", "Behind the scenes", summary = "Ardal O'Hanlon visits"),
   Programme("other", "Other programme")
  ))
  for (query in listOf("Ardal O'Hanlon", "Ardal O’Hanlon", "Ardal OHanlon")) {
   assertEquals(listOf("title", "summary"), CatalogueSearch.search(index, query).map { it.id })
  }
  assertTrue(CatalogueSearch.search(index, "’").isEmpty())
 }
 @Test fun normalisedCatalogueRanksTitlesAndFindsDescriptions() {
  val items=listOf(Programme("a","Époque","", "French history"),Programme("b","Vigil"),Programme("c","Vigil: behind the scenes"),Programme("d","Drama",summary="A vigil at night"))
  val index=CatalogueSearch.index(items)
  assertEquals(listOf("b","c","d"),CatalogueSearch.search(index,"vIgIl").map {it.id})
  assertEquals("a",CatalogueSearch.search(index,"epoque history").single().id)
  assertTrue(CatalogueSearch.search(index,"   ").isEmpty())
 }
 @Test fun cancelledQueriesStopInsteadOfQueuingBehindTyping() {
  val index=CatalogueSearch.index((0..10000).map {Programme(it.toString(),"Programme $it")})
  try {Thread.currentThread().interrupt();assertTrue(runCatching {CatalogueSearch.search(index,"programme")}.exceptionOrNull() is CancellationException)} finally {Thread.interrupted()}
  assertEquals(10001,CatalogueSearch.search(index,"programme").size)
 }

 @Test fun orderAndFilterApplyAcrossAllMatchesWithoutChangingDefaultRanking() {
  val shows = listOf(
   Programme("1", "Zoo", summary = "Planet", uhd = true),
   Programme("2", "Planet"),
   Programme("3", "África", summary = "planet", uhd = true),
   Programme("4", "Planet Earth", uhd = true),
   Programme("5", "Ocean", uhd = true)
  )
  val index = CatalogueSearch.index(shows)
  fun ids(order: CatalogueSearch.Order, only4k: Boolean = false) =
   CatalogueSearch.search(index, "planet", order, only4k).map { it.id }
  assertEquals(listOf("3","2","4","1"), ids(CatalogueSearch.Order.TITLE_ASC))
  assertEquals(listOf("1","4","3"), ids(CatalogueSearch.Order.TITLE_DESC, true))
  assertEquals(listOf("4","3","1"), ids(CatalogueSearch.Order.BEST_MATCH, true))
  assertEquals(listOf("2","4","3","1"), CatalogueSearch.search(index, "planet").map { it.id })
  assertTrue(CatalogueSearch.search(index, " ", uhdOnly = true).isEmpty())
 }

 @Test fun filteringFindsUhdBeyondFirstPageOfResults() {
  val shows = (0..50).map { Programme("$it", "Programme $it", uhd = it == 49) }
  val index = CatalogueSearch.index(shows)
  assertEquals("49", CatalogueSearch.search(index, "p", uhdOnly = true).single().id)
  assertTrue(CatalogueSearch.search(index, "Programme 50", uhdOnly = true).isEmpty())
 }
}
