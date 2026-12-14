package kg.smarttaxi.backend.auth.dto;

public record LoginRequest(
        String phone,
        String password
) {
}