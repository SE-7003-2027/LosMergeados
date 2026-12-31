package mx.losmergeados.recomendador.discovery;

import static mx.losmergeados.recomendador.discovery.DiscoveryModels.Offers;
import static mx.losmergeados.recomendador.discovery.DiscoveryModels.Offer;
import java.util.List;
import java.util.regex.Pattern;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

/** Consulta el catálogo público de Liverpool; la sucursal se confirma desde su propia ficha. */
@Component
public class LiverpoolClient extends HtmlStoreClient {
    private static final String BASE = "https://www.liverpool.com.mx";
    private static final Pattern MERCHANDISE = Pattern.compile(
            "\\b(figura(s)? (de accion|coleccionable(s)?)|funko|peluche(s)?|pijama(s)?|playera(s)?|"
            + "juguete(s)?|muneco(s)?|estatua(s)?|llavero(s)?|disfraz(es)?|poster(es)?)\\b");
    public LiverpoolClient(SourceHttp http, DiscoveryStore store, ObjectMapper mapper, DiscoveryService discovery) {
        super(http, store, mapper, discovery, 15);
    }
    @Override public String name() { return "Liverpool"; }
    @Override protected String base() { return BASE; }
    @Override protected String searchUrl(String query) { return BASE + "/tienda?s=" + DiscoveryService.encode(query); }
    @Override protected int candidateLimit() { return 3; }
    @Override protected String cacheVersion() { return "v3"; }
    @Override protected boolean acceptsProduct(Offer offer, String workTitle) {
        return isLiteraryCandidate(offer, workTitle);
    }

    /** Una coincidencia de nombre en Liverpool puede ser ropa o una figura del personaje. */
    static boolean isLiteraryCandidate(Offer offer, String workTitle) {
        String title = DiscoveryService.normalize(offer.title());
        if (MERCHANDISE.matcher(title).find() || !HtmlStoreClient.plausibleTitle(workTitle, offer.title())) return false;
        boolean bookLabel = title.matches("^(libro|comic|manga)\\s+.*");
        return !offer.isbn().isBlank() || bookLabel;
    }
    @Override protected List<String> candidateLinks(String html, String query) {
        return links(html, BASE, query, "a[href*='/tienda/pdp/']", "/tienda/pdp/[^/]+/[0-9]+");
    }
    @Override protected String scopeNotice() {
        return "Liverpool: abre la ficha y elige tu tienda para consultar Click & Collect; esta búsqueda no confirma existencias de una sucursal.";
    }
}
