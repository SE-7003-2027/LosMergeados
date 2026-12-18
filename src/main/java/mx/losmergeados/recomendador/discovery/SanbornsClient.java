package mx.losmergeados.recomendador.discovery;

import static mx.losmergeados.recomendador.discovery.DiscoveryModels.Offers;
import java.util.List;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

/** Consulta fichas de Sanborns y conserva separado el estado de recogida del inventario de sucursal. */
@Component
public class SanbornsClient extends HtmlStoreClient {
    private static final String BASE = "https://www.sanborns.com.mx";
    public SanbornsClient(SourceHttp http, DiscoveryStore store, ObjectMapper mapper, DiscoveryService discovery) {
        super(http, store, mapper, discovery, 15);
    }
    @Override public String name() { return "Sanborns"; }
    @Override protected String base() { return BASE; }
    @Override protected String searchUrl(String query) { return BASE + "/resultados?query=" + DiscoveryService.encode(query); }
    @Override protected List<String> candidateLinks(String html, String query) {
        return links(html, BASE, query, "a[href*='/producto/']", "/producto/[0-9]+/[^/]+");
    }
    @Override protected String scopeNotice() {
        return "Sanborns: si la ficha ofrece recoger en tienda, selecciona la sucursal en Sanborns para confirmar cuál puede surtirlo.";
    }
}
