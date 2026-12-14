package kg.smarttaxi.client.auth;

public record LoginResponse(
        long id,
        String fullName,
        String phone,
        String role,
        String token,
        String message
) {
}
