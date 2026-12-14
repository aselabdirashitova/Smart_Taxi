package kg.smarttaxi.common.admin;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AdminPageContractTest {
    @Test
    void pageRequestUsesSafeDefaultsAndAcceptsUtcRange() {
        AdminPageRequest request = new AdminPageRequest(
                "driver", "AVAILABLE", Instant.parse("2026-01-01T00:00:00Z"),
                Instant.parse("2026-01-02T00:00:00Z"), null, null
        );

        assertEquals(0, request.page());
        assertEquals(25, request.size());
    }

    @Test
    void pageRequestRejectsOutOfBoundsPageSizeAndInvalidDateRange() {
        assertThrows(IllegalArgumentException.class,
                () -> new AdminPageRequest(null, null, null, null, -1, 25));
        assertThrows(IllegalArgumentException.class,
                () -> new AdminPageRequest(null, null, null, null, 0, 101));
        assertThrows(IllegalArgumentException.class,
                () -> new AdminPageRequest(null, null,
                        Instant.parse("2026-01-02T00:00:00Z"),
                        Instant.parse("2026-01-01T00:00:00Z"), 0, 25));
    }

    @Test
    void pageResponseCopiesItsItemsAndKeepsMetadata() {
        List<String> source = new ArrayList<>(List.of("item"));
        AdminPageResponse<String> response =
                new AdminPageResponse<>(source, 0, 25, 1, 1);
        source.add("later");

        assertEquals(List.of("item"), response.items());
        assertEquals(1, response.totalElements());
        assertThrows(UnsupportedOperationException.class,
                () -> response.items().add("mutation"));
    }
}
