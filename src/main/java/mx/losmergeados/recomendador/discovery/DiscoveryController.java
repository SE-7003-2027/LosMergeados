package mx.losmergeados.recomendador.discovery;

import static mx.losmergeados.recomendador.discovery.DiscoveryModels.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/** API de exploración pública e historial privado de la cuenta autenticada. */
@RestController
@Tag(name = "Explorar", description = "Descubrimiento, ediciones, tiendas y recomendaciones por búsquedas")
public class DiscoveryController {
    private final DiscoveryService discovery;
    private final SearchHistoryService history;
    private final PersonalRecommendationService recommendations;
    private final StoreSearchService stores;

    public DiscoveryController(DiscoveryService discovery, SearchHistoryService history,
            PersonalRecommendationService recommendations, StoreSearchService stores) {
        this.discovery = discovery; this.history = history; this.recommendations = recommendations; this.stores = stores;
    }

    /** Busca resultados locales y externos con paginación; nunca registra un evento por leer la página. */
    @GetMapping("/api/explore")
    @Operation(summary = "Explora y busca obras locales y externas")
    public Page explore(@RequestParam(defaultValue = "") String q, @RequestParam(defaultValue = "ALL") String type,
            @RequestParam(defaultValue = "1") int page) { return discovery.explore(q, type, page); }

    /** Recupera metadatos de una obra ya descubierta para abrirla sin importación manual. */
    @GetMapping("/api/explore/works/{id}")
    public Work work(@PathVariable String id) { return discovery.work(id); }

    /** Obtiene una página de ediciones bibliográficas de la obra solicitada. */
    @GetMapping("/api/explore/works/{id}/editions")
    public Editions editions(@PathVariable String id, @RequestParam(defaultValue = "1") int page) { return discovery.editions(id, page); }

    /** Consulta cadenas comerciales por ISBN o título, sin aceptar URLs arbitrarias del cliente. */
    @GetMapping("/api/explore/works/{id}/offers")
    public StoreSearch offers(@PathVariable String id, @RequestParam(required = false) String isbn) { return stores.find(id, isbn); }

    /** Expone solo el historial de la sesión actual. */
    @GetMapping("/api/me/history")
    public History history(Authentication auth, @RequestParam(defaultValue = "1") int page) { return history.history(auth.getName(), page); }

    /** Registra una búsqueda enviada o la selección explícita de una obra. */
    @PostMapping("/api/me/history")
    public void event(Authentication auth, @RequestBody SearchEvent event) { history.record(auth.getName(), event); }

    /** Elimina todas las señales del perfil de la cuenta actual. */
    @DeleteMapping("/api/me/history")
    public void clear(Authentication auth) { history.clear(auth.getName()); }

    /** Preferencia de registro y uso del historial en recomendaciones. */
    public record Preference(boolean enabled) {}

    /** Activa o desactiva personalización sin cambiar el acceso público al catálogo. */
    @PutMapping("/api/me/history/preference")
    public void preference(Authentication auth, @RequestBody Preference preference) { history.preference(auth.getName(), preference.enabled()); }

    /** Para visitantes devuelve descubrimiento general sin crear un perfil persistente. */
    @GetMapping("/api/explore/recommendations")
    @Operation(summary = "Sugiere obras según búsquedas o devuelve exploración general")
    public Recommendations recommendations(Authentication auth) {
        return recommendations.recommend(auth == null || !auth.isAuthenticated() ? null : auth.getName());
    }

    /** Recomendaciones privadas accesibles mediante la ruta documentada de la cuenta. */
    @GetMapping("/api/me/recommendations")
    public Recommendations personal(Authentication auth) { return recommendations.recommend(auth.getName()); }
}
