package kg.smarttaxi.common.admin;

public record AdminComplaintSummary(
        long id,
        long driverId,
        String status,
        String createdAt
) { }
