package kg.smarttaxi.backend.auth;

import kg.smarttaxi.backend.auth.dto.AuthResponse;
import kg.smarttaxi.backend.auth.dto.RegisterRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import kg.smarttaxi.backend.auth.dto.LoginRequest;
import kg.smarttaxi.backend.auth.dto.LoginResponse;

import java.util.Locale;

@Service
public class AuthService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JdbcTemplate jdbcTemplate;
    private final JwtService jwtService;

    public AuthService(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            JdbcTemplate jdbcTemplate,
            JwtService jwtService
    ) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jdbcTemplate = jdbcTemplate;
        this.jwtService = jwtService;
    }

    @Transactional
    public AuthResponse register(RegisterRequest request) {
        if (request == null
                || request.fullName() == null
                || request.phone() == null
                || request.password() == null
                || request.role() == null) {
            throw new IllegalArgumentException("Заполните обязательные поля");
        }

        String fullName = request.fullName().trim();
        String phone = request.phone().trim();
        String password = request.password();
        String role = request.role().trim().toUpperCase(Locale.ROOT);

        String email = request.email() == null || request.email().isBlank()
                ? null
                : request.email().trim().toLowerCase(Locale.ROOT);

        if (fullName.isBlank()) {
            throw new IllegalArgumentException("Укажите имя");
        }

        if (!phone.matches("^\\+?[0-9]{9,15}$")) {
            throw new IllegalArgumentException("Некорректный номер телефона");
        }

        if (password.length() < 8) {
            throw new IllegalArgumentException("Пароль должен содержать минимум 8 символов");
        }

        if (!role.equals("PASSENGER")) {
            throw new IllegalArgumentException(
                    "Самостоятельная регистрация доступна только пассажирам"
            );
        }

        if (email != null && !email.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) {
            throw new IllegalArgumentException("Некорректный email");
        }

        if (userRepository.existsByPhone(phone)) {
            throw new IllegalArgumentException("Этот номер телефона уже зарегистрирован");
        }

        if (email != null && userRepository.existsByEmail(email)) {
            throw new IllegalArgumentException("Этот email уже зарегистрирован");
        }

        User user = new User(
                fullName,
                phone,
                email,
                passwordEncoder.encode(password),
                role
        );

        user = userRepository.saveAndFlush(user);


        return new AuthResponse(
                user.getId(),
                user.getFullName(),
                user.getPhone(),
                user.getEmail(),
                user.getRole(),
                "Регистрация успешно завершена"
        );
    }
    public LoginResponse login(LoginRequest request) {
        if (request == null
                || request.phone() == null
                || request.password() == null) {
            throw new IllegalArgumentException("Введите телефон и пароль");
        }

        String phone = request.phone().trim();

        User user = userRepository.findByPhone(phone)
                .orElseThrow(() ->
                        new IllegalArgumentException("Неверный телефон или пароль"));

        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new IllegalArgumentException("Неверный телефон или пароль");
        }

        String token = jwtService.generateToken(user);

        return new LoginResponse(
                user.getId(),
                user.getFullName(),
                user.getPhone(),
                user.getRole(),
                token,
                "Вход выполнен успешно"
        );
    }
}