package kg.smarttaxi.admin.auth;

public final class AdminSession {

    private static String token;
    private static Long userId;
    private static String fullName;
    private static String phone;

    private AdminSession() {
    }

    public static void start(
            Long id,
            String name,
            String userPhone,
            String userToken,
            String role
    ) {
        if (!"ADMIN".equalsIgnoreCase(role)) {
            throw new IllegalArgumentException(
                    "Доступ разрешён только администраторам"
            );
        }

        if (userToken == null || userToken.isBlank()) {
            throw new IllegalArgumentException("Не получен токен авторизации");
        }

        userId = id;
        fullName = name;
        phone = userPhone;
        token = userToken;
    }

    public static String getToken() {
        return token;
    }

    public static Long getUserId() {
        return userId;
    }

    public static String getFullName() {
        return fullName;
    }

    public static String getPhone() {
        return phone;
    }

    public static boolean isAuthenticated() {
        return token != null && !token.isBlank();
    }

    public static void clear() {
        token = null;
        userId = null;
        fullName = null;
        phone = null;
    }
}
