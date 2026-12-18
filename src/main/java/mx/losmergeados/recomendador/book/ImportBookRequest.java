
package mx.losmergeados.recomendador.book;

import mx.losmergeados.recomendador.book.source.OpenLibraryBook;

/**
 * Datos para incorporar al catálogo una obra de Open Library.
 *
 * @param book obra seleccionada en la fuente externa
 * @param format formato de catálogo asignado a la obra
 * @param status estatus de publicación asignado a la obra
 */
public record ImportBookRequest(
        OpenLibraryBook book,
        Format format,
        PublicationStatus status
) {
}
