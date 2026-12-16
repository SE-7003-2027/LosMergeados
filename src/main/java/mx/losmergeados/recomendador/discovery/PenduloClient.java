package mx.losmergeados.recomendador.discovery;

import static mx.losmergeados.recomendador.discovery.DiscoveryModels.*;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/** Adaptador de El Péndulo: verifica la ficha original y sus indicadores por sucursal. */
@Component
public class PenduloClient implements StoreClient {
    private final SourceHttp http;
    private final DiscoveryStore store;
    private final ObjectMapper mapper;
    private final DiscoveryService discovery;
    private final String base;
    private final Duration ttl;

    public PenduloClient(SourceHttp http, DiscoveryStore store, ObjectMapper mapper, DiscoveryService discovery,
            @Value("${discovery.pendulo-url:https://pendulo.com}") String base,
            @Value("${discovery.offers-ttl-minutes:15}") long minutes) {
        this.http = http; this.store = store; this.mapper = mapper; this.discovery = discovery;
        this.base = base; this.ttl = Duration.ofMinutes(minutes);
    }

    @Override public String name() { return "El Péndulo"; }

    /** Busca una edición por ISBN, o fichas candidatas por título si falta o no existe coincidencia. */
    public Offers find(String workId, String rawIsbn) {
        Work work = discovery.work(workId);
        String isbn = Isbn.canonical(rawIsbn);
        if (rawIsbn != null && !rawIsbn.isBlank() && isbn.isBlank())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "El ISBN no tiene un dígito de control válido");
        String key = "pendulo-v2:" + workId + ":" + isbn;
        var cached = store.get(key, ttl);
        if (cached.isPresent()) return cached(cached.get(), List.of());
        try {
            List<String> urls = links(isbn.isEmpty() ? work.title() : isbn);
            boolean fallback = urls.isEmpty() && !isbn.isEmpty();
            if (fallback) urls = links(work.title());
            List<Offer> offers = new ArrayList<>();
            List<String> notices = new ArrayList<>();
            for (String url : urls.stream().limit(2).toList()) {
                try { offers.add(parse(http.get(url), url, isbn, mapper)); }
                catch (SourceHttp.SourceUnavailable e) { notices.add("No se pudo abrir una de las fichas candidatas."); }
            }
            if (fallback) notices.add("No apareció ese ISBN; se muestran otras fichas candidatas por título, sin confirmar la edición.");
            notices.add("Las existencias pueden cambiar. Confirma con la sucursal antes de acudir.");
            Offers result = new Offers("El Péndulo", offers.isEmpty() ? "NO_INFORMATION" : "OBSERVED", offers, notices, Instant.now(), false);
            store.put(key, mapper.writeValueAsString(result), result.observedAt());
            return result;
        } catch (SourceHttp.SourceUnavailable | java.io.IOException e) {
            var old = store.get(key, null);
            if (old.isPresent()) return cached(old.get(), List.of("La tienda no respondió; esta es una copia anterior, no inventario actual."));
            return new Offers("El Péndulo", "SOURCE_UNAVAILABLE", List.of(),
                    List.of("No pudimos consultar la tienda. Esto no significa que la edición esté agotada."), null, false);
        }
    }

    private Offers cached(DiscoveryStore.Snapshot snapshot, List<String> warnings) {
        try {
            Offers old = mapper.readValue(snapshot.payload(), Offers.class);
            List<String> notices = new ArrayList<>(warnings); notices.addAll(old.notices());
            return new Offers(old.source(), warnings.isEmpty() ? old.status() : "STALE", old.items(), notices, snapshot.observedAt(), true);
        } catch (java.io.IOException e) { throw new IllegalStateException("Caché de ofertas inválida", e); }
    }

    private List<String> links(String query) {
        String url = base + "/busqueda/listaLibros.php?tipoBus=full&palabrasBusqueda=" + DiscoveryService.encode(query);
        return linksFromSearch(http.get(url), base, query);
    }

    /** Selecciona títulos del listado, excluye destacados y prioriza coincidencias de título más cortas. */
    public static List<String> linksFromSearch(String html, String base, String query) {
        Document document = Jsoup.parse(html, base);
        LinkedHashSet<String> urls = new LinkedHashSet<>();
        Set<String> terms = titleTerms(query);
        boolean isbnSearch = !Isbn.canonical(query).isBlank();
        var candidates = new ArrayList<>(document.select("dd.title a[href]"));
        candidates.sort(Comparator.comparingInt(a -> titleTerms(a.text()).size()));
        for (Element link : candidates) {
            if (!isbnSearch && !titleTerms(link.text()).containsAll(terms)) continue;
            String path = link.attr("href");
            if (path.startsWith(base + "/libro/")) path = path.substring(base.length());
            if (path.matches("/libro/[a-zA-Z0-9_/-]+")) urls.add(base + path);
        }
        return List.copyOf(urls);
    }

    private static Set<String> titleTerms(String value) {
        Set<String> terms = new HashSet<>();
        for (String term : DiscoveryService.normalize(value).split("[^\\p{L}\\p{N}]+"))
            if (!term.isBlank() && !Set.of("el", "la", "los", "las", "the", "a", "an", "de", "of", "and").contains(term)) terms.add(term);
        return terms;
    }

    /**
     * Analiza únicamente la ficha actual: excluye indicadores de recomendaciones y comentarios HTML.
     * Un ISBN diferente se conserva como otra edición y la ausencia de un indicador queda sin confirmar.
     */
    public static Offer parse(String html, String url, String requestedIsbn, ObjectMapper mapper) {
        Document doc = Jsoup.parse(html, url);
        JsonNode book = null;
        for (Element script : doc.select("script[type=application/ld+json]")) {
            try {
                JsonNode candidate = findBook(mapper.readTree(script.data()));
                if (candidate != null) { book = candidate; break; }
            } catch (java.io.IOException ignored) { /* La ficha HTML puede seguir aportando datos verificables. */ }
        }
        String title = book == null ? doc.select("h1").text() : book.path("name").asText(doc.select("h1").text());
        String isbn = Isbn.canonical(book == null ? "" : book.path("isbn").asText(""));
        String format = "Formato por confirmar";
        for (Element dt : doc.select("dt")) {
            Element dd = dt.nextElementSibling();
            if (dd == null || !dd.tagName().equals("dd")) continue;
            String label = DiscoveryService.normalize(dt.text());
            if (label.contains("isbn") && isbn.isBlank()) isbn = Isbn.canonical(dd.text());
            if (label.contains("encuadernacion") || label.equals("formato:")) format = dd.text();
        }
        if (book != null && book.has("bookFormat")) format = book.path("bookFormat").asText();
        String status = "UNCONFIRMED";
        if (book != null) {
            JsonNode offer = book.path("offers");
            if (offer.isArray()) offer = offer.path(0);
            String availability = offer.path("availability").asText("");
            if (availability.endsWith("/InStock")) status = "ONLINE_IN_STOCK";
            else if (availability.endsWith("/OutOfStock")) status = "ONLINE_OUT_OF_STOCK";
            else if (availability.endsWith("/PreOrder")) status = "PREORDER";
        }
        if (status.equals("UNCONFIRMED")) {
            Element indicator = doc.selectFirst("#disponibilidad2");
            if (indicator != null && indicator.text().equalsIgnoreCase("En stock")) status = "ONLINE_IN_STOCK";
            else if (indicator != null && DiscoveryService.normalize(indicator.text()).contains("agotado")) status = "ONLINE_OUT_OF_STOCK";
        }
        List<Branch> branches = new ArrayList<>();
        for (Element li : doc.select(".centros li")) {
            String branchStatus = li.selectFirst(".disponibilidad.green") != null ? "IN_STOCK"
                    : li.selectFirst(".disponibilidad.red") != null ? "OUT_OF_STOCK" : "UNCONFIRMED";
            Element name = li.clone(); name.select(".disponibilidad").remove();
            if (!name.text().isBlank()) branches.add(new Branch(name.text(), branchStatus, "https://pendulo.com/recorrido.php"));
        }
        String canonical = Isbn.canonical(requestedIsbn);
        String match = !canonical.isBlank() && canonical.equals(isbn) ? "ISBN_CONFIRMED"
                : !canonical.isBlank() && !isbn.isBlank() ? "OTHER_EDITION" : "EDITION_UNCONFIRMED";
        JsonNode schemaOffer = book == null ? null : book.path("offers");
        if (schemaOffer != null && schemaOffer.isArray()) schemaOffer = schemaOffer.path(0);
        return new Offer(title, isbn, match, format, status,
                schemaOffer == null ? "" : schemaOffer.path("price").asText(""),
                schemaOffer == null ? "" : schemaOffer.path("priceCurrency").asText(""), url, branches);
    }

    private static JsonNode findBook(JsonNode node) {
        if (node == null) return null;
        if (node.isObject() && (node.path("@type").asText().equals("Book") || node.path("@type").asText().equals("Product"))) return node;
        if (node.isContainerNode()) for (JsonNode child : node) { JsonNode found = findBook(child); if (found != null) return found; }
        return null;
    }
}
