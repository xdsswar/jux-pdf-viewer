/*
 * Dialogs.java - module: viewer - author: XDSSWAR
 * The small cards of the viewer: the password, the document's properties, the settings, about, a message.
 *
 * Copyright (c) XTREME SOFTWARE SOLUTIONS. All rights reserved.
 * This file is the property of XTREME SOFTWARE SOLUTIONS.
 */
package com.xss.it.juxviewer.skin;

import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

import javafx.beans.value.ObservableValue;
import javafx.beans.property.SimpleStringProperty;
import javafx.css.PseudoClass;
import javafx.geometry.HPos;
import javafx.util.Subscription;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.VPos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;

import com.xss.it.juxviewer.ui.I18n;
import com.xss.it.juxviewer.ui.Icon;
import com.xss.it.juxviewer.ui.Segmented;
import xss.it.pdf.PdfDocument;
import xss.it.juxviewer.DocumentInfo;
import xss.it.juxviewer.JuxPdfViewer;
import xss.it.juxviewer.ViewerTheme;

/**
 * Builds and shows the viewer's own small cards. A host can replace the password card with its own dialog through
 * the control's password handler.
 */
final class Dialogs {

    private final Cards cards;
    private final I18n i18n;

    Dialogs(Cards cards, I18n i18n) {
        this.cards = cards;
        this.i18n = i18n;
    }

    /**
     * Asks for a file's password.
     *
     * @param name  the document's name
     * @param wrong true to say the last password was wrong
     * @return completes with the password, or null when the user gave up
     */
    CompletableFuture<String> password(String name, boolean wrong) {
        CompletableFuture<String> answer = new CompletableFuture<>();
        PasswordField field = new PasswordField();
        field.getStyleClass().add("jux-autofocus");
        field.promptTextProperty().bind(i18n.text("password.prompt"));
        Label error = new Label();
        error.textProperty().bind(i18n.text("password.wrong"));
        error.getStyleClass().add("jux-error-text");
        error.setVisible(wrong);
        error.setManaged(wrong);
        field.textProperty().addListener(o -> {
            error.setVisible(false);
            error.setManaged(false);
        });

        Button cancel = button("common.cancel", "jux-ghost");
        Button open = button("password.open", "jux-primary");
        open.setDefaultButton(true);
        open.disableProperty().bind(field.textProperty().isEmpty());

        VBox card = card("lock", false, i18n.text("password.title"), i18n.text("password.message", name),
                new VBox(8, field, error), cancel, open);
        card.setPrefWidth(420);
        Cards.Handle handle = cards.show(card, () -> answer.complete(null));
        cancel.setOnAction(e -> handle.close());
        open.setOnAction(e -> {
            answer.complete(field.getText());
            handle.close();
        });
        return answer;
    }

    /**
     * Shows a message with one button.
     *
     * @param title   the title
     * @param message the text
     * @param danger  true for a failure
     */
    void message(ObservableValue<String> title, ObservableValue<String> message, boolean danger) {
        Button ok = button("common.ok", "jux-primary");
        ok.setDefaultButton(true);
        ok.getStyleClass().add("jux-autofocus");
        VBox card = card(danger ? "alert-triangle" : "info", danger, title, message, null, ok);
        card.setPrefWidth(420);
        Cards.Handle handle = cards.show(card, null);
        ok.setOnAction(e -> handle.close());
    }

    /**
     * Shows the document's properties.
     *
     * @param info the document
     */
    void properties(DocumentInfo info) {
        GridPane grid = new GridPane();
        grid.setHgap(18);
        grid.setVgap(8);
        ColumnConstraints keys = new ColumnConstraints();
        keys.setMinWidth(Region.USE_PREF_SIZE);
        ColumnConstraints values = new ColumnConstraints();
        values.setHgrow(Priority.ALWAYS);
        grid.getColumnConstraints().addAll(keys, values);

        Locale locale = i18n.locale();
        int row = 0;
        row = add(grid, row, "properties.file", info.path() == null ? info.name() : info.path().toString());
        row = add(grid, row, "properties.size", size(info.fileSize(), locale));
        row = add(grid, row, "properties.title", info.title());
        row = add(grid, row, "properties.author", info.author());
        row = add(grid, row, "properties.subject", info.subject());
        row = add(grid, row, "properties.keywords", info.keywords());
        row = add(grid, row, "properties.created", date(info.created(), locale));
        row = add(grid, row, "properties.modified", date(info.modified(), locale));
        row = add(grid, row, "properties.creator", info.creator());
        row = add(grid, row, "properties.producer", info.producer());
        row = add(grid, row, "properties.version", info.version());
        row = add(grid, row, "properties.pages", String.valueOf(info.pageCount()));
        row = add(grid, row, "properties.pageSize", pageSize(info.pageWidth(), info.pageHeight(), locale));
        row = add(grid, row, "properties.security", i18n.text(info.encrypted() ? "properties.encrypted"
                : "properties.notEncrypted"));
        row = add(grid, row, "properties.printing", i18n.text(info.printAllowed() ? "common.allowed"
                : "common.notAllowed"));
        add(grid, row, "properties.copying", i18n.text(info.copyAllowed() ? "common.allowed" : "common.notAllowed"));

        Button close = button("common.close", "jux-primary");
        close.setDefaultButton(true);
        close.getStyleClass().add("jux-autofocus");
        VBox card = card("info", false, i18n.text("properties.heading"), null, grid, close);
        card.setPrefWidth(540);
        Cards.Handle handle = cards.show(card, null);
        close.setOnAction(e -> handle.close());
    }

    /**
     * The accents offered in the settings; null is the theme's own.
     */
    private static final List<Color> ACCENTS = Arrays.asList(null, Color.web("#0f9d8a"), Color.web("#7c4dff"),
            Color.web("#e0245e"), Color.web("#e8710a"), Color.web("#5f6368"));
    private static final PseudoClass SELECTED = PseudoClass.getPseudoClass("selected");

    /**
     * Shows the viewer's settings. Each change applies at once, so the card has only a button to close it.
     *
     * @param viewer the control
     */
    void settings(JuxPdfViewer viewer) {
        Segmented<ViewerTheme> theme = new Segmented<ViewerTheme>()
                .add(ViewerTheme.LIGHT, i18n.text("settings.light"))
                .add(ViewerTheme.DARK, i18n.text("settings.dark"))
                .add(ViewerTheme.SYSTEM, i18n.text("settings.system"));

        /*
         * Each language is named in its own words, so it can be found whatever the viewer shows now.
         */
        Locale spanish = Locale.of("es");
        Segmented<Locale> language = new Segmented<Locale>()
                .add(Locale.ENGLISH, new SimpleStringProperty("English"))
                .add(spanish, new SimpleStringProperty("Español"));

        HBox swatches = new HBox(10);
        swatches.setAlignment(Pos.CENTER_LEFT);
        for (Color colour : ACCENTS) {
            Region swatch = new Region();
            swatch.getStyleClass().add("jux-swatch");
            if (colour == null) {
                swatch.getStyleClass().add("jux-swatch-theme");
            } else {
                swatch.setStyle("-fx-background-color: " + css(colour) + ";");
            }
            Tooltip tip = new Tooltip();
            if (colour == null) {
                tip.textProperty().bind(i18n.text("settings.accentTheme"));
            } else {
                tip.setText("#" + colour.toString().substring(2, 8));
            }
            tip.getStyleClass().add("jux-tooltip");
            Tooltip.install(swatch, tip);
            swatch.setOnMouseClicked(e -> viewer.setAccentColor(colour));
            swatches.getChildren().add(swatch);
        }
        Runnable mark = () -> {
            for (int i = 0; i < ACCENTS.size(); i++) {
                swatches.getChildren().get(i).pseudoClassStateChanged(SELECTED,
                        Objects.equals(ACCENTS.get(i), viewer.getAccentColor()));
            }
        };

        CheckBox annotations = new CheckBox();
        annotations.textProperty().bind(i18n.text("more.annotations"));

        /*
         * The card also follows changes the program makes while it is open, until it closes.
         */
        Subscription following = viewer.themeProperty().subscribe(theme.valueProperty()::set)
                .and(viewer.localeProperty().subscribe(l -> language.valueProperty().set(l != null
                        && l.getLanguage().equals("es") ? spanish : Locale.ENGLISH)))
                .and(viewer.accentColorProperty().subscribe(c -> mark.run()))
                .and(viewer.showAnnotationsProperty().subscribe(annotations::setSelected));

        /*
         * Only now, with the card showing the viewer's own values, do its controls change the viewer: listening
         * earlier, filling them in would set the viewer back (and fail on a property the program has bound). A
         * language is changed only when it is another one, so "es_MX" is not turned into "es".
         */
        theme.valueProperty().addListener((o, was, now) -> {
            if (now != viewer.getTheme()) {
                viewer.setTheme(now);
            }
        });
        language.valueProperty().addListener((o, was, now) -> {
            Locale shown = viewer.getLocale() == null ? Locale.ENGLISH : viewer.getLocale();
            if (!now.getLanguage().equals(shown.getLanguage())) {
                viewer.setLocale(now);
            }
        });
        annotations.selectedProperty().addListener((o, was, now) -> {
            if (now != viewer.isShowAnnotations()) {
                viewer.setShowAnnotations(now);
            }
        });
        /*
         * A setting the program has bound is its own to change: shown, not offered.
         */
        theme.node().setDisable(viewer.themeProperty().isBound());
        language.node().setDisable(viewer.localeProperty().isBound());
        swatches.setDisable(viewer.accentColorProperty().isBound());
        annotations.setDisable(viewer.showAnnotationsProperty().isBound());

        VBox rows = new VBox(16, setting("settings.theme", theme.node()), setting("settings.language",
                language.node()), setting("settings.accent", swatches), annotations);

        Button close = button("common.close", "jux-primary");
        close.setDefaultButton(true);
        close.getStyleClass().add("jux-autofocus");
        VBox card = card("settings", false, i18n.text("settings.title"), null, rows, close);
        card.setPrefWidth(440);
        /*
         * The title follows a change of language made on this very card.
         */
        ((Label) card.lookup(".jux-card-title")).textProperty().bind(i18n.text("settings.title"));
        Cards.Handle handle = cards.show(card, following::unsubscribe);
        close.setOnAction(e -> handle.close());
    }

    /**
     * Shows what the viewer is and what it runs on. A version the jars do not carry is left out.
     */
    void about() {
        GridPane grid = new GridPane();
        grid.setHgap(18);
        grid.setVgap(8);
        int row = add(grid, 0, "about.version", version(JuxPdfViewer.class));
        row = add(grid, row, "about.engine", join("jux-pdf", version(PdfDocument.class)));
        row = add(grid, row, "about.javafx", System.getProperty("javafx.runtime.version"));
        add(grid, row, "about.java", Runtime.version().toString());

        Label copyright = new Label("Copyright (c) XTREME SOFTWARE SOLUTIONS");
        copyright.getStyleClass().add("jux-muted");
        VBox body = new VBox(14, grid, copyright);

        Button close = button("common.close", "jux-primary");
        close.setDefaultButton(true);
        close.getStyleClass().add("jux-autofocus");
        VBox card = card("info", false, new SimpleStringProperty("JuxPdfViewer"), i18n.text("about.summary"), body,
                close);
        card.setPrefWidth(440);
        Cards.Handle handle = cards.show(card, null);
        close.setOnAction(e -> handle.close());
    }

    private static String version(Class<?> type) {
        return type.getModule().getDescriptor() == null ? null
                : type.getModule().getDescriptor().rawVersion().orElse(null);
    }

    private static String join(String name, String version) {
        return version == null ? name : name + " " + version;
    }

    private VBox setting(String key, Node control) {
        Label name = new Label();
        name.textProperty().bind(i18n.text(key));
        name.getStyleClass().add("jux-setting-name");
        return new VBox(8, name, control);
    }

    private static String css(Color c) {
        return String.format(Locale.ROOT, "rgb(%d, %d, %d)", Math.round(c.getRed() * 255),
                Math.round(c.getGreen() * 255), Math.round(c.getBlue() * 255));
    }

    private int add(GridPane grid, int row, String key, String value) {
        if (value == null || value.isBlank()) {
            return row;
        }
        return add(grid, row, key, new SimpleStringProperty(value));
    }

    private int add(GridPane grid, int row, String key, ObservableValue<String> value) {
        Label name = new Label();
        name.textProperty().bind(i18n.text(key));
        name.getStyleClass().add("jux-properties-key");
        Label text = new Label();
        text.textProperty().bind(value);
        text.getStyleClass().add("jux-properties-value");
        text.setWrapText(true);
        GridPane.setHalignment(name, HPos.LEFT);
        GridPane.setValignment(name, VPos.TOP);
        grid.addRow(row, name, text);
        return row + 1;
    }

    private String date(ZonedDateTime when, Locale locale) {
        return when == null ? null
                : DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(locale)
                .format(when);
    }

    private static String size(long bytes, Locale locale) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        if (bytes < 1024 * 1024) {
            return String.format(locale, "%.1f KB", bytes / 1024.0);
        }
        return String.format(locale, "%.1f MB (%,d B)", bytes / (1024.0 * 1024.0), bytes);
    }

    /**
     * Points as millimetres and inches: 612 × 792 is "215.9 × 279.4 mm (8.50 × 11.00 in)".
     */
    private static String pageSize(double w, double h, Locale locale) {
        if (w <= 0 || h <= 0) {
            return null;
        }
        return String.format(locale, "%.1f × %.1f mm (%.2f × %.2f in)", w / 72 * 25.4, h / 72 * 25.4, w / 72,
                h / 72);
    }

    private Button button(String key, String style) {
        Button button = new Button();
        button.textProperty().bind(i18n.text(key));
        button.getStyleClass().add(style);
        return button;
    }

    /**
     * The common shape of a card: an icon and a title, a message, what the card holds, and its buttons on the right.
     */
    private VBox card(String icon, boolean danger, ObservableValue<String> title, ObservableValue<String> message,
                      Node content, Button... buttons) {
        StackPane badge = new StackPane(new Icon(icon));
        badge.getStyleClass().add("jux-card-icon");
        if (danger) {
            badge.getStyleClass().add("jux-danger");
        }
        Label heading = new Label();
        heading.textProperty().bind(title);
        heading.getStyleClass().add("jux-card-title");
        heading.setWrapText(true);
        HBox top = new HBox(12, badge, heading);
        top.setAlignment(Pos.CENTER_LEFT);

        VBox card = new VBox(14, top);
        if (message != null) {
            Label text = new Label();
            text.textProperty().bind(message);
            text.setWrapText(true);
            text.getStyleClass().add("jux-muted");
            card.getChildren().add(text);
        }
        if (content != null) {
            card.getChildren().add(content);
        }
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox footer = new HBox(8, gap);
        footer.getChildren().addAll(buttons);
        footer.setPadding(new Insets(6, 0, 0, 0));
        card.getChildren().add(footer);
        return card;
    }
}
