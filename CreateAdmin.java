import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import java.io.Console;

public class CreateAdmin {
    public static void main(String[] args) {
        Console console = System.console();

        if (console == null) {
            System.out.println("Запусти программу непосредственно в Terminal.");
            return;
        }

        String password = new String(console.readPassword("Пароль администратора: "));

        if (password.length() < 8) {
            System.out.println("Минимум 8 символов.");
            return;
        }

        System.out.println(new BCryptPasswordEncoder().encode(password));
    }
}
