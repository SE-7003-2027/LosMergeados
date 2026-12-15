
package mx.losmergeados.recomendador.book;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/** Da acceso a las obras persistidas y permite localizar importaciones por su identificador externo. */
@Repository
public interface BookRepository
        extends JpaRepository<BookEntity, Long> {

    Optional<BookEntity> findBySourceId(String sourceId);
}
