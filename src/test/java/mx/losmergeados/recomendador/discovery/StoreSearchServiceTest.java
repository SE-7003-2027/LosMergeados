package mx.losmergeados.recomendador.discovery;

import static mx.losmergeados.recomendador.discovery.DiscoveryModels.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiFunction;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

/** Valida una sola vez antes de consultar tiendas y aísla fallos y lentitud de cada una. */
class StoreSearchServiceTest {
    private final DiscoveryService discovery = mock(DiscoveryService.class);
    private final AtomicInteger calls = new AtomicInteger();
    private final CountDownLatch release = new CountDownLatch(1);
    private final Logger logger = (Logger) LoggerFactory.getLogger(StoreSearchService.class);
    private final ListAppender<ILoggingEvent> logs = new ListAppender<>();
    private StoreSearchService service;

    @BeforeEach void attachLogs() { logs.start(); logger.addAppender(logs); }

    @AfterEach void cleanUp() {
        release.countDown();
        logger.detachAppender(logs);
        if (service != null) service.shutdown();
    }

    private StoreClient store(String name, BiFunction<String, String, Offers> answer) {
        return new StoreClient() {
            @Override public String name() { return name; }
            @Override public Offers find(String workId, String isbn) { calls.incrementAndGet(); return answer.apply(workId, isbn); }
        };
    }

    private StoreClient observed(String name) {
        return store(name, (workId, isbn) -> new Offers(name, "OBSERVED", List.of(), List.of(), null, false));
    }

    private StoreSearchService service(Duration timeout, StoreClient... clients) {
        service = new StoreSearchService(List.of(clients), discovery, timeout);
        return service;
    }

    @Test void invalidIsbnIsRejectedOnceWithoutQueryingStores() {
        var search = service(Duration.ofSeconds(5), observed("El Péndulo"), observed("Gandhi"));
        var error = assertThrows(ResponseStatusException.class, () -> search.find("OL1W", "9780156012196"));
        assertEquals(HttpStatus.BAD_REQUEST, error.getStatusCode());
        assertEquals("El ISBN no tiene un dígito de control válido", error.getReason());
        assertEquals(0, calls.get());
        verifyNoInteractions(discovery);
    }

    @Test void unknownWorkIsRejectedOnceWithoutQueryingStores() {
        when(discovery.work("OL999W")).thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "Primero busca la obra para descubrir sus datos"));
        var search = service(Duration.ofSeconds(5), observed("El Péndulo"), observed("Gandhi"));
        var error = assertThrows(ResponseStatusException.class, () -> search.find("OL999W", "9780156012195"));
        assertEquals(HttpStatus.NOT_FOUND, error.getStatusCode());
        assertEquals(0, calls.get());
    }

    @Test void blankIsbnStillSearchesByTitle() {
        var result = service(Duration.ofSeconds(5), observed("El Péndulo"), observed("Gandhi")).find("OL1W", " ");
        assertEquals(List.of("OBSERVED", "OBSERVED"), result.stores().stream().map(Offers::status).toList());
        verify(discovery).work("OL1W");
    }

    @Test void unexpectedFailureIsLoggedAndOtherStoresStillAnswer() {
        var failure = new IllegalStateException("selector roto");
        var result = service(Duration.ofSeconds(5), observed("El Péndulo"),
                store("Gandhi", (workId, isbn) -> { throw failure; }), observed("Liverpool")).find("OL1W", "0156012197");

        assertEquals(List.of("El Péndulo", "Gandhi", "Liverpool"), result.stores().stream().map(Offers::source).toList());
        assertEquals(List.of("OBSERVED", "SOURCE_UNAVAILABLE", "OBSERVED"), result.stores().stream().map(Offers::status).toList());
        ILoggingEvent event = logs.list.stream().filter(e -> e.getLevel() == Level.WARN).findFirst().orElseThrow();
        assertTrue(event.getFormattedMessage().contains("Gandhi"), event.getFormattedMessage());
        assertNotNull(event.getThrowableProxy());
        assertEquals(IllegalStateException.class.getName(), event.getThrowableProxy().getClassName());
        assertEquals("selector roto", event.getThrowableProxy().getMessage());
    }

    @Test void timeoutMarksOnlyTheSlowStoreAsUnavailable() {
        StoreClient slow = store("Sanborns", (workId, isbn) -> {
            try { release.await(10, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            return new Offers("Sanborns", "OBSERVED", List.of(), List.of(), null, false);
        });
        long start = System.nanoTime();
        var result = service(Duration.ofMillis(300), observed("El Péndulo"), slow, observed("Gandhi")).find("OL1W", "0156012197");
        long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);

        assertEquals(List.of("El Péndulo", "Gandhi", "Sanborns"), result.stores().stream().map(Offers::source).toList());
        assertEquals(List.of("OBSERVED", "OBSERVED", "SOURCE_UNAVAILABLE"), result.stores().stream().map(Offers::status).toList());
        assertTrue(elapsedMillis < 5_000, "La tienda lenta retrasó la respuesta " + elapsedMillis + " ms");
        assertTrue(logs.list.stream().anyMatch(e -> e.getLevel() == Level.WARN && e.getFormattedMessage().contains("Sanborns")));
    }
}
