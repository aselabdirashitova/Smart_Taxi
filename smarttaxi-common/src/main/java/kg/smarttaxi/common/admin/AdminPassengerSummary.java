package kg.smarttaxi.common.admin;

/** Passenger contact and registration fields for the ADMIN directory. */
public record AdminPassengerSummary(
        long id,
        String fullName,
        String phone,
        String email,
        String registeredAt
) { }
