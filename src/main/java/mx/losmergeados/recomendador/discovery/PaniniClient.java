package mx.losmergeados.recomendador.discovery;

import static mx.losmergeados.recomendador.discovery.DiscoveryModels.Offers;
import java.util.List;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

/** Consulta el estado de venta de la tienda Panini en línea; no implica disponibilidad en puntos físicos. */
@Component
public class PaniniClient extends HtmlStoreClient {
    private static final String BASE = "https://tiendapanini.com.mx";
    public PaniniClient(SourceHttp http, DiscoveryStore store, ObjectMapper mapper, DiscoveryService discovery) {
        super(http, store, mapper, discovery, 15);
    }
    @Override public String name() { return "Panini"; }
    @Override protected String base() { return BASE; }
    @Override protected String searchUrl(String query) { return BASE + "/catalogsearch/result/?q=" + DiscoveryService.encode(query); }
    @Override protected List<String> candidateLinks(String html, String query) {
        return links(html, BASE, query, "a.product-item-link[href], .product-item a[href]", "/[a-zA-Z0-9-]+");
    }
    @Override protected String scopeNotice() {
        return "Panini: esta consulta cubre su tienda en línea; no informa existencias de tiendas o distribuidores físicos.";
    }
}
