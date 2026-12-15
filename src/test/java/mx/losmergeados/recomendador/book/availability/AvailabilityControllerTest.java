package mx.losmergeados.recomendador.book.availability;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:physical_offers;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
    "spring.flyway.enabled=true",
    "spring.jpa.hibernate.ddl-auto=validate"
})
@AutoConfigureMockMvc
@Transactional
class AvailabilityControllerTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcClient jdbc;

    @SpyBean
    private CuratedOfferRepository offers;

    @Test
    void returnsEditionAndEvidenceForTheLinkedWork() throws Exception {
        addManga(101, "One Piece 3 en 1 n.º 1");
        addManga(102, "One Piece n.º 1");
        jdbc.sql("""
            INSERT INTO physical_offer_observations
                (book_id, edition, edition_identifier, source, offer_url, observed_on)
            VALUES
                (101, 'One Piece 3 en 1 n.º 1', 'SKU QOPIE001', 'Tienda de prueba',
                 'https://example.com/one-piece-3-en-1-n1', DATE '2026-12-15')
            """).update();

        mvc.perform(get("/api/books/101/availability"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("OFFER_OBSERVED"))
            .andExpect(jsonPath("$.offers.length()").value(1))
            .andExpect(jsonPath("$.offers[0].edition").value("One Piece 3 en 1 n.º 1"))
            .andExpect(jsonPath("$.offers[0].editionIdentifier").value("SKU QOPIE001"))
            .andExpect(jsonPath("$.offers[0].source").value("Tienda de prueba"))
            .andExpect(jsonPath("$.offers[0].url").value("https://example.com/one-piece-3-en-1-n1"))
            .andExpect(jsonPath("$.offers[0].observedOn").value("2026-12-15"));

        mvc.perform(get("/api/books/102/availability"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("NO_INFORMATION"))
            .andExpect(jsonPath("$.offers").isEmpty());
    }

    @Test
    void returnsNotFoundForUnknownWork() throws Exception {
        mvc.perform(get("/api/books/999/availability"))
            .andExpect(status().isNotFound());
    }

    @Test
    void offersFailureDoesNotPreventDetailOrRecommendations() throws Exception {
        addManga(103, "One Piece n.º 2");
        addManga(104, "One Piece n.º 3");
        doThrow(new DataAccessResourceFailureException("Fuente no disponible"))
            .when(offers).findByBookId(103);

        mvc.perform(get("/api/books/103/availability"))
            .andExpect(status().isServiceUnavailable());
        mvc.perform(get("/api/books/103"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.title").value("One Piece n.º 2"));
        mvc.perform(get("/api/books/103/recommendations"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].id").value(104));
    }

    private void addManga(long id, String title) {
        jdbc.sql("""
            INSERT INTO books (id, title, author, genre, format, status)
            VALUES (:id, :title, 'Eiichiro Oda', 'Aventura', 'MANGA', 'ONGOING')
            """)
            .param("id", id)
            .param("title", title)
            .update();
    }
}
