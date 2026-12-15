package mx.losmergeados.recomendador.book.availability;

import java.time.LocalDate;
import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import mx.losmergeados.recomendador.book.availability.AvailabilityResponse.Offer;

/**
 * Lee ofertas verificadas manualmente y asociadas a obras del catálogo.
 *
 * <p>Cada registro conserva el identificador de edición y la fecha de la
 * observación original. La consulta de la ficha no contacta al comercio.
 */
@Repository
public class CuratedOfferRepository {

    private final JdbcClient jdbc;

    /**
     * Crea el repositorio de observaciones verificadas.
     *
     * @param jdbc cliente conectado a la base del catálogo
     */
    public CuratedOfferRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Recupera las observaciones asociadas explícitamente a una obra.
     *
     * @param bookId identificador interno de la obra
     * @return observaciones registradas, o una lista vacía si no hay evidencia
     */
    public List<Offer> findByBookId(long bookId) {
        return jdbc.sql("""
                SELECT edition, edition_identifier, source, offer_url, observed_on
                FROM physical_offer_observations
                WHERE book_id = :bookId
                ORDER BY observed_on DESC, id
                """)
            .param("bookId", bookId)
            .query((row, index) -> new Offer(
                row.getString("edition"),
                row.getString("edition_identifier"),
                row.getString("source"),
                row.getString("offer_url"),
                row.getObject("observed_on", LocalDate.class)
            ))
            .list();
    }
}
