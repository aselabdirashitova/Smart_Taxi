package kg.smarttaxi.backend.auth.dto;

public record RegisterRequest(
        String fullName,
        String phone,
        String email,
        String password,
        String role
) {
}