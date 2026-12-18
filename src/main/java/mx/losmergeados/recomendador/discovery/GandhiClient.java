package mx.losmergeados.recomendador.discovery;

import static mx.losmergeados.recomendador.discovery.DiscoveryModels.*;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/** Consulta el catálogo VTEX de Gandhi y diferencia venta en línea de las librerías físicas. */
@Component
public class GandhiClient implements StoreClient {
    private static final String BASE = "https://www.gandhi.com.mx";
    private final SourceHttp http;
    private final DiscoveryStore store;
    private final ObjectMapper mapper;
    private final DiscoveryService discovery;
    private final Duration ttl = Duration.ofMinutes(15);

    public GandhiClient(SourceHttp http, DiscoveryStore store, ObjectMapper mapper, DiscoveryService discovery) {
        this.http = http; this.store = store; this.mapper = mapper; this.discovery = discovery;
    }
    @Override public String name() { return "Gandhi"; }

    @Override public Offers find(String workId, String rawIsbn) {
        Work work = discovery.work(workId);
        String isbn = Isbn.canonical(rawIsbn);
        if (rawIsbn != null && !rawIsbn.isBlank() && isbn.isBlank())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "El ISBN no tiene un dígito de control válido");
        String key = "store-v1:gandhi:" + workId + ":" + isbn;
        var cached = store.get(key, ttl);
        if (cached.isPresent()) return fromCache(cached.get(), List.of());
        try {
            String query = isbn.isBlank() ? work.title() : isbn;
            JsonNode products = mapper.readTree(http.get(searchUrl(query)));
            List<Offer> offers = matches(products, query, isbn);
            boolean fallback = offers.isEmpty() && !isbn.isBlank();
            if (fallback) offers = matches(mapper.readTree(http.get(searchUrl(work.title()))), work.title(), "");
            List<String> notices = new ArrayList<>(List.of(
                    "La existencia es para compra en línea; Gandhi solo confirma librerías físicas después de elegir un estado en su ficha.",
                    "La información puede cambiar. Confirma en Gandhi antes de acudir."));
            if (fallback) notices.add("No apareció ese ISBN; se muestran candidatos por título y la edición queda por confirmar.");
            Offers result = new Offers(name(), offers.isEmpty() ? "NO_INFORMATION" : "OBSERVED", offers, notices, Instant.now(), false);
            store.put(key, mapper.writeValueAsString(result), result.observedAt());
            return result;
        } catch (SourceHttp.SourceUnavailable | IOException e) {
            var old = store.get(key, null);
            if (old.isPresent()) return fromCache(old.get(), List.of("Gandhi no respondió; esta copia anterior no confirma inventario actual."));
            return new Offers(name(), "SOURCE_UNAVAILABLE", List.of(),
                    List.of("No pudimos consultar esta tienda. Esto no significa que esté agotado.",
                            "Gandhi: la existencia por sucursal requiere seleccionar un estado en la ficha de la tienda."), null, false);
        }
    }

    private String searchUrl(String query) {
        return BASE + "/api/catalog_system/pub/products/search/?ft=" + DiscoveryService.encode(query) + "&_from=0&_to=9";
    }

    private List<Offer> matches(JsonNode products, String query, String requestedIsbn) {
        List<Offer> found = new ArrayList<>();
        Set<String> terms = terms(query);
        boolean byIsbn = !Isbn.canonical(query).isBlank();
        if (!products.isArray()) return found;
        for (JsonNode product : products) {
            String title = product.path("productName").asText("");
            if (!byIsbn && !terms(title).containsAll(terms)) continue;
            String isbn = "";
            String format = "Formato por confirmar", price = "", status = "UNCONFIRMED";
            for (JsonNode item : product.path("items")) {
                List<String> itemIsbns = new ArrayList<>();
                addIsbn(itemIsbns, item.path("ean").asText(""));
                for (JsonNode ref : item.path("referenceId")) addIsbn(itemIsbns, ref.path("Value").asText(""));
                if (!requestedIsbn.isBlank() && itemIsbns.contains(requestedIsbn)) isbn = requestedIsbn;
                else if (isbn.isBlank() && !itemIsbns.isEmpty()) isbn = itemIsbns.getFirst();
                for (JsonNode seller : item.path("sellers")) {
                    JsonNode offer = seller.path("commertialOffer");
                    if (offer.path("IsAvailable").asBoolean(false)) status = "ONLINE_IN_STOCK";
                    else if (status.equals("UNCONFIRMED") && offer.has("IsAvailable")) status = "ONLINE_OUT_OF_STOCK";
                    if (price.isBlank() && offer.has("Price")) price = offer.path("Price").asText("");
                }
            }
            if (!requestedIsbn.isBlank() && !requestedIsbn.equals(isbn)) continue;
            String href = product.path("link").asText("");
            if (href.isBlank()) continue;
            URI url = URI.create(href.startsWith("http") ? href : BASE + (href.startsWith("/") ? "" : "/") + href);
            if (!BASE.equalsIgnoreCase(url.getScheme() + "://" + url.getHost())) continue;
            String match = !requestedIsbn.isBlank() && requestedIsbn.equals(isbn) ? "ISBN_CONFIRMED"
                    : !requestedIsbn.isBlank() && !isbn.isBlank() ? "OTHER_EDITION" : "EDITION_UNCONFIRMED";
            found.add(new Offer(title, isbn, match, format, status, price, "MXN", url.toString(), List.of()));
            if (found.size() == 2) break;
        }
        return found;
    }

    private static void addIsbn(List<String> values, String candidate) {
        String isbn = Isbn.canonical(candidate);
        if (!isbn.isBlank() && !values.contains(isbn)) values.add(isbn);
    }
    private static Set<String> terms(String value) {
        Set<String> result = new HashSet<>();
        for (String part : DiscoveryService.normalize(value).split("[^\\p{L}\\p{N}]+"))
            if (!part.isBlank() && !Set.of("el", "la", "los", "las", "the", "a", "an", "de", "del", "of", "and").contains(part)) result.add(part);
        return result;
    }
    private Offers fromCache(DiscoveryStore.Snapshot snapshot, List<String> warning) {
        try {
            Offers old = mapper.readValue(snapshot.payload(), Offers.class);
            List<String> notices = new ArrayList<>(warning); notices.addAll(old.notices());
            return new Offers(old.source(), warning.isEmpty() ? old.status() : "STALE", old.items(), notices, snapshot.observedAt(), true);
        } catch (IOException e) { throw new IllegalStateException("Caché Gandhi inválida", e); }
    }
}
