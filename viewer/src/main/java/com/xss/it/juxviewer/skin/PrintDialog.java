/*
 * PrintDialog.java - module: viewer - author: XDSSWAR
 * The viewer's print dialog: a live preview of the sheets on the left, the choices on the right.
 *
 * Copyright (c) XTREME SOFTWARE SOLUTIONS. All rights reserved.
 * This file is the property of XTREME SOFTWARE SOLUTIONS.
 */
package com.xss.it.juxviewer.skin;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;

import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.beans.InvalidationListener;
import javafx.beans.Observable;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.collections.FXCollections;
import javafx.geometry.Bounds;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.print.Paper;
import javafx.print.PrintSides;
import javafx.print.Printer;
import javafx.print.PrinterAttributes;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Spinner;
import javafx.scene.control.TextField;
import javafx.scene.control.TextFormatter;
import javafx.scene.image.Image;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.transform.Scale;
import javafx.stage.Window;
import javafx.util.Duration;
import javafx.util.StringConverter;

import com.xss.it.juxviewer.ui.I18n;
import com.xss.it.juxviewer.ui.Icon;
import com.xss.it.juxviewer.ui.PageRanges;
import com.xss.it.juxviewer.ui.Segmented;
import com.xss.it.juxviewer.view.PageBitmap;
import com.xss.it.juxviewer.view.PageSource;
import com.xss.it.juxviewer.view.PdfView;
import com.xss.it.juxviewer.view.PrintLayout;

/**
 * Laid out like the print dialog of a web browser. Left: every sheet as it will come out of the printer, drawn by
 * {@link PrintLayout} (the same arithmetic the print uses), in a scrolling column; only the sheets in view are
 * rendered. Right: printer, pages, copies, layout and colour, and under "More settings" the paper, pages per sheet,
 * margins, scale, quality and two-sided printing. A link hands over to the system's own dialog.
 * <p>
 * The choices are remembered for the rest of the session, by every viewer of the program.
 */
final class PrintDialog {

    private static final String[] MARGIN_SIDES = {"top", "bottom", "left", "right"};
    private static final double SHEET_GAP = 24;
    /**
     * Most sheet pictures kept: the ones scrolled away are dropped beyond this.
     */
    private static final int KEEP_SHEETS = 24;
    /**
     * Least time between two lookups of the printers: a minute.
     */
    private static final long LOOKUP_EVERY = 60_000_000_000L;

    private enum Pages { ALL, CURRENT, ODD, EVEN, CUSTOM }

    /**
     * The choices made in the last print, by name.
     */
    private static final Map<String, String> REMEMBERED = new ConcurrentHashMap<>();
    private static volatile List<Printer> known;
    private static volatile long lookedUpAt = Long.MIN_VALUE / 2;
    private static final AtomicBoolean WARMING = new AtomicBoolean();

    private final Cards cards;
    private final I18n i18n;
    private final PdfView view;
    private final PageSource source;
    private final Window window;
    private final Executor workers;
    private final String jobName;
    private final int currentPage;
    private final List<Printer> printers;

    private final ObjectProperty<Printer> printer = new SimpleObjectProperty<>();
    private final ObjectProperty<Paper> paper = new SimpleObjectProperty<>();
    private final ObjectProperty<Pages> pages = new SimpleObjectProperty<>(Pages.ALL);
    private final TextField custom = new TextField();
    private final Spinner<Integer> copies = new Spinner<>(1, 999, 1);
    private final CheckBox collate = new CheckBox();
    private final Segmented<PrintLayout.Orientation> layout = new Segmented<>();
    private final Segmented<Boolean> color = new Segmented<>();
    private final ComboBox<Paper> paperList;
    private final ObjectProperty<Integer> perSheet = new SimpleObjectProperty<>(1);
    private final ObjectProperty<PrintLayout.Margins> margins = new SimpleObjectProperty<>(PrintLayout.Margins.DEFAULT);
    private final List<Spinner<Double>> marginFields = new ArrayList<>();
    private final ObjectProperty<PrintLayout.Scale> scale = new SimpleObjectProperty<>(PrintLayout.Scale.FIT);
    private final ObjectProperty<Integer> dpi = new SimpleObjectProperty<>(0);
    private final ComboBox<Integer> qualityList;
    private final Spinner<Integer> percent = new Spinner<>(10, 400, 100, 10);
    private final CheckBox twoSided = new CheckBox();
    private final Segmented<PrintLayout.Sides> flip = new Segmented<>();
    private final BooleanProperty more = new SimpleBooleanProperty(false);

    private final Label total = new Label();
    private final Button printButton = new Button();
    private final VBox sheetsBox = new VBox(SHEET_GAP);
    private final ScrollPane previewScroll = new ScrollPane(sheetsBox);
    private List<PrintLayout.Sheet> sheets = List.of();
    private final List<StackPane> frames = new ArrayList<>();
    private final Map<Integer, Node> drawn = new HashMap<>();
    /**
     * Raised by every new layout, so late renders of an old one are dropped; read by the render threads.
     */
    private volatile int generation;
    /**
     * The most pixels a page of the preview is drawn with.
     */
    private static final double PREVIEW_PIXELS = 8_000_000;
    private double previewScale = 1;
    /**
     * Waits a moment after a change before laying out again (typing a range, resizing the window).
     */
    private final PauseTransition relayout = new PauseTransition(Duration.millis(140));
    private Cards.Handle handle;

    /**
     * Opens the dialog over a viewer. The printers are looked up off the FX thread the first time, which can take
     * a moment; later opens use the list found before and look again in the background.
     *
     * @param cards   where the dialog shows
     * @param i18n    the viewer's texts
     * @param view    the viewer that prints
     * @param workers runs the lookups and the preview renders
     * @param jobName the job's name in the printer queue
     * @param onError told when there is nothing to print yet
     */
    static void open(Cards cards, I18n i18n, PdfView view, Executor workers, String jobName, Runnable onError) {
        if (view.pageCountProperty().get() == 0 || view.getSource() == null) {
            onError.run();
            return;
        }
        List<Printer> ready = known;
        if (ready != null) {
            new PrintDialog(cards, i18n, view, workers, jobName, ready).show();
            if (System.nanoTime() - lookedUpAt > LOOKUP_EVERY) {
                workers.execute(() -> findPrinters(workers));
            }
            return;
        }
        workers.execute(() -> {
            List<Printer> found = findPrinters(workers);
            Platform.runLater(() -> {
                /*
                 * The lookup can take seconds: the document may be gone by now.
                 */
                if (view.getSource() != null && view.pageCountProperty().get() > 0) {
                    new PrintDialog(cards, i18n, view, workers, jobName, found).show();
                }
            });
        });
    }

    /**
     * Asks the system for the printers, default first, and then each printer's details once in the background, so
     * the dialog reads them at once later (the first ask can take seconds for a sleeping network printer).
     */
    private static List<Printer> findPrinters(Executor workers) {
        List<Printer> found = new ArrayList<>(Printer.getAllPrinters());
        Printer fallback = Printer.getDefaultPrinter();
        found.sort(Comparator.comparing((Printer p) -> !p.equals(fallback)).thenComparing(Printer::getName));
        known = List.copyOf(found);
        lookedUpAt = System.nanoTime();
        if (WARMING.compareAndSet(false, true)) {
            List<Printer> list = known;
            workers.execute(() -> {
                try {
                    for (Printer p : list) {
                        try {
                            PrinterAttributes attributes = p.getPrinterAttributes();
                            attributes.getSupportedPapers();
                            attributes.getDefaultPaper();
                            attributes.getSupportedPrintSides();
                            attributes.getSupportedPrintResolutions();
                        } catch (RuntimeException unreachable) {
                            /*
                             * Still listed; the dialog asks it again when it is chosen.
                             */
                        }
                    }
                } finally {
                    WARMING.set(false);
                }
            });
        }
        return known;
    }

    private PrintDialog(Cards cards, I18n i18n, PdfView view, Executor workers, String jobName,
                        List<Printer> printers) {
        this.cards = cards;
        this.i18n = i18n;
        this.view = view;
        this.workers = workers;
        this.jobName = jobName;
        this.window = cards.getScene() == null ? null : cards.getScene().getWindow();
        /*
         * Sizes from the viewer's own layout: the sheets are laid out on the FX thread at every change.
         */
        this.source = view.measuredSource();
        this.currentPage = view.currentPageProperty().get();
        this.printers = printers;
        this.paperList = combo(Paper::getName);
        this.qualityList = combo(d -> d == null || d <= 0
                ? i18n.get("print.quality.printer") : i18n.get("print.quality.dpi", d));
    }

    private void show() {
        Label title = new Label();
        title.textProperty().bind(i18n.text("print.title"));
        title.getStyleClass().add("jux-card-title");
        total.getStyleClass().add("jux-muted");

        sheetsBox.setAlignment(Pos.TOP_CENTER);
        sheetsBox.getStyleClass().add("jux-print-sheets");
        sheetsBox.setPadding(new Insets(SHEET_GAP));
        previewScroll.setFitToWidth(true);
        previewScroll.getStyleClass().addAll("jux-scroll", "jux-print-preview");
        previewScroll.vvalueProperty().addListener(o -> drawVisible());
        previewScroll.viewportBoundsProperty().addListener((o, a, b) -> {
            /*
             * A scroll bar coming or going changes the width a little: no reason to lay out again.
             */
            if (a == null || Math.abs(a.getWidth() - b.getWidth()) > 32) {
                relayout.playFromStart();
            } else {
                drawVisible();
            }
        });

        ScrollPane settingsScroll = new ScrollPane(settingsColumn());
        settingsScroll.setFitToWidth(true);
        settingsScroll.getStyleClass().addAll("jux-scroll", "jux-print-settings");
        settingsScroll.setPrefWidth(360);
        settingsScroll.setMinWidth(300);
        settingsScroll.setMinHeight(0);
        previewScroll.setMinSize(0, 0);
        HBox.setHgrow(previewScroll, Priority.ALWAYS);
        HBox body = new HBox(20, previewScroll, settingsScroll);
        body.setMinHeight(0);

        Hyperlink system = new Hyperlink();
        system.textProperty().bind(i18n.text("print.system"));
        system.setGraphic(new Icon("external-link"));
        system.setOnAction(e -> {
            /*
             * The pages chosen here go with it, so "current page" stays the current page there too.
             */
            List<Integer> chosen;
            try {
                chosen = chosenPages();
            } catch (PageRanges.Invalid wrong) {
                chosen = List.of();
            }
            handle.close();
            view.print(window, jobName, chosen);
        });
        Button cancel = new Button();
        cancel.textProperty().bind(i18n.text("common.cancel"));
        cancel.getStyleClass().add("jux-ghost");
        cancel.setCancelButton(true);
        printButton.textProperty().bind(i18n.text("print.print"));
        printButton.setGraphic(new Icon("printer"));
        printButton.getStyleClass().add("jux-primary");
        printButton.setDefaultButton(true);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox footer = new HBox(8, system, gap, cancel, printButton);
        footer.setAlignment(Pos.CENTER_LEFT);

        BorderPane card = new BorderPane(body);
        VBox head = new VBox(2, title, total);
        card.setTop(head);
        BorderPane.setMargin(head, new Insets(0, 0, 14, 0));
        card.setBottom(footer);
        BorderPane.setMargin(footer, new Insets(14, 0, 0, 0));
        card.getStyleClass().add("jux-print-dialog");

        /*
         * Most of the viewer, up to a comfortable size; each column scrolls inside it.
         */
        card.prefWidthProperty().bind(cards.widthProperty().map(w -> Math.min(1040, w.doubleValue() * 0.9)));
        card.prefHeightProperty().bind(cards.heightProperty().map(h -> Math.min(700, h.doubleValue() * 0.88)));
        card.minWidthProperty().bind(card.prefWidthProperty());
        card.maxWidthProperty().bind(card.prefWidthProperty());
        card.minHeightProperty().bind(card.prefHeightProperty());
        card.maxHeightProperty().bind(card.prefHeightProperty());

        relayout.setOnFinished(e -> layOut());
        /*
         * A print still running when the dialog opened keeps the button off until it ends.
         */
        InvalidationListener printingEnds = o -> updateTotal();
        view.printingProperty().addListener(printingEnds);
        handle = cards.show(card, () -> {
            generation++;
            view.printingProperty().removeListener(printingEnds);
        });
        cancel.setOnAction(e -> handle.close());
        printButton.setOnAction(e -> print());
        layOut();
    }

    private VBox settingsColumn() {
        ComboBox<Printer> destination = combo(Printer::getName);
        destination.getItems().setAll(printers);
        String remembered = REMEMBERED.getOrDefault("printer", "");
        printer.set(printers.stream().filter(p -> p.getName().equals(remembered)).findFirst()
                .orElse(printers.isEmpty() ? null : printers.getFirst()));
        destination.setValue(printer.get());
        destination.valueProperty().addListener((o, a, chosen) -> {
            if (chosen != null) {
                printer.set(chosen);
            }
        });
        printer.addListener(o -> fillPapers());
        fillPapers();

        ComboBox<Pages> pageList = enumList(pages, Pages.values(), "print.pages.");
        custom.promptTextProperty().bind(i18n.text("print.pages.prompt"));
        custom.visibleProperty().bind(pages.isEqualTo(Pages.CUSTOM));
        custom.managedProperty().bind(custom.visibleProperty());
        custom.textProperty().addListener(o -> relayout.playFromStart());
        pages.addListener(o -> {
            layOut();
            if (pages.get() == Pages.CUSTOM) {
                custom.requestFocus();
            }
        });

        copies.setEditable(true);
        copies.setPrefWidth(110);
        numbersOnly(copies, false);
        collate.textProperty().bind(i18n.text("print.collate"));
        collate.setSelected(true);
        collate.visibleProperty().bind(copies.valueProperty().map(n -> n != null && n > 1).orElse(false));
        copies.valueProperty().addListener(o -> updateTotal());
        HBox copiesBox = new HBox(14, copies, collate);
        copiesBox.setAlignment(Pos.CENTER_LEFT);

        layout.add(PrintLayout.Orientation.AUTO, i18n.text("print.layout.auto"))
                .add(PrintLayout.Orientation.PORTRAIT, i18n.text("print.layout.portrait"))
                .add(PrintLayout.Orientation.LANDSCAPE, i18n.text("print.layout.landscape"));
        layout.valueProperty().set(enumOf(PrintLayout.Orientation.class, REMEMBERED.getOrDefault("layout", "AUTO")));
        color.add(true, i18n.text("print.color.color")).add(false, i18n.text("print.color.grey"));
        color.valueProperty().set(Boolean.parseBoolean(REMEMBERED.getOrDefault("color", "true")));

        paperList.valueProperty().bindBidirectional(paper);
        ComboBox<Integer> perSheetList = combo(String::valueOf);
        perSheetList.getItems().setAll(Arrays.stream(PrintLayout.PAGES_PER_SHEET).boxed().toList());
        perSheet.set(perSheetOf(REMEMBERED.getOrDefault("perSheet", "1")));
        perSheetList.valueProperty().bindBidirectional(perSheet);

        ComboBox<PrintLayout.Margins> marginsList = enumList(margins, PrintLayout.Margins.values(), "print.margins.");
        margins.set(enumOf(PrintLayout.Margins.class, REMEMBERED.getOrDefault("margins", "DEFAULT")));
        GridPane marginGrid = new GridPane();
        for (int i = 0; i < 4; i++) {
            double kept = numberOf(REMEMBERED.getOrDefault("margin." + MARGIN_SIDES[i], "10"), 10, 0, 100);
            Spinner<Double> field = new Spinner<>(0.0, 100.0, kept, 1.0);
            field.setEditable(true);
            field.getValueFactory().setConverter(millimetres(field));
            numbersOnly(field, true);
            field.setMaxWidth(Double.MAX_VALUE);
            field.valueProperty().addListener(o -> relayout.playFromStart());
            marginFields.add(field);
            Label side = new Label();
            side.textProperty().bind(i18n.text("print.margin." + MARGIN_SIDES[i]));
            side.getStyleClass().add("jux-hint");
            marginGrid.add(new VBox(4, side, field), i % 2, i / 2);
        }
        marginGrid.setHgap(12);
        marginGrid.setVgap(10);
        for (int i = 0; i < 2; i++) {
            ColumnConstraints half = new ColumnConstraints();
            half.setPercentWidth(50);
            marginGrid.getColumnConstraints().add(half);
        }
        marginGrid.visibleProperty().bind(margins.isEqualTo(PrintLayout.Margins.CUSTOM));
        marginGrid.managedProperty().bind(marginGrid.visibleProperty());

        ComboBox<PrintLayout.Scale> scaleList = enumList(scale, PrintLayout.Scale.values(), "print.scale.");
        scale.set(enumOf(PrintLayout.Scale.class, REMEMBERED.getOrDefault("scale", "FIT")));
        percent.getValueFactory().setValue((int) numberOf(REMEMBERED.getOrDefault("scalePercent", "100"), 100, 10,
                400));
        percent.setEditable(true);
        percent.setPrefWidth(110);
        numbersOnly(percent, false);
        percent.visibleProperty().bind(scale.isEqualTo(PrintLayout.Scale.CUSTOM));
        percent.managedProperty().bind(percent.visibleProperty());

        qualityList.valueProperty().bindBidirectional(dpi);

        twoSided.textProperty().bind(i18n.text("print.twoSided"));
        flip.add(PrintLayout.Sides.LONG_EDGE, i18n.text("print.flip.long"))
                .add(PrintLayout.Sides.SHORT_EDGE, i18n.text("print.flip.short"));
        flip.node().visibleProperty().bind(twoSided.selectedProperty());
        flip.node().managedProperty().bind(flip.node().visibleProperty());
        twoSided.selectedProperty().addListener(o -> updateTotal());
        twoSided.disabledProperty().addListener(o -> updateTotal());

        for (Observable o : List.of(printer, paper, layout.valueProperty(), color.valueProperty(),
                perSheet, margins, scale, percent.valueProperty(), dpi)) {
            o.addListener(x -> relayout.playFromStart());
        }

        Button moreButton = new Button();
        moreButton.getStyleClass().addAll("jux-ghost", "jux-print-more");
        moreButton.textProperty().bind(i18n.text("print.more"));
        Icon chevron = new Icon("chevron-down");
        moreButton.setGraphic(chevron);
        moreButton.setOnAction(e -> more.set(!more.get()));
        more.subscribe(m -> chevron.nameProperty().set(m ? "chevron-up" : "chevron-down"));

        VBox moreBox = new VBox(18,
                row("print.paper", paperList),
                row("print.perSheet", perSheetList),
                row("print.margins", new VBox(10, marginsList, marginGrid)),
                row("print.scale", new VBox(10, scaleList, percent)),
                row("print.quality", qualityList),
                row("print.sides", new VBox(10, twoSided, flip.node())));
        moreBox.visibleProperty().bind(more);
        moreBox.managedProperty().bind(more);

        /*
         * A "PDF printer" gets pictures of the pages: worth saying, since it looks like a way to save a copy.
         */
        Label pdfHint = new Label();
        pdfHint.textProperty().bind(i18n.text("print.pdfHint"));
        pdfHint.setWrapText(true);
        pdfHint.getStyleClass().add("jux-hint");
        pdfHint.visibleProperty().bind(printer.map(p -> p.getName().toLowerCase(Locale.ROOT).contains("pdf"))
                .orElse(false));
        pdfHint.managedProperty().bind(pdfHint.visibleProperty());

        VBox column = new VBox(18,
                new VBox(8, row("print.destination", destination), pdfHint),
                row("print.pages", new VBox(10, pageList, custom)),
                row("print.copies", copiesBox),
                row("print.layout", layout.node()),
                row("print.color", color.node()),
                moreButton, moreBox);
        column.getStyleClass().add("jux-print-column");
        return column;
    }

    private <T> ComboBox<T> combo(Function<T, String> text) {
        ComboBox<T> box = new ComboBox<>(FXCollections.observableArrayList());
        box.setMaxWidth(Double.MAX_VALUE);
        box.setConverter(new StringConverter<>() {
            @Override
            public String toString(T value) {
                return value == null ? "" : text.apply(value);
            }

            @Override
            public T fromString(String string) {
                return null;
            }
        });
        box.setCellFactory(list -> new ListCell<>() {
            @Override
            protected void updateItem(T item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : text.apply(item));
            }
        });
        return box;
    }

    private <E extends Enum<E>> ComboBox<E> enumList(ObjectProperty<E> value, E[] values, String prefix) {
        ComboBox<E> box = combo(v -> i18n.get(prefix + key(v)));
        box.getItems().setAll(values);
        box.valueProperty().bindBidirectional(value);
        return box;
    }

    /**
     * FIT_PAPER becomes fitPaper. Root locale: a Turkish one lowers "I" to a dotless "ı".
     */
    private static String key(Enum<?> value) {
        String[] parts = value.name().toLowerCase(Locale.ROOT).split("_");
        StringBuilder out = new StringBuilder(parts[0]);
        for (int i = 1; i < parts.length; i++) {
            out.append(Character.toUpperCase(parts[i].charAt(0))).append(parts[i].substring(1));
        }
        return out.toString();
    }

    private VBox row(String key, Node control) {
        Label name = new Label();
        name.textProperty().bind(i18n.text(key));
        name.getStyleClass().add("jux-print-label");
        if (control instanceof Region r) {
            r.setMaxWidth(Double.MAX_VALUE);
        }
        return new VBox(8, name, control);
    }

    private static int perSheetOf(String text) {
        try {
            int n = Integer.parseInt(text.strip());
            return Arrays.stream(PrintLayout.PAGES_PER_SHEET).anyMatch(x -> x == n) ? n : 1;
        } catch (NumberFormatException damaged) {
            return 1;
        }
    }

    private static double numberOf(String text, double fallback, double min, double max) {
        try {
            double v = Double.parseDouble(text.strip());
            return Double.isFinite(v) ? Math.clamp(v, min, max) : fallback;
        } catch (NumberFormatException damaged) {
            return fallback;
        }
    }

    private static <E extends Enum<E>> E enumOf(Class<E> type, String name) {
        try {
            return Enum.valueOf(type, name);
        } catch (IllegalArgumentException unknown) {
            return type.getEnumConstants()[0];
        }
    }

    /**
     * Lets only a number be typed into an editable spinner, and puts the value back when the field is left empty:
     * a spinner holding text it cannot read throws when it commits.
     */
    private static <T> void numbersOnly(Spinner<T> spinner, boolean decimals) {
        String pattern = decimals ? "\\d{0,3}([.,]\\d{0,2})?" : "\\d{0,3}";
        spinner.getEditor().setTextFormatter(new TextFormatter<>(change ->
                change.getControlNewText().matches(pattern) ? change : null));
        spinner.getEditor().focusedProperty().addListener((o, was, now) -> {
            if (!now && spinner.getEditor().getText().isBlank() && spinner.getValue() != null) {
                spinner.getEditor().setText(spinner.getValueFactory().getConverter().toString(spinner.getValue()));
            }
        });
    }

    /**
     * Millimetres with a point or a comma as the decimal mark, whatever the language.
     */
    private static StringConverter<Double> millimetres(Spinner<Double> field) {
        return new StringConverter<>() {
            @Override
            public String toString(Double value) {
                if (value == null) {
                    return "";
                }
                return value == Math.rint(value) ? String.valueOf(value.longValue())
                        : BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros()
                        .toPlainString();
            }

            @Override
            public Double fromString(String text) {
                try {
                    return Double.parseDouble(text.strip().replace(',', '.'));
                } catch (NumberFormatException e) {
                    return field.getValue();
                }
            }
        };
    }

    private int copyCount() {
        Integer n = copies.getValue();
        return n == null ? 1 : Math.max(1, n);
    }

    /**
     * Fills the paper and quality choices from the printer, keeping the paper chosen when the new list has it.
     */
    private void fillPapers() {
        Printer p = printer.get();
        twoSided.setDisable(true);
        List<Paper> list = new ArrayList<>(p == null ? List.of(Paper.A4, Paper.NA_LETTER)
                : p.getPrinterAttributes().getSupportedPapers());
        list.sort(Comparator.comparing(Paper::getName));
        paperList.getItems().setAll(list);
        String rememberedPaper = REMEMBERED.getOrDefault("paper", "");
        Paper now = paper.get();
        Paper keep = list.stream().filter(x -> now != null && x.getName().equals(now.getName())).findFirst()
                .or(() -> list.stream().filter(x -> x.getName().equals(rememberedPaper)).findFirst())
                .orElse(p == null ? Paper.A4 : p.getPrinterAttributes().getDefaultPaper());
        paper.set(keep);
        List<Integer> qualities = new ArrayList<>();
        qualities.add(0);
        if (p != null) {
            Set<PrintSides> supported = p.getPrinterAttributes().getSupportedPrintSides();
            boolean duplex = supported.contains(PrintSides.DUPLEX) || supported.contains(PrintSides.TUMBLE);
            twoSided.setDisable(!duplex);
            if (!duplex) {
                twoSided.setSelected(false);
            }
            p.getPrinterAttributes().getSupportedPrintResolutions().stream()
                    .map(r -> Math.max(r.getCrossFeedResolution(), r.getFeedResolution()))
                    .distinct().sorted(Comparator.reverseOrder()).forEach(qualities::add);
        }
        qualityList.getItems().setAll(qualities);
        dpi.set(0);
    }

    private List<Integer> chosenPages() {
        int n = source.pageCount();
        return switch (pages.get()) {
            case ALL -> PageRanges.all(n);
            case CURRENT -> List.of(Math.clamp(currentPage, 0, Math.max(0, n - 1)));
            case ODD -> PageRanges.parse("odd", n);
            case EVEN -> PageRanges.parse("even", n);
            case CUSTOM -> PageRanges.parse(custom.getText(), n);
        };
    }

    private PrintLayout.Settings settings() {
        Integer pct = percent.getValue();
        return new PrintLayout.Settings(printer.get(), paper.get() == null ? Paper.A4 : paper.get(), chosenPages(),
                copyCount(), collate.isSelected(), layout.valueProperty().get(),
                Boolean.TRUE.equals(color.valueProperty().get()), margins.get(), scale.get(),
                pct == null ? 100 : pct, perSheet.get(), sides(), customMargins(), dpi.get());
    }

    private PrintLayout.Sides sides() {
        return twoSided.isSelected() && !twoSided.isDisabled() ? flip.valueProperty().get() : PrintLayout.Sides.ONE;
    }

    /**
     * The fields are top, bottom, left, right; the layout takes top, right, bottom, left, in points.
     */
    private double[] customMargins() {
        double toPoints = 72 / 25.4;
        double[] mm = new double[4];
        for (int i = 0; i < 4; i++) {
            Double v = marginFields.get(i).getValue();
            mm[i] = v == null ? 10 : v;
        }
        return new double[]{mm[0] * toPoints, mm[3] * toPoints, mm[1] * toPoints, mm[2] * toPoints};
    }

    /**
     * Lays the sheets out again and rebuilds the preview column; the pictures are drawn as they come into view.
     */
    private void layOut() {
        double scrolled = previewScroll.getVvalue();
        generation++;
        drawn.clear();
        frames.clear();
        sheetsBox.getChildren().clear();
        PrintLayout.Settings now;
        try {
            now = settings();
        } catch (PageRanges.Invalid wrong) {
            sheets = List.of();
            if (!custom.getStyleClass().contains("jux-invalid")) {
                custom.getStyleClass().add("jux-invalid");
            }
            updateTotal();
            return;
        }
        custom.getStyleClass().remove("jux-invalid");
        sheets = now.pages().isEmpty() ? List.of() : PrintLayout.sheets(source, now);
        Bounds vp = previewScroll.getViewportBounds();
        double room = (vp == null || vp.getWidth() <= 0 ? 600 : vp.getWidth()) - 2 * SHEET_GAP;
        double widest = sheets.stream().mapToDouble(PrintLayout.Sheet::width).max().orElse(612);
        previewScale = Math.max(0.15, Math.min(room / widest, 1.5));
        for (int i = 0; i < sheets.size(); i++) {
            PrintLayout.Sheet sheet = sheets.get(i);
            StackPane paperFrame = new StackPane();
            paperFrame.getStyleClass().add("jux-print-paper");
            double w = sheet.width() * previewScale;
            double h = sheet.height() * previewScale;
            paperFrame.setMinSize(w, h);
            paperFrame.setPrefSize(w, h);
            paperFrame.setMaxSize(w, h);
            paperFrame.setAlignment(Pos.TOP_LEFT);
            Label number = new Label(i18n.get("print.sheet", i + 1, sheets.size()));
            number.getStyleClass().add("jux-hint");
            VBox item = new VBox(6, paperFrame, number);
            item.setAlignment(Pos.TOP_CENTER);
            frames.add(paperFrame);
            sheetsBox.getChildren().add(item);
        }
        updateTotal();
        Platform.runLater(() -> {
            previewScroll.setVvalue(scrolled);
            drawVisible();
        });
    }

    private void updateTotal() {
        boolean ready = !sheets.isEmpty() && printer.get() != null && !view.printingProperty().get();
        total.getStyleClass().remove("jux-error-text");
        if (printer.get() == null) {
            total.setText(i18n.get("print.noPrinter"));
            total.getStyleClass().add("jux-error-text");
        } else if (sheets.isEmpty()) {
            total.setText(i18n.get("print.badPages"));
            total.getStyleClass().add("jux-error-text");
        } else {
            /*
             * Two-sided, a sheet of paper carries two of the sheets laid out.
             */
            int perCopy = sides() != PrintLayout.Sides.ONE ? (sheets.size() + 1) / 2 : sheets.size();
            total.setText(i18n.get("print.total", perCopy * copyCount()));
        }
        printButton.setDisable(!ready);
    }

    /**
     * Draws the sheets near the view that are not drawn yet, and drops pictures far out of view.
     */
    private void drawVisible() {
        if (frames.isEmpty()) {
            return;
        }
        /*
         * Sheets just made have had no layout pass yet: measured now, every one would stand at the top.
         */
        previewScroll.applyCss();
        previewScroll.layout();
        Bounds vp = previewScroll.getViewportBounds();
        double contentH = sheetsBox.getHeight();
        double top = Math.max(0, previewScroll.getVvalue() * (contentH - vp.getHeight()));
        double bottom = top + vp.getHeight();
        int gen = generation;
        PrintLayout.Settings now;
        try {
            now = settings();
        } catch (PageRanges.Invalid wrong) {
            return;
        }
        boolean grey = !now.color();
        for (int i = 0; i < frames.size(); i++) {
            Node item = sheetsBox.getChildren().get(i);
            double y = item.getBoundsInParent().getMinY();
            double y2 = item.getBoundsInParent().getMaxY();
            boolean near = y2 >= top - vp.getHeight() && y <= bottom + vp.getHeight();
            if (near && !drawn.containsKey(i)) {
                drawn.put(i, null);
                render(i, gen, grey);
            } else if (!near && drawn.size() > KEEP_SHEETS && drawn.get(i) != null) {
                frames.get(i).getChildren().clear();
                drawn.remove(i);
            }
        }
    }

    private void render(int index, int gen, boolean grey) {
        PrintLayout.Sheet sheet = sheets.get(index);
        double pixels = previewScale * (window == null ? 1 : window.getOutputScaleX());
        workers.execute(() -> {
            Map<PrintLayout.Slot, Image> images = new HashMap<>();
            for (PrintLayout.Slot slot : sheet.slots()) {
                if (gen != generation) {
                    return;
                }
                double w0 = Math.max(1, slot.w() * pixels);
                double h0 = Math.max(1, slot.h() * pixels);
                /*
                 * A page scaled far up (actual size of a poster, 400%) is drawn smaller: the preview needs no more
                 * than a few screens of pixels, and the full size could run out of memory.
                 */
                double shrink = Math.min(1, Math.sqrt(PREVIEW_PIXELS / (w0 * h0)));
                int w = Math.max(1, (int) Math.round(w0 * shrink));
                int h = Math.max(1, (int) Math.round(h0 * shrink));
                try {
                    PageBitmap bitmap = source.render(slot.page(), w, h);
                    if (bitmap != null) {
                        images.put(slot, PrintLayout.image(grey ? PrintLayout.grey(bitmap) : bitmap));
                    }
                } catch (RuntimeException | Error closed) {
                    /*
                     * The document was closed while the dialog was open, or the page is too much: the sheet stays
                     * blank.
                     */
                    return;
                }
            }
            Platform.runLater(() -> {
                if (gen != generation || index >= frames.size()) {
                    return;
                }
                Node node = PrintLayout.node(sheet, images::get);
                node.getTransforms().add(new Scale(previewScale, previewScale));
                Group group = new Group(node);
                frames.get(index).getChildren().setAll(group);
                drawn.put(index, group);
            });
        });
    }

    private void print() {
        if (sheets.isEmpty() || printButton.isDisabled() || view.getSource() == null) {
            return;
        }
        PrintLayout.Settings now;
        try {
            now = settings();
        } catch (PageRanges.Invalid wrong) {
            return;
        }
        if (now.pages().isEmpty()) {
            return;
        }
        if (now.printer() != null) {
            REMEMBERED.put("printer", now.printer().getName());
        }
        REMEMBERED.put("paper", now.paper().getName());
        REMEMBERED.put("layout", now.orientation().name());
        REMEMBERED.put("color", String.valueOf(now.color()));
        REMEMBERED.put("perSheet", String.valueOf(now.pagesPerSheet()));
        REMEMBERED.put("margins", margins.get().name());
        for (int i = 0; i < 4; i++) {
            Double mm = marginFields.get(i).getValue();
            if (mm != null) {
                REMEMBERED.put("margin." + MARGIN_SIDES[i], String.valueOf(mm));
            }
        }
        REMEMBERED.put("scale", scale.get().name());
        if (percent.getValue() != null) {
            REMEMBERED.put("scalePercent", String.valueOf(percent.getValue()));
        }
        handle.close();
        view.print(now, jobName);
    }
}
