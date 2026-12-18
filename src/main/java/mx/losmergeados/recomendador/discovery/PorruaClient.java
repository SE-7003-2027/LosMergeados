package mx.losmergeados.recomendador.discovery;

import static mx.losmergeados.recomendador.discovery.DiscoveryModels.Offers;
import java.util.List;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

/** Consulta el catálogo en línea de Porrúa; no inventa inventario por sucursal. */
@Component
public class PorruaClient extends HtmlStoreClient {
    private static final String BASE = "https://porrua.mx";
    public PorruaClient(SourceHttp http, DiscoveryStore store, ObjectMapper mapper, DiscoveryService discovery) {
        super(http, store, mapper, discovery, 15);
    }
    @Override public String name() { return "Porrúa"; }
    @Override protected String base() { return BASE; }
    @Override protected String searchUrl(String query) { return BASE + "/catalogsearch/result/?q=" + DiscoveryService.encode(query); }
    @Override protected List<String> candidateLinks(String html, String query) {
        return links(html, BASE, query, "a.product-item-link[href], .product-item a[href]", "/[^/]+-[0-9]{13}\\.html");
    }
    @Override protected String scopeNotice() {
        return "Porrúa: su catálogo público permite revisar la oferta en línea; la ficha consultada no publica existencias por sucursal.";
    }
}
