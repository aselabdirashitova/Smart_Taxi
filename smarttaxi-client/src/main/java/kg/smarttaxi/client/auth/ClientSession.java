package kg.smarttaxi.client.auth;

/**
 * Текущая сессия пассажирского приложения.
 * Токен хранится только в памяти.
 */
public final class ClientSession {

    private static volatile Session current;

    private ClientSession() {
    }

    public static void start(
            String token,
            long userId,
            String fullName,
            String phone,
            String role
    ) {
        if (token == null || token.isBlank()) {
            throw new IllegalArgumentException("Токен авторизации отсутствует");
        }

        current = new Session(token, userId, fullName, phone, role);
    }

    public static String getToken() {
        Session session = current;
        return session == null ? null : session.token();
    }

    public static long getUserId() {
        Session session = current;
        return session == null ? -1 : session.userId();
    }

    public static String getFullName() {
        Session session = current;
        return session == null ? null : session.fullName();
    }

    public static String getPhone() {
        Session session = current;
        return session == null ? null : session.phone();
    }

    public static String getRole() {
        Session session = current;
        return session == null ? null : session.role();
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
