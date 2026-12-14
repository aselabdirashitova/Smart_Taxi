package kg.smarttaxi.driver.auth;

public final class DriverSession {

    private static volatile Session current;

    private DriverSession() {
    }

    public static void start(
            String token,
            long userId,
            String fullName,
            String phone,
            String role
    ) {
        if (token == null || token.isBlank()) {
            throw new IllegalArgumentException("Токен отсутствует");
        }

        if (!"DRIVER".equalsIgnoreCase(role)) {
            throw new IllegalArgumentException(
                    "Вход разрешён только для водителей"
            );
        }

        current = new Session(token, userId, fullName, phone, role);
    }

    public static String getToken() {
        return current == null ? null : current.token();
    }

    public static long getUserId() {
        return current == null ? -1 : current.userId();
    }

    public static String getFullName() {
        return current == null ? null : current.fullName();
    }

    public static String getPhone() {
        return current == null ? null : current.phone();
    }

    public static boolean isAuthenticated() {
        return getToken() != null;
    }

    public static void clear() {
        current = null;
    }

    private record Session(
            String token,
            long userId,
            String fullName,
            String phone,
            String role
    ) {
    }
}
