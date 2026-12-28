package mx.losmergeados.recomendador.discovery;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.util.List;
import java.time.Instant;
import java.sql.Timestamp;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.http.MediaType;
import org.springframework.transaction.annotation.Transactional;
import com.fasterxml.jackson.databind.ObjectMapper;
import static mx.losmergeados.recomendador.discovery.DiscoveryModels.*;

/**
 * Recorre API, migraciones y separación entre cuentas con respuestas externas deterministas.
 *
 * StoreSearchService consulta cada tienda en otro hilo. La transacción de la prueba no se confirma,
 * así que esos hilos no verían la obra descubierta con READ_COMMITTED; en producción la búsqueda
 * y la consulta de tiendas son peticiones separadas y la obra ya está confirmada.
 */
@SpringBootTest(properties={
    "spring.datasource.url=jdbc:h2:mem:explore_flow;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
    "spring.datasource.hikari.transaction-isolation=TRANSACTION_READ_UNCOMMITTED",
    "spring.flyway.enabled=true", "spring.jpa.hibernate.ddl-auto=validate"
})
@AutoConfigureMockMvc
@Transactional
class DiscoveryFlowTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired DiscoveryStore store;
    @Autowired DiscoveryService discovery;
    @Autowired ObjectMapper mapper;
    @MockBean SourceHttp http;

    @BeforeEach void prepare() {
        jdbc.update("INSERT INTO users(username,email,password_hash) VALUES ('ana','ana@example.test','hash'),('beto','beto@example.test','hash')");
        when(http.get(anyString())).thenReturn("""
          {"numFound":25,"docs":[{"key":"/works/OL1W","title":"El Principito","author_name":["Antoine de Saint-Exupéry"],"subject":["Fantasía"]},
          {"key":"/works/OL2W","title":"Vuelo nocturno","author_name":["Antoine de Saint-Exupéry"],"subject":["Aventura"]}]}
          """);
    }

    @Test void externalSearchPersistsWithoutManualImportAndReusesCache() throws Exception {
        mvc.perform(get("/api/explore").param("q","principito"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].id").value("OL1W"))
            .andExpect(jsonPath("$.hasMore").value(true)).andExpect(jsonPath("$.cached").value(false));
        mvc.perform(get("/api/explore/works/OL1W")).andExpect(status().isOk()).andExpect(jsonPath("$.title").value("El Principito"));
        mvc.perform(get("/api/explore").param("q","principito")).andExpect(jsonPath("$.cached").value(true));
        verify(http,times(1)).get(anyString());
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM books",Integer.class));
    }

    @Test void historyIsPrivateIdempotentAndCanBeDisabledOrDeleted() throws Exception {
        String event="{\"eventKey\":\"unique-event-1\",\"query\":\"Principito\"}";
        mvc.perform(post("/api/me/history").with(user("ana")).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(event)).andExpect(status().isOk());
        mvc.perform(post("/api/me/history").with(user("ana")).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(event)).andExpect(status().isOk());
        mvc.perform(get("/api/me/history").with(user("ana"))).andExpect(jsonPath("$.items.length()").value(1));
        mvc.perform(get("/api/me/history").with(user("beto")).param("username","ana")).andExpect(jsonPath("$.items").isEmpty());
        mvc.perform(get("/api/me/history")).andExpect(status().isUnauthorized());
        mvc.perform(delete("/api/me/history").with(user("beto")).with(csrf())).andExpect(status().isOk());
        mvc.perform(get("/api/me/history").with(user("ana"))).andExpect(jsonPath("$.items.length()").value(1));
        mvc.perform(put("/api/me/history/preference").with(user("ana")).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":false}")).andExpect(status().isOk());
        mvc.perform(post("/api/me/history").with(user("ana")).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(event.replace("event-1","event-2"))).andExpect(status().isOk());
        mvc.perform(get("/api/me/recommendations").with(user("ana"))).andExpect(jsonPath("$.mode").value("GENERAL"));
        mvc.perform(delete("/api/me/history").with(user("ana")).with(csrf())).andExpect(status().isOk());
        mvc.perform(get("/api/me/history").with(user("ana"))).andExpect(jsonPath("$.items").isEmpty());
    }

    @Test void writesRequireCsrfAndSelectionMustExist() throws Exception {
        mvc.perform(post("/api/me/history").with(user("ana")).contentType(MediaType.APPLICATION_JSON).content("{}"))
            .andExpect(status().isForbidden());
        mvc.perform(post("/api/me/history").with(user("ana")).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content("{\"eventKey\":\"selection-123\",\"query\":\"principito\",\"workId\":\"OL999W\"}"))
            .andExpect(status().isNotFound());
    }

    @Test void editionsKeepTheirOwnIsbnAndUnknownFormat() throws Exception {
        discovery.explore("principito","ALL",1);
        when(http.get(contains("editions.json"))).thenReturn("""
          {"size":21,"entries":[{"key":"/books/OL10M","title":"El Principito","isbn_10":["0156012197"],"languages":[{"key":"/languages/spa"}]},
          {"key":"/books/OL11M","title":"Otra edición","isbn_13":["9786073857444"],"physical_format":"Hardcover"}]}
          """);
        mvc.perform(get("/api/explore/works/OL1W/editions"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].isbns[0]").value("9780156012195"))
            .andExpect(jsonPath("$.items[0].format").value("Formato por confirmar"))
            .andExpect(jsonPath("$.items[1].isbns[0]").value("9786073857444"))
            .andExpect(jsonPath("$.hasMore").value(true));
    }

    @Test void outageReturnsStaleDateAndDoesNotMeanSoldOut() throws Exception {
        store.put("search:principito:1","{\"docs\":[]}",Instant.parse("2020-01-01T00:00:00Z"));
        when(http.get(anyString())).thenThrow(new SourceHttp.SourceUnavailable("offline",null));
        mvc.perform(get("/api/explore").param("q","principito"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.partial").value(true))
            .andExpect(jsonPath("$.cached").value(true)).andExpect(jsonPath("$.observedAt").value("2020-01-01T00:00:00Z"));
    }

    @Test void openingAWorkProducesRelevantNewSuggestions() throws Exception {
        discovery.explore("principito","ALL",1);
        mvc.perform(post("/api/me/history").with(user("ana")).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content("{\"eventKey\":\"selection-123\",\"query\":\"principito\",\"workId\":\"OL1W\"}"))
            .andExpect(status().isOk());
        mvc.perform(get("/api/me/recommendations").with(user("ana")))
            .andExpect(jsonPath("$.mode").value("PERSONAL"))
            .andExpect(jsonPath("$.items[0].work.id").value("OL2W"))
            .andExpect(jsonPath("$.items[0].reasons[0]").value("Por tus lecturas de Antoine de Saint-Exupéry"));
        mvc.perform(get("/api/me/recommendations").with(user("beto"))).andExpect(jsonPath("$.mode").value("GENERAL"));
    }

    @Test void shopQueriesOriginalProductAndKeepsBranchStatesSeparate() throws Exception {
        discovery.explore("principito","ALL",1);
        when(http.get(contains("listaLibros.php"))).thenReturn("<dd class='title'><a href='/libro/principito_123'>El Principito</a></dd>");
        when(http.get(endsWith("/libro/principito_123"))).thenReturn("""
          <script type="application/ld+json">{"@type":"Book","name":"El Principito","isbn":"9780156012195","offers":{"availability":"https://schema.org/InStock"}}</script>
          <div class="centros"><ul><li>Condesa<span class="disponibilidad red"></span></li><li>Roma<span class="disponibilidad green"></span></li></ul></div>
          """);
        mvc.perform(get("/api/explore/works/OL1W/offers").param("isbn","0156012197"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.stores[0].source").value("El Péndulo"))
            .andExpect(jsonPath("$.stores[0].items[0].match").value("ISBN_CONFIRMED"))
            .andExpect(jsonPath("$.stores[0].items[0].status").value("ONLINE_IN_STOCK"))
            .andExpect(jsonPath("$.stores[0].items[0].branches[0].status").value("OUT_OF_STOCK"))
            .andExpect(jsonPath("$.stores[0].items[0].branches[1].status").value("IN_STOCK"));
        when(http.get(anyString())).thenThrow(new SourceHttp.SourceUnavailable("offline",null));
        mvc.perform(get("/api/explore/works/OL1W/offers").param("isbn","9786073857444"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.stores[0].status").value("SOURCE_UNAVAILABLE"));
    }

    @Test void offersRejectInvalidIsbnAndUnknownWorkBeforeQueryingStores() throws Exception {
        mvc.perform(get("/api/explore/works/OL1W/offers").param("isbn","9780156012196"))
            .andExpect(status().isBadRequest()).andExpect(status().reason("El ISBN no tiene un dígito de control válido"));
        mvc.perform(get("/api/explore/works/OL999W/offers").param("isbn","9780156012195")).andExpect(status().isNotFound());
        verify(http,never()).get(anyString());
    }

    @Test void retentionRemovesOldSearchesAndRejectsInvalidInputs() throws Exception {
        jdbc.update("INSERT INTO search_history(username,event_key,query_text,created_at) VALUES ('ana','old-event','old',?)",Timestamp.from(Instant.parse("2020-01-01T00:00:00Z")));
        mvc.perform(get("/api/me/history").with(user("ana"))).andExpect(jsonPath("$.items").isEmpty());
        mvc.perform(get("/api/explore").param("page","0")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/explore").param("q","a".repeat(201))).andExpect(status().isBadRequest());
        mvc.perform(get("/api/explore/works/https:evil/editions")).andExpect(status().is4xxClientError());
    }
}
