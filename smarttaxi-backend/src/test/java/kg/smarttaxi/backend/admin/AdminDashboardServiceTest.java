package kg.smarttaxi.backend.admin;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AdminDashboardServiceTest {
    @Mock JdbcTemplate jdbcTemplate;
    @InjectMocks AdminDashboardService service;

    @Test
    void mapsDatabaseAggregatesAndDoesNotInventRevenue() {
        when(jdbcTemplate.queryForMap(anyString())).thenReturn(Map.of(
                "passengers", 12L,
                "drivers", 5L,
                "active_drivers", 3L,
                "orders", 41L,
                "completed_trips", 28L,
                "cancelled_trips", 4L,
                "new_complaints", 2L,
                "in_review_complaints", 1L
        ));

        var summary = service.summary();

        assertEquals(12, summary.passengers());
        assertEquals(5, summary.drivers());
        assertEquals(3, summary.activeDrivers());
        assertEquals(41, summary.orders());
        assertEquals(28, summary.completedTrips());
        assertEquals(4, summary.cancelledTrips());
        assertEquals(2, summary.newComplaints());
        assertEquals(1, summary.inReviewComplaints());
        assertNull(summary.totalRevenue());
        assertFalse(summary.revenueAvailable());
    }

    @Test
    void emptyTablesReturnZeroCounts() {
        when(jdbcTemplate.queryForMap(anyString())).thenReturn(Map.of(
                "passengers", 0L,
                "drivers", 0L,
                "active_drivers", 0L,
                "orders", 0L,
                "completed_trips", 0L,
                "cancelled_trips", 0L,
                "new_complaints", 0L,
                "in_review_complaints", 0L
        ));

        var summary = service.summary();

        assertEquals(0, summary.passengers());
        assertEquals(0, summary.drivers());
        assertEquals(0, summary.activeDrivers());
        assertEquals(0, summary.orders());
        assertEquals(0, summary.completedTrips());
        assertEquals(0, summary.cancelledTrips());
        assertEquals(0, summary.newComplaints());
        assertEquals(0, summary.inReviewComplaints());
    }

    @Test
    void aggregateQueryUsesIndependentCountsWithoutFanoutJoins() {
        when(jdbcTemplate.queryForMap(anyString())).thenReturn(Map.of(
                "passengers", 0L,
                "drivers", 0L,
                "active_drivers", 0L,
                "orders", 0L,
                "completed_trips", 0L,
                "cancelled_trips", 0L,
                "new_complaints", 0L,
                "in_review_complaints", 0L
        ));
        service.summary();

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate).queryForMap(sql.capture());
        String query = sql.getValue().toLowerCase();
        assertEquals(8, occurrences(query, "(select count(*)"));
        assertFalse(query.contains("payments"));
        assertFalse(query.contains("join trips"));
        assertFalse(query.contains("join complaints"));
        assertFalse(query.contains("join orders"));
    }

    private int occurrences(String value, String token) {
        int count = 0;
        int index = 0;
        while ((index = value.indexOf(token, index)) >= 0) {
            count++;
            index += token.length();
        }
        return count;
    }
}
