package mx.losmergeados.recomendador.discovery;

import static mx.losmergeados.recomendador.discovery.DiscoveryModels.Offers;
import java.util.List;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

/** Consulta el catálogo público de Liverpool; la sucursal se confirma desde su propia ficha. */
@Component
public class LiverpoolClient extends HtmlStoreClient {
    private static final String BASE = "https://www.liverpool.com.mx";
    public LiverpoolClient(SourceHttp http, DiscoveryStore store, ObjectMapper mapper, DiscoveryService discovery) {
        super(http, store, mapper, discovery, 15);
    }
    @Override public String name() { return "Liverpool"; }
    @Override protected String base() { return BASE; }
    @Override protected String searchUrl(String query) { return BASE + "/tienda?s=" + DiscoveryService.encode(query); }
    @Override protected List<String> candidateLinks(String html, String query) {
        return links(html, BASE, query, "a[href*='/tienda/pdp/']", "/tienda/pdp/[^/]+/[0-9]+");
    }
    @Override protected String scopeNotice() {
        return "Liverpool: abre la ficha y elige tu tienda para consultar Click & Collect; esta búsqueda no confirma existencias de una sucursal.";
    }
}
