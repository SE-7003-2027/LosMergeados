package mx.losmergeados.recomendador.book;

/**
 * Representa una obra del catálogo (libro, cómic o manga).
 *
 * <p>Expone los datos públicos de una obra persistida en {@link BookEntity}.
 *
 * @param id     identificador único
 * @param title  título de la obra
 * @param author nombre del autor o autora
 * @param genre  género principal (ej. "Fantasía", "Thriller", "Superhéroes")
 * @param format formato de la obra
 * @param status estatus de publicación
 */
public record Book(
        Long id,
        String title,
        String author,
        String genre,
        Format format,
        PublicationStatus status
) {}
