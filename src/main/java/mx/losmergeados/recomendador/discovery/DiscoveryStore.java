package mx.losmergeados.recomendador.discovery;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Caché bibliográfica persistente; almacena datos externos sin inventar estatus del catálogo local. */
@Repository
public class DiscoveryStore {
    private final JdbcTemplate jdbc;

    public DiscoveryStore(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    /** Conserva también la fecha original cuando se sirve un dato de caché. */
    public record Snapshot(String payload, Instant observedAt) {}

    /** Busca una respuesta vigente o una copia histórica si maxAge es nulo. */
    public Optional<Snapshot> get(String key, Duration maxAge) {
        return jdbc.query("SELECT payload, observed_at FROM discovery_cache WHERE cache_key = ?",
                (rs, row) -> new Snapshot(rs.getString(1), rs.getTimestamp(2).toInstant()), key)
                .stream().filter(s -> maxAge == null || s.observedAt().plus(maxAge).isAfter(Instant.now())).findFirst();
    }

    /** Actualiza por clave estable; sincroniza escrituras de la instancia para evitar carreras locales. */
    public synchronized void put(String key, String payload, Instant at) {
        int changed = jdbc.update("UPDATE discovery_cache SET payload = ?, observed_at = ? WHERE cache_key = ?",
                payload, Timestamp.from(at), key);
        if (changed == 0) jdbc.update("INSERT INTO discovery_cache(cache_key, payload, observed_at) VALUES (?, ?, ?)",
                key, payload, Timestamp.from(at));
    }
}
