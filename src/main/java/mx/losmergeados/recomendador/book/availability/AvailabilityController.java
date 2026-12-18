package mx.losmergeados.recomendador.book.availability;

import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import io.swagger.v3.oas.annotations.Operation;
import mx.losmergeados.recomendador.book.BookCatalog;
import mx.losmergeados.recomendador.book.availability.AvailabilityResponse.Status;

/** Expone las observaciones de ofertas físicas en México para la ficha. */
@RestController
@RequestMapping("/api/books/{id}/availability")
public class AvailabilityController {

    private final BookCatalog catalog;
    private final CuratedOfferRepository offers;

    /**
     * Crea el controlador de disponibilidad.
     *
     * @param catalog catálogo de obras que pueden tener ofertas asociadas
     * @param offers repositorio de observaciones verificadas
     */
    public AvailabilityController(BookCatalog catalog, CuratedOfferRepository offers) {
        this.catalog = catalog;
        this.offers = offers;
    }

    /**
     * Busca evidencia de ofertas para la obra indicada.
     *
     * @param id identificador interno de la obra
     * @return observaciones verificadas o el estado {@link Status#NO_INFORMATION}
     * @throws ResponseStatusException si la obra no existe o falla el acceso a los datos
     */
    @GetMapping
    @Operation(summary = "Consulta ofertas físicas observadas en México")
    public AvailabilityResponse get(@PathVariable long id) {
        try {
            if (catalog.findById(id).isEmpty()) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Obra no encontrada");
            }

            var observations = offers.findByBookId(id);
            var status = observations.isEmpty() ? Status.NO_INFORMATION : Status.OFFER_OBSERVED;
            return new AvailabilityResponse(status, observations);
        } catch (DataAccessException exception) {
            throw new ResponseStatusException(
                HttpStatus.SERVICE_UNAVAILABLE, "No se pudo consultar la disponibilidad", exception);
        }
    }
}
