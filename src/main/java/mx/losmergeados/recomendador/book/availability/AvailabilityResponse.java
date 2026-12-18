package mx.losmergeados.recomendador.book.availability;

import java.time.LocalDate;
import java.util.List;

/**
 * Resultado de la consulta de ofertas físicas en México para una obra.
 *
 * @param status indica si se registró al menos una oferta
 * @param offers observaciones ordenadas de la más reciente a la más antigua
 */
public record AvailabilityResponse(Status status, List<Offer> offers) {

    /** Estados que puede devolver una consulta exitosa. */
    public enum Status {
        /** Hay una oferta registrada para una edición física. */
        OFFER_OBSERVED,
        /** Falta una observación confiable de una oferta. */
        NO_INFORMATION
    }

    /**
     * Observación de una oferta para una edición o tomo concreto.
     *
     * @param edition descripción de la edición que permite distinguirla en la ficha
     * @param editionIdentifier ISBN de la edición o SKU específico de la fuente
     * @param source comercio mexicano que publicó la oferta
     * @param url enlace directo a la ficha del comercio
     * @param observedOn fecha local en México en que se comprobó la oferta
     */
    public record Offer(
            String edition,
            String editionIdentifier,
            String source,
            String url,
            LocalDate observedOn
    ) {}
}
