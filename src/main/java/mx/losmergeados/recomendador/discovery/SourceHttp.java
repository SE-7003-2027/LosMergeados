package mx.losmergeados.recomendador.discovery;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** HTTP acotado para fuentes seleccionadas; no acepta destinos arbitrarios del usuario. */
@Component
public class SourceHttp {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(SourceHttp.class);
    private final java.util.concurrent.ConcurrentMap<String, Object> hostLocks = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.ConcurrentMap<String, Long> nextRequestByHost = new java.util.concurrent.ConcurrentHashMap<>();
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4))
            .followRedirects(HttpClient.Redirect.NEVER).build();
    private final int timeout;

    public SourceHttp(@Value("${discovery.http-timeout-seconds:10}") int timeout) { this.timeout = timeout; }

    /** Limita a una petición externa por segundo y 3 MB por respuesta; los errores nunca son «agotado». */
    public String get(String url) {
        URI uri = URI.create(url);
        String host = uri.getHost();
        Object lock = hostLocks.computeIfAbsent(host, ignored -> new Object());
        synchronized (lock) {
            try {
                long delay = nextRequestByHost.getOrDefault(host, 0L) - System.currentTimeMillis();
                if (delay > 0) Thread.sleep(delay);
                nextRequestByHost.put(host, System.currentTimeMillis() + 1000);
                var request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(timeout))
                        .header("User-Agent", "LosMergeados/0.3 (catalogo universitario; consulta limitada)")
                        .header("Accept", "application/json, text/html;q=0.9").GET().build();
                var response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
                try (InputStream input = response.body()) {
                    if (response.statusCode() != 200) throw new IOException("HTTP " + response.statusCode());
                    byte[] bytes = input.readNBytes(3_000_001);
                    if (bytes.length > 3_000_000) throw new IOException("Respuesta demasiado grande");
                    return new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new SourceUnavailable("Consulta interrumpida", e);
            } catch (IOException | IllegalArgumentException e) {
                LOG.warn("Fallo de consulta a {}: {}", host, e.toString());
                throw new SourceUnavailable("No se pudo consultar la fuente", e);
            }
        }
    }

    /** Falla de transporte controlada, sin divulgar detalles de infraestructura al usuario. */
    public static class SourceUnavailable extends RuntimeException {
        public SourceUnavailable(String message, Throwable cause) { super(message, cause); }
    }
}
