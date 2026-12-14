package kg.smarttaxi.client;

import javafx.animation.FadeTransition;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.*;
import javafx.scene.shape.SVGPath;
import javafx.util.Duration;

/** Presentation helpers only: a single outline icon family and shared spacing. */
final class ClientUi {
    private ClientUi() { }

    static Label text(String value, String style) {
        Label label = new Label(value);
        label.getStyleClass().add(style);
        label.setWrapText(true);
        label.setMinWidth(0);
        label.setMinHeight(Region.USE_PREF_SIZE);
        return label;
    }

    static Region spacer() {
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        VBox.setVgrow(spacer, Priority.ALWAYS);
        return spacer;
    }

    static StackPane icon(String name) {
        String path = switch (name) {
            case "car" -> "M4 15V10L6 5H18L20 10V15 M4 10H20 M7 14H8 M16 14H17 M5 15V19H8V16H16V19H19V15";
            case "star" -> "M12 3L14.8 8.7L21 9.6L16.5 14L17.6 20.2L12 17.3L6.4 20.2L7.5 14L3 9.6L9.2 8.7Z";
            case "wallet" -> "M4 7V5H19V8 M4 7H20V20H4Z M20 12H15V16H20 M17 14H17.2";
            case "route" -> "M6 5A2 2 0 1 1 5.99 5 M18 15A2 2 0 1 1 17.99 15 M8 5H15A4 4 0 0 1 15 13H9A4 4 0 0 0 9 21H16";
            case "gps" -> "M12 2V5 M12 19V22 M2 12H5 M19 12H22 M12 5A7 7 0 1 1 11.99 5 M12 9A3 3 0 1 1 11.99 9";
            case "refresh" -> "M20 9A8 8 0 0 0 6 6L3 9 M3 4V9H8 M4 15A8 8 0 0 0 18 18L21 15 M21 20V15H16";
            case "exit" -> "M10 4H4V20H10 M9 12H21 M17 8L21 12L17 16";
            case "arrow" -> "M4 12H20 M14 6L20 12L14 18";
            case "check" -> "M5 12L10 17L20 7";
            case "lock" -> "M7 10V7A5 5 0 0 1 17 7V10 M5 10H19V21H5Z M12 14V17";
            case "phone" -> "M5 3L9 7L7 10Q9 15 14 17L17 15L21 19Q20 23 16 21Q3 16 3 6Z";
            case "person" -> "M12 3A4 4 0 1 1 11.99 3 M4 21V19A8 6 0 0 1 20 19V21";
            case "pin" -> "M12 22S4 14 4 9A8 8 0 0 1 20 9C20 14 12 22 12 22 M12 6A3 3 0 1 1 11.99 6";
            case "power" -> "M12 2V11 M6 5A9 9 0 1 0 18 5";
            default -> "M5 12H19 M12 5V19";
        };
        SVGPath vector = new SVGPath();
        vector.setContent(path);
        vector.getStyleClass().add("line-icon");
        vector.setMouseTransparent(true);
        StackPane box = new StackPane(vector);
        box.setMinSize(24, 24);
        box.setPrefSize(24, 24);
        box.setMaxSize(24, 24);
        box.getStyleClass().add("icon-box");
        return box;
    }

    static HBox brand() {
        StackPane mark = new StackPane(icon("route"));
        mark.getStyleClass().add("brand-mark");
        VBox words = new VBox(1, text("Smart Taxi", "brand-name"), text("PASSENGER", "brand-caption"));
        HBox brand = new HBox(12, mark, words);
        brand.setAlignment(Pos.CENTER_LEFT);
        return brand;
    }

    static void enter(Node node) {
        FadeTransition fade = new FadeTransition(Duration.millis(220), node);
        fade.setFromValue(0);
        fade.setToValue(1);
        fade.play();
    }
}
