package mx.losmergeados.recomendador.discovery;

import static mx.losmergeados.recomendador.discovery.DiscoveryModels.*;
import static mx.losmergeados.recomendador.discovery.DiscoveryService.normalize;
import java.time.Instant;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/** Recomienda contenido usando señales recientes; mantiene separado el recomendador por ficha existente. */
@Service
public class PersonalRecommendationService {
    private final DiscoveryService discovery;
    private final SearchHistoryService history;

    public PersonalRecommendationService(DiscoveryService discovery, SearchHistoryService history) {
        this.discovery = discovery; this.history = history;
    }

    /** Genera candidatos externos con un máximo de dos consultas adicionales de intereses. */
    public Recommendations recommend(String owner) {
        List<HistoryItem> signals = owner == null ? List.of() : history.signals(owner);
        Map<String, Work> selected = new HashMap<>();
        signals.stream().map(HistoryItem::workId).filter(Objects::nonNull).distinct().forEach(id -> {
            try { selected.put(id, discovery.work(id)); } catch (ResponseStatusException ignored) { /* Referencia ya no disponible. */ }
        });
        Map<String, Work> candidates = new LinkedHashMap<>();
        var general = discovery.explore("", "ALL", 1);
        general.items().forEach(w -> candidates.put(w.id(), w));
        Set<String> seeds = new LinkedHashSet<>();
        for (HistoryItem signal : signals) {
            Work work = selected.get(signal.workId());
            String seed = work != null && !work.authors().isEmpty()
                    ? "author:\"" + work.authors().get(0).replace("\"", "") + "\""
                    : signal.query();
            seeds.add(seed);
            if (seeds.size() == 2) break;
        }
        List<String> notices = new ArrayList<>(general.notices());
        for (String seed : seeds) {
            var page = discovery.search(seed, 1);
            notices.addAll(page.notices());
            page.items().forEach(w -> candidates.put(w.id(), w));
        }
        var ranked = rank(signals, selected, new ArrayList<>(candidates.values()), Instant.now());
        boolean personal = ranked.stream().anyMatch(s -> s.score() > 0);
        return new Recommendations(personal ? "PERSONAL" : "GENERAL", ranked, notices.stream().distinct().toList());
    }

    /**
     * Puntúa señales con vida media de 30 días y tope de una señal por consulta/obra/día.
     * Seleccionar una obra pesa autor=5 y tema=2; una consulta textual aporta hasta 1.
     * Reserva hasta tres lugares de doce para explorar y limita a dos obras por autor.
     */
    public static List<Suggestion> rank(List<HistoryItem> signals, Map<String, Work> selected,
            List<Work> candidates, Instant now) {
        Map<String, Double> authors = new HashMap<>(), subjects = new HashMap<>(), queries = new HashMap<>();
        Set<String> seen = new HashSet<>();
        for (HistoryItem signal : signals) {
            String key = normalize(signal.query()) + ":" + signal.workId() + ":" + signal.createdAt().toString().substring(0, 10);
            if (!seen.add(key)) continue;
            double age = Math.max(0, java.time.Duration.between(signal.createdAt(), now).toSeconds() / 86400.0);
            double weight = Math.pow(0.5, age / 30.0);
            Work work = selected.get(signal.workId());
            if (work != null) {
                work.authors().stream().filter(PersonalRecommendationService::meaningful).forEach(a -> authors.merge(normalize(a), 5 * weight, Double::sum));
                work.subjects().stream().filter(PersonalRecommendationService::meaningful).limit(6).forEach(s -> subjects.merge(normalize(s), 2 * weight, Double::sum));
            } else if (normalize(signal.query()).length() >= 3) queries.merge(normalize(signal.query()), weight, Double::sum);
        }
        List<Suggestion> scored = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (Work w : candidates) {
            if (selected.containsKey(w.id()) || !ids.add(w.id())) continue;
            double score = 0;
            List<String> reasons = new ArrayList<>();
            for (String author : w.authors()) if (authors.containsKey(normalize(author))) {
                score += Math.min(15, authors.get(normalize(author))); reasons.add("Por tus lecturas de " + author);
            }
            for (String subject : w.subjects()) if (subjects.containsKey(normalize(subject))) {
                score += Math.min(6, subjects.get(normalize(subject))); if (reasons.size() < 2) reasons.add("Relacionado con " + subject);
            }
            String text = normalize(w.title() + " " + String.join(" ", w.authors()) + " " + String.join(" ", w.subjects()));
            for (var q : queries.entrySet()) if (text.contains(q.getKey())) {
                score += Math.min(3, q.getValue()); if (reasons.size() < 2) reasons.add("Por tu búsqueda «" + q.getKey() + "»");
            }
            scored.add(new Suggestion(w, score, reasons.isEmpty() ? List.of("Para descubrir algo diferente") : reasons.stream().distinct().limit(2).toList()));
        }
        scored.sort(Comparator.comparingDouble(Suggestion::score).reversed().thenComparing(s -> s.work().title()));
        List<Suggestion> result = new ArrayList<>();
        Map<String, Integer> authorCounts = new HashMap<>();
        for (Suggestion s : scored) {
            if (s.score() <= 0 || result.size() >= 9) continue;
            addDiverse(result, authorCounts, s);
        }
        for (Suggestion s : scored) {
            if (result.size() >= 12) break;
            if (!result.contains(s) && s.score() == 0) addDiverse(result, authorCounts, s);
        }
        for (Suggestion s : scored) {
            if (result.size() >= 12) break;
            if (!result.contains(s)) addDiverse(result, authorCounts, s);
        }
        return result;
    }

    private static void addDiverse(List<Suggestion> result, Map<String, Integer> counts, Suggestion s) {
        String author = s.work().authors().stream().findFirst().map(DiscoveryService::normalize).orElse("");
        if (!author.isBlank() && counts.getOrDefault(author, 0) >= 2) return;
        result.add(s);
        if (!author.isBlank()) counts.merge(author, 1, Integer::sum);
    }
    private static boolean meaningful(String value) {
        return value != null && !value.isBlank() && !Set.of("desconocido", "sin clasificar", "unknown").contains(normalize(value));
    }
}
