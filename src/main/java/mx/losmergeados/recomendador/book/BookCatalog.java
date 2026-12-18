
package mx.losmergeados.recomendador.book;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import mx.losmergeados.recomendador.book.source.OpenLibraryBook;

/** Consulta el catálogo local e importa obras de Open Library por su identificador externo. */
@Service
public class BookCatalog {

    private final BookRepository repository;

    public BookCatalog(BookRepository repository) {
        this.repository = repository;
    }

    public List<Book> list(
            Format format,
            PublicationStatus status) {

        return list(format, status, null);
    }

    public List<Book> list(
            Format format,
            PublicationStatus status,
            String query) {

        String search = normalize(
            query == null ? "" : query.trim()
        );

        return repository.findAll()
            .stream()
            .map(BookEntity::toBook)
            .filter(book ->
                format == null || book.format() == format)
            .filter(book ->
                status == null || book.status() == status)
            .filter(book ->
                search.isEmpty() ||
                normalize(
                    book.title() + " " +
                    book.author() + " " +
                    book.genre()
                ).contains(search)
            )
            .toList();
    }

    /**
     * Busca una obra por su identificador local.
     *
     * @param id identificador de la obra
     * @return la obra, si existe
     */
    public Optional<Book> findById(long id) {
        return repository.findById(id)
            .map(BookEntity::toBook);
    }

    /**
     * Guarda una obra externa o recupera la obra ya importada con el mismo
     * identificador de Open Library.
     *
     * @param externalBook datos de la obra externa
     * @param format formato asignado al guardar una obra nueva
     * @param status estatus asignado al guardar una obra nueva
     * @return obra en el catálogo local
     * @throws IllegalArgumentException si falta el identificador externo
     *     o un dato requerido al crear la obra
     */
    @Transactional
    public Book importFromOpenLibrary(
            OpenLibraryBook externalBook,
            Format format,
            PublicationStatus status) {

        if (externalBook == null ||
                externalBook.sourceId() == null ||
                externalBook.sourceId().isBlank()) {
            throw new IllegalArgumentException(
                "La obra debe tener un identificador de Open Library."
            );
        }

        String sourceId = externalBook.sourceId().trim();

        Optional<BookEntity> existing =
            repository.findBySourceId(sourceId);

        if (existing.isPresent()) {
            return existing.get().toBook();
        }

        if (format == null || status == null) {
            throw new IllegalArgumentException(
                "El formato y el estatus son obligatorios."
            );
        }

        String author = externalBook.authors().isEmpty()
            ? "Desconocido"
            : String.join(", ", externalBook.authors());

        String genre = externalBook.subjects().isEmpty()
            ? "Sin clasificar"
            : externalBook.subjects().get(0);

        BookEntity entity = new BookEntity(
            externalBook.title(),
            author,
            genre,
            format,
            status,
            sourceId
        );

        return repository.save(entity).toBook();
    }

    private static String normalize(String value) {
        return Normalizer
            .normalize(value, Normalizer.Form.NFD)
            .replaceAll("\\p{M}+", "")
            .toLowerCase(Locale.ROOT);
    }
}
