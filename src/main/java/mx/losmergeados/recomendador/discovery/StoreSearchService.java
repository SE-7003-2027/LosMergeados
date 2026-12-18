package mx.losmergeados.recomendador.discovery;

import static mx.losmergeados.recomendador.discovery.DiscoveryModels.*;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import org.springframework.stereotype.Service;

/** Consulta todas las tiendas de forma aislada; un fallo parcial no cancela las demás. */
@Service
public class StoreSearchService {
    private static final List<String> DISPLAY_ORDER = List.of("El Péndulo", "Gandhi", "Liverpool", "Sanborns", "Porrúa", "Panini");
    private final List<StoreClient> clients;

    public StoreSearchService(List<StoreClient> clients) {
        this.clients = clients.stream().sorted(java.util.Comparator.comparingInt(c -> DISPLAY_ORDER.indexOf(c.name()))).toList();
    }

    /** Busca un ISBN o título en cada cadena y devuelve su resultado por separado. */
    public StoreSearch find(String workId, String isbn) {
        List<CompletableFuture<NamedStore>> pending = clients.stream().map(client -> CompletableFuture.supplyAsync(() -> {
            try { return new NamedStore(client.name(), client.find(workId, isbn)); }
            catch (RuntimeException e) {
                return new NamedStore(client.name(), new Offers(client.name(), "SOURCE_UNAVAILABLE", List.of(),
                        List.of("No pudimos consultar esta tienda. Esto no significa que esté agotado."), null, false));
            }
        })).toList();
        List<Offers> results = pending.stream().map(CompletableFuture::join)
                .sorted(java.util.Comparator.comparingInt(value -> DISPLAY_ORDER.indexOf(value.name())))
                .map(NamedStore::offers).toList();
        return new StoreSearch(results);
    }

    private record NamedStore(String name, Offers offers) {}
}
