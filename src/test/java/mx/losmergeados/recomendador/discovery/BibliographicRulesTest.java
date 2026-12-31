package mx.losmergeados.recomendador.discovery;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static mx.losmergeados.recomendador.discovery.DiscoveryModels.*;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import com.fasterxml.jackson.databind.ObjectMapper;

class BibliographicRulesTest {
    @Test void liverpoolSkipsFigureAndContinuesToTheBook() {
        var http = mock(SourceHttp.class);
        var discovery = mock(DiscoveryService.class);
        var store = mock(DiscoveryStore.class);
        when(discovery.work("OL1W")).thenReturn(new Work("OL1W", "Naruto 01", List.of(), List.of(), "MANGA", null, null, "test"));
        when(http.get(anyString())).thenAnswer(call -> {
            String url = call.getArgument(0);
            if (url.contains("/tienda?s=")) return """
                <a href="/tienda/pdp/figura-naruto/1">Figura Naruto</a>
                <a href="/tienda/pdp/manga-naruto/2">Manga Naruto 01</a>
                """;
            if (url.endsWith("/1")) return """
                <script type="application/ld+json">{"@type":"Product","name":"Figura de acción Naruto 01","isbn":"9788416401932"}</script>
                """;
            if (url.endsWith("/2")) return """
                <script type="application/ld+json">{"@type":"Book","name":"Manga Naruto 01","isbn":"9788416401932"}</script>
                """;
            throw new AssertionError(url);
        });
        var result = new LiverpoolClient(http, store, new ObjectMapper().findAndRegisterModules(), discovery).find("OL1W", "9788416401932");
        assertEquals(1, result.items().size(), () -> result + " calls=" + mockingDetails(http).getInvocations());
        assertEquals("Manga Naruto 01", result.items().getFirst().title());
        assertEquals("ISBN_CONFIRMED", result.items().getFirst().match());
    }
    @Test void liverpoolRequiresLiteraryEvidenceEvenWhenTheNameMatches() {
        assertFalse(LiverpoolClient.isLiteraryCandidate(product("Figura de acción Naruto", "9788416401932"), "Naruto"));
        assertFalse(LiverpoolClient.isLiteraryCandidate(product("Naruto figura de acción", ""), "Naruto"));
        assertFalse(LiverpoolClient.isLiteraryCandidate(product("Conjunto pijama Mafalda para mujer", ""), "Mafalda"));
        assertFalse(LiverpoolClient.isLiteraryCandidate(product("Mafalda", ""), "Mafalda"));
        assertTrue(LiverpoolClient.isLiteraryCandidate(product("Libro Mafalda", ""), "Mafalda"));
        assertTrue(LiverpoolClient.isLiteraryCandidate(product("Naruto 01", "9788416401932"), "Naruto 01"));
    }
    private Offer product(String title, String isbn) {
        return new Offer(title, isbn, "EDITION_UNCONFIRMED", "Formato por confirmar", "UNCONFIRMED", "", "", "", List.of());
    }
    @Test void titleFallbackRejectsUnrelatedMerchandise() {
        assertFalse(HtmlStoreClient.plausibleTitle("Mafalda", "Conjunto pijama Mafalda para mujer"));
        assertTrue(HtmlStoreClient.plausibleTitle("El Principito", "Principito, El"));
        assertTrue(HtmlStoreClient.plausibleTitle("Mafalda", "Libro Mafalda, edición especial"));
        assertFalse(HtmlStoreClient.plausibleTitle("Naruto 01", "Naruto 02"));
    }
    @Test void validatesControlDigitsAndEquivalence() {
        assertEquals("9780156012195",Isbn.canonical("0-15-601219-7"));
        assertEquals("9786073857444",Isbn.canonical("978-607-38-5744-4"));
        assertEquals("",Isbn.canonical("9780156012196"));
        assertEquals("",Isbn.canonical("978-607-38-5744-5"));
        assertEquals("",Isbn.canonical("QMOPI002"));
    }
    @Test void aBuyButtonAndOtherProductStocksAreNotEvidence() {
        var offer=PenduloClient.parse("<h1>Libro</h1><button>Comprar</button><aside><span class='disponibilidad green'>En stock</span></aside>","https://pendulo.com/libro/test_1","",new ObjectMapper());
        assertEquals("UNCONFIRMED",offer.status());
        assertEquals("EDITION_UNCONFIRMED",offer.match());
    }
    @Test void commentsDoNotFlipBranchStockAndOtherIsbnIsNotConfirmed() {
        var offer=PenduloClient.parse("""
          <script type="application/ld+json">{"@type":"Book","name":"Libro","isbn":"9786073857444","offers":{"availability":"http://schema.org/PreOrder"}}</script>
          <div class="centros"><li>Polanco<span class="disponibilidad red"></span><!-- <span class="disponibilidad green">En stock</span> --></li></div>
          ""","https://pendulo.com/libro/test_1","9780156012195",new ObjectMapper());
        assertEquals("OTHER_EDITION",offer.match());assertEquals("PREORDER",offer.status());
        assertEquals("OUT_OF_STOCK",offer.branches().getFirst().status());
    }
    @Test void repeatedQueriesHaveCappedInfluenceAndProfilesDiffer() {
        var now=Instant.parse("2026-12-16T00:00:00Z");
        Work a=work("a","Tolkien","Fantasy"),b=work("b","Quino","Comics"),c=work("c","Tolkien","Fantasy");
        var profileA=List.of(new HistoryItem("hobbit","a",now));
        var profileB=List.of(new HistoryItem("mafalda","b",now));
        var candidates=List.of(c,work("d","Quino","Comics"));
        var rankedA=PersonalRecommendationService.rank(profileA,Map.of("a",a),candidates,now);
        var repeated=PersonalRecommendationService.rank(Collections.nCopies(50,profileA.getFirst()),Map.of("a",a),candidates,now);
        assertEquals("c",rankedA.getFirst().work().id());
        assertEquals(rankedA.getFirst().score(),repeated.getFirst().score());
        assertEquals("d",PersonalRecommendationService.rank(profileB,Map.of("b",b),candidates,now).getFirst().work().id());
    }
    @Test void searchIgnoresFeaturedBooksAndRanksMatchingTitlesFirst() {
        String html="""
          <aside><a href="/libro/destacado_1">Cuerpos celestiales</a></aside>
          <dd class="title"><a href="/libro/cozy_2">Cozy Classics El principito</a></dd>
          <dd class="title"><a href="/libro/otro_3">Libro sin relación</a></dd>
          <dd class="title"><a href="/libro/principito_4">Principito, El</a></dd>
          <dd class="title"><a href="https://example.test/libro/trampa">El Principito</a></dd>
          """;
        assertEquals(List.of("https://pendulo.com/libro/principito_4","https://pendulo.com/libro/cozy_2"),
                PenduloClient.linksFromSearch(html,"https://pendulo.com","El Principito"));
    }
    private Work work(String id,String author,String topic){return new Work(id,id,List.of(author),List.of(topic),"BOOK",null,null,"test");}
}
