package mx.losmergeados.recomendador.discovery;

import static mx.losmergeados.recomendador.discovery.DiscoveryModels.*;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Base de adaptadores comerciales que publican un buscador y fichas HTML consultables. */
public abstract class HtmlStoreClient implements StoreClient {
    private static final Pattern ISBN_TEXT = Pattern.compile("(?i)(?:isbn(?:-1[03])?|ean)\\D{0,24}(97[89][0-9 -]{10,18}|[0-9][0-9 -]{8,16}[0-9x])");
    private static final Pattern PRICE = Pattern.compile("(?i)(?:\\$|MXN\\s?)([0-9][0-9,.]*)");
    private static final Set<String> STOP = Set.of("el", "la", "los", "las", "the", "a", "an", "de", "del", "of", "and", "un", "una");
    protected final SourceHttp http;
    protected final DiscoveryStore store;
    protected final ObjectMapper mapper;
    protected final DiscoveryService discovery;
    private final Duration ttl;

    protected HtmlStoreClient(SourceHttp http, DiscoveryStore store, ObjectMapper mapper,
            DiscoveryService discovery, long ttlMinutes) {
        this.http = http; this.store = store; this.mapper = mapper; this.discovery = discovery;
        this.ttl = Duration.ofMinutes(ttlMinutes);
    }

    protected abstract String base();
    protected abstract String searchUrl(String query);
    protected abstract List<String> candidateLinks(String html, String query);
    protected abstract String scopeNotice();
    /** Permite a cada tienda descartar productos ajenos antes de mostrarlos. */
    protected boolean acceptsProduct(Offer offer, String workTitle) { return true; }
    protected int candidateLimit() { return 1; }
    protected String cacheVersion() { return "v2"; }

    @Override public Offers find(String workId, String rawIsbn) {
        Work work = discovery.work(workId);
        String isbn = Isbn.canonical(rawIsbn);
        if (rawIsbn != null && !rawIsbn.isBlank() && isbn.isBlank())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "El ISBN no tiene un dígito de control válido");
        String key = "store-" + cacheVersion() + ":" + name().toLowerCase(Locale.ROOT).replace(' ', '-') + ":" + workId + ":" + isbn;
        var cached = store.get(key, ttl);
        if (cached.isPresent()) return fromCache(cached.get(), List.of());
        try {
            String query = isbn.isBlank() ? work.title() : isbn;
            List<Offer> offers = fetchCandidates(query, isbn, work.title());
            boolean fallback = offers.isEmpty() && !isbn.isBlank();
            if (fallback) offers = fetchCandidates(work.title(), "", work.title());
            List<String> notices = new ArrayList<>();
            notices.add(scopeNotice());
            notices.add("La existencia corresponde a la información publicada por la tienda al consultar; confirma antes de ir.");
            if (fallback) notices.add("No apareció ese ISBN; se muestran candidatos por título y la edición queda por confirmar.");
            Offers result = new Offers(name(), offers.isEmpty() ? "NO_INFORMATION" : "OBSERVED", offers, notices, Instant.now(), false);
            store.put(key, mapper.writeValueAsString(result), result.observedAt());
            return result;
        } catch (SourceHttp.SourceUnavailable | IOException e) {
            var old = store.get(key, null);
            if (old.isPresent()) return fromCache(old.get(), List.of("La tienda no respondió; esta copia anterior no confirma inventario actual."));
            return new Offers(name(), "SOURCE_UNAVAILABLE", List.of(),
                    List.of("No pudimos consultar esta tienda. Esto no significa que esté agotado.", scopeNotice()), null, false);
        }
    }

    private List<Offer> fetchCandidates(String query, String requestedIsbn, String workTitle) {
        List<String> urls = candidateLinks(http.get(searchUrl(query)), query);
        List<Offer> offers = new ArrayList<>();
        for (String url : urls.stream().limit(candidateLimit()).toList()) {
            try {
                Offer offer = parseProduct(http.get(url), url, requestedIsbn, base(), mapper);
                if (!acceptsProduct(offer, workTitle)) continue;
                if (requestedIsbn.isBlank()) {
                    if (!offer.isbn().isBlank() || plausibleTitle(query, offer.title())) offers.add(offer);
                } else if (offer.match().equals("ISBN_CONFIRMED")) offers.add(offer);
                if (!offers.isEmpty()) break;
            } catch (SourceHttp.SourceUnavailable ignored) { /* Una ficha caída no invalida las otras tiendas. */ }
        }
        return offers;
    }

    /** Descarta mercancía que solo menciona el título cuando no aporta ISBN. */
    static boolean plausibleTitle(String workTitle, String productTitle) {
        String wanted = comparableTitle(workTitle), found = comparableTitle(productTitle);
        return !wanted.isBlank() && (found.equals(wanted) || found.startsWith(wanted + " "));
    }

    private static String comparableTitle(String title) {
        if (title == null) return "";
        String text = DiscoveryService.normalize(title).trim();
        text = text.replaceFirst(",\\s*(el|la|los|las|the)$", "");
        text = text.replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
        return text.replaceFirst("^(libro|comic|manga)\\s+", "")
                .replaceFirst("^(el|la|los|las|the)\\s+", "");
    }

    private Offers fromCache(DiscoveryStore.Snapshot snapshot, List<String> warning) {
        try {
            Offers old = mapper.readValue(snapshot.payload(), Offers.class);
            List<String> notices = new ArrayList<>(warning); notices.addAll(old.notices());
            return new Offers(old.source(), warning.isEmpty() ? old.status() : "STALE", old.items(), notices,
                    snapshot.observedAt(), true);
        } catch (IOException e) { throw new IllegalStateException("Caché comercial inválida", e); }
    }

    /** Analiza metadatos y estados explícitos de una ficha; un botón de compra no prueba existencias. */
    static Offer parseProduct(String html, String url, String requestedIsbn, String base, ObjectMapper mapper) {
        Document doc = Jsoup.parse(html, url);
        JsonNode product = null;
        for (Element script : doc.select("script[type=application/ld+json]")) {
            try {
                JsonNode found = findProduct(mapper.readTree(script.data()));
                if (found != null) { product = found; break; }
            } catch (IOException ignored) { /* Se conserva el texto HTML verificable. */ }
        }
        String title = product == null ? doc.select("h1").text() : product.path("name").asText(doc.select("h1").text());
        if (title.isBlank()) title = doc.title();
        String isbn = Isbn.canonical(product == null ? "" : product.path("isbn").asText(""));
        if (isbn.isBlank()) {
            Matcher matcher = ISBN_TEXT.matcher(doc.text());
            while (matcher.find()) { isbn = Isbn.canonical(matcher.group(1)); if (!isbn.isBlank()) break; }
        }
        String format = "Formato por confirmar";
        for (Element dt : doc.select("dt")) {
            Element dd = dt.nextElementSibling();
            if (dd == null || !dd.tagName().equals("dd")) continue;
            String label = DiscoveryService.normalize(dt.text());
            if ((label.contains("formato") || label.contains("encuadernacion")) && !dd.text().isBlank()) format = dd.text();
        }
        String text = DiscoveryService.normalize(doc.text());
        String status = "UNCONFIRMED";
        JsonNode offer = product == null ? null : product.path("offers");
        if (offer != null && offer.isArray()) offer = offer.path(0);
        if (offer != null && !offer.isMissingNode()) {
            String availability = offer.path("availability").asText("");
            if (availability.endsWith("/InStock")) status = "ONLINE_IN_STOCK";
            else if (availability.endsWith("/OutOfStock")) status = "ONLINE_OUT_OF_STOCK";
            else if (availability.endsWith("/PreOrder")) status = "PREORDER";
        }
        if (status.equals("UNCONFIRMED")) {
            if (text.contains("producto agotado") || text.contains("agotado actualmente") || text.contains("sin existencias"))
                status = "ONLINE_OUT_OF_STOCK";
            else if (text.matches(".*\\bpreventa\\b.*") || text.matches(".*\\bpre venta\\b.*")) status = "PREORDER";
            else if (text.contains("recoger en 2 horas")) status = "PICKUP_AVAILABLE";
            else if (text.contains("en stock") && !text.contains("no hay stock")) status = "ONLINE_IN_STOCK";
        }
        String price = product == null ? "" : offer == null ? "" : offer.path("price").asText("");
        String currency = product == null || offer == null ? "" : offer.path("priceCurrency").asText("");
        if (price.isBlank()) {
            Matcher matcher = PRICE.matcher(doc.text());
            if (matcher.find()) { price = matcher.group(1).replace(",", ""); currency = "MXN"; }
        }
        String canonical = Isbn.canonical(requestedIsbn);
        String match = !canonical.isBlank() && canonical.equals(isbn) ? "ISBN_CONFIRMED"
                : !canonical.isBlank() && !isbn.isBlank() ? "OTHER_EDITION" : "EDITION_UNCONFIRMED";
        return new Offer(title, isbn, match, format, status, price, currency, url, List.of());
    }

    private static JsonNode findProduct(JsonNode node) {
        if (node == null) return null;
        JsonNode type = node.path("@type");
        if (type.isArray()) {
            for (JsonNode value : type) if (Set.of("Book", "Product").contains(value.asText())) return node;
        } else if (Set.of("Book", "Product").contains(type.asText())) return node;
        if (node.isContainerNode()) for (JsonNode child : node) { JsonNode found = findProduct(child); if (found != null) return found; }
        return null;
    }

    /** Devuelve ligas de producto del mismo dominio y filtra resultados claramente ajenos al título. */
    protected static List<String> links(String html, String base, String query, String selector, String pathRegex) {
        Document doc = Jsoup.parse(html, base);
        Set<String> terms = terms(query);
        LinkedHashSet<String> result = new LinkedHashSet<>();
        for (Element link : doc.select(selector)) {
            String href = link.absUrl("href");
            String path = URI.create(href).getPath();
            if (!URI.create(base).getHost().equalsIgnoreCase(URI.create(href).getHost()) || !path.matches(pathRegex)) continue;
            if (!Isbn.canonical(query).isBlank() || terms.isEmpty() || terms(link.text()).containsAll(terms)) result.add(href);
        }
        return List.copyOf(result);
    }

    private static Set<String> terms(String value) {
        Set<String> result = new HashSet<>();
        for (String token : DiscoveryService.normalize(value).split("[^\\p{L}\\p{N}]+"))
            if (!token.isBlank() && !STOP.contains(token)) result.add(token);
        return result;
    }
}
