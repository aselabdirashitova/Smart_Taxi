package kg.smarttaxi.client.auth;

public record LoginRequest(
        String phone,
        String password
) {
}
