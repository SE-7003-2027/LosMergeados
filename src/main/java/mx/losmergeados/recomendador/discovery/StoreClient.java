package mx.losmergeados.recomendador.discovery;

import static mx.losmergeados.recomendador.discovery.DiscoveryModels.Offers;

/** Consulta una fuente comercial y devuelve únicamente señales visibles en sus fichas públicas. */
public interface StoreClient {
    /** Identificador legible de la cadena. */
    String name();

    /** Busca por ISBN cuando se proporciona, o usa el título como consulta de candidatos. */
    Offers find(String workId, String isbn);
}
