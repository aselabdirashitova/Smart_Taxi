package kg.smarttaxi.backend.auth.dto;

public record AuthResponse(
        Long id,
        String fullName,
        String phone,
        String email,
        String role,
        String message
) {
}