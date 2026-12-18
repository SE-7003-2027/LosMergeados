package mx.losmergeados.recomendador.discovery;

import static mx.losmergeados.recomendador.discovery.DiscoveryModels.*;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import mx.losmergeados.recomendador.book.BookRepository;

/** Descubre obras externas y conserva metadatos por obra sin confundirlos con ediciones. */
@Service
public class DiscoveryService {
    private final SourceHttp http;
    private final DiscoveryStore store;
    private final ObjectMapper mapper;
    private final BookRepository books;
    private final String base;
    private final Duration ttl;
    private static final int SIZE = 12;

    public DiscoveryService(SourceHttp http, DiscoveryStore store, ObjectMapper mapper, BookRepository books,
            @Value("${discovery.openlibrary-url:https://openlibrary.org}") String base,
            @Value("${discovery.catalog-ttl-hours:6}") long hours) {
        this.http = http; this.store = store; this.mapper = mapper; this.books = books;
        this.base = base; this.ttl = Duration.ofHours(hours);
    }

    /** Combina resultados locales y externos. Las páginas siguientes conservan el orden de la fuente. */
    public Page explore(String query, String type, int page) {
        validatePage(page);
        String q = clean(query);
        String kind = type == null ? "ALL" : type.toUpperCase(Locale.ROOT);
        if (!Set.of("ALL", "BOOK", "MANGA", "COMIC").contains(kind)) throw bad("Tipo de contenido inválido");
        String filter = switch (kind) { case "MANGA" -> " subject:manga"; case "COMIC" -> " subject:comics";
            case "BOOK" -> " NOT subject:manga NOT subject:comics"; default -> ""; };
        Page external = search((q.isEmpty() ? "subject:fiction" : q) + filter, page);
        Map<String, Work> merged = new LinkedHashMap<>();
        if (page == 1) {
            String needle = normalize(q);
            books.findAll().stream().filter(b -> kind.equals("ALL") || kind.equals(b.getFormat().name()))
                    .filter(b -> needle.isEmpty() || normalize(b.getTitle() + " " + b.getAuthor() + " " + b.getGenre()).contains(needle))
                    .limit(SIZE).forEach(b -> {
                        boolean externalId = b.getSourceId() != null && b.getSourceId().matches("/works/OL[0-9]+W");
                        String id = externalId ? b.getSourceId().replace("/works/", "") : "local:" + b.getId();
                        Work w = new Work(id, b.getTitle(), List.of(b.getAuthor()), List.of(b.getGenre()),
                                b.getFormat().name(), null, externalId ? "https://openlibrary.org" + b.getSourceId() : null, "Catálogo local");
                        merged.put(id, w);
                    });
        }
        external.items().forEach(w -> merged.put(w.id(), w));
        return new Page(List.copyOf(merged.values()), page, external.hasMore(), external.partial(),
                external.notices(), external.observedAt(), external.cached());
    }

    /** Consulta acotada para exploración y candidatos por autor o tema, con caché persistente. */
    public Page search(String query, int page) {
        validatePage(page);
        String key = "search:" + query + ":" + page;
        List<String> notices = new ArrayList<>();
        var result = json(key, base + "/search.json?q=" + encode(query)
                + "&fields=key,title,author_name,subject,cover_i&lang=es&limit=" + SIZE + "&page=" + page, notices);
        if (result == null) return new Page(List.of(), page, false, true, notices, null, false);
        JsonNode docs = result.node().path("docs");
        if (!docs.isArray()) {
            notices.add("La fuente no devolvió una lista bibliográfica válida.");
            return new Page(List.of(), page, false, true, notices, result.at(), result.cached());
        }
        Map<String, Work> works = new LinkedHashMap<>();
        docs.forEach(n -> {
            String id = n.path("key").asText("").replace("/works/", "");
            if (!id.matches("OL[0-9]+W") || n.path("title").asText("").isBlank()) return;
            List<String> subjects = strings(n.path("subject"), 16);
            String evidence = normalize(String.join(" ", subjects));
            String type = evidence.contains("manga") ? "MANGA" : evidence.contains("comic") || evidence.contains("graphic novel") ? "COMIC" : "UNKNOWN";
            Work w = new Work(id, n.path("title").asText(), strings(n.path("author_name"), 8), subjects, type,
                    n.has("cover_i") ? "https://covers.openlibrary.org/b/id/" + n.path("cover_i").asLong() + "-M.jpg" : null,
                    "https://openlibrary.org/works/" + id, "Open Library");
            works.put(id, w);
            store.put("work:" + id, write(w), result.at());
        });
        long total = result.node().path("numFound").asLong(result.node().path("num_found").asLong(-1));
        return new Page(List.copyOf(works.values()), page, total >= 0 ? total > (long) page * SIZE : docs.size() == SIZE,
                !notices.isEmpty(), notices, result.at(), result.cached());
    }

    /** Recupera exclusivamente obras ya descubiertas o referencias locales existentes. */
    public Work work(String id) {
        if (id != null && id.matches("local:[0-9]+")) {
            var b = books.findById(Long.parseLong(id.substring(6))).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
            return new Work(id, b.getTitle(), List.of(b.getAuthor()), List.of(b.getGenre()), b.getFormat().name(), null, null, "Catálogo local");
        }
        if (id == null || !id.matches("OL[0-9]+W")) throw bad("Identificador de obra inválido");
        return store.get("work:" + id, null).map(s -> read(s.payload(), Work.class))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Primero busca la obra para descubrir sus datos"));
    }

    /** Lista ediciones de una sola obra; los ISBN no se extraen del índice agregado de búsqueda. */
    public Editions editions(String id, int page) {
        validatePage(page); work(id);
        if (id.startsWith("local:")) return new Editions(List.of(), page, false,
                List.of("Esta obra local no tiene una referencia bibliográfica para consultar sus ediciones. Búscala por título en Explorar."), null, false);
        List<String> notices = new ArrayList<>();
        var result = json("editions:" + id + ":" + page, base + "/works/" + id + "/editions.json?limit=20&offset=" + (page - 1) * 20, notices);
        if (result == null) return new Editions(List.of(), page, false, notices, null, false);
        List<Edition> list = new ArrayList<>();
        result.node().path("entries").forEach(n -> {
            String editionId = n.path("key").asText("").replace("/books/", "");
            if (!editionId.matches("OL[0-9]+M")) return;
            var isbns = new LinkedHashSet<String>();
            for (String field : List.of("isbn_13", "isbn_10")) strings(n.path(field), 10).stream()
                    .map(Isbn::canonical).filter(s -> !s.isBlank()).forEach(isbns::add);
            List<String> languages = new ArrayList<>();
            n.path("languages").forEach(l -> languages.add(l.path("key").asText().replace("/languages/", "")));
            list.add(new Edition(editionId, n.path("title").asText("Sin título"), List.copyOf(isbns),
                    strings(n.path("publishers"), 5), languages, n.path("physical_format").asText("Formato por confirmar"),
                    n.path("publish_date").asText(""), "https://openlibrary.org/books/" + editionId));
        });
        return new Editions(list, page, result.node().path("size").asInt() > page * 20, notices, result.at(), result.cached());
    }

    private record JsonResult(JsonNode node, Instant at, boolean cached) {}
    private JsonResult json(String key, String url, List<String> notices) {
        var existing = store.get(key, ttl);
        if (existing.isPresent()) return new JsonResult(readTree(existing.get().payload()), existing.get().observedAt(), true);
        try {
            String raw = http.get(url);
            JsonNode node = readTree(raw);
            Instant at = Instant.now(); store.put(key, raw, at);
            return new JsonResult(node, at, false);
        } catch (SourceHttp.SourceUnavailable | java.io.UncheckedIOException e) {
            notices.add("Open Library no respondió. Puedes seguir usando los resultados guardados.");
            return store.get(key, null).map(s -> {
                notices.add("Se muestra una copia anterior; revisa la fecha de consulta.");
                return new JsonResult(readTree(s.payload()), s.observedAt(), true);
            }).orElse(null);
        }
    }

    private JsonNode readTree(String s) {
        try {
            JsonNode node = mapper.readTree(s);
            if (node == null || !node.isContainerNode()) throw new java.io.IOException("Respuesta bibliográfica vacía");
            return node;
        } catch (java.io.IOException e) { throw new java.io.UncheckedIOException(e); }
    }
    private <T> T read(String s, Class<T> type) {
        try { return mapper.readValue(s, type); } catch (java.io.IOException e) { throw new java.io.UncheckedIOException(e); }
    }
    private String write(Object object) {
        try { return mapper.writeValueAsString(object); } catch (java.io.IOException e) { throw new java.io.UncheckedIOException(e); }
    }
    private static List<String> strings(JsonNode n, int max) {
        if (!n.isArray()) return List.of();
        List<String> values = new ArrayList<>();
        n.forEach(v -> { if (v.isTextual() && !v.asText().isBlank() && values.size() < max) values.add(v.asText()); });
        return values;
    }
    /** Normaliza texto para comparaciones de intereses y deduplicación. */
    public static String normalize(String s) {
        return java.text.Normalizer.normalize(s == null ? "" : s, java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
    }
    private static String clean(String s) {
        String value = s == null ? "" : s.trim();
        if (value.length() > 200) throw bad("La consulta admite hasta 200 caracteres");
        return value;
    }
    private static void validatePage(int p) { if (p < 1 || p > 100) throw bad("La página debe estar entre 1 y 100"); }
    /** Codifica valores de consulta sin permitir que se conviertan en rutas o destinos. */
    public static String encode(String s) { return URLEncoder.encode(s, StandardCharsets.UTF_8); }
    private static ResponseStatusException bad(String s) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, s); }
}
