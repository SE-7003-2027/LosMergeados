package mx.losmergeados.recomendador.discovery;

import static mx.losmergeados.recomendador.discovery.DiscoveryModels.*;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** Historial aislado por la identidad autenticada; nunca recibe un propietario desde el formulario. */
@Service
public class SearchHistoryService {
    private final JdbcTemplate jdbc;
    private final DiscoveryService discovery;
    private final int days;
    private final int maxEvents;

    public SearchHistoryService(JdbcTemplate jdbc, DiscoveryService discovery,
            @Value("${discovery.history-days:90}") int days,
            @Value("${discovery.history-max-events:200}") int maxEvents) {
        this.jdbc = jdbc; this.discovery = discovery; this.days = days; this.maxEvents = maxEvents;
    }

    /** La ausencia de preferencia conserva el registro habilitado en la cuenta. */
    public boolean enabled(String owner) {
        return jdbc.query("SELECT enabled FROM search_preferences WHERE username = ?", (rs, row) -> rs.getBoolean(1), owner)
                .stream().findFirst().orElse(true);
    }

    /** Devuelve hasta veinte eventos por página, después de aplicar la retención configurada. */
    @Transactional
    public History history(String owner, int page) {
        if (page < 1 || page > 100) throw bad("Página inválida");
        prune(owner);
        var rows = jdbc.query("SELECT query_text, work_id, created_at FROM search_history WHERE username = ? ORDER BY created_at DESC, id DESC LIMIT 21 OFFSET ?",
                (rs, n) -> new HistoryItem(rs.getString(1), rs.getString(2), rs.getTimestamp(3).toInstant()), owner, (page - 1) * 20);
        return new History(enabled(owner), rows.stream().limit(20).toList(), page, rows.size() > 20);
    }

    /** Registra una acción con clave idempotente; una selección debe referirse a una obra ya descubierta. */
    @Transactional
    public synchronized void record(String owner, SearchEvent event) {
        if (!enabled(owner)) return;
        if (event == null || event.eventKey() == null || !event.eventKey().matches("[a-zA-Z0-9_-]{8,80}")) throw bad("Identificador de evento inválido");
        String query = DiscoveryService.normalize(event.query());
        if (query.isBlank() || query.length() > 200) throw bad("La búsqueda debe tener entre 1 y 200 caracteres");
        if (event.workId() != null) discovery.work(event.workId());
        prune(owner);
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM search_history WHERE username = ? AND event_key = ?", Integer.class, owner, event.eventKey());
        if (count != null && count > 0) return;
        jdbc.update("INSERT INTO search_history(username, event_key, query_text, work_id, created_at) VALUES (?, ?, ?, ?, ?)",
                owner, event.eventKey(), query, event.workId(), Timestamp.from(Instant.now()));
        var ids = jdbc.queryForList("SELECT id FROM search_history WHERE username = ? ORDER BY created_at DESC, id DESC", Long.class, owner);
        ids.stream().skip(maxEvents).forEach(id -> jdbc.update("DELETE FROM search_history WHERE id = ? AND username = ?", id, owner));
    }

    /** El borrado elimina las señales utilizadas por el perfil en la siguiente consulta. */
    public void clear(String owner) { jdbc.update("DELETE FROM search_history WHERE username = ?", owner); }

    /** Guarda la preferencia. Desactivar impide registrar eventos y usar el historial para personalizar. */
    @Transactional
    public synchronized void preference(String owner, boolean enabled) {
        if (jdbc.update("UPDATE search_preferences SET enabled = ? WHERE username = ?", enabled, owner) == 0)
            jdbc.update("INSERT INTO search_preferences(username, enabled) VALUES (?, ?)", owner, enabled);
    }

    /** Entrega señales vigentes de la cuenta para calcular el perfil, sin exposición pública. */
    @Transactional
    public java.util.List<HistoryItem> signals(String owner) {
        if (!enabled(owner)) return java.util.List.of();
        prune(owner);
        return jdbc.query("SELECT query_text, work_id, created_at FROM search_history WHERE username = ? ORDER BY created_at DESC, id DESC LIMIT ?",
                (rs, n) -> new HistoryItem(rs.getString(1), rs.getString(2), rs.getTimestamp(3).toInstant()), owner, maxEvents);
    }

    private void prune(String owner) {
        jdbc.update("DELETE FROM search_history WHERE username = ? AND created_at < ?", owner,
                Timestamp.from(Instant.now().minus(Duration.ofDays(days))));
    }
    private static ResponseStatusException bad(String text) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, text); }
}
