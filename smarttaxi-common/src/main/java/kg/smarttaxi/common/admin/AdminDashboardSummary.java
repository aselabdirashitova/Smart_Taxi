package kg.smarttaxi.common.admin;

import java.math.BigDecimal;

/** Aggregate-only dashboard response; contains no user-level data. */
public record AdminDashboardSummary(
        long passengers,
        long drivers,
        long activeDrivers,
        long orders,
        long completedTrips,
        long cancelledTrips,
        long newComplaints,
        long inReviewComplaints,
        BigDecimal totalRevenue,
        boolean revenueAvailable,
        String revenueUnavailableReason
) { }
