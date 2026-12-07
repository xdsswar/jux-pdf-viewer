/*
 * JuxPdfViewerSkin.java - module: viewer - author: XDSSWAR
 * The default look of JuxPdfViewer: toolbar, search bar, panel rail, pages and cards.
 *
 * Copyright (c) XTREME SOFTWARE SOLUTIONS. All rights reserved.
 * This file is the property of XTREME SOFTWARE SOLUTIONS.
 */
package com.xss.it.juxviewer.skin;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.BooleanBinding;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.value.ObservableValue;
import javafx.collections.ListChangeListener;
import javafx.event.EventHandler;
import javafx.collections.SetChangeListener;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.SkinBase;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.input.DragEvent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.Pane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.paint.Paint;
import javafx.stage.FileChooser;
import javafx.stage.PopupWindow;
import javafx.stage.Window;
import javafx.util.Duration;
import javafx.util.Subscription;

import com.xss.it.juxviewer.pdf.JuxPageSource;
import com.xss.it.juxviewer.pdf.Workers;
import com.xss.it.juxviewer.ui.I18n;
import com.xss.it.juxviewer.ui.Icon;
import com.xss.it.juxviewer.view.PdfView;
import xss.it.juxviewer.DocumentInfo;
import xss.it.juxviewer.JuxPdfViewer;
import xss.it.juxviewer.PageMode;
import xss.it.juxviewer.SidePanel;
import xss.it.juxviewer.Spread;
import xss.it.juxviewer.Tool;
import xss.it.juxviewer.ViewerException;
import xss.it.juxviewer.ZoomMode;

/**
 * Builds the viewer around the page view the control owns: one bar on top with the panel toggle, the pages, the zoom,
 * the rotation and the tools on the left and the actions on the right; the panels on a rail at the left edge; dialogs
 * as cards over the pages.
 */
public final class JuxPdfViewerSkin extends SkinBase<JuxPdfViewer> {

    private static final double[] ZOOM_STEPS = {0.5, 0.75, 1, 1.25, 1.5, 2, 3, 4};
    /**
     * The width of the strip that resizes the side panel, and the narrowest the panel gets.
     */
    private static final double GRIP = 6;
    /**
     * The viewer's dark theme, carried over to its tooltips.
     */
    private static final PseudoClass DARK = PseudoClass.getPseudoClass("dark");
    private static final double MIN_PANEL = 200;
    /**
     * The room the pages keep beside the widest side panel.
     */
    private static final double MIN_PAGES = 240;

    private final JuxPdfViewer viewer;
    private final PdfView view;
    private final I18n i18n;
    private final ReadOnlyObjectProperty<JuxPageSource> source;

    private final BorderPane root = new BorderPane();
    private final Cards cards = new Cards();
    private final Dialogs dialogs;
    private final LayersPanel layers;
    private final AttachmentsPanel attachments;
    private final HBox searchBar = new HBox();
    private final TextField searchField = new TextField();
    private final ToggleButton matchCase = new ToggleButton("Aa");
    private final ToggleButton wholeWord = new ToggleButton();
    private final PauseTransition searchDelay = new PauseTransition(Duration.millis(250));
    /**
     * The panel the sidebar button brings back.
     */
    private SidePanel lastPanel = SidePanel.THUMBNAILS;

    /**
     * Builds the skin.
     *
     * @param viewer the control
     * @param view   its page view
     * @param i18n   its texts
     * @param source the document it shows
     */
    public JuxPdfViewerSkin(JuxPdfViewer viewer, PdfView view, I18n i18n,
                            ReadOnlyObjectProperty<JuxPageSource> source) {
        super(viewer);
        this.viewer = viewer;
        this.view = view;
        this.i18n = i18n;
        this.source = source;
        this.dialogs = new Dialogs(cards, i18n);
        this.layers = new LayersPanel(i18n, view, Workers.files());
        this.attachments = new AttachmentsPanel(i18n, Workers.files(),
                text -> dialogs.message(i18n.text("error.title"), text, true));
        view.setSidePanelContent(SidePanel.LAYERS, layers);
        view.setSidePanelContent(SidePanel.ATTACHMENTS, attachments);

        root.getStyleClass().add("jux-viewer-root");
        VBox top = new VBox(toolbar(), searchBar());
        root.setTop(top);
        top.visibleProperty().bind(viewer.toolbarVisibleProperty());
        top.managedProperty().bind(top.visibleProperty());

        BorderPane body = new BorderPane(view);
        Node rail = rail();
        body.setLeft(rail);
        StackPane center = new StackPane(body, panelGrip(body), emptyState(), cards);
        root.setCenter(center);
        getChildren().add(root);

        source.subscribe(s -> {
            layers.reset(s);
            attachments.reset(s);
        });
        view.leftProperty().subscribe(this::sizeSidePanel);
        /*
         * An empty viewer has nothing to search and no panel to show.
         */
        viewer.documentInfoProperty().subscribe(info -> {
            if (info == null) {
                searchDelay.stop();
                searchBar.setVisible(false);
            }
            if (view.getLeft() != null) {
                view.getLeft().setVisible(info != null);
                view.getLeft().setManaged(info != null);
            }
        });
        viewer.sidePanelProperty().subscribe(panel -> {
            if (panel != null && panel != SidePanel.NONE) {
                lastPanel = panel;
            }
        });
        /*
         * Cards belong to the document they were opened for: a print dialog or the properties of a document no
         * longer shown would act on the wrong one.
         */
        viewer.documentInfoProperty().addListener(o -> cards.closeAll());

        for (ObservableValue<?> colour : List.of(viewer.accentColorProperty(), viewer.canvasColorProperty(),
                viewer.selectionColorProperty(), viewer.matchColorProperty(), viewer.currentMatchColorProperty())) {
            colour.addListener(o -> applyColours());
        }
        viewer.getPseudoClassStates().addListener((SetChangeListener<PseudoClass>) c -> applyColours());
        applyColours();

        pageMenu();
        /*
         * The window list belongs to the whole program: watched only while the viewer is in a scene, so a viewer
         * dropped by its host is not kept alive by it.
         */
        watching = viewer.sceneProperty().subscribe(scene -> {
            Window.getWindows().removeListener(popupWatcher);
            if (scene != null) {
                Window.getWindows().addListener(popupWatcher);
            }
        });
        dropFiles();
        viewer.addEventFilter(KeyEvent.KEY_PRESSED, keys);
    }

    /**
     * Closes every card: another document is being opened, so a card still asking for the last one's password
     * gives way (its open is cancelled).
     */
    public void closeCards() {
        cards.closeAll();
    }

    /**
     * Asks for a password with the viewer's own card.
     *
     * @param name  the document's name
     * @param wrong true when the last password did not fit
     * @return completes with the password, or null when the user gave up
     */
    public CompletableFuture<String> askPassword(String name, boolean wrong) {
        return dialogs.password(name, wrong);
    }

    /**
     * Says why a document could not be opened.
     *
     * @param e the failure
     */
    public void showError(ViewerException e) {
        String name = e.file() == null || e.file().getFileName() == null ? "" : e.file().getFileName().toString();
        String key = "error." + e.reason().name().toLowerCase(Locale.ROOT);
        dialogs.message(i18n.text("error.open", name), i18n.text(key), true);
    }

    /**
     * Shows the search bar, optionally with a query.
     *
     * @param query the text to search for; null to keep what the field holds
     */
    public void showSearch(String query) {
        searchBar.setVisible(true);
        if (query != null) {
            searchField.setText(query);
            /*
             * The new text also started the typing delay: the search runs now, and only once.
             */
            searchDelay.stop();
            runSearch();
        }
        searchField.requestFocus();
        searchField.selectAll();
    }

    /**
     * Opens the print dialog, or says why it can't.
     */
    public void print() {
        JuxPageSource shown = source.get();
        if (shown == null) {
            return;
        }
        if (!shown.allowsPrint()) {
            dialogs.message(i18n.text("print.title"), i18n.text("print.forbidden"), false);
            return;
        }
        DocumentInfo info = viewer.getDocumentInfo();
        PrintDialog.open(cards, i18n, view, Workers.printing(), info == null ? "" : info.name(),
                () -> dialogs.message(i18n.text("print.title"), i18n.text("print.notReady"), false));
    }

    /**
     * Shows the viewer's settings: theme, language, accent, annotations.
     */
    public void showSettings() {
        dialogs.settings(viewer);
    }

    /**
     * Shows a document's properties.
     *
     * @param info the document
     */
    public void showProperties(DocumentInfo info) {
        dialogs.properties(info);
    }

    private HBox toolbar() {
        ToggleButton sidebar = iconToggle("panel-left", "toolbar.sidebar");
        /*
         * Followed by hand, not bound: a click sets the toggle's state, which a binding would refuse.
         */
        Runnable showPanel = () -> sidebar.setSelected(viewer.getSidePanel() != SidePanel.NONE
                && viewer.getDocumentInfo() != null);
        viewer.sidePanelProperty().addListener(o -> showPanel.run());
        viewer.documentInfoProperty().addListener(o -> showPanel.run());
        showPanel.run();
        sidebar.setOnAction(e -> {
            viewer.setSidePanel(viewer.getSidePanel() == SidePanel.NONE ? lastPanel : SidePanel.NONE);
            showPanel.run();
        });

        TextField pageField = new TextField();
        pageField.getStyleClass().add("jux-page-field");
        Label pageTotal = new Label();
        pageTotal.getStyleClass().add("jux-page-total");
        pageTotal.textProperty().bind(viewer.pageCountProperty().asString("/ %d"));
        pageTotal.visibleProperty().bind(viewer.pageCountProperty().greaterThan(0));
        viewer.currentPageProperty().subscribe(p -> {
            if (!pageField.isFocused()) {
                pageField.setText(viewer.getPageCount() == 0 ? "" : String.valueOf(p.intValue() + 1));
            }
        });
        viewer.pageCountProperty().subscribe(n -> pageField.setText(n.intValue() == 0 ? ""
                : String.valueOf(viewer.getCurrentPage() + 1)));
        pageField.setOnAction(e -> {
            try {
                viewer.goToPage(Integer.parseInt(pageField.getText().strip()) - 1);
            } catch (NumberFormatException wrong) {
                /*
                 * Not a number: the field shows the page again.
                 */
            }
            pageField.setText(String.valueOf(viewer.getCurrentPage() + 1));
            view.keyTarget().requestFocus();
        });
        pageField.focusedProperty().addListener((o, was, now) -> {
            if (!now && viewer.getPageCount() > 0) {
                pageField.setText(String.valueOf(viewer.getCurrentPage() + 1));
            }
        });

        Button first = iconButton("chevrons-left", "more.first", viewer::firstPage);
        Button previous = iconButton("chevron-left", "toolbar.previous", viewer::previousPage);
        Button next = iconButton("chevron-right", "toolbar.next", viewer::nextPage);
        Button last = iconButton("chevrons-right", "more.last", viewer::lastPage);
        BooleanBinding atFirst = Bindings.createBooleanBinding(() -> viewer.getCurrentPage() <= 0,
                viewer.currentPageProperty());
        BooleanBinding atLast = Bindings.createBooleanBinding(
                () -> viewer.getCurrentPage() >= viewer.getPageCount() - 1,
                viewer.currentPageProperty(), viewer.pageCountProperty());

        Button zoomOut = iconButton("zoom-out", "toolbar.zoomOut", viewer::zoomOut);
        Button zoomIn = iconButton("zoom-in", "toolbar.zoomIn", viewer::zoomIn);
        ComboBox<String> zoomBox = zoomBox();
        Button fit = iconButton("maximize", "toolbar.fitPage", () -> {
            if (viewer.getZoomMode() == ZoomMode.FIT_PAGE) {
                viewer.fitWidth();
            } else {
                viewer.fitPage();
            }
        });
        viewer.zoomModeProperty().subscribe(mode -> {
            boolean page = mode == ZoomMode.FIT_PAGE;
            ((Icon) fit.getGraphic()).nameProperty().set(page ? "columns" : "maximize");
            fit.getTooltip().textProperty().unbind();
            fit.getTooltip().textProperty().bind(i18n.text(page ? "toolbar.fitWidth" : "toolbar.fitPage"));
        });
        Button rotateLeft = iconButton("rotate-ccw", "view.rotateCounter", viewer::rotateCounterClockwise);
        Button rotateRight = iconButton("rotate-cw", "view.rotateClockwise", viewer::rotateClockwise);

        HBox left = new HBox(4, sidebar, separator(), first, previous, pageField, pageTotal, next, last,
                separator(), zoomOut, zoomBox, zoomIn, separator(), fit, rotateLeft, rotateRight);
        left.setAlignment(Pos.CENTER_LEFT);

        ToggleGroup tools = new ToggleGroup();
        ToggleButton select = iconToggle("text-cursor", "toolbar.select");
        ToggleButton hand = iconToggle("hand", "toolbar.hand");
        select.setToggleGroup(tools);
        hand.setToggleGroup(tools);
        viewer.toolProperty().subscribe(t -> {
            select.setSelected(t == Tool.SELECT);
            hand.setSelected(t == Tool.HAND);
        });
        /*
         * A click on the tool already in use would turn its button off: it stays on.
         */
        select.setOnAction(e -> {
            viewer.setTool(Tool.SELECT);
            select.setSelected(true);
        });
        hand.setOnAction(e -> {
            viewer.setTool(Tool.HAND);
            hand.setSelected(true);
        });

        Button search = iconButton("search", "toolbar.search", () -> showSearch(null));
        Button open = iconButton("folder-open", "toolbar.open", this::chooseFile);
        open.visibleProperty().bind(viewer.openButtonVisibleProperty());
        open.managedProperty().bind(open.visibleProperty());
        Button printButton = iconButton("printer", "toolbar.print", viewer::print);
        printButton.visibleProperty().bind(viewer.printButtonVisibleProperty());
        printButton.managedProperty().bind(printButton.visibleProperty());

        left.getChildren().addAll(separator(), select, hand);
        HBox right = new HBox(4, viewMenu(), search, open, printButton, moreMenu());
        right.setAlignment(Pos.CENTER_RIGHT);

        for (Node needsDocument : List.of(sidebar, pageField, zoomOut, zoomBox, zoomIn, fit, rotateLeft, rotateRight, select, hand, search,
                printButton)) {
            needsDocument.disableProperty().bind(viewer.documentInfoProperty().isNull());
        }
        first.disableProperty().bind(viewer.documentInfoProperty().isNull().or(atFirst));
        previous.disableProperty().bind(first.disableProperty());
        next.disableProperty().bind(viewer.documentInfoProperty().isNull().or(atLast));
        last.disableProperty().bind(next.disableProperty());

        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox toolbar = new HBox(left, gap, right);
        toolbar.getStyleClass().add("jux-toolbar");
        return toolbar;
    }

    private ComboBox<String> zoomBox() {
        ComboBox<String> box = new ComboBox<>();
        box.getStyleClass().add("jux-zoom-box");
        box.setEditable(true);
        box.setVisibleRowCount(12);
        Runnable fill = () -> {
            List<String> items = new ArrayList<>();
            items.add(i18n.get("zoom.fitWidth"));
            items.add(i18n.get("zoom.fitPage"));
            for (double step : ZOOM_STEPS) {
                items.add(percent(step));
            }
            box.getItems().setAll(items);
        };
        /*
         * The box shows the zoom in effect as its value, not only as its text: an editable box commits its text
         * when it loses the focus, and a text other than its value would come back as a new choice (a fitted
         * zoom turned into a fixed one the moment the pages took the focus).
         */
        boolean[] showing = {false};
        Runnable show = () -> {
            showing[0] = true;
            String text = percent(viewer.getZoom());
            box.setValue(text);
            box.getEditor().setText(text);
            showing[0] = false;
        };
        fill.run();
        i18n.textsProperty().addListener(o -> {
            fill.run();
            show.run();
        });
        viewer.zoomProperty().addListener(o -> {
            if (!box.getEditor().isFocused()) {
                show.run();
            }
        });
        show.run();
        box.setOnAction(e -> {
            String chosen = box.getValue();
            if (showing[0] || chosen == null) {
                return;
            }
            if (chosen.equals(i18n.get("zoom.fitWidth"))) {
                viewer.fitWidth();
            } else if (chosen.equals(i18n.get("zoom.fitPage"))) {
                viewer.fitPage();
            } else {
                try {
                    double value = Double.parseDouble(chosen.replace("%", "").replace(',', '.').strip());
                    viewer.setZoom(Math.clamp(value, 10, 6400) / 100);
                } catch (NumberFormatException wrong) {
                    /*
                     * Not a number: the zoom in effect shows again below.
                     */
                }
            }
            /*
             * After the box has finished with this choice: setting its value from inside its own action is not
             * safe.
             */
            Platform.runLater(() -> {
                show.run();
                view.keyTarget().requestFocus();
            });
        });
        return box;
    }

    private static String percent(double zoom) {
        return Math.round(zoom * 100) + "%";
    }

    private MenuButton viewMenu() {
        ToggleGroup modes = new ToggleGroup();
        RadioMenuItem continuous = radio("view.continuous", modes, "page-continuous");
        RadioMenuItem single = radio("view.single", modes, "page-single");
        viewer.pageModeProperty().subscribe(m -> {
            continuous.setSelected(m == PageMode.CONTINUOUS);
            single.setSelected(m == PageMode.SINGLE);
        });
        continuous.setOnAction(e -> viewer.setPageMode(PageMode.CONTINUOUS));
        single.setOnAction(e -> viewer.setPageMode(PageMode.SINGLE));

        ToggleGroup spreads = new ToggleGroup();
        RadioMenuItem one = radio("view.onePage", spreads, "page-one");
        RadioMenuItem two = radio("view.twoPages", spreads, "page-double");
        RadioMenuItem cover = radio("view.cover", spreads, "page-cover");
        viewer.spreadProperty().subscribe(s -> {
            one.setSelected(s == Spread.NONE);
            two.setSelected(s == Spread.TWO);
            cover.setSelected(s == Spread.COVER);
        });
        one.setOnAction(e -> viewer.setSpread(Spread.NONE));
        two.setOnAction(e -> viewer.setSpread(Spread.TWO));
        cover.setOnAction(e -> viewer.setSpread(Spread.COVER));

        MenuItem clockwise = item("view.rotateClockwise", "rotate-cw", viewer::rotateClockwise);
        MenuItem counter = item("view.rotateCounter", "rotate-ccw", viewer::rotateCounterClockwise);

        MenuButton menu = new MenuButton();
        menu.getStyleClass().add("jux-icon-button");
        menu.getStyleClass().add("jux-no-arrow");
        Icon icon = new Icon("page-continuous");
        /*
         * The button shows the layout in use: an open book for spreads, else one page or a column of pages.
         */
        Runnable showLayout = () -> icon.nameProperty().set(viewer.getSpread() != Spread.NONE ? "page-double"
                : viewer.getPageMode() == PageMode.SINGLE ? "page-single" : "page-continuous");
        viewer.pageModeProperty().addListener(o -> showLayout.run());
        viewer.spreadProperty().addListener(o -> showLayout.run());
        showLayout.run();
        menu.setGraphic(icon);
        menu.setTooltip(tooltip("toolbar.view"));
        menu.getItems().addAll(continuous, single, new SeparatorMenuItem(), one, two, cover,
                new SeparatorMenuItem(), clockwise, counter);
        menu.disableProperty().bind(viewer.documentInfoProperty().isNull());
        return menu;
    }

    private MenuButton moreMenu() {
        CheckMenuItem annotations = new CheckMenuItem();
        annotations.textProperty().bind(i18n.text("more.annotations"));
        annotations.selectedProperty().bindBidirectional(viewer.showAnnotationsProperty());
        MenuItem copy = item("view.copy", "copy", viewer::copySelection);
        copy.disableProperty().bind(viewer.hasSelectionProperty().not());
        MenuItem selectAll = item("view.selectAll", "text-select", viewer::selectAll);
        MenuItem actual = item("more.actualSize", "actual-size", viewer::actualSize);
        MenuItem properties = item("more.properties", "info", viewer::showProperties);
        MenuItem settings = item("more.settings", "settings", this::showSettings);
        MenuItem about = item("more.about", "circle-help", dialogs::about);

        MenuButton menu = new MenuButton();
        menu.getStyleClass().add("jux-icon-button");
        menu.setGraphic(new Icon("more-vertical"));
        menu.getStyleClass().add("jux-no-arrow");
        menu.setTooltip(tooltip("toolbar.more"));
        menu.getItems().addAll(copy, selectAll, new SeparatorMenuItem(), actual,
                new SeparatorMenuItem(), annotations, new SeparatorMenuItem(), properties, about, settings);
        /*
         * Settings make sense without a document, so the menu stays open to them; the rest waits for one.
         */
        for (MenuItem needsDocument : List.of(selectAll, actual, annotations, properties)) {
            needsDocument.disableProperty().bind(viewer.documentInfoProperty().isNull());
        }
        return menu;
    }

    private HBox searchBar() {
        searchBar.getStyleClass().add("jux-search-bar");
        searchBar.setVisible(false);
        searchBar.managedProperty().bind(searchBar.visibleProperty());

        Icon glass = new Icon("search");
        searchField.getStyleClass().add("jux-search-field");
        searchField.promptTextProperty().bind(i18n.text("search.prompt"));
        searchDelay.setOnFinished(e -> runSearch());
        searchField.textProperty().addListener(o -> searchDelay.playFromStart());
        searchField.addEventHandler(KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == KeyCode.ENTER) {
                searchDelay.stop();
                if (viewer.matchCountProperty().get() == 0) {
                    runSearch();
                } else if (e.isShiftDown()) {
                    viewer.previousMatch();
                } else {
                    viewer.nextMatch();
                }
                e.consume();
            } else if (e.getCode() == KeyCode.ESCAPE) {
                hideSearch();
                e.consume();
            }
        });

        Label count = new Label();
        count.getStyleClass().add("jux-search-count");
        count.textProperty().bind(Bindings.createStringBinding(() -> {
            int total = viewer.matchCountProperty().get();
            int at = viewer.currentMatchProperty().get();
            if (searchField.getText().isBlank()) {
                return "";
            }
            if (total == 0) {
                return i18n.get(viewer.searchingProperty().get() ? "search.searching" : "search.none");
            }
            return i18n.get("search.count", at + 1, total) + (viewer.searchingProperty().get() ? "…" : "");
        }, viewer.matchCountProperty(), viewer.currentMatchProperty(), viewer.searchingProperty(),
                searchField.textProperty(), i18n.textsProperty()));

        matchCase.getStyleClass().add("jux-search-option");
        matchCase.setTooltip(tooltip("search.matchCase"));
        wholeWord.getStyleClass().add("jux-search-option");
        wholeWord.textProperty().bind(i18n.text("search.wholeWordShort"));
        wholeWord.setTooltip(tooltip("search.wholeWord"));
        matchCase.selectedProperty().addListener(o -> runSearch());
        wholeWord.selectedProperty().addListener(o -> runSearch());

        Button previous = iconButton("chevron-up", "search.previous", viewer::previousMatch);
        Button next = iconButton("chevron-down", "search.next", viewer::nextMatch);
        previous.disableProperty().bind(viewer.matchCountProperty().isEqualTo(0));
        next.disableProperty().bind(viewer.matchCountProperty().isEqualTo(0));
        Button close = iconButton("x", "search.close", this::hideSearch);

        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        searchBar.getChildren().addAll(glass, searchField, count, previous, next, separator(), matchCase, wholeWord,
                gap, close);
        searchBar.setAlignment(Pos.CENTER_LEFT);
        return searchBar;
    }

    private void runSearch() {
        viewer.search(searchField.getText(), matchCase.isSelected(), wholeWord.isSelected());
    }

    private void hideSearch() {
        closeSearch();
    }

    /**
     * Ends the search: the hits go, and the search bar closes with them, so it never shows a query with no results
     * left. The pages take the keys back when the bar had them.
     */
    public void closeSearch() {
        boolean open = searchBar.isVisible();
        searchDelay.stop();
        searchBar.setVisible(false);
        view.clearSearch();
        if (open) {
            view.keyTarget().requestFocus();
        }
    }

    private Node rail() {
        VBox rail = new VBox();
        rail.getStyleClass().add("jux-rail");
        ToggleGroup group = new ToggleGroup();
        record Entry(SidePanel panel, String icon, String key) {
        }
        for (Entry entry : List.of(new Entry(SidePanel.THUMBNAILS, "images", "panel.thumbnails"),
                new Entry(SidePanel.OUTLINE, "bookmark", "panel.outline"),
                new Entry(SidePanel.LAYERS, "layers", "panel.layers"),
                new Entry(SidePanel.ATTACHMENTS, "paperclip", "panel.attachments"))) {
            ToggleButton button = iconToggle(entry.icon(), entry.key());
            button.setToggleGroup(group);
            button.setOnAction(e -> viewer.setSidePanel(button.isSelected() ? entry.panel() : SidePanel.NONE));
            viewer.sidePanelProperty().subscribe(p -> button.setSelected(p == entry.panel()));
            rail.getChildren().add(button);
        }
        rail.visibleProperty().bind(viewer.railVisibleProperty().and(viewer.documentInfoProperty().isNotNull()));
        rail.managedProperty().bind(rail.visibleProperty());
        return rail;
    }

    /**
     * Every panel the view shows on its left takes the width the control asks for.
     */
    private void sizeSidePanel(Node panel) {
        if (panel instanceof Region region && !region.prefWidthProperty().isBound()) {
            region.minWidthProperty().bind(viewer.sidebarWidthProperty());
            region.prefWidthProperty().bind(viewer.sidebarWidthProperty());
            region.maxWidthProperty().bind(viewer.sidebarWidthProperty());
        }
    }

    /**
     * A thin strip over the right edge of the side panel: dragging it sets the panel's width.
     */
    private Pane panelGrip(BorderPane body) {
        Region grip = new Region();
        grip.getStyleClass().add("jux-panel-grip");
        grip.setCursor(Cursor.H_RESIZE);
        grip.setPrefWidth(GRIP);
        Pane layer = new Pane(grip);
        layer.setPickOnBounds(false);
        grip.prefHeightProperty().bind(layer.heightProperty());
        grip.layoutXProperty().bind(Bindings.createDoubleBinding(
                () -> view.getLayoutX() + viewer.getSidebarWidth() - GRIP / 2,
                view.layoutXProperty(), viewer.sidebarWidthProperty()));
        /*
         * From the same values that show the panel, not from the panel's own visibility, which other listeners
         * of the document change only after this one has been asked.
         */
        grip.visibleProperty().bind(Bindings.createBooleanBinding(
                () -> view.getLeft() != null && viewer.getDocumentInfo() != null
                        && viewer.getSidePanel() != SidePanel.NONE && !viewer.sidebarWidthProperty().isBound(),
                view.leftProperty(), viewer.sidePanelProperty(), viewer.documentInfoProperty()));
        double[] start = new double[2];
        grip.setOnMousePressed(e -> {
            start[0] = e.getScreenX();
            start[1] = viewer.getSidebarWidth();
            e.consume();
        });
        grip.setOnMouseDragged(e -> {
            /*
             * As wide as the thumbnails' twelve columns need, but the pages always keep some room.
             */
            double least = narrowestPanel();
            double most = Math.max(least, body.getWidth() - view.getLayoutX() - MIN_PAGES);
            viewer.setSidebarWidth(Math.clamp(start[1] + e.getScreenX() - start[0], least, most));
            e.consume();
        });
        /*
         * Larger thumbnails widen a panel too narrow for one column of them.
         */
        viewer.thumbnailScaleProperty().addListener(o -> {
            if (!viewer.sidebarWidthProperty().isBound() && viewer.getSidebarWidth() < narrowestPanel()) {
                viewer.setSidebarWidth(narrowestPanel());
            }
        });
        return layer;
    }

    /**
     * The narrowest the side panel gets: with thumbnails, still one column of them.
     */
    private double narrowestPanel() {
        return viewer.getSidePanel() == SidePanel.THUMBNAILS
                ? Math.max(MIN_PANEL, PdfView.thumbnailPanelWidth(viewer.getThumbnailScale())) : MIN_PANEL;
    }

    private Node emptyState() {
        Icon icon = new Icon("file-text");
        icon.getStyleClass().add("jux-empty-icon");
        Label title = new Label();
        title.textProperty().bind(i18n.text("empty.title"));
        title.getStyleClass().add("jux-empty-title");
        Label hint = new Label();
        hint.textProperty().bind(i18n.text("empty.hint"));
        hint.getStyleClass().add("jux-muted");
        Button open = new Button();
        open.textProperty().bind(i18n.text("empty.open"));
        open.setGraphic(new Icon("folder-open"));
        open.getStyleClass().add("jux-primary");
        open.setOnAction(e -> chooseFile());
        open.visibleProperty().bind(viewer.openButtonVisibleProperty());
        open.managedProperty().bind(open.visibleProperty());

        VBox empty = new VBox(icon, title, hint, open);
        empty.getStyleClass().add("jux-empty");
        empty.visibleProperty().bind(viewer.documentInfoProperty().isNull().and(viewer.loadingProperty().not()));
        empty.setPickOnBounds(false);
        return empty;
    }

    private void chooseFile() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(i18n.get("toolbar.open"));
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter(i18n.get("open.filter"), "*.pdf",
                "*.PDF"));
        File file = chooser.showOpenDialog(viewer.getScene() == null ? null : viewer.getScene().getWindow());
        if (file != null) {
            viewer.open(file.toPath());
        }
    }

    /**
     * A PDF dropped anywhere on the viewer opens.
     */
    private void dropFiles() {
        root.addEventHandler(DragEvent.DRAG_OVER, e -> {
            if (pdfIn(e) != null && !cards.showing()) {
                e.acceptTransferModes(TransferMode.COPY);
                if (!root.getStyleClass().contains("jux-drop-target")) {
                    root.getStyleClass().add("jux-drop-target");
                }
            }
            e.consume();
        });
        root.addEventHandler(DragEvent.DRAG_EXITED, e -> root.getStyleClass().remove("jux-drop-target"));
        root.addEventHandler(DragEvent.DRAG_DROPPED, e -> {
            root.getStyleClass().remove("jux-drop-target");
            File file = pdfIn(e);
            if (file != null) {
                viewer.open(file.toPath());
            }
            e.setDropCompleted(file != null);
            e.consume();
        });
    }

    private static File pdfIn(DragEvent e) {
        if (!e.getDragboard().hasFiles()) {
            return null;
        }
        return e.getDragboard().getFiles().stream()
                .filter(f -> f.isFile() && f.getName().toLowerCase(Locale.ROOT).endsWith(".pdf"))
                .findFirst().orElse(null);
    }

    private static final KeyCombination FIND = KeyCombination.keyCombination("Shortcut+F");
    private static final KeyCombination OPEN = KeyCombination.keyCombination("Shortcut+O");
    private static final KeyCombination PRINT = KeyCombination.keyCombination("Shortcut+P");
    private static final KeyCombination ROTATE = KeyCombination.keyCombination("Shortcut+R");
    private static final KeyCombination NEXT_HIT = KeyCombination.keyCombination("F3");
    private static final KeyCombination PREVIOUS_HIT = KeyCombination.keyCombination("Shift+F3");

    private void onKey(KeyEvent e) {
        if (cards.showing()) {
            return;
        }
        boolean hasDocument = viewer.getDocumentInfo() != null;
        if (FIND.match(e) && hasDocument) {
            showSearch(null);
        } else if (OPEN.match(e) && viewer.isOpenButtonVisible()) {
            chooseFile();
        } else if (PRINT.match(e) && hasDocument && viewer.isPrintButtonVisible()) {
            print();
        } else if (ROTATE.match(e) && hasDocument) {
            viewer.rotateClockwise();
        } else if (NEXT_HIT.match(e)) {
            viewer.nextMatch();
        } else if (PREVIOUS_HIT.match(e)) {
            viewer.previousMatch();
        } else {
            return;
        }
        e.consume();
    }

    /**
     * Puts the colours set on the control (in code or CSS) over the theme's, as looked-up colours on the root, so
     * every rule that reads them follows.
     */
    private void applyColours() {
        boolean dark = viewer.getPseudoClassStates().stream().anyMatch(p -> p.getPseudoClassName().equals("dark"));
        StringBuilder style = new StringBuilder();
        if (viewer.getAccentColor() instanceof Color accent) {
            Color soft = Color.color(accent.getRed(), accent.getGreen(), accent.getBlue(), dark ? 0.22 : 0.14);
            Color ink = dark ? accent.interpolate(Color.WHITE, 0.25) : accent.interpolate(Color.BLACK, 0.25);
            Color text = accent.getBrightness() > 0.75 && accent.getSaturation() < 0.6 ? Color.BLACK : Color.WHITE;
            style.append("-jux-accent: ").append(css(accent)).append(';')
                    .append("-jux-accent-soft: ").append(css(soft)).append(';')
                    .append("-jux-accent-ink: ").append(css(ink)).append(';')
                    .append("-jux-accent-text: ").append(css(text)).append(';');
        }
        put(style, "-jux-canvas", viewer.getCanvasColor());
        put(style, "-jux-selection", viewer.getSelectionColor());
        put(style, "-jux-search-hit", viewer.getMatchColor());
        put(style, "-jux-search-current", viewer.getCurrentMatchColor());
        root.setStyle(style.toString());
    }

    private static void put(StringBuilder style, String name, Paint paint) {
        if (paint instanceof Color colour) {
            style.append(name).append(": ").append(css(colour)).append(';');
        }
    }

    private static String css(Color c) {
        return String.format(Locale.ROOT, "rgba(%d, %d, %d, %.3f)", Math.round(c.getRed() * 255),
                Math.round(c.getGreen() * 255), Math.round(c.getBlue() * 255), c.getOpacity());
    }

    private Button iconButton(String icon, String tipKey, Runnable action) {
        Button button = new Button();
        button.setGraphic(new Icon(icon));
        button.getStyleClass().add("jux-icon-button");
        button.setTooltip(tooltip(tipKey));
        button.accessibleTextProperty().bind(i18n.text(tipKey));
        button.setFocusTraversable(false);
        button.setOnAction(e -> action.run());
        return button;
    }

    private ToggleButton iconToggle(String icon, String tipKey) {
        ToggleButton button = new ToggleButton();
        button.setGraphic(new Icon(icon));
        button.getStyleClass().add("jux-icon-button");
        button.setTooltip(tooltip(tipKey));
        button.accessibleTextProperty().bind(i18n.text(tipKey));
        button.setFocusTraversable(false);
        return button;
    }

    private Tooltip tooltip(String key) {
        Tooltip tip = new Tooltip();
        tip.getStyleClass().add("jux-tooltip");
        tip.textProperty().bind(i18n.text(key));
        tip.setShowDelay(Duration.millis(450));
        return tip;
    }

    private RadioMenuItem radio(String key, ToggleGroup group, String icon) {
        RadioMenuItem item = new RadioMenuItem();
        item.textProperty().bind(i18n.text(key));
        item.setToggleGroup(group);
        item.setGraphic(new Icon(icon));
        return item;
    }

    private MenuItem item(String key, String icon, Runnable action) {
        MenuItem item = new MenuItem();
        item.textProperty().bind(i18n.text(key));
        item.setGraphic(new Icon(icon));
        item.setOnAction(e -> action.run());
        return item;
    }

    /**
     * Adds the viewer's actions under the page menu's own (copy, select all, search): zoom, layout, print. The
     * shortcuts are shown for reference; the keys themselves are handled by the view and the skin.
     */
    private void pageMenu() {
        MenuItem zoomIn = shortcut(item("toolbar.zoomIn.short", "zoom-in", viewer::zoomIn), "Shortcut+Plus");
        MenuItem zoomOut = shortcut(item("toolbar.zoomOut.short", "zoom-out", viewer::zoomOut), "Shortcut+Minus");
        MenuItem fitWidth = item("zoom.fitWidth", "columns", viewer::fitWidth);
        MenuItem fitPage = item("zoom.fitPage", "maximize", viewer::fitPage);
        MenuItem rotate = shortcut(item("view.rotateClockwise", "rotate-cw", viewer::rotateClockwise), "Shortcut+R");
        MenuItem printItem = shortcut(item("toolbar.print.short", "printer", viewer::print), "Shortcut+P");
        printItem.visibleProperty().bind(viewer.printButtonVisibleProperty());
        MenuItem properties = item("more.properties", "info", viewer::showProperties);
        view.menuExtras().setAll(zoomIn, zoomOut, fitWidth, fitPage, rotate, new SeparatorMenuItem(), printItem,
                properties);
    }

    private static MenuItem shortcut(MenuItem item, String keys) {
        item.setAccelerator(KeyCombination.keyCombination(keys));
        return item;
    }

    private static Region separator() {
        Region line = new Region();
        line.getStyleClass().add("jux-toolbar-separator");
        return line;
    }

    /**
     * Menus, lists and tooltips open in windows of their own, where the control's stylesheet does not reach. Each
     * one opened from inside the viewer gets it on its scene; its CSS parent is still the node that opened it, so
     * the colour tokens, the dark state and the colours set on the control follow.
     */
    private final EventHandler<KeyEvent> keys = this::onKey;
    private Subscription watching;
    private final ListChangeListener<Window> popupWatcher = c -> {
        while (c.next()) {
            for (Window w : c.getAddedSubList()) {
                if (w instanceof Tooltip tip && tip.getStyleClass().contains("jux-tooltip")) {
                    /*
                     * A tooltip opens for its window, not its node, so it is known by its class instead; it can't
                     * reach the viewer's colours through its owner, so it carries the theme itself.
                     */
                    List<String> sheets = tip.getScene().getStylesheets();
                    String css = getSkinnable().getUserAgentStylesheet();
                    if (!sheets.contains(css)) {
                        sheets.add(css);
                    }
                    tip.pseudoClassStateChanged(DARK, getSkinnable().getPseudoClassStates().contains(DARK));
                } else if (w instanceof PopupWindow popup && insideViewer(popup.getOwnerNode())) {
                    List<String> sheets = popup.getScene().getStylesheets();
                    String css = getSkinnable().getUserAgentStylesheet();
                    if (!sheets.contains(css)) {
                        sheets.add(css);
                    }
                }
            }
        }
    };

    private boolean insideViewer(Node node) {
        for (Node n = node; n != null; n = n.getParent()) {
            if (n == getSkinnable()) {
                return true;
            }
        }
        return false;
    }

    @Override
    public void dispose() {
        watching.unsubscribe();
        Window.getWindows().removeListener(popupWatcher);
        getSkinnable().removeEventFilter(KeyEvent.KEY_PRESSED, keys);
        view.setSidePanelContent(SidePanel.LAYERS, null);
        view.setSidePanelContent(SidePanel.ATTACHMENTS, null);
        getChildren().clear();
        super.dispose();
    }
}
