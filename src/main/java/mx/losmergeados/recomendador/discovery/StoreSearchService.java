package mx.losmergeados.recomendador.discovery;

import static mx.losmergeados.recomendador.discovery.DiscoveryModels.*;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import jakarta.annotation.PreDestroy;

/** Consulta todas las tiendas de forma aislada; un fallo parcial no cancela las demás. */
@Service
public class StoreSearchService {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(StoreSearchService.class);
    private static final List<String> DISPLAY_ORDER = List.of("El Péndulo", "Gandhi", "Liverpool", "Sanborns", "Porrúa", "Panini");
    private final List<StoreClient> clients;
    private final DiscoveryService discovery;
    private final Duration timeout;
    /** Un hilo por tienda en curso: una tienda lenta no hace esperar turno a las demás. */
    private final ExecutorService executor = Executors.newCachedThreadPool(task -> {
        Thread thread = new Thread(task, "store-search");
        thread.setDaemon(true);
        return thread;
    });

    @Autowired
    public StoreSearchService(List<StoreClient> clients, DiscoveryService discovery,
            @Value("${discovery.store-timeout-seconds:20}") long timeoutSeconds) {
        this(clients, discovery, Duration.ofSeconds(timeoutSeconds));
    }

    StoreSearchService(List<StoreClient> clients, DiscoveryService discovery, Duration timeout) {
        this.clients = clients.stream().sorted(java.util.Comparator.comparingInt(c -> DISPLAY_ORDER.indexOf(c.name()))).toList();
        this.discovery = discovery;
        this.timeout = timeout;
    }

    /**
     * Busca un ISBN o título en cada cadena y devuelve su resultado por separado.
     *
     * @throws ResponseStatusException 400 si el ISBN o el identificador son inválidos y 404 si la obra
     *         no se ha descubierto; se valida una sola vez, antes de consultar cualquier tienda
     */
    public StoreSearch find(String workId, String isbn) {
        if (isbn != null && !isbn.isBlank() && Isbn.canonical(isbn).isBlank())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "El ISBN no tiene un dígito de control válido");
        discovery.work(workId);
        List<CompletableFuture<NamedStore>> pending = clients.stream().map(client -> CompletableFuture
                .supplyAsync(() -> new NamedStore(client.name(), client.find(workId, isbn)), executor)
                .orTimeout(timeout.toMillis(), TimeUnit.MILLISECONDS)
                .exceptionally(error -> unavailable(client, error))).toList();
        List<Offers> results = pending.stream().map(CompletableFuture::join)
                .sorted(java.util.Comparator.comparingInt(value -> DISPLAY_ORDER.indexOf(value.name())))
                .map(NamedStore::offers).toList();
        return new StoreSearch(results);
    }

    /** Registra la causa para diagnóstico y responde sin exponerla; un fallo nunca significa «agotado». */
    private NamedStore unavailable(StoreClient client, Throwable error) {
        Throwable cause = error instanceof CompletionException && error.getCause() != null ? error.getCause() : error;
        if (cause instanceof Error fatal) throw fatal;
        if (cause instanceof TimeoutException)
            LOG.warn("La tienda {} no respondió en {} s; se marca como no disponible", client.name(), timeout.toSeconds());
        else
            LOG.warn("La tienda {} falló de forma inesperada; se marca como no disponible", client.name(), cause);
        return new NamedStore(client.name(), new Offers(client.name(), "SOURCE_UNAVAILABLE", List.of(),
                List.of("No pudimos consultar esta tienda. Esto no significa que esté agotado."), null, false));
    }

    @PreDestroy
    void shutdown() { executor.shutdownNow(); }

    private record NamedStore(String name, Offers offers) {}
}
