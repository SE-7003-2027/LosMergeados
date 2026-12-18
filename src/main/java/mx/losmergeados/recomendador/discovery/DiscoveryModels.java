package mx.losmergeados.recomendador.discovery;

import java.time.Instant;
import java.util.List;

/** Contratos de descubrimiento; una obra y una edición tienen identidades distintas. */
public final class DiscoveryModels {
    private DiscoveryModels() {}

    /** Obra bibliográfica. El tipo es UNKNOWN si no hay evidencia para clasificarlo. */
    public record Work(String id, String title, List<String> authors, List<String> subjects,
            String type, String coverUrl, String sourceUrl, String source) {}

    /** Página con procedencia temporal y avisos de fuentes parciales o fuera de servicio. */
    public record Page(List<Work> items, int page, boolean hasMore, boolean partial,
            List<String> notices, Instant observedAt, boolean cached) {}

    /** Edición descrita por la fuente; los ISBN pertenecen exclusivamente a esta edición. */
    public record Edition(String id, String title, List<String> isbns, List<String> publishers,
            List<String> languages, String format, String published, String sourceUrl) {}

    /** Respuesta paginada de ediciones; no equipara ausencia de metadatos con ausencia de ediciones. */
    public record Editions(List<Edition> items, int page, boolean hasMore,
            List<String> notices, Instant observedAt, boolean cached) {}

    /** Existencias declaradas para una sucursal concreta y enlace al directorio oficial. */
    public record Branch(String name, String status, String locationUrl) {}

    /** Oferta observada en la ficha original; el ISBN confirma la edición, no el inventario. */
    public record Offer(String title, String isbn, String match, String format, String status,
            String price, String currency, String url, List<Branch> branches) {}

    /** Consulta de una tienda; diferencia error externo, falta de coincidencias y observación válida. */
    public record Offers(String source, String status, List<Offer> items, List<String> notices,
            Instant observedAt, boolean cached) {}

    /** Resultado por cadena; la falta de datos de una tienda no oculta las respuestas de las demás. */
    public record StoreSearch(List<Offers> stores) {}

    /** Evento enviado una sola vez por acción, con identificador para deduplicar reintentos. */
    public record SearchEvent(String eventKey, String query, String workId) {}

    /** Historial privado con registro habilitado o deshabilitado. */
    public record History(boolean enabled, List<HistoryItem> items, int page, boolean hasMore) {}

    /** Entrada sin información de otras cuentas. */
    public record HistoryItem(String query, String workId, Instant createdAt) {}

    /** Motivos calculados a partir de señales reales del historial. */
    public record Suggestion(Work work, double score, List<String> reasons) {}

    /** Resultado personal o alternativa general para una cuenta nueva o sin señales útiles. */
    public record Recommendations(String mode, List<Suggestion> items, List<String> notices) {}
}
