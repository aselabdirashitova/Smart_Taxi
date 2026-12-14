package kg.smarttaxi.backend.auth.dto;

public record LoginResponse(
        Long id,
        String fullName,
        String phone,
        String role,
        String token,
        String message
) {
}