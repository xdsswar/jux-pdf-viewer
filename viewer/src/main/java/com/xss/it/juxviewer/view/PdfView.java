/*
 * PdfView.java - module: viewer - author: XDSSWAR
 * Read-only PDF viewer: continuous pages, zoom, text selection, search, links, thumbnails, outline and printing.
 *
 * Copyright (c) XTREME SOFTWARE SOLUTIONS. All rights reserved.
 * This file is the property of XTREME SOFTWARE SOLUTIONS.
 */
package com.xss.it.juxviewer.view;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import javafx.animation.AnimationTimer;
import javafx.application.Platform;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.DoubleProperty;
import javafx.beans.property.IntegerProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.ReadOnlyDoubleProperty;
import javafx.beans.property.ReadOnlyDoubleWrapper;
import javafx.beans.property.ReadOnlyIntegerProperty;
import javafx.beans.property.ReadOnlyIntegerWrapper;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.value.ObservableValue;
import javafx.geometry.Insets;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.Tooltip;
import javafx.scene.image.Image;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.Pane;
import javafx.scene.layout.StackPane;
import javafx.scene.shape.Rectangle;
import javafx.stage.Window;
import javafx.util.Duration;

import com.xss.it.juxviewer.ui.Icon;
import xss.it.juxviewer.PageMode;
import xss.it.juxviewer.SidePanel;
import xss.it.juxviewer.Spread;
import xss.it.juxviewer.Tool;
import xss.it.juxviewer.ZoomMode;

/**
 * Shows the pages of one document stacked vertically, like the PDF viewer of a browser. It is read only: it never
 * changes the document.
 * <p>
 * <b>Rendering.</b> Pages are rasterised off the FX thread by the supplied executor, only for the pages on screen
 * plus one neighbour on each side. A picture is rendered at the device pixels of the window (layout size times the
 * output scale of the screen) and shown so that one picture pixel is one screen pixel. A page of up to
 * {@value #WHOLE_PIXELS} device pixels is rendered whole and kept in a small cache; a larger one (zoomed in) is
 * rendered only where it is visible, plus a border, and rendered again as the view moves. While a zoom is in progress
 * the older picture stretches until the new one arrives. Every change of scale bumps a generation number, so a late
 * render of an older scale is dropped.
 * <p>
 * <b>Text.</b> The characters of a page are loaded on the workers when the page comes into view and arranged by
 * {@link TextLayout}. A selection runs from an anchor caret to a focus caret, each a page and a position between
 * characters, so it can span lines and pages. Search runs page by page on one worker and streams its hits in.
 * <p>
 * <b>Ownership.</b> The view never closes a {@link PageSource}: the caller makes it, hands it over with
 * {@link #setSource(PageSource)}, takes it out again (another source, or null) and then closes it.
 */
public class PdfView extends BorderPane {

    /**
     * Texts of the view, supplied translated by the app.
     *
     * @param copy         context menu: copy
     * @param selectAll    context menu: select all
     * @param searchFor    context menu: search for the selection, with {@code %s} for the text
     * @param outlineEmpty shown in the outline panel when the document has no bookmarks
     * @param loading      shown while a document is being opened
     * @param pageTooltip  tooltip of an internal link, with {@code %d} for the page number
     */
    public record Labels(String copy, String selectAll, String searchFor, String outlineEmpty, String loading,
                         String pageTooltip) {

        /**
         * English defaults used until the app sets translated text.
         */
        public static final Labels ENGLISH = new Labels("Copy", "Select all", "Search for “%s”",
                "This document has no bookmarks", "Loading…", "Page %d");

        /**
         * Texts without a link tooltip of their own ("Page %d" is used).
         *
         * @param copy         context menu: copy
         * @param selectAll    context menu: select all
         * @param searchFor    context menu: search for the selection, with {@code %s}
         * @param outlineEmpty empty outline text
         * @param loading      loading text
         */
        public Labels(String copy, String selectAll, String searchFor, String outlineEmpty, String loading) {
            this(copy, selectAll, searchFor, outlineEmpty, loading, "Page %d");
        }
    }

    /**
     * CSS pixels per point: 96 dpi screen over 72 points per inch.
     */
    static final double PX_PER_POINT = 96.0 / 72.0;
    /**
     * Gap between the pages and around them, in layout pixels.
     */
    static final double GAP = 14;
    /**
     * Most device pixels of a page rendered whole: 6 million is 24 MB as BGRA.
     */
    static final long WHOLE_PIXELS = 6_000_000L;
    /**
     * Most device pixels of a rendered region: 12 million is 48 MB, a 4K viewport with its border.
     */
    static final long MAX_REGION_PIXELS = 12_000_000L;
    /**
     * Longest side in device pixels of any picture. A picture becomes one texture, and a texture longer than the
     * graphics card allows is not drawn at all; a long strip of a page (a receipt, a banner) would stay blank. 8192
     * is safe on every card JavaFX runs on.
     */
    static final int MAX_SIDE = 8192;
    /**
     * Border in device pixels rendered around the visible region, so a small scroll needs no new render.
     */
    static final int REGION_MARGIN = 256;
    /**
     * Most device pixels of the whole-page pictures kept in memory, together: 24 million is 96 MB as BGRA. Counted in
     * pixels, not pictures: eight pictures near the whole-page limit held almost 200 MB per open tab, while small
     * pictures (a page at 100%) can be kept by the dozen for the same memory.
     */
    static final long CACHE_PIXELS = 24_000_000L;
    /**
     * Pages before and after the wanted range whose text and links stay in memory. The text of a long book would
     * otherwise pile up page after page until the tab closes; pages farther away are read again when needed.
     */
    static final int TEXT_MARGIN = 20;
    /**
     * Most pages whose search hits go to the FX thread in one batch.
     */
    private static final int SEARCH_BATCH_PAGES = 32;
    /**
     * Most search hits sent to the FX thread in one batch.
     */
    private static final int SEARCH_BATCH_HITS = 4000;
    /**
     * Longest a batch of search hits waits before it is sent (a tenth of a second).
     */
    private static final long SEARCH_BATCH_NANOS = 100_000_000L;
    /**
     * Longest a text scan (a search, a copy of a long selection) works in one go before it queues the rest of itself
     * behind the renders waiting on the same workers (a twentieth of a second). In one task, a search through a long
     * book held a worker for a minute, and with two workers a search and a copy left no page drawn meanwhile.
     */
    private static final long SCAN_SLICE_NANOS = 50_000_000L;
    /**
     * Pixels the pointer may move before a press counts as a drag (and no longer as a click on a link).
     */
    private static final double DRAG_SLOP = 4;
    /**
     * Pixels an arrow key scrolls.
     */
    private static final double ARROW_STEP = 48;

    /**
     * Renders and reads text on worker threads.
     */
    private final Executor workers;
    /**
     * Scroll container of the pages.
     */
    private final ScrollPane scroll = new ScrollPane();
    /**
     * The pages, laid out by the view itself.
     */
    private final PagesPane pagesPane = new PagesPane();
    /**
     * Shown while a document is being opened.
     */
    private final Label loadingLabel = new Label();
    /**
     * Center: the scroll pane and the loading label above it.
     */
    private final StackPane center = new StackPane();
    /**
     * One frame per page, in order.
     */
    private final List<PageFrame> frames = new ArrayList<>();
    /**
     * Top edge of every page in layout pixels.
     */
    private double[] tops = new double[0];
    /**
     * Width of every page in layout pixels.
     */
    private double[] widths = new double[0];
    /**
     * Height of every page in layout pixels.
     */
    private double[] heights = new double[0];
    /**
     * Width of the widest page in points.
     */
    private double maxPageW;
    /**
     * Height of the tallest page in points.
     */
    private double maxPageH;
    /**
     * Left edge of every page's place within its row, in layout pixels (the row's own left edge is 0).
     */
    private double[] lefts = new double[0];
    /**
     * Width every page takes on screen, turned with the view, in layout pixels.
     */
    private double[] slotW = new double[0];
    /**
     * Height every page takes on screen, turned with the view, in layout pixels.
     */
    private double[] slotH = new double[0];
    /**
     * The row each page sits in (a row holds one page, or two side by side).
     */
    private int[] rowOf = new int[0];
    /**
     * The first page of every row, with one more entry past the last row holding the page count.
     */
    private int[] rowFirst = {0};
    /**
     * Top edge of every row in layout pixels.
     */
    private double[] rowTop = new double[0];
    /**
     * Height of every row (its tallest page) in layout pixels.
     */
    private double[] rowH = new double[0];
    /**
     * Width of every row with the gap between its pages, in layout pixels.
     */
    private double[] rowW = new double[0];
    /**
     * The row shown while pages are shown one at a time ({@link PageMode#SINGLE}).
     */
    private int currentRow;
    /**
     * When the wheel last turned a page in page-by-page mode (System.nanoTime), so one flick turns one page.
     */
    private long lastWheelTurn = Long.MIN_VALUE / 2;
    /**
     * Height of all pages with their gaps, in layout pixels.
     */
    private double totalH;
    /**
     * Width of the widest page with its gaps, in layout pixels.
     */
    private double totalW;
    /**
     * Layout pixels per point.
     */
    private double scale = PX_PER_POINT;

    /**
     * The document, null while empty.
     */
    private PageSource source;
    /**
     * Increases whenever the document changes, so late answers about an older document are dropped.
     */
    private volatile int token;
    /**
     * Counts copies asked for: a copy still reading pages stops when a newer one is asked.
     */
    private final AtomicInteger copies = new AtomicInteger();
    /**
     * Increases on every change of scale, so late renders of an older scale are dropped.
     */
    private volatile int generation;
    /**
     * First page renders are still wanted for (read by the workers).
     */
    private volatile int wantedFrom;
    /**
     * Last page renders are still wanted for (read by the workers).
     */
    private volatile int wantedTo = -1;
    /**
     * LRU of page index to its whole-page picture; access order so the oldest is evicted first.
     */
    private final Map<Integer, Image> cache = new LinkedHashMap<>(16, 0.75f, true);
    /**
     * Device pixels of all the pictures in {@link #cache}, kept with it by the cache methods.
     */
    private long cachedPixels;
    /**
     * Text of the pages near the view (and of the pages the selection and the current hit need); read by the
     * workers while copying and searching. A page that is missing is read again.
     */
    private final Map<Integer, TextLayout> layouts = new ConcurrentHashMap<>();
    /**
     * Links of the same pages as {@link #layouts}.
     */
    private final Map<Integer, List<LinkArea>> links = new ConcurrentHashMap<>();
    /**
     * Pages whose text is being loaded.
     */
    private final Set<Integer> loadingText = new HashSet<>();
    /**
     * How many times each page's content was changed in place ({@link #refreshPages}), FX thread only; a page never
     * changed is absent (version 0). A text read queued before a change sees another number when it lands and is
     * dropped, so it never puts back words the page no longer shows.
     */
    private final Map<Integer, Integer> textVersions = new HashMap<>();
    /**
     * Page of the current hit whose text was not loaded when it was revealed (the view only went to the top of the
     * page), -1 when none: once the text arrives, the hit itself is brought into view.
     */
    private int revealWhenLoaded = -1;
    /**
     * Scroll position to apply once the document is laid out, -1 when none.
     */
    private int pendingPage = -1;
    /**
     * The search, by its number, whose first hit is not scrolled to: one run again after pages changed in place.
     */
    private int quietSearch = -1;
    /**
     * Up to this many pages changed in place are searched again one by one; more, as one new search.
     */
    private static final int FEW_PAGES = 16;
    /**
     * Top of the pending scroll position in points.
     */
    private double pendingTop;
    /**
     * Counts the pending pages placed again after the first layout of a document: a fitted zoom's own correction
     * queued in that layout ({@link #viewportChanged}) gives way when this moved, since it captured the top.
     */
    private int placements;
    /**
     * Actions waiting for the end of the next layout pass ({@link #afterLayout}), run by {@link #drainLayout}.
     */
    private List<Runnable> afterPulse = new ArrayList<>();
    /**
     * Runs the actions waiting for a layout, once the scene's layout pass of a pulse is done. A permanent listener
     * that swaps the list first: an action asking for the next layout lands in the new list (the next pulse), and
     * the scene's own list of listeners is never changed while it is being run.
     */
    private final Runnable drainLayout = () -> {
        if (afterPulse.isEmpty()) {
            return;
        }
        List<Runnable> run = afterPulse;
        afterPulse = new ArrayList<>();
        run.forEach(Runnable::run);
    };
    /**
     * The page last asked for by {@link #scrollToPage}, kept current while the view stays there; -1 when none.
     */
    private int requestedPage = -1;
    /**
     * The scroll offset that request left, to tell when the view was scrolled away from it.
     */
    private double requestedOffY;

    /**
     * Effective zoom, 1.0 = 100%.
     */
    private final ReadOnlyDoubleWrapper zoom = new ReadOnlyDoubleWrapper(this, "zoom", 1);
    /**
     * How zoom is decided.
     */
    private final ReadOnlyObjectWrapper<ZoomMode> zoomMode = new ReadOnlyObjectWrapper<>(this, "zoomMode",
            ZoomMode.FIT_WIDTH);
    /**
     * The page in the upper middle of the view.
     */
    private final ReadOnlyIntegerWrapper currentPage = new ReadOnlyIntegerWrapper(this, "currentPage", 0);
    /**
     * Number of pages, 0 while empty or loading.
     */
    private final ReadOnlyIntegerWrapper pageCount = new ReadOnlyIntegerWrapper(this, "pageCount", 0);
    /**
     * What the primary button does.
     */
    private final ObjectProperty<Tool> tool = new SimpleObjectProperty<>(this, "tool", Tool.SELECT);
    /**
     * The panel on the left.
     */
    private final ObjectProperty<SidePanel> sidePanel = new SimpleObjectProperty<>(this, "sidePanel", SidePanel.NONE);
    /**
     * Continuous pages or one at a time.
     */
    private final ObjectProperty<PageMode> pageMode = new SimpleObjectProperty<>(this, "pageMode",
            PageMode.CONTINUOUS);
    /**
     * One page per row, or two side by side.
     */
    private final ObjectProperty<Spread> spread = new SimpleObjectProperty<>(this, "spread", Spread.NONE);
    /**
     * Quarter turns clockwise the pages are shown with (0 to 3); the document is never changed by it.
     */
    private final IntegerProperty viewRotation = new SimpleIntegerProperty(this, "viewRotation", 0);
    /**
     * True while text is selected.
     */
    private final ReadOnlyBooleanWrapper hasSelection = new ReadOnlyBooleanWrapper(this, "hasSelection");
    /**
     * Number of search hits found so far.
     */
    private final ReadOnlyIntegerWrapper matchCount = new ReadOnlyIntegerWrapper(this, "matchCount", 0);
    /**
     * Index of the current search hit, -1 when none.
     */
    private final ReadOnlyIntegerWrapper currentMatch = new ReadOnlyIntegerWrapper(this, "currentMatch", -1);
    /**
     * True while a search is running.
     */
    private final ReadOnlyBooleanWrapper searching = new ReadOnlyBooleanWrapper(this, "searching");
    /**
     * True while a print run is going on.
     */
    private final ReadOnlyBooleanWrapper printing = new ReadOnlyBooleanWrapper(this, "printing");
    /**
     * True while the document is being opened.
     */
    private final BooleanProperty loading = new SimpleBooleanProperty(this, "loading");

    /**
     * Anchor of the selection: where it began.
     */
    private Caret anchor;
    /**
     * Focus of the selection: where it ends now.
     */
    private Caret focus;
    /**
     * Where the selection began, when it began on a page whose text was not read yet: its anchor is only a guess
     * (the start or the end of the page) until the text arrives and the point is placed right. Null otherwise.
     */
    private Hit anchorHit;
    /**
     * The guessed anchor made from {@link #anchorHit}; replaced only while the selection still starts from it.
     */
    private Caret anchorGuess;
    /**
     * Where the selection ends now, when that page's text was not read yet; null otherwise.
     */
    private Hit focusHit;
    /**
     * The guessed focus made from {@link #focusHit}; replaced only while the selection still ends on it.
     */
    private Caret focusGuess;
    /**
     * True while the primary button drags a selection.
     */
    private boolean selecting;
    /**
     * True while the pages are being dragged around.
     */
    private boolean panning;
    /**
     * True while the space bar is held (temporary hand tool).
     */
    private boolean spaceHeld;
    /**
     * True when the held space bar was used to pan, so its release does not page down.
     */
    private boolean spaceUsed;
    /**
     * Scene position of the press that started a drag.
     */
    private double pressSceneX;
    /**
     * Scene position of the press that started a drag.
     */
    private double pressSceneY;
    /**
     * Horizontal scroll offset when panning began.
     */
    private double panStartX;
    /**
     * Vertical scroll offset when panning began.
     */
    private double panStartY;
    /**
     * The link under the press, followed on release when the pointer did not move.
     */
    private LinkArea pendingLink;
    /**
     * True once the pointer moved beyond the slop since the press.
     */
    private boolean dragged;
    /**
     * Last pointer position in scene coordinates, for auto-scrolling while selecting.
     */
    private double lastSceneX;
    /**
     * Last pointer position in scene coordinates, for auto-scrolling while selecting.
     */
    private double lastSceneY;
    /**
     * Scrolls while a selection is dragged past the edge of the view.
     */
    private final AnimationTimer autoScroll = new AnimationTimer() {
        /**
         * Scrolls a little every frame and extends the selection to the pointer.
         */
        @Override
        public void handle(long now) {
            autoScrollStep();
        }
    };
    /**
     * True while the auto-scroll timer runs.
     */
    private boolean autoScrolling;

    /**
     * Search hits in page order.
     */
    private final List<Match> matches = new ArrayList<>();
    /**
     * Increases with every search, so the worker of an older search stops.
     */
    private volatile int searchToken;

    /**
     * Pages searched again after a change in place whose hit was the current one: the hit's place among the page's
     * hits, so the current hit comes back onto it (FX thread only).
     */
    private final Map<Integer, Integer> heldMatches = new HashMap<>();
    /**
     * The last search asked for, null when none: a page changed in place is searched again with it, as its old hits
     * point at characters that are no longer there.
     */
    private SearchQuery lastSearch;

    /**
     * Tooltip of the link under the pointer.
     */
    private final Tooltip linkTip = new Tooltip();
    /**
     * True while the link tooltip is installed on the pages.
     */
    private boolean linkTipInstalled;
    /**
     * The context menu of the pages.
     */
    private final ContextMenu menu = new ContextMenu();
    /**
     * Context menu: copy.
     */
    private final MenuItem copyItem = new MenuItem();
    /**
     * Context menu: select all.
     */
    private final MenuItem selectAllItem = new MenuItem();
    /**
     * Context menu: search for the selection.
     */
    private final MenuItem searchItem = new MenuItem();
    /**
     * Context menu separator before the search item.
     */
    private final SeparatorMenuItem searchSeparator = new SeparatorMenuItem();
    /**
     * Items the application adds after the view's own ones (zoom, pages, print, properties...), in its language. The
     * view knows nothing of them but their place: below a separator.
     */
    private final ObservableList<MenuItem> menuExtras = FXCollections.observableArrayList();

    /**
     * Texts of the view.
     */
    private Labels labels = Labels.ENGLISH;
    /**
     * Told about external links.
     */
    private Consumer<String> onOpenUri;
    /**
     * Told when the user asks to search for the selection.
     */
    private Consumer<String> onSearchRequest;
    /**
     * Told when a print run ends: true when it completed.
     */
    private Consumer<Boolean> onPrinted;
    /**
     * The thumbnail panel, made when first shown.
     */
    private ThumbnailPanel thumbnails;
    /**
     * The thumbnails' size, as a share of the usual one (0.6 to 1.8), kept for the panel when it is made.
     */
    private final DoubleProperty thumbnailSize = new SimpleDoubleProperty(this, "thumbnailSize", 1);
    /**
     * The thumbnails panel's texts.
     */
    private ThumbnailLabels thumbnailLabels = ThumbnailLabels.ENGLISH;
    /**
     * The outline panel, made when first shown.
     */
    private OutlinePanel outline;

    /**
     * Output scale of the window the view is in, following the view from scene to scene and the window from screen
     * to screen. Kept in a field: a binding nobody holds would be collected and stop telling.
     */
    private final ObservableValue<Number> windowScale = sceneProperty().flatMap(Scene::windowProperty)
            .flatMap(Window::outputScaleXProperty);
    /**
     * The last real output scale seen. A view taken off the screen (the app shows another page) has no window and so
     * no scale; the pictures stay made for the screen they were on, rather than being made again at 1x for nobody
     * and once more when the view comes back.
     */
    private double lastOutputScale = 1;

    /**
     * Creates an empty viewer.
     *
     * @param workers runs the renders, text loading and searches; a small pool (2 to 4 threads) suits it
     */
    public PdfView(Executor workers) {
        this.workers = Objects.requireNonNull(workers, "workers");
        getStyleClass().add("jux-pdf-view");
        scroll.setContent(pagesPane);
        scroll.getStyleClass().addAll("jux-scroll", "jux-pdf-scroll");
        scroll.setFitToWidth(false);
        scroll.setFitToHeight(false);
        scroll.setPannable(false);
        scroll.setFocusTraversable(true);
        loadingLabel.getStyleClass().add("jux-pdf-loading");
        loadingLabel.visibleProperty().bind(loading);
        loadingLabel.setMouseTransparent(true);
        center.getChildren().addAll(scroll, loadingLabel);
        setCenter(center);
        /*
         * Actions after a layout are run by the scene's post-layout pulse listener; leaving a scene, those waiting
         * run once the events in hand are done, as they did before.
         */
        sceneProperty().addListener((o, was, now) -> {
            if (was != null) {
                was.removePostLayoutPulseListener(drainLayout);
            }
            if (now != null) {
                now.addPostLayoutPulseListener(drainLayout);
                Platform.requestNextPulse();
            } else if (!afterPulse.isEmpty()) {
                List<Runnable> run = afterPulse;
                afterPulse = new ArrayList<>();
                Platform.runLater(() -> run.forEach(Runnable::run));
            }
        });

        /*
         * The pages are at least as large as the viewport, so a narrow document sits in the middle.
         */
        scroll.viewportBoundsProperty().addListener((o, was, now) -> viewportChanged(was, now));
        scroll.vvalueProperty().addListener(o -> refreshVisible());
        scroll.hvalueProperty().addListener(o -> refreshVisible());
        windowScale.addListener(o -> {
            /*
             * Read here, which also keeps the chain valid so the next change is told too.
             */
            Number now = windowScale.getValue();
            /*
             * No window (taken off the screen) or the same density: nothing to draw again.
             */
            if (now == null || now.doubleValue() <= 0 || now.doubleValue() == lastOutputScale) {
                return;
            }
            /*
             * Another screen density: every picture is rendered again.
             */
            lastOutputScale = now.doubleValue();
            generation++;
            refreshVisible();
            if (thumbnails != null) {
                thumbnails.rescale();
            }
        });

        /*
         * Ctrl+wheel zooms around the pointer; a plain wheel scrolls as usual.
         */
        scroll.addEventFilter(ScrollEvent.SCROLL, this::onScroll);
        scroll.addEventFilter(KeyEvent.KEY_PRESSED, this::onKeyPressed);
        scroll.addEventFilter(KeyEvent.KEY_RELEASED, this::onKeyReleased);
        /*
         * A space released while the focus was elsewhere (Alt+Tab, a click in the toolbar) never reaches the filter;
         * without this the hand tool would stay on and every click would pan.
         */
        scroll.focusedProperty().addListener((o, was, now) -> {
            if (!now && spaceHeld) {
                spaceHeld = false;
                pagesPane.setCursor(tool.get() == Tool.HAND ? Cursor.OPEN_HAND : Cursor.DEFAULT);
            }
        });
        pagesPane.addEventHandler(MouseEvent.MOUSE_PRESSED, this::onPressed);
        pagesPane.addEventHandler(MouseEvent.MOUSE_DRAGGED, this::onDragged);
        pagesPane.addEventHandler(MouseEvent.MOUSE_RELEASED, this::onReleased);
        pagesPane.addEventHandler(MouseEvent.MOUSE_MOVED, this::onMoved);
        pagesPane.addEventHandler(ContextMenuEvent.CONTEXT_MENU_REQUESTED, this::onContextMenu);
        /*
         * A filter on the whole view, so the press is seen before it starts a selection, a pan or a link click.
         */
        addEventFilter(MouseEvent.MOUSE_PRESSED, this::closeMenuOnPress);
        /*
         * The menu belongs to the spot it was opened on: once the pages move under it (the wheel, a zoom by any
         * means: Ctrl+wheel, Ctrl+plus or minus, the toolbar), that spot is gone, so the menu goes too. The scroll
         * itself goes on as usual.
         */
        addEventFilter(ScrollEvent.SCROLL, e -> menu.hide());
        zoom.addListener((o, was, now) -> menu.hide());

        linkTip.setShowDelay(Duration.millis(350));
        linkTip.getStyleClass().add("jux-tooltip");
        /*
         * Icons like the application's items below them, so the menu reads as one list.
         */
        copyItem.setGraphic(new Icon("copy"));
        selectAllItem.setGraphic(new Icon("text-select"));
        /*
         * Shown as hints only: the menu is opened by hand, so its accelerators are never registered with the scene.
         */
        copyItem.setAccelerator(KeyCombination.keyCombination("Shortcut+C"));
        selectAllItem.setAccelerator(KeyCombination.keyCombination("Shortcut+A"));
        searchItem.setGraphic(new Icon("search"));
        copyItem.setOnAction(e -> copySelection());
        selectAllItem.setOnAction(e -> selectAll());
        searchItem.setOnAction(e -> {
            String text = selectedPrefix(120);
            if (onSearchRequest != null && !text.isEmpty()) {
                onSearchRequest.accept(text.length() > 120 ? text.substring(0, 120) : text);
            }
        });
        menu.getItems().addAll(copyItem, selectAllItem, searchSeparator, searchItem);
        menu.getStyleClass().add("jux-pdf-menu");
        applyLabels();

        tool.addListener(o -> updateCursor(null));
        sidePanel.addListener((o, was, now) -> showSidePanel(now));
        /*
         * A new way of laying the pages out keeps the page in view; the turn is kept to 0..3.
         */
        pageMode.addListener(o -> relayout());
        spread.addListener(o -> relayout());
        viewRotation.addListener((o, was, now) -> {
            int turns = Math.floorMod(now.intValue(), 4);
            if (turns != now.intValue()) {
                viewRotation.set(turns);
            } else {
                relayout();
            }
        });
    }

    /**
     * Continuous pages, or one page (one spread) at a time.
     *
     * @return the property
     */
    public ObjectProperty<PageMode> pageModeProperty() {
        return pageMode;
    }

    /**
     * One page per row, two side by side, or two after a cover.
     *
     * @return the property
     */
    public ObjectProperty<Spread> spreadProperty() {
        return spread;
    }

    /**
     * Quarter turns clockwise the pages are shown with, 0 to 3 (any other number is brought into that range). Only
     * the view turns: the document is never changed by it.
     *
     * @return the property
     */
    public IntegerProperty viewRotationProperty() {
        return viewRotation;
    }

    /**
     * Turns the view a quarter clockwise (the file is not changed).
     */
    public void rotateViewClockwise() {
        viewRotation.set(Math.floorMod(viewRotation.get() + 1, 4));
    }

    /**
     * Turns the view a quarter counter-clockwise (the file is not changed).
     */
    public void rotateViewCounterClockwise() {
        viewRotation.set(Math.floorMod(viewRotation.get() - 1, 4));
    }

    /**
     * Lays the pages out again after the page mode, the spread or the view's turn changed, keeping the page in view
     * and the zoom mode (a fitted zoom is fitted to the new layout).
     */
    private void relayout() {
        if (frames.isEmpty()) {
            return;
        }
        int page = currentPage.get();
        computeRows();
        currentRow = rowOf[Math.clamp(page, 0, frames.size() - 1)];
        double s = zoomMode.get() == ZoomMode.CUSTOM ? scale : fittedScale(zoomMode.get());
        applyScale(s, null);
        scrollToPage(page);
    }

    /**
     * Draws pages again because what they show changed (annotations shown or hidden). The
     * picture on screen stays until the new one is ready, so nothing flickers; a render already running for the old
     * content is done again. The pages' text and links are read again too, so copying, searching and clicking follow
     * what the pages hold now, and their search hits are found again.
     *
     * @param pages zero-based pages
     */
    public void refreshPages(Iterable<Integer> pages) {
        boolean selectionStale = false;
        List<Integer> changed = new ArrayList<>();
        for (Integer p : pages) {
            if (p == null || p < 0 || p >= frames.size()) {
                continue;
            }
            uncache(p);
            PageFrame f = frames.get(p);
            f.version++;
            /*
             * Not the generation of now: the next look at the page asks for a new picture, the old one stays up.
             */
            f.shownGeneration = -2;
            f.failedGeneration = -1;
            /*
             * The old text goes: a read already queued lands with an old version and is dropped (see loadText), and
             * the page is read again by refreshVisible below when it is in view, or at the next look otherwise.
             */
            textVersions.merge(p, 1, Integer::sum);
            layouts.remove(p);
            links.remove(p);
            loadingText.remove(p);
            /*
             * Its highlights were drawn from the old text: dropped now, drawn again with the new.
             */
            f.selectionLayer.getChildren().clear();
            f.searchLayer.getChildren().clear();
            f.overlayDirty = true;
            if (anchor != null && anchor.page == p || focus != null && focus.page == p) {
                /*
                 * An end of the selection counts characters of the old text: it would copy the wrong words.
                 */
                selectionStale = true;
            }
            changed.add(p);
        }
        if (selectionStale) {
            clearSelection();
        }
        if (!changed.isEmpty()) {
            refreshMatches(changed);
        }
        if (thumbnails != null) {
            /*
             * The thumbnails show the pages too: filled fields must show there as well.
             */
            thumbnails.invalidate(pages);
        }
        refreshVisible();
    }

    /**
     * Brings the search hits of pages changed in place up to date: their old hits point at characters that are no
     * longer there, so they go, and the pages are searched again with the last search on a worker. While a search is
     * still running it is started again, as it may already have read the old text of those pages.
     *
     * @param pages the pages changed, valid indices
     */
    private void refreshMatches(List<Integer> pages) {
        SearchQuery q = lastSearch;
        if (q == null) {
            return;
        }
        if (searching.get() || pages.size() > FEW_PAGES) {
            /*
             * Many pages (annotations or a layer turned on or off) are searched again as one search, a slice at a
             * time behind the renders, not as a task per page queued before them; and quietly, so the view stays
             * where the user is.
             */
            search(q.query(), q.matchCase(), q.wholeWord());
            quietSearch = searchToken;
            return;
        }
        for (int p : pages) {
            removeMatches(p);
        }
        refreshOverlays();
        PageSource src = source;
        int myToken = token;
        int mySearch = searchToken;
        for (int p : pages) {
            int version = textVersions.getOrDefault(p, 0);
            try {
                workers.execute(() -> {
                    List<int[]> found = loadLayout(src, p).find(q.query(), q.matchCase(), q.wholeWord());
                    Platform.runLater(() -> {
                        /*
                         * Only for the same document and search, and only if the page did not change again since.
                         */
                        if (myToken == token && mySearch == searchToken
                                && version == textVersions.getOrDefault(p, 0)) {
                            if (found.isEmpty()) {
                                heldMatches.remove(p);
                            } else {
                                addMatches(p, found, true);
                            }
                        }
                    });
                });
            } catch (RejectedExecutionException refused) {
                /*
                 * The workers are full: this page's hits stay missing until the next search.
                 */
                break;
            }
        }
    }

    /**
     * Takes the hits of one page out of the list, keeping the current hit on the same hit when it is elsewhere, or on
     * the hit that followed when it was on this page (none when no hit is left).
     *
     * @param page the page
     */
    private void removeMatches(int page) {
        int from = firstMatchOf(page);
        if (from < 0) {
            return;
        }
        int to = from;
        while (to < matches.size() && matches.get(to).page == page) {
            to++;
        }
        matches.subList(from, to).clear();
        int removed = to - from;
        int current = currentMatch.get();
        if (current >= to) {
            currentMatch.set(current - removed);
        } else if (current >= from) {
            /*
             * Kept for the page's hits found again (a refresh): the current hit returns to its place there.
             */
            heldMatches.put(page, current - from);
            currentMatch.set(matches.isEmpty() ? -1 : from % matches.size());
            if (currentMatch.get() >= 0) {
                frames.get(matches.get(currentMatch.get()).page).overlayDirty = true;
            }
        }
        matchCount.set(matches.size());
    }

    /**
     * The effective zoom, 1.0 = 100% = 96 pixels per inch.
     *
     * @return the zoom property
     */
    public ReadOnlyDoubleProperty zoomProperty() {
        return zoom.getReadOnlyProperty();
    }

    /**
     * How zoom is decided.
     *
     * @return the zoom mode property
     */
    public ReadOnlyObjectProperty<ZoomMode> zoomModeProperty() {
        return zoomMode.getReadOnlyProperty();
    }

    /**
     * The page in the upper middle of the view, zero-based.
     *
     * @return the current page property
     */
    public ReadOnlyIntegerProperty currentPageProperty() {
        return currentPage.getReadOnlyProperty();
    }

    /**
     * Number of pages; 0 while empty or while the document is still being opened.
     *
     * @return the page count property
     */
    public ReadOnlyIntegerProperty pageCountProperty() {
        return pageCount.getReadOnlyProperty();
    }

    /**
     * What the primary mouse button does.
     *
     * @return the tool property
     */
    public ObjectProperty<Tool> toolProperty() {
        return tool;
    }

    /**
     * The panel on the left of the pages.
     *
     * @return the side panel property
     */
    public ObjectProperty<SidePanel> sidePanelProperty() {
        return sidePanel;
    }

    /**
     * True while text is selected.
     *
     * @return the property
     */
    public ReadOnlyBooleanProperty hasSelectionProperty() {
        return hasSelection.getReadOnlyProperty();
    }

    /**
     * Number of search hits found so far (grows while the search runs).
     *
     * @return the property
     */
    public ReadOnlyIntegerProperty matchCountProperty() {
        return matchCount.getReadOnlyProperty();
    }

    /**
     * Index of the current search hit, -1 when there is none.
     *
     * @return the property
     */
    public ReadOnlyIntegerProperty currentMatchProperty() {
        return currentMatch.getReadOnlyProperty();
    }

    /**
     * True while a search runs.
     *
     * @return the property
     */
    public ReadOnlyBooleanProperty searchingProperty() {
        return searching.getReadOnlyProperty();
    }

    /**
     * True while a print run is going on.
     *
     * @return the property
     */
    public ReadOnlyBooleanProperty printingProperty() {
        return printing.getReadOnlyProperty();
    }

    /**
     * True while a document is being opened or measured. The owner sets it too, while it reads a file before the
     * view has a source.
     *
     * @return the property
     */
    public BooleanProperty loadingProperty() {
        return loading;
    }

    /**
     * Sets the texts of the view.
     *
     * @param labels the translated texts
     */
    public void setLabels(Labels labels) {
        this.labels = labels == null ? Labels.ENGLISH : labels;
        applyLabels();
    }

    /**
     * Tells who opens external links (the app asks first and opens the browser). Without it they are ignored.
     *
     * @param action receives the address
     */
    public void setOnOpenUri(Consumer<String> action) {
        this.onOpenUri = action;
    }

    /**
     * Tells who searches for selected text when the user asks from the context menu.
     *
     * @param action receives the text
     */
    public void setOnSearchRequest(Consumer<String> action) {
        this.onSearchRequest = action;
    }

    /**
     * Tells who wants to know when a print run ends.
     *
     * @param action receives true when every page was handed to the printer
     */
    public void setOnPrinted(Consumer<Boolean> action) {
        this.onPrinted = action;
    }

    /**
     * Writes the texts into the parts that show them.
     */
    private void applyLabels() {
        copyItem.setText(labels.copy());
        selectAllItem.setText(labels.selectAll());
        loadingLabel.setText(labels.loading());
        if (outline != null) {
            outline.setEmptyText(labels.outlineEmpty());
        }
    }

    /**
     * Shows a document, or nothing. The previous source is let go but not closed (see the class comment). The page
     * sizes are read on a worker; {@link #pageCountProperty()} changes once the pages are laid out.
     *
     * @param newSource the document, null to empty the view
     */
    public void setSource(PageSource newSource) {
        dispose();
        source = newSource;
        if (newSource == null) {
            return;
        }
        int myToken = token;
        loading.set(true);
        try {
            measure(newSource, myToken);
        } catch (RejectedExecutionException refused) {
            /*
             * The workers are full or the program is ending: no "Loading…" that never ends.
             */
            loading.set(false);
        }
    }

    /**
     * Reads the page sizes of a new document on a worker and lays the pages out once they are known.
     *
     * @param newSource the document
     * @param myToken   the document token when it was set
     * @throws RejectedExecutionException when the workers refuse the task
     */
    private void measure(PageSource newSource, int myToken) {
        workers.execute(() -> {
            /*
             * The sizes of every page decide the layout; a broken page gets the size of a letter page.
             */
            int n;
            double[] w;
            double[] h;
            try {
                n = Math.max(0, newSource.pageCount());
                w = new double[n];
                h = new double[n];
                for (int i = 0; i < n; i++) {
                    if (myToken != token) {
                        return;
                    }
                    try {
                        w[i] = safeSize(newSource.pageWidth(i), 612);
                        h[i] = safeSize(newSource.pageHeight(i), 792);
                    } catch (RuntimeException | Error broken) {
                        /*
                         * One damaged page must not empty the whole document.
                         */
                        w[i] = 612;
                        h[i] = 792;
                    }
                }
            } catch (RuntimeException | Error failed) {
                n = 0;
                w = new double[0];
                h = new double[0];
            }
            int count = n;
            double[] pw = w;
            double[] ph = h;
            Platform.runLater(() -> {
                if (myToken == token) {
                    buildFrames(count, pw, ph);
                }
            });
        });
    }

    /**
     * The document shown.
     *
     * @return the source, null while empty
     */
    public PageSource getSource() {
        return source;
    }

    /**
     * The document shown, answering its page count and sizes from the view's own layout: safe to ask on the FX
     * thread (a print dialog laying out its sheets), where the document itself would take its lock for each size.
     *
     * @return the measured document (the document itself while its pages are still being measured), or null without one
     */
    public PageSource measuredSource() {
        if (source == null) {
            return null;
        }
        if (frames.isEmpty()) {
            /*
             * Still measuring (just opened): the document itself, slower but whole,
             * rather than a document of no pages.
             */
            return source;
        }
        double[] w = new double[frames.size()];
        double[] h = new double[frames.size()];
        for (int i = 0; i < w.length; i++) {
            w[i] = frames.get(i).pageW;
            h[i] = frames.get(i).pageH;
        }
        return new MeasuredSource(source, w, h);
    }

    /**
     * Lets go of the document and every picture, text and search result of it. The source itself is not closed.
     */
    public void dispose() {
        token++;
        generation++;
        searchToken++;
        source = null;
        loading.set(false);
        frames.clear();
        pagesPane.getChildren().clear();
        tops = new double[0];
        widths = new double[0];
        heights = new double[0];
        lefts = new double[0];
        slotW = new double[0];
        slotH = new double[0];
        rowOf = new int[0];
        rowFirst = new int[]{0};
        rowTop = new double[0];
        rowH = new double[0];
        rowW = new double[0];
        currentRow = 0;
        totalH = 0;
        totalW = 0;
        maxPageW = 0;
        maxPageH = 0;
        cache.clear();
        cachedPixels = 0;
        layouts.clear();
        links.clear();
        loadingText.clear();
        textVersions.clear();
        lastSearch = null;
        revealWhenLoaded = -1;
        anchor = null;
        focus = null;
        anchorHit = null;
        anchorGuess = null;
        focusHit = null;
        focusGuess = null;
        hasSelection.set(false);
        matches.clear();
        matchCount.set(0);
        currentMatch.set(-1);
        searching.set(false);
        pendingPage = -1;
        requestedPage = -1;
        wantedFrom = 0;
        wantedTo = -1;
        stopAutoScroll();
        /*
         * A drag of the old document must not go on in the new one (a stale pan or a link followed on release).
         */
        selecting = false;
        panning = false;
        pendingLink = null;
        hideLinkTip();
        menu.hide();
        pageCount.set(0);
        currentPage.set(0);
        if (thumbnails != null) {
            thumbnails.reset(null, 0);
        }
        if (outline != null) {
            outline.reset(null);
        }
        pagesPane.requestLayout();
    }

    /**
     * Makes the frames once the page sizes are known.
     *
     * @param n number of pages
     * @param w widths in points
     * @param h heights in points
     */
    private void buildFrames(int n, double[] w, double[] h) {
        loading.set(false);
        for (int i = 0; i < n; i++) {
            frames.add(new PageFrame(i, w[i], h[i]));
            maxPageW = Math.max(maxPageW, w[i]);
            maxPageH = Math.max(maxPageH, h[i]);
        }
        pagesPane.getChildren().setAll(frames);
        tops = new double[n];
        widths = new double[n];
        heights = new double[n];
        lefts = new double[n];
        slotW = new double[n];
        slotH = new double[n];
        computeRows();
        currentRow = 0;
        pageCount.set(n);
        currentPage.set(0);
        /*
         * The zoom mode in force decides the first scale.
         */
        ZoomMode mode = zoomMode.get();
        double s = mode == ZoomMode.CUSTOM ? zoom.get() * PX_PER_POINT : fittedScale(mode);
        applyScale(s, null);
        scroll.setVvalue(0);
        scroll.setHvalue(0.5);
        if (thumbnails != null) {
            thumbnails.reset(source, n);
        }
        if (outline != null) {
            outline.reset(source);
        }
        if (pendingPage >= 0) {
            int page = pendingPage;
            double top = pendingTop;
            pendingPage = -1;
            scrollToPage(page, top);
            /*
             * The scroll pane has not seen the new content yet: when it does, it keeps the old pixel offset (the
             * top, the pane was empty), so a page turned would show page 1. Placed again after it.
             */
            int myToken = token;
            afterLayout(() -> {
                if (myToken == token) {
                    placements++;
                    scrollToPage(page, top);
                }
            });
        }
        afterLayout(this::refreshVisible);
    }

    /**
     * Keeps a page size usable: a missing or absurd size becomes the fallback.
     */
    private static double safeSize(double size, double fallback) {
        return Double.isFinite(size) && size > 1 && size < 200_000 ? size : fallback;
    }

    /**
     * Works out the size and place of every page for a scale, in layout pixels.
     */
    private void computeLayout() {
        int n = frames.size();
        boolean turned = viewRotation.get() % 2 != 0;
        boolean single = pageMode.get() == PageMode.SINGLE;
        for (int i = 0; i < n; i++) {
            PageFrame f = frames.get(i);
            widths[i] = Math.max(1, Math.round(f.pageW * scale));
            heights[i] = Math.max(1, Math.round(f.pageH * scale));
            /*
             * A view turned a quarter shows the page on its side: it takes its height across.
             */
            slotW[i] = turned ? heights[i] : widths[i];
            slotH[i] = turned ? widths[i] : heights[i];
        }
        int rows = rowFirst.length - 1;
        rowTop = new double[rows];
        rowH = new double[rows];
        rowW = new double[rows];
        double y = GAP;
        double widest = 0;
        for (int r = 0; r < rows; r++) {
            int from = rowFirst[r];
            int to = rowFirst[r + 1];
            double x = 0;
            double tall = 0;
            for (int i = from; i < to; i++) {
                lefts[i] = x;
                x += slotW[i] + GAP;
                tall = Math.max(tall, slotH[i]);
            }
            double wide = x - GAP;
            if (to - from == 1 && spread.get() != Spread.NONE) {
                /*
                 * A page alone in a two-page view keeps its side of the spine: a cover sits on the right, a last
                 * page on the left, so every spread's middle lines up down the document.
                 */
                wide = 2 * slotW[from] + GAP;
                if (spread.get() == Spread.COVER && r == 0) {
                    lefts[from] = slotW[from] + GAP;
                }
            }
            rowW[r] = wide;
            rowH[r] = tall;
            /*
             * Page by page: every row at the top, only the one shown takes room.
             */
            rowTop[r] = single ? GAP : y;
            if (!single) {
                y += tall + GAP;
            }
            if (!single || r == currentRow) {
                widest = Math.max(widest, wide);
            }
            for (int i = from; i < to; i++) {
                /*
                 * A shorter page of a spread sits in the middle of the row's height.
                 */
                tops[i] = rowTop[r] + Math.floor((tall - slotH[i]) / 2);
            }
        }
        if (single && rows > 0) {
            currentRow = Math.clamp(currentRow, 0, rows - 1);
            y = GAP + rowH[currentRow] + GAP;
        }
        for (int i = 0; i < n; i++) {
            /*
             * Only the page (or spread) shown is on screen while pages are shown one at a time.
             */
            frames.get(i).setVisible(!single || rowOf[i] == currentRow);
        }
        totalH = n == 0 ? 0 : y;
        totalW = n == 0 ? 0 : widest + 2 * GAP;
    }

    /**
     * Groups the pages into rows by the spread chosen: one page per row, pairs from the first page, or the first page
     * alone and pairs after it. Independent of the scale.
     */
    private void computeRows() {
        int n = frames.size();
        rowOf = new int[n];
        List<Integer> starts = new ArrayList<>();
        int i = 0;
        while (i < n) {
            starts.add(i);
            int size = switch (spread.get()) {
                case NONE -> 1;
                case TWO -> 2;
                case COVER -> i == 0 ? 1 : 2;
            };
            int end = Math.min(n, i + size);
            for (int j = i; j < end; j++) {
                rowOf[j] = starts.size() - 1;
            }
            i = end;
        }
        rowFirst = new int[starts.size() + 1];
        for (int r = 0; r < starts.size(); r++) {
            rowFirst[r] = starts.get(r);
        }
        rowFirst[starts.size()] = n;
    }

    /**
     * Left edge of a page's place in the pages pane: its row centred, never closer than the gap to the left edge.
     *
     * @param i     page index
     * @param paneW width of the pages pane
     * @return the left edge in layout pixels
     */
    private double frameX(int i, double paneW) {
        return Math.floor(Math.max(GAP, (paneW - rowW[rowOf[i]]) / 2)) + lefts[i];
    }

    /**
     * Turns a point of a page's place on screen (layout pixels from its top-left corner, as turned with the view) into
     * the page's own layout pixels (unturned).
     *
     * @param i  page index
     * @param sx x from the left of the page's place
     * @param sy y from the top of the page's place
     * @return the point on the page, in layout pixels from its own top-left corner
     */
    private double[] toFrame(int i, double sx, double sy) {
        double w = widths[i];
        double h = heights[i];
        /*
         * The view turns the page clockwise about its middle; this undoes that turn.
         */
        return switch (viewRotation.get()) {
            case 1 -> new double[]{sy, h - sx};
            case 2 -> new double[]{w - sx, h - sy};
            case 3 -> new double[]{w - sy, sx};
            default -> new double[]{sx, sy};
        };
    }

    /**
     * Where a point of a page (in points) is in the pages pane, the view's turn applied.
     *
     * @param i     page index
     * @param px    x on the page in points
     * @param py    y on the page in points
     * @param paneW width of the pages pane
     * @return x and y in the pages pane
     */
    private double[] fromPage(int i, double px, double py, double paneW) {
        double u = px * scale;
        double v = py * scale;
        double w = widths[i];
        double h = heights[i];
        double[] s = switch (viewRotation.get()) {
            case 1 -> new double[]{h - v, u};
            case 2 -> new double[]{w - u, h - v};
            case 3 -> new double[]{v, w - u};
            default -> new double[]{u, v};
        };
        return new double[]{frameX(i, paneW) + s[0], tops[i] + s[1]};
    }

    /**
     * The row at a height of the content: the one that holds it, or the nearest one when it lies in a gap. Page by
     * page, always the row shown.
     *
     * @param y height in layout pixels
     * @return the row index
     */
    private int rowAtY(double y) {
        int rows = rowFirst.length - 1;
        if (pageMode.get() == PageMode.SINGLE) {
            return Math.clamp(currentRow, 0, Math.max(0, rows - 1));
        }
        int lo = 0;
        int hi = rows - 1;
        while (lo < hi) {
            int mid = (lo + hi + 1) >>> 1;
            if (rowTop[mid] <= y) {
                lo = mid;
            } else {
                hi = mid - 1;
            }
        }
        /*
         * In the gap below row lo: the next row is nearer when the point is past the middle of the gap.
         */
        if (lo + 1 < rows && y > rowTop[lo] + rowH[lo] + GAP / 2) {
            return lo + 1;
        }
        return lo;
    }

    /**
     * The page at a point of the content: in the row at that height, the page whose place is nearest across.
     *
     * @param x     x in layout pixels
     * @param y     y in layout pixels
     * @param paneW width of the pages pane
     * @return the page index
     */
    private int pageAt(double x, double y, double paneW) {
        int r = rowAtY(y);
        int page = rowFirst[r];
        for (int i = rowFirst[r] + 1; i < rowFirst[r + 1]; i++) {
            /*
             * Past the middle of the gap before this page: this page.
             */
            if (x >= frameX(i, paneW) - GAP / 2) {
                page = i;
            }
        }
        return page;
    }

    /**
     * The part of a page in view, in the page's own layout pixels (unturned).
     *
     * @param i page index
     * @return left, top, right, bottom; right not greater than left when none of it is in view
     */
    private double[] visibleInFrame(int i) {
        /*
         * Page by page, every row is laid out at the same height: only the row shown is in view, the neighbours
         * kept ready would otherwise each get a large region render nobody sees.
         */
        if (pageMode.get() == PageMode.SINGLE && rowOf[i] != currentRow) {
            return new double[]{0, 0, 0, 0};
        }
        double sl = frameX(i, contentW());
        double st = tops[i];
        double left = Math.max(offX(), sl) - sl;
        double top = Math.max(offY(), st) - st;
        double right = Math.min(offX() + vpW(), sl + slotW[i]) - sl;
        double bottom = Math.min(offY() + vpH(), st + slotH[i]) - st;
        if (right <= left || bottom <= top) {
            return new double[]{0, 0, 0, 0};
        }
        double[] a = toFrame(i, left, top);
        double[] b = toFrame(i, right, bottom);
        return new double[]{Math.min(a[0], b[0]), Math.min(a[1], b[1]), Math.max(a[0], b[0]),
                Math.max(a[1], b[1])};
    }

    /**
     * Width of the scrollable content as the scroll pane will see it.
     */
    private double contentW() {
        return Math.max(totalW, vpW());
    }

    /**
     * Height of the scrollable content as the scroll pane will see it.
     */
    private double contentH() {
        return Math.max(totalH, vpH());
    }

    /**
     * Width of the viewport.
     */
    private double vpW() {
        Bounds b = scroll.getViewportBounds();
        return b == null ? 0 : b.getWidth();
    }

    /**
     * Height of the viewport.
     */
    private double vpH() {
        Bounds b = scroll.getViewportBounds();
        return b == null ? 0 : b.getHeight();
    }

    /**
     * Vertical scroll offset in layout pixels.
     */
    private double offY() {
        double range = contentH() - vpH();
        return range > 0 ? scroll.getVvalue() * range : 0;
    }

    /**
     * Horizontal scroll offset in layout pixels.
     */
    private double offX() {
        double range = contentW() - vpW();
        return range > 0 ? scroll.getHvalue() * range : 0;
    }

    /**
     * Scrolls vertically to an offset in layout pixels.
     */
    private void setOffY(double y) {
        double range = contentH() - vpH();
        scroll.setVvalue(range > 0 ? clamp(y / range, 0, 1) : 0);
    }

    /**
     * Scrolls horizontally to an offset in layout pixels.
     */
    private void setOffX(double x) {
        double range = contentW() - vpW();
        scroll.setHvalue(range > 0 ? clamp(x / range, 0, 1) : 0.5);
    }

    /**
     * Follows a change of the viewport: a fitted zoom is fitted again (keeping the place in the document),
     * otherwise only the visible pages are looked at again.
     *
     * @param was the previous bounds
     * @param now the new bounds
     */
    private void viewportChanged(Bounds was, Bounds now) {
        /*
         * A hair under the viewport: the pane snaps its size up to whole device pixels, and on a scaled screen
         * (125%, 150%) the viewport's width times the scale is rarely exact, so a snap up would add a 1 px scroll.
         */
        pagesPane.setMinSize(Math.max(0, now.getWidth() - 0.01), Math.max(0, now.getHeight() - 0.01));
        boolean resized = was == null || Math.abs(was.getWidth() - now.getWidth()) > 0.5
                || Math.abs(was.getHeight() - now.getHeight()) > 0.5;
        if (resized && zoomMode.get() != ZoomMode.CUSTOM && !frames.isEmpty()) {
            double s = fittedScale(zoomMode.get());
            if (Math.abs(s - scale) > 1e-4) {
                Anchor keep = captureAnchor(vpW() / 2, 0);
                applyScale(s, keep);
                /*
                 * This runs inside the scroll pane's own layout, where the pane can not be laid out again: once it
                 * goes on, it rescales the scroll value to keep the old pixel offset, which at the new zoom is another
                 * page (page 50 became page 33 on a wider window). The kept point is put back after that layout.
                 */
                int myToken = token;
                int myGeneration = generation;
                int myPlacements = placements;
                afterLayout(() -> {
                    /*
                     * Not when the pending page was placed meanwhile: the point kept was taken from the empty pane.
                     */
                    if (myToken == token && myGeneration == generation && myPlacements == placements) {
                        placeAnchor(keep);
                    }
                });
                return;
            }
        }
        refreshVisible();
    }

    /**
     * The scale of a fitted zoom for the viewport as it is now.
     *
     * @param mode fit width or fit page
     * @return layout pixels per point
     */
    private double fittedScale(ZoomMode mode) {
        double w = vpW();
        double h = vpH();
        if (w <= 0 || maxPageW <= 0) {
            return scale;
        }
        /*
         * One pixel of slack: page widths are rounded, and on a scaled screen the content is snapped up to whole
         * device pixels, either of which could make the widest page a hair wider than the view and show a
         * horizontal scrollbar for nothing.
         * Fitted by the widest row (a spread is two pages and a gap across) and the tallest, as the view turns them.
         */
        boolean turned = viewRotation.get() % 2 != 0;
        boolean pairs = spread.get() != Spread.NONE;
        double byWidth = Double.MAX_VALUE;
        double byHeight = Double.MAX_VALUE;
        for (int r = 0; r + 1 < rowFirst.length; r++) {
            double across = 0;
            double tall = 0;
            int count = rowFirst[r + 1] - rowFirst[r];
            for (int i = rowFirst[r]; i < rowFirst[r + 1]; i++) {
                PageFrame f = frames.get(i);
                across += turned ? f.pageH : f.pageW;
                tall = Math.max(tall, turned ? f.pageW : f.pageH);
            }
            if (pairs && count == 1) {
                /*
                 * A page alone keeps room for its other half (see computeLayout).
                 */
                across *= 2;
                count = 2;
            }
            if (across > 0) {
                byWidth = Math.min(byWidth, (w - 2 * GAP - 1 - (count - 1) * GAP) / across);
            }
            if (tall > 0) {
                byHeight = Math.min(byHeight, (h - 2 * GAP) / tall);
            }
        }
        if (byWidth == Double.MAX_VALUE) {
            return scale;
        }
        double s = mode == ZoomMode.FIT_PAGE ? Math.min(byWidth, byHeight) : byWidth;
        return clamp(s, ZoomSteps.MIN * PX_PER_POINT, ZoomSteps.MAX * PX_PER_POINT);
    }

    /**
     * Applies a new scale and keeps a point of the document under the same place of the viewport.
     *
     * @param newScale layout pixels per point
     * @param keep     the point to keep, null to keep nothing
     */
    private void applyScale(double newScale, Anchor keep) {
        scale = newScale;
        generation++;
        computeLayout();
        for (PageFrame f : frames) {
            f.setScale(scale);
        }
        zoom.set(scale / PX_PER_POINT);
        settleContent();
        placeAnchor(keep);
        afterLayout(this::refreshVisible);
    }

    /**
     * Scrolls so a kept point of the document is back at its place of the viewport, with the layout of now.
     *
     * @param keep the point, null to do nothing
     */
    private void placeAnchor(Anchor keep) {
        if (keep == null || keep.page >= frames.size()) {
            return;
        }
        /*
         * The new place of the kept point, with the layout worked out for the scale in force.
         */
        double[] c = fromPage(keep.page, keep.px, keep.py, contentW());
        setOffY(c[1] - keep.vy);
        setOffX(c[0] - keep.vx);
    }

    /**
     * Lays the scroll pane out now, with the new size of the pages. The skin of a scroll pane rescales its scroll
     * values by itself when the size of its content changes (to keep the content where it was); doing that now,
     * before the view sets the values it wants, keeps the skin from overriding them in the next pulse.
     */
    private void settleContent() {
        pagesPane.requestLayout();
        scroll.requestLayout();
        scroll.layout();
    }

    /**
     * Remembers which point of the document lies at a place of the viewport.
     *
     * @param vx x in the viewport
     * @param vy y in the viewport
     * @return the anchor, null while there are no pages
     */
    private Anchor captureAnchor(double vx, double vy) {
        if (frames.isEmpty()) {
            return null;
        }
        double cy = offY() + vy;
        double cx = offX() + vx;
        Hit h = hit(cx, cy, contentW());
        return new Anchor(h.page, h.px, h.py, vx, vy);
    }

    /**
     * Runs an action once the next layout pass is done.
     *
     * @param action what to run
     */
    private void afterLayout(Runnable action) {
        /*
         * The pane lays out in the next pulse; running after it keeps the frames and the viewport in step. A plain
         * runLater asked from an event can run before that pulse, and the scroll pane then puts its old offset back.
         */
        if (getScene() == null) {
            Platform.runLater(action);
            return;
        }
        afterPulse.add(action);
        Platform.requestNextPulse();
    }

    /**
     * Sets a fixed zoom, keeping the middle of the view in place.
     *
     * @param factor the zoom, 1.0 = 100%, kept between 10% and 800%
     */
    public void setZoom(double factor) {
        zoomAround(ZoomSteps.clamp(factor), vpW() / 2, vpH() / 2);
    }

    /**
     * Zooms to a fixed factor around a place of the viewport.
     *
     * @param factor the zoom
     * @param vx     x in the viewport
     * @param vy     y in the viewport
     */
    private void zoomAround(double factor, double vx, double vy) {
        zoomMode.set(ZoomMode.CUSTOM);
        double s = ZoomSteps.clamp(factor) * PX_PER_POINT;
        if (frames.isEmpty()) {
            zoom.set(s / PX_PER_POINT);
            scale = s;
            return;
        }
        if (Math.abs(s - scale) < 1e-9) {
            /*
             * Already at the limit: re-applying would throw away and render every visible page again per notch.
             */
            return;
        }
        applyScale(s, captureAnchor(vx, vy));
    }

    /**
     * Zooms in one step.
     */
    public void zoomIn() {
        setZoom(ZoomSteps.up(zoom.get()));
    }

    /**
     * Zooms out one step.
     */
    public void zoomOut() {
        setZoom(ZoomSteps.down(zoom.get()));
    }

    /**
     * Shows the pages at their true size (100%).
     */
    public void actualSize() {
        setZoom(1.0);
    }

    /**
     * Lets the widest page fill the width of the view, now and when the view changes size.
     */
    public void fitWidth() {
        fit(ZoomMode.FIT_WIDTH);
    }

    /**
     * Lets the largest page fit the view entirely, now and when the view changes size.
     */
    public void fitPage() {
        fit(ZoomMode.FIT_PAGE);
    }

    /**
     * Switches to a fitted zoom.
     *
     * @param mode fit width or fit page
     */
    private void fit(ZoomMode mode) {
        zoomMode.set(mode);
        if (frames.isEmpty()) {
            return;
        }
        int page = currentPage.get();
        applyScale(fittedScale(mode), null);
        scrollToPage(page);
    }

    /**
     * Scrolls so a page starts at the top of the view.
     *
     * @param page zero-based index
     */
    public void scrollToPage(int page) {
        scrollToPage(page, 0);
    }

    /**
     * Scrolls so a point of a page (a bookmark's destination) is at the top of the view.
     *
     * @param page      zero-based index
     * @param topPoints distance of the point from the top of the page in points
     */
    public void scrollToPage(int page, double topPoints) {
        /*
         * A broken bookmark may point at no height at all; NaN would end up as the scroll value and stick there.
         */
        if (!Double.isFinite(topPoints)) {
            topPoints = 0;
        }
        if (frames.isEmpty()) {
            if (loading.get()) {
                pendingPage = page;
                pendingTop = topPoints;
            }
            return;
        }
        int p = (int) clamp(page, 0, frames.size() - 1);
        if (pageMode.get() == PageMode.SINGLE && rowOf[p] != currentRow) {
            /*
             * Page by page: the row holding the page is the one laid out now.
             */
            currentRow = rowOf[p];
            computeLayout();
            settleContent();
        }
        if (topPoints <= 0) {
            /*
             * The top of the page's place on screen, whichever way the view is turned.
             */
            setOffY(tops[p] - GAP / 2);
        } else {
            /*
             * A point of the page (a bookmark's destination), wherever the view's turn puts it.
             */
            double[] at = fromPage(p, 0, topPoints, contentW());
            setOffY(Math.min(at[1], tops[p] + slotH[p]) - GAP / 2);
        }
        /*
         * Near the end the offset is clamped and the page can not reach the top; it is still the one asked for,
         * so it stays current until the view is scrolled (else Next would be stuck before the last page).
         */
        requestedPage = p;
        requestedOffY = offY();
        currentPage.set(p);
        refreshVisible();
    }

    /**
     * Goes to the next page (the next spread when pages sit side by side).
     */
    public void nextPage() {
        if (frames.isEmpty()) {
            return;
        }
        int r = rowOf[Math.clamp(currentPage.get(), 0, frames.size() - 1)];
        scrollToPage(r + 1 < rowFirst.length - 1 ? rowFirst[r + 1] : frames.size() - 1);
    }

    /**
     * Goes to the previous page (the previous spread when pages sit side by side).
     */
    public void previousPage() {
        if (frames.isEmpty()) {
            return;
        }
        int r = rowOf[Math.clamp(currentPage.get(), 0, frames.size() - 1)];
        scrollToPage(r > 0 ? rowFirst[r - 1] : 0);
    }

    /**
     * Turns to the next or previous page when pages are shown one at a time and the view is at the end it leaves
     * by: the wheel, Page Down or the arrows go on past the page shown.
     *
     * @param forward true for the next page
     * @return true when a page was turned
     */
    private boolean turnPage(boolean forward) {
        if (pageMode.get() != PageMode.SINGLE || frames.isEmpty()) {
            return false;
        }
        double range = contentH() - vpH();
        if (forward && range > 0.5 && offY() < range - 0.5 || !forward && offY() > 0.5) {
            /*
             * Not at the end yet: the page scrolls first.
             */
            return false;
        }
        int rows = rowFirst.length - 1;
        if (forward ? currentRow >= rows - 1 : currentRow <= 0) {
            return false;
        }
        int r = currentRow + (forward ? 1 : -1);
        scrollToPage(rowFirst[r]);
        if (!forward) {
            /*
             * Going back shows the end of the page before, as a book is read backwards.
             */
            setOffY(contentH());
            refreshVisible();
        }
        return true;
    }

    /**
     * Goes to the first page.
     */
    public void firstPage() {
        scrollToPage(0);
    }

    /**
     * Goes to the last page.
     */
    public void lastPage() {
        scrollToPage(Math.max(0, frames.size() - 1));
    }

    /**
     * Looks at what is on screen now: asks for the pictures and the text of the visible pages, builds their
     * highlights, frees the pictures of pages far away and updates the current page.
     */
    private void refreshVisible() {
        if (frames.isEmpty() || vpH() <= 0) {
            return;
        }
        double top = offY();
        double bottom = top + vpH();
        int firstRow = rowAtY(top);
        int lastRow = firstRow;
        if (pageMode.get() == PageMode.CONTINUOUS) {
            if (firstRow > 0 && rowTop[firstRow] > top) {
                firstRow--;
            }
            lastRow = firstRow;
            while (lastRow + 2 < rowFirst.length && rowTop[lastRow + 1] < bottom) {
                lastRow++;
            }
        }
        int first = rowFirst[firstRow];
        int last = rowFirst[lastRow + 1] - 1;
        wantedFrom = Math.max(0, first - 1);
        wantedTo = Math.min(frames.size() - 1, last + 1);
        /*
         * The pages on screen are asked for first and their neighbours after them: the workers take the tasks in
         * order, so a page the user looks at never waits behind one just out of sight.
         */
        for (int i = first; i <= last; i++) {
            wantPage(frames.get(i));
        }
        if (wantedFrom < first) {
            wantPage(frames.get(wantedFrom));
        }
        if (wantedTo > last) {
            wantPage(frames.get(wantedTo));
        }
        trimText();
        /*
         * Pictures of pages well out of sight are let go; whole ones stay in the cache for a while.
         */
        for (int i = 0; i < frames.size(); i++) {
            /*
             * By the picture held, not its generation: a page marked for drawing again (-2, after a form fill or a
             * stale render) still holds its old picture, which must go too.
             */
            if ((i < wantedFrom - 2 || i > wantedTo + 2) && frames.get(i).view.getImage() != null) {
                frames.get(i).clearImage();
            }
        }
        /*
         * The first page of the row in the upper part of the view (the left page of a spread).
         */
        int probe = rowFirst[rowAtY(top + vpH() * 0.35)];
        if (requestedPage >= 0 && Math.abs(top - requestedOffY) < 1 && requestedPage >= first
                && requestedPage <= last) {
            probe = requestedPage;
        } else {
            requestedPage = -1;
            if (contentH() - vpH() > 0 && top >= contentH() - vpH() - 1
                    && pageMode.get() == PageMode.CONTINUOUS) {
                /*
                 * Scrolled to the very end: the last row is the current one, even when it is short.
                 */
                probe = rowFirst[rowFirst.length - 2];
            }
        }
        if (currentPage.get() != probe) {
            currentPage.set(probe);
        }
        if (thumbnails != null) {
            thumbnails.setCurrent(probe);
        }
    }

    /**
     * Asks for what a wanted page needs: its picture, its text, and its highlights when they are out of date.
     *
     * @param f the frame of the page
     */
    private void wantPage(PageFrame f) {
        requestRender(f);
        ensureText(f.page);
        if (f.overlayDirty) {
            rebuildOverlay(f);
        }
    }

    /**
     * Output scale of the screen the view is on.
     */
    private double outputScale() {
        Number s = windowScale.getValue();
        if (s != null && s.doubleValue() > 0) {
            lastOutputScale = s.doubleValue();
        }
        /*
         * Without a window (off the screen) the last real scale: pictures stay made for the screen they show on.
         */
        return lastOutputScale;
    }

    /**
     * Asks for the picture a visible page needs, unless it already has it or one is on the way.
     *
     * @param f the frame
     */
    private void requestRender(PageFrame f) {
        if (source == null || f.busy || f.failedGeneration == generation) {
            return;
        }
        int i = f.page;
        double dev = outputScale();
        double lw = widths[i];
        double lh = heights[i];
        long dw = Math.max(1, Math.round(lw * dev));
        long dh = Math.max(1, Math.round(lh * dev));
        if (dw * dh <= WHOLE_PIXELS && dw <= MAX_SIDE && dh <= MAX_SIDE) {
            if (f.whole && f.shownGeneration == generation) {
                return;
            }
            Image cached = cache.get(i);
            if (cached != null && (long) cached.getWidth() == dw && (long) cached.getHeight() == dh) {
                f.show(cached, generation, true, 0, 0, 1, 1);
                return;
            }
            submit(f, true, 0, 0, f.pageW, f.pageH, (int) dw, (int) dh);
            return;
        }
        /*
         * Too large to render whole: only the visible part of the page, plus a border.
         * In the page's own pixels, the view's turn undone.
         */
        double[] vis = visibleInFrame(i);
        double visLeft = Math.max(0, vis[0]);
        double visTop = Math.max(0, vis[1]);
        double visRight = Math.min(lw, vis[2]);
        double visBottom = Math.min(lh, vis[3]);
        if (visRight <= visLeft || visBottom <= visTop) {
            return;
        }
        /*
         * As shares of the page in points, the unit the region shown is kept in: shares of the rounded layout size
         * differ from it by up to half a pixel, so an edge in view was never covered and rendered again for ever.
         */
        double share = scale;
        if (!f.whole && f.shownGeneration == generation && covers(f, visLeft / share / f.pageW,
                visTop / share / f.pageH, Math.min(1, visRight / share / f.pageW),
                Math.min(1, visBottom / share / f.pageH))) {
            return;
        }
        double margin = REGION_MARGIN / dev;
        double left = Math.max(0, visLeft - margin);
        double topY = Math.max(0, visTop - margin);
        double right = Math.min(lw, visRight + margin);
        double bottomY = Math.min(lh, visBottom + margin);
        long pw = Math.max(1, Math.round((right - left) * dev));
        long ph = Math.max(1, Math.round((bottomY - topY) * dev));
        if (pw * ph > MAX_REGION_PIXELS) {
            /*
             * A huge viewport: a smaller picture, stretched.
             */
            double shrink = Math.sqrt((double) MAX_REGION_PIXELS / (pw * ph));
            pw = Math.max(1, (long) (pw * shrink));
            ph = Math.max(1, (long) (ph * shrink));
        }
        /*
         * No side longer than a texture may be (see MAX_SIDE); the picture stretches a little instead.
         */
        pw = Math.min(pw, MAX_SIDE);
        ph = Math.min(ph, MAX_SIDE);
        double perPoint = scale;
        submit(f, false, left / perPoint, topY / perPoint, (right - left) / perPoint, (bottomY - topY) / perPoint,
                (int) pw, (int) ph);
    }

    /**
     * Keeps a whole-page picture, letting go of the oldest ones while all of them hold more than
     * {@link #CACHE_PIXELS}. The newest always stays, also when it alone is larger.
     *
     * @param page  zero-based page
     * @param image its picture
     */
    private void cachePut(int page, Image image) {
        uncache(page);
        cache.put(page, image);
        cachedPixels += pixels(image);
        while (cachedPixels > CACHE_PIXELS && cache.size() > 1) {
            uncache(cache.keySet().iterator().next());
        }
    }

    /**
     * Lets go of the kept picture of a page, if any.
     *
     * @param page zero-based page
     */
    private void uncache(int page) {
        Image gone = cache.remove(page);
        if (gone != null) {
            cachedPixels -= pixels(gone);
        }
    }

    /**
     * Counts the pixels of a picture, as the cache weighs it.
     *
     * @param image the picture
     * @return width times height
     */
    private static long pixels(Image image) {
        return (long) image.getWidth() * (long) image.getHeight();
    }

    /**
     * Device pixels of the whole-page pictures kept now, for tests.
     *
     * @return the sum of width times height
     */
    long cachedPixels() {
        return cachedPixels;
    }

    /**
     * Tells whether the region shown on a frame covers a wanted area, all as shares of the page.
     */
    private static boolean covers(PageFrame f, double left, double top, double right, double bottom) {
        double eps = 1e-6;
        return f.fx <= left + eps && f.fy <= top + eps && f.fx + f.fw >= right - eps && f.fy + f.fh >= bottom - eps;
    }

    /**
     * Renders a page or a region of it on a worker and shows the result if it is still wanted.
     *
     * @param f       the frame
     * @param whole   true for the whole page
     * @param x       left edge of the region in points
     * @param y       top edge of the region in points
     * @param w       width of the region in points
     * @param h       height of the region in points
     * @param pw      width of the picture in pixels
     * @param ph      height of the picture in pixels
     */
    private void submit(PageFrame f, boolean whole, double x, double y, double w, double h, int pw, int ph) {
        PageSource src = source;
        int myToken = token;
        int myGeneration = generation;
        int myVersion = f.version;
        f.busy = true;
        try {
            submitRender(f, whole, x, y, w, h, pw, ph, src, myToken, myGeneration, myVersion);
        } catch (RejectedExecutionException e) {
            /*
             * The workers are full (or the program is ending): the page is asked for again at the next look.
             */
            f.busy = false;
        }
    }

    /**
     * Queues one render on the workers (see {@link #submit}).
     *
     * @param f            the page
     * @param whole        true for the whole page, false for a region
     * @param x            region left in points
     * @param y            region top in points
     * @param w            region width in points
     * @param h            region height in points
     * @param pw           width of the picture in pixels
     * @param ph           height of the picture in pixels
     * @param src          the document
     * @param myToken      the document token when asked
     * @param myGeneration the zoom generation when asked
     * @param myVersion    the page's version when asked
     * @throws RejectedExecutionException when the workers refuse the task
     */
    private void submitRender(PageFrame f, boolean whole, double x, double y, double w, double h, int pw, int ph,
                              PageSource src, int myToken, int myGeneration, int myVersion) {
        workers.execute(() -> {
            Image img = null;
            boolean failed = false;
            /*
             * A page that scrolled away or a scale that changed while this waited is not rendered at all.
             */
            if (myToken == token && myGeneration == generation && f.page >= wantedFrom && f.page <= wantedTo) {
                try {
                    PageBitmap bmp = whole ? src.render(f.page, pw, ph) : src.renderRegion(f.page, x, y, w, h, pw, ph);
                    img = Bitmaps.toImage(bmp);
                    failed = img == null;
                } catch (RuntimeException | Error renderFailed) {
                    /*
                     * Errors too (out of memory on a page of 48 MB, a stack overflow on a deeply nested one): a
                     * failed page, not a dead worker. Without an answer the frame would stay busy and never be
                     * asked for again.
                     */
                    failed = true;
                }
            }
            Image result = img;
            boolean broken = failed;
            Platform.runLater(() -> {
                f.busy = false;
                if (myToken != token) {
                    return;
                }
                if (broken && myGeneration == generation) {
                    f.failedGeneration = myGeneration;
                }
                /*
                 * A page the view left far behind while it rendered does not get its picture: nothing would take it
                 * off again before the next scroll, and a region holds up to 48 MB.
                 */
                boolean near = f.page >= wantedFrom - 2 && f.page <= wantedTo + 2;
                /*
                 * Rendered before the page changed (a field filled meanwhile): shown for now, never cached, and
                 * asked again below.
                 */
                boolean current = myVersion == f.version;
                if (result != null && myGeneration == generation) {
                    if (whole && current) {
                        cachePut(f.page, result);
                        if (near) {
                            f.show(result, myGeneration, true, 0, 0, 1, 1);
                        }
                    } else if (whole && near) {
                        f.show(result, myGeneration, true, 0, 0, 1, 1);
                    } else if (near) {
                        f.show(result, myGeneration, false, x / f.pageW, y / f.pageH, w / f.pageW, h / f.pageH);
                    }
                    if (!current) {
                        f.shownGeneration = -2;
                    }
                }
                /*
                 * The view may have moved meanwhile: look again whether this page needs another picture.
                 */
                if (f.page >= wantedFrom && f.page <= wantedTo) {
                    requestRender(f);
                }
            });
        });
    }

    /**
     * Loads the text and the links of a page on a worker, once.
     *
     * @param page zero-based index
     */
    private void ensureText(int page) {
        if (source == null || layouts.containsKey(page) || !loadingText.add(page)) {
            return;
        }
        try {
            /*
             * The page's version now: a change in place before the read lands makes it drop what it read.
             */
            loadText(source, page, token, textVersions.getOrDefault(page, 0));
        } catch (RejectedExecutionException refused) {
            /*
             * The workers are full: the page must not count as loading for good, or its text, links and highlights
             * would never come for this document. It is asked for again at the next look.
             */
            loadingText.remove(page);
        }
    }

    /**
     * Queues the reading of a page's text and links (see {@link #ensureText}).
     *
     * @param src     the document
     * @param page    zero-based index
     * @param myToken the document token when asked
     * @param version the page's version in {@link #textVersions} when asked
     * @throws RejectedExecutionException when the workers refuse the task
     */
    private void loadText(PageSource src, int page, int myToken, int version) {
        workers.execute(() -> {
            if (myToken != token) {
                return;
            }
            if (page < wantedFrom - TEXT_MARGIN || page > wantedTo + TEXT_MARGIN) {
                /*
                 * The page scrolled far away while this waited (a drag of the scrollbar through a long book): it is
                 * not read, or hundreds of reads would hold up the renders of the pages now in view. It is asked
                 * for again when it comes near.
                 */
                Platform.runLater(() -> {
                    if (myToken == token) {
                        if (version == textVersions.getOrDefault(page, 0)) {
                            /*
                             * Only this read's own mark: after a change in place, a mark is a newer read's.
                             */
                            loadingText.remove(page);
                        }
                        /*
                         * The view may have come back meanwhile, while this page still counted as loading.
                         */
                        if (page >= wantedFrom && page <= wantedTo) {
                            ensureText(page);
                        }
                    }
                });
                return;
            }
            TextLayout layout = loadLayout(src, page);
            List<LinkArea> pageLinks;
            try {
                pageLinks = List.copyOf(src.links(page));
            } catch (RuntimeException | Error failed) {
                pageLinks = List.of();
            }
            List<LinkArea> found = pageLinks;
            Platform.runLater(() -> {
                if (myToken != token) {
                    return;
                }
                if (version != textVersions.getOrDefault(page, 0)) {
                    /*
                     * The page changed while this was read: what it read may be the old text. Not kept. Its mark in
                     * loadingText is left alone: refreshPages took this read's mark, so any mark now is a newer
                     * read's. The page is asked for again if it is near the view (a no-op when a newer read runs).
                     */
                    if (page >= wantedFrom && page <= wantedTo) {
                        ensureText(page);
                    }
                    return;
                }
                loadingText.remove(page);
                layouts.put(page, layout);
                links.put(page, found);
                settleGuesses(page);
                if (page < frames.size()) {
                    PageFrame f = frames.get(page);
                    f.overlayDirty = true;
                    rebuildOverlay(f);
                }
                if (page == revealWhenLoaded) {
                    revealWhenLoaded = -1;
                    int index = currentMatch.get();
                    if (index >= 0 && index < matches.size() && matches.get(index).page == page) {
                        reveal(matches.get(index));
                    }
                }
            });
        });
    }

    /**
     * Places the ends of the selection that were guessed on a page whose text has just arrived, at the points the
     * pointer really was. An end the selection has moved away from since is left alone.
     *
     * @param page the page whose text arrived
     */
    private void settleGuesses(int page) {
        Caret a = anchor;
        Caret b = focus;
        /*
         * Identity, not equality: only the very guess made then is replaced, never a caret set later.
         */
        if (anchorHit != null && anchorHit.page() == page) {
            if (anchor == anchorGuess) {
                a = caretAt(anchorHit);
            }
            anchorHit = null;
            anchorGuess = null;
        }
        if (focusHit != null && focusHit.page() == page) {
            if (focus == focusGuess) {
                b = caretAt(focusHit);
            }
            focusHit = null;
            focusGuess = null;
        }
        if (a != anchor || b != focus) {
            setSelection(a, b);
        }
    }

    /**
     * Lets go of the text and the links of pages far from the view, so a long book does not keep the text of every
     * page it ever showed. The pages the selection starts and ends on and the page of the current hit stay: a drag
     * and the hit's highlight need them. An evicted page is read again by {@link #ensureText} once it comes near,
     * and its highlights are drawn again then.
     */
    private void trimText() {
        int from = wantedFrom - TEXT_MARGIN;
        int to = wantedTo + TEXT_MARGIN;
        int anchorPage = anchor == null ? -1 : anchor.page;
        int focusPage = focus == null ? -1 : focus.page;
        int c = currentMatch.get();
        int matchPage = c >= 0 && c < matches.size() ? matches.get(c).page : -1;
        /*
         * A copy of the keys, as the maps change during the walk; they hold a few dozen pages at most.
         */
        for (int p : List.copyOf(layouts.keySet())) {
            if (p >= from && p <= to || p == anchorPage || p == focusPage || p == matchPage) {
                continue;
            }
            layouts.remove(p);
            links.remove(p);
            if (p < frames.size()) {
                /*
                 * Its highlights were drawn from the text let go: dropped now, drawn again with the text.
                 */
                PageFrame f = frames.get(p);
                f.selectionLayer.getChildren().clear();
                f.searchLayer.getChildren().clear();
                f.overlayDirty = true;
            }
        }
    }

    /**
     * Reads and arranges the text of a page, on the calling (worker) thread.
     *
     * @param src  the document
     * @param page zero-based index
     * @return the layout, empty when the page has no readable text
     */
    private static TextLayout loadLayout(PageSource src, int page) {
        try {
            return new TextLayout(src.chars(page));
        } catch (RuntimeException | Error failed) {
            /*
             * An error too (a stack overflow on a deeply nested page): the page has no text, and the read, the
             * search or the copy that asked carries on, instead of leaving its page marked as loading for good.
             */
            return TextLayout.EMPTY;
        }
    }

    /**
     * The text of a page now: from the cache, or read on the calling thread. Used by copying and searching.
     *
     * @param src  the document
     * @param page zero-based index
     * @return the layout
     */
    private TextLayout layoutNow(PageSource src, int page) {
        TextLayout known = layouts.get(page);
        return known != null ? known : loadLayout(src, page);
    }

    /**
     * The selected text of one page: where it lies and what it says, for the app's markup (highlight the selection).
     *
     * @param page  zero-based page
     * @param boxes one box per line part, {x, y, width, height} in top-left points of the displayed page
     * @param text  the selected text of the page
     */
    public record SelectedSpan(int page, List<double[]> boxes, String text) {
    }

    /**
     * The selection page by page. Pages whose text is not loaded yet are read on the calling thread (the selection's
     * pages were shown, so they almost always are).
     *
     * @return one span per page that has selected text, empty when nothing is selected
     */
    public List<SelectedSpan> selectedSpans() {
        if (!hasSelection.get() || source == null) {
            return List.of();
        }
        Caret[] range = ordered();
        List<SelectedSpan> spans = new ArrayList<>();
        for (int p = range[0].page; p <= range[1].page; p++) {
            TextLayout layout = layoutNow(source, p);
            int from = Math.min(p == range[0].page ? range[0].caret : 0, layout.size());
            int to = Math.min(p == range[1].page ? range[1].caret : layout.size(), layout.size());
            if (to > from) {
                spans.add(new SelectedSpan(p, layout.boxes(from, to), layout.text(from, to)));
            }
        }
        return spans;
    }

    /**
     * The text of a page as laid out for selection: from the cache, or read now on the calling thread. The app's
     * markup tools snap to it.
     *
     * @param page zero-based page
     * @return the layout, {@link TextLayout#EMPTY} without a document
     */
    public TextLayout textLayout(int page) {
        PageSource src = source;
        /*
         * Checked against the pages laid out, not the source: asking the source waits behind a change being
         * written to the document, and the tools ask on a mouse press, so the window froze though the text was
         * already known.
         */
        return src == null || page < 0 || page >= frames.size() ? TextLayout.EMPTY : layoutNow(src, page);
    }

    /**
     * The selected text, pages separated by a line break. Pages whose text is not loaded yet are read on the
     * calling thread, which can take a moment for a long selection; {@link #copySelection()} does it on a worker.
     *
     * @return the text, empty when nothing is selected
     */
    public String selectedText() {
        if (!hasSelection.get() || source == null) {
            return "";
        }
        return buildText(source, ordered(), () -> true);
    }

    /**
     * The start of the selected text with its blanks folded, for the menu and for "Search for": read from the first
     * few pages of the selection only. The whole text of a long selection (Ctrl+A on a thousand pages) would read
     * the text of every page on the FX thread.
     *
     * @param limit most characters wanted
     * @return at most {@code limit} characters, possibly fewer
     */
    private String selectedPrefix(int limit) {
        if (!hasSelection.get() || source == null) {
            return "";
        }
        Caret[] range = ordered();
        StringBuilder out = new StringBuilder();
        /*
         * A handful of pages is enough for a preview, also when they have no text (a scan).
         */
        int lastPage = Math.min(range[1].page, range[0].page + 4);
        for (int p = range[0].page; p <= lastPage && out.length() < limit; p++) {
            TextLayout layout = layoutNow(source, p);
            int from = p == range[0].page ? range[0].caret : 0;
            int to = p == range[1].page ? range[1].caret : layout.size();
            String text = layout.text(Math.min(from, layout.size()), Math.min(to, layout.size()));
            if (!text.isEmpty()) {
                out.append(out.isEmpty() ? "" : " ").append(text);
            }
        }
        String folded = out.toString().strip().replaceAll("\\s+", " ");
        return folded.length() > limit ? folded.substring(0, limit) : folded;
    }

    /**
     * Builds the text of a selection.
     *
     * @param src    the document
     * @param range  start and end carets in order
     * @param wanted asked before each page: false stops the reading (a newer copy, another document)
     * @return the text, or null when no longer wanted
     */
    private String buildText(PageSource src, Caret[] range, BooleanSupplier wanted) {
        StringBuilder out = new StringBuilder();
        for (int p = range[0].page; p <= range[1].page; p++) {
            if (!wanted.getAsBoolean()) {
                return null;
            }
            TextLayout layout = layoutNow(src, p);
            int from = p == range[0].page ? range[0].caret : 0;
            int to = p == range[1].page ? range[1].caret : layout.size();
            String text = layout.text(from, to);
            if (!text.isEmpty()) {
                if (!out.isEmpty()) {
                    out.append('\n');
                }
                out.append(text);
            }
        }
        return out.toString();
    }

    /**
     * Copies the selected text to the clipboard. The text is gathered on a worker (a long selection may need the
     * text of pages not read yet) and put on the clipboard on the FX thread.
     */
    public void copySelection() {
        /*
         * A document that forbids copying is honoured, as a PDF reader does.
         */
        if (!hasSelection.get() || source == null || !source.allowsCopy()) {
            return;
        }
        PageSource src = source;
        Caret[] range = ordered();
        int myToken = token;
        /*
         * A newer copy replaces this one, and a closed document stops it: a copy of a whole long book reads every
         * page on a render worker, which must not go on (or run twice) for text nobody will paste.
         */
        int myCopy = copies.incrementAndGet();
        try {
            workers.execute(new CopyScan(src, range, myToken, myCopy));
        } catch (RejectedExecutionException refused) {
            /*
             * The workers are full: nothing is copied this time, and the key handler does not fail.
             */
        }
    }

    /**
     * Gathers the text of a selection for the clipboard, a slice of pages at a time: after each slice it queues the
     * rest of itself behind the renders waiting on the workers, so a copy of a whole long book never holds a worker
     * until it is done. Each slice runs after the one before (queued by it), so its fields need no locking.
     */
    private final class CopyScan implements Runnable {

        /**
         * The document.
         */
        private final PageSource src;
        /**
         * Start and end of the selection, in order.
         */
        private final Caret[] range;
        /**
         * The document token when the copy was asked.
         */
        private final int myToken;
        /**
         * The number of this copy (a newer one stops it).
         */
        private final int myCopy;
        /**
         * The text so far.
         */
        private final StringBuilder out = new StringBuilder();
        /**
         * The next page to read.
         */
        private int page;

        /**
         * Prepares the copy.
         *
         * @param src     the document
         * @param range   the selection, in order
         * @param myToken the document token now
         * @param myCopy  the number of this copy
         */
        CopyScan(PageSource src, Caret[] range, int myToken, int myCopy) {
            this.src = src;
            this.range = range;
            this.myToken = myToken;
            this.myCopy = myCopy;
            this.page = range[0].page;
        }

        /**
         * Reads pages for one slice of time, then queues the rest or puts the text on the clipboard.
         */
        @Override
        public void run() {
            long sliceEnd = System.nanoTime() + SCAN_SLICE_NANOS;
            while (page <= range[1].page) {
                /*
                 * A newer copy or another document: this text is not wanted any more.
                 */
                if (myToken != token || myCopy != copies.get()) {
                    return;
                }
                TextLayout layout = layoutNow(src, page);
                int from = page == range[0].page ? range[0].caret : 0;
                int to = page == range[1].page ? range[1].caret : layout.size();
                String text = layout.text(from, to);
                if (!text.isEmpty()) {
                    if (!out.isEmpty()) {
                        out.append('\n');
                    }
                    out.append(text);
                }
                page++;
                if (page <= range[1].page && System.nanoTime() > sliceEnd) {
                    try {
                        workers.execute(this);
                    } catch (RejectedExecutionException refused) {
                        /*
                         * The workers are full or stopping: this copy ends without touching the clipboard.
                         */
                    }
                    return;
                }
            }
            String text = out.toString();
            Platform.runLater(() -> {
                if (myToken == token && !text.isEmpty()) {
                    ClipboardContent content = new ClipboardContent();
                    content.putString(text);
                    Clipboard.getSystemClipboard().setContent(content);
                }
            });
        }
    }

    /**
     * Selects the text of every page.
     */
    public void selectAll() {
        if (frames.isEmpty()) {
            return;
        }
        setSelection(new Caret(0, 0), new Caret(frames.size() - 1, Integer.MAX_VALUE));
    }

    /**
     * Removes the selection.
     */
    public void clearSelection() {
        setSelection(null, null);
    }

    /**
     * Sets the selection and marks the highlights of the pages it touched (before and after) for rebuilding.
     *
     * @param a the anchor, null for none
     * @param b the focus, null for none
     */
    private void setSelection(Caret a, Caret b) {
        Caret[] before = hasSelection.get() ? ordered() : null;
        anchor = a;
        focus = b;
        hasSelection.set(a != null && b != null && a.compareTo(b) != 0);
        Caret[] after = hasSelection.get() ? ordered() : null;
        markDirty(before);
        markDirty(after);
        refreshOverlays();
    }

    /**
     * Marks the frames of a range of pages for a rebuild of their highlights.
     */
    private void markDirty(Caret[] range) {
        if (range == null) {
            return;
        }
        for (int p = range[0].page; p <= Math.min(range[1].page, frames.size() - 1); p++) {
            frames.get(p).overlayDirty = true;
        }
    }

    /**
     * Anchor and focus in document order.
     */
    private Caret[] ordered() {
        return anchor.compareTo(focus) <= 0 ? new Caret[]{anchor, focus} : new Caret[]{focus, anchor};
    }

    /**
     * Rebuilds the highlights of the visible frames that need it.
     */
    private void refreshOverlays() {
        for (int i = Math.max(0, wantedFrom); i <= Math.min(wantedTo, frames.size() - 1); i++) {
            PageFrame f = frames.get(i);
            if (f.overlayDirty) {
                rebuildOverlay(f);
            }
        }
    }

    /**
     * Draws the selection and the search hits of one page.
     *
     * @param f the frame
     */
    private void rebuildOverlay(PageFrame f) {
        TextLayout layout = layouts.get(f.page);
        if (layout == null) {
            /*
             * Built once the text arrives.
             */
            return;
        }
        f.overlayDirty = false;
        f.selectionLayer.getChildren().clear();
        f.searchLayer.getChildren().clear();
        if (hasSelection.get()) {
            Caret[] range = ordered();
            if (f.page >= range[0].page && f.page <= range[1].page) {
                int from = f.page == range[0].page ? range[0].caret : 0;
                int to = f.page == range[1].page ? range[1].caret : layout.size();
                for (double[] box : layout.boxes(from, to)) {
                    f.selectionLayer.getChildren().add(box(box, "jux-pdf-selection"));
                }
            }
        }
        int current = currentMatch.get();
        for (int m = firstMatchOf(f.page); m >= 0 && m < matches.size() && matches.get(m).page == f.page; m++) {
            Match match = matches.get(m);
            String style = m == current ? "jux-pdf-search-current" : "jux-pdf-search-hit";
            for (double[] box : layout.boxes(match.start, match.end)) {
                f.searchLayer.getChildren().add(box(box, style));
            }
        }
    }

    /**
     * A highlight rectangle in page points.
     *
     * @param box   {x, y, width, height}
     * @param style its style class
     * @return the rectangle
     */
    private static Rectangle box(double[] box, String style) {
        /*
         * A hair of padding so the highlight does not cut the ascenders and descenders.
         */
        double pad = Math.min(1.0, box[3] * 0.08);
        Rectangle r = new Rectangle(box[0] - pad, box[1] - pad, box[2] + 2 * pad, box[3] + 2 * pad);
        r.getStyleClass().add(style);
        r.setArcWidth(2);
        r.setArcHeight(2);
        return r;
    }

    /**
     * Searches the document. Hits stream in page by page, starting at the current page and wrapping around; the
     * first hit found becomes the current one and is scrolled into view. A new search ends the old one.
     *
     * @param query     the text to find
     * @param matchCase true to tell upper and lower case apart
     * @param wholeWord true to find whole words only
     */
    public void search(String query, boolean matchCase, boolean wholeWord) {
        clearSearch();
        if (source == null || frames.isEmpty() || query == null || query.isBlank()) {
            return;
        }
        int mySearch = ++searchToken;
        int myToken = token;
        PageSource src = source;
        int n = frames.size();
        /*
         * Kept so a page changed in place later is searched again (refreshMatches).
         */
        lastSearch = new SearchQuery(query, matchCase, wholeWord);
        int start = currentPage.get();
        searching.set(true);
        try {
            workers.execute(new SearchScan(src, query, matchCase, wholeWord, mySearch, myToken, start, n));
        } catch (RejectedExecutionException refused) {
            /*
             * The workers are full: the search ends at once, not "searching" for good with nothing coming.
             */
            searching.set(false);
        }
    }

    /**
     * Searches the pages, a slice of time at a time: after each slice it queues the rest of itself behind the
     * renders waiting on the workers, so the pages in view are still drawn while a long book is searched. Each slice
     * runs after the one before (queued by it), so its fields need no locking.
     *
     * <p>The hits go to the FX thread in batches (a few dozen pages, a few thousand hits, or a tenth of a second at a
     * time): one message per page piled up thousands of them for a common word in a long book. The first page with
     * hits goes at once, so a rare word shows (and Enter jumps to it) without waiting.</p>
     */
    private final class SearchScan implements Runnable {

        /**
         * The document.
         */
        private final PageSource src;
        /**
         * The text to find.
         */
        private final String query;
        /**
         * True to tell upper and lower case apart.
         */
        private final boolean matchCase;
        /**
         * True to find whole words only.
         */
        private final boolean wholeWord;
        /**
         * The number of this search (a newer one stops it).
         */
        private final int mySearch;
        /**
         * The document token when the search began.
         */
        private final int myToken;
        /**
         * The page the search began on.
         */
        private final int start;
        /**
         * The number of pages.
         */
        private final int n;
        /**
         * Pages searched so far.
         */
        private int done;
        /**
         * Hits not sent yet, by page.
         */
        private List<Map.Entry<Integer, List<int[]>>> batch = new ArrayList<>();
        /**
         * Hits in the batch.
         */
        private int hits;
        /**
         * True once a batch was sent.
         */
        private boolean sentAny;
        /**
         * When the last batch was sent ({@link System#nanoTime()}).
         */
        private long sentAt = System.nanoTime();

        /**
         * Prepares the search.
         *
         * @param src       the document
         * @param query     the text to find
         * @param matchCase true to tell upper and lower case apart
         * @param wholeWord true to find whole words only
         * @param mySearch  the number of this search
         * @param myToken   the document token now
         * @param start     the page to begin on
         * @param n         the number of pages
         */
        SearchScan(PageSource src, String query, boolean matchCase, boolean wholeWord, int mySearch, int myToken,
                   int start, int n) {
            this.src = src;
            this.query = query;
            this.matchCase = matchCase;
            this.wholeWord = wholeWord;
            this.mySearch = mySearch;
            this.myToken = myToken;
            this.start = start;
            this.n = n;
        }

        /**
         * Searches pages for one slice of time, then queues the rest or ends the search.
         */
        @Override
        public void run() {
            long sliceEnd = System.nanoTime() + SCAN_SLICE_NANOS;
            while (done < n) {
                if (mySearch != searchToken || myToken != token) {
                    return;
                }
                int page = (start + done) % n;
                List<int[]> found = layoutNow(src, page).find(query, matchCase, wholeWord);
                done++;
                if (!found.isEmpty()) {
                    batch.add(Map.entry(page, found));
                    hits += found.size();
                }
                if (!batch.isEmpty() && (!sentAny || batch.size() >= SEARCH_BATCH_PAGES || hits >= SEARCH_BATCH_HITS
                        || System.nanoTime() - sentAt > SEARCH_BATCH_NANOS)) {
                    postMatches(mySearch, batch);
                    batch = new ArrayList<>();
                    hits = 0;
                    sentAny = true;
                    sentAt = System.nanoTime();
                }
                if (done < n && System.nanoTime() > sliceEnd) {
                    try {
                        workers.execute(this);
                        return;
                    } catch (RejectedExecutionException refused) {
                        /*
                         * The workers are full or stopping: the search ends with what it found so far.
                         */
                        break;
                    }
                }
            }
            if (!batch.isEmpty()) {
                postMatches(mySearch, batch);
            }
            Platform.runLater(() -> {
                if (mySearch == searchToken) {
                    searching.set(false);
                }
            });
        }
    }

    /**
     * Hands a batch of pages' hits to the FX thread.
     *
     * @param mySearch the search they belong to (a newer search drops them)
     * @param batch    the pages and their hits, in the order searched
     */
    private void postMatches(int mySearch, List<Map.Entry<Integer, List<int[]>>> batch) {
        Platform.runLater(() -> {
            if (mySearch == searchToken) {
                batch.forEach(entry -> addMatches(entry.getKey(), entry.getValue(), false));
            }
        });
    }

    /**
     * Takes the hits of one page into the list, in page order.
     *
     * @param page    the page
     * @param found   the hits of that page
     * @param refresh true when the page is searched again after a change in place: the current hit is put back
     *                where it was and the view is never moved
     */
    private void addMatches(int page, List<int[]> found, boolean refresh) {
        /*
         * Where the page goes, found by halves: walking the list from the start for every page made a search of a
         * common word in a long book slow down with every page found.
         */
        int lo = 0;
        int hi = matches.size();
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (matches.get(mid).page < page) {
                lo = mid + 1;
            } else {
                hi = mid;
            }
        }
        int at = lo;
        List<Match> batch = new ArrayList<>(found.size());
        for (int[] range : found) {
            batch.add(new Match(page, range[0], range[1]));
        }
        matches.addAll(at, batch);
        int current = currentMatch.get();
        Integer held = refresh ? heldMatches.remove(page) : null;
        if (held != null) {
            /*
             * The page was searched again after a change: its current hit stays the current one, where it was among
             * the page's hits, and the view stays where the user is.
             */
            if (current >= 0) {
                /*
                 * The hit that was current meanwhile, where it is now in the list, is drawn plain again.
                 */
                int was = matches.get(current >= at ? current + batch.size() : current).page;
                if (was < frames.size()) {
                    frames.get(was).overlayDirty = true;
                }
            }
            currentMatch.set(at + Math.min(held, batch.size() - 1));
        } else if (current >= at) {
            currentMatch.set(current + batch.size());
        }
        matchCount.set(matches.size());
        if (page < frames.size()) {
            frames.get(page).overlayDirty = true;
        }
        if (currentMatch.get() < 0 && !refresh && quietSearch == searchToken) {
            /*
             * A search run again after pages changed: its first hit is current, but the view is not moved to it.
             */
            currentMatch.set(at);
            refreshOverlays();
        } else if (currentMatch.get() < 0 && !refresh) {
            /*
             * The first page with hits, at or after the page the search started on.
             */
            selectMatch(at);
        } else {
            refreshOverlays();
        }
    }

    /**
     * Goes to the next hit, wrapping around.
     */
    public void nextMatch() {
        if (!matches.isEmpty()) {
            selectMatch((currentMatch.get() + 1) % matches.size());
        }
    }

    /**
     * Goes to the previous hit, wrapping around.
     */
    public void previousMatch() {
        if (!matches.isEmpty()) {
            int c = currentMatch.get();
            selectMatch(c <= 0 ? matches.size() - 1 : c - 1);
        }
    }

    /**
     * Ends the search and removes its highlights.
     */
    public void clearSearch() {
        searchToken++;
        lastSearch = null;
        heldMatches.clear();
        Set<Integer> pages = new HashSet<>();
        for (Match m : matches) {
            pages.add(m.page);
        }
        matches.clear();
        matchCount.set(0);
        currentMatch.set(-1);
        searching.set(false);
        for (int p : pages) {
            if (p < frames.size()) {
                frames.get(p).overlayDirty = true;
            }
        }
        refreshOverlays();
    }

    /**
     * Makes a hit the current one and scrolls it into the middle of the view.
     *
     * @param index index of the hit
     */
    private void selectMatch(int index) {
        int old = currentMatch.get();
        if (old >= 0 && old < matches.size()) {
            frames.get(matches.get(old).page).overlayDirty = true;
        }
        currentMatch.set(index);
        Match m = matches.get(index);
        PageFrame f = frames.get(m.page);
        f.overlayDirty = true;
        reveal(m);
        refreshVisible();
        refreshOverlays();
    }

    /**
     * Scrolls a hit into view: vertically into the middle, horizontally only when it is out of sight.
     *
     * @param m the hit
     */
    private void reveal(Match m) {
        TextLayout layout = layouts.get(m.page);
        List<double[]> boxes = layout == null ? List.of() : layout.boxes(m.start, m.end);
        if (boxes.isEmpty()) {
            /*
             * The text of a page far from the view is not loaded yet (search reads it without keeping it): go to
             * the page now, and to the hit itself once its text arrives.
             */
            revealWhenLoaded = layout == null ? m.page : -1;
            scrollToPage(m.page);
            return;
        }
        revealWhenLoaded = -1;
        double[] b = boxes.getFirst();
        if (pageMode.get() == PageMode.SINGLE && rowOf[m.page] != currentRow) {
            /*
             * Page by page: the hit's page is shown first.
             */
            scrollToPage(m.page);
        }
        /*
         * The box's corners where the view's turn puts them.
         */
        double[] p = fromPage(m.page, b[0], b[1], contentW());
        double[] q = fromPage(m.page, b[0] + b[2], b[1] + b[3], contentW());
        double cy = (p[1] + q[1]) / 2;
        setOffY(cy - vpH() / 2);
        double left = Math.min(p[0], q[0]);
        double right = Math.max(p[0], q[0]);
        if (left < offX() || right > offX() + vpW()) {
            setOffX((left + right) / 2 - vpW() / 2);
        }
    }

    /**
     * Index of the first hit on a page.
     *
     * @param page the page
     * @return the index, -1 when the page has none
     */
    private int firstMatchOf(int page) {
        int lo = 0;
        int hi = matches.size();
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (matches.get(mid).page < page) {
                lo = mid + 1;
            } else {
                hi = mid;
            }
        }
        return lo < matches.size() && matches.get(lo).page == page ? lo : -1;
    }

    /**
     * Where a point of the pages pane falls in the document.
     *
     * @param x x in the pages pane
     * @param y y in the pages pane
     * @return the page and the point on it in points (possibly outside the page when the pointer is beside it)
     */
    private Hit hit(double x, double y) {
        return hit(x, y, pagesPane.getWidth());
    }

    /**
     * Where a point of the content falls in the document, for a given width of the pages pane.
     *
     * @param x     x in layout pixels
     * @param y     y in layout pixels
     * @param paneW width of the pages pane
     * @return the page and the point on it in points (possibly outside the page)
     */
    private Hit hit(double x, double y, double paneW) {
        int page = pageAt(x, y, paneW);
        double[] local = toFrame(page, x - frameX(page, paneW), y - tops[page]);
        return new Hit(page, local[0] / scale, local[1] / scale);
    }

    /**
     * The caret at a point: within the page under it, or the start of a page when the pointer is above it and the
     * end when below.
     *
     * @param h the point
     * @return the caret
     */
    private Caret caretAt(Hit h) {
        TextLayout layout = layouts.get(h.page);
        if (layout == null) {
            ensureText(h.page);
            return new Caret(h.page, h.py > frames.get(h.page).pageH / 2 ? Integer.MAX_VALUE : 0);
        }
        PageFrame f = frames.get(h.page);
        if (h.py < 0) {
            return new Caret(h.page, 0);
        }
        if (h.py > f.pageH) {
            return new Caret(h.page, layout.size());
        }
        return new Caret(h.page, layout.caretAt(h.px, h.py));
    }

    /**
     * The link at a point, if any.
     *
     * @param h the point
     * @return the link, null when none
     */
    private LinkArea linkAt(Hit h) {
        List<LinkArea> pageLinks = links.get(h.page);
        if (pageLinks == null) {
            return null;
        }
        for (LinkArea link : pageLinks) {
            if (link.contains(h.px, h.py)) {
                return link;
            }
        }
        return null;
    }

    /**
     * Starts a selection, a pan or a link click.
     *
     * @param e the press
     */
    private void onPressed(MouseEvent e) {
        scroll.requestFocus();
        if (frames.isEmpty() || e.isPopupTrigger() && e.getButton() == MouseButton.SECONDARY) {
            return;
        }
        pressSceneX = e.getSceneX();
        pressSceneY = e.getSceneY();
        lastSceneX = pressSceneX;
        lastSceneY = pressSceneY;
        dragged = false;
        pendingLink = null;
        boolean pan = e.getButton() == MouseButton.MIDDLE
                || e.getButton() == MouseButton.PRIMARY && (tool.get() == Tool.HAND || spaceHeld);
        if (pan) {
            panning = true;
            spaceUsed = spaceHeld;
            panStartX = offX();
            panStartY = offY();
            pagesPane.setCursor(Cursor.CLOSED_HAND);
            e.consume();
            return;
        }
        if (e.getButton() != MouseButton.PRIMARY) {
            return;
        }
        Hit h = hit(e.getX(), e.getY());
        pendingLink = linkAt(h);
        /*
         * Before caretAt, which only asks for the text of the page: it arrives later.
         */
        boolean guessed = !layouts.containsKey(h.page);
        Caret at = caretAt(h);
        TextLayout layout = layouts.get(h.page);
        if (e.getClickCount() >= 2 && layout != null && layout.size() > 0) {
            /*
             * Double-click: the word; triple-click: the line.
             */
            int index = layout.charAt(h.px, h.py);
            if (index < 0) {
                index = Math.min(Math.max(at.caret, 0), layout.size() - 1);
            }
            int[] range = e.getClickCount() == 2 ? layout.wordAt(index) : layout.lineRange(index);
            setSelection(new Caret(h.page, range[0]), new Caret(h.page, range[1]));
            selecting = false;
            pendingLink = null;
        } else if (e.isShiftDown() && anchor != null) {
            setSelection(anchor, at);
            focusHit = guessed ? h : null;
            focusGuess = guessed ? at : null;
            selecting = true;
        } else {
            setSelection(at, at);
            /*
             * Without text the caret is only the start or the end of the page; placed right when the text comes.
             */
            anchorHit = guessed ? h : null;
            anchorGuess = guessed ? at : null;
            focusHit = anchorHit;
            focusGuess = anchorGuess;
            selecting = true;
        }
        e.consume();
    }

    /**
     * Extends the selection or pans.
     *
     * @param e the drag
     */
    private void onDragged(MouseEvent e) {
        lastSceneX = e.getSceneX();
        lastSceneY = e.getSceneY();
        if (!dragged && Math.hypot(lastSceneX - pressSceneX, lastSceneY - pressSceneY) > DRAG_SLOP) {
            dragged = true;
            pendingLink = null;
        }
        if (panning) {
            setOffX(panStartX - (lastSceneX - pressSceneX));
            setOffY(panStartY - (lastSceneY - pressSceneY));
            e.consume();
            return;
        }
        if (!selecting || frames.isEmpty() || !dragged) {
            return;
        }
        extendTo(e.getX(), e.getY());
        /*
         * Past the edge of the view the pages scroll by themselves while the button is held.
         */
        Point2D inScroll = scroll.sceneToLocal(lastSceneX, lastSceneY);
        boolean outside = inScroll != null && (inScroll.getY() < 0 || inScroll.getY() > scroll.getHeight()
                || inScroll.getX() < 0 || inScroll.getX() > scroll.getWidth());
        if (outside && !autoScrolling) {
            autoScrolling = true;
            autoScroll.start();
        } else if (!outside) {
            stopAutoScroll();
        }
        e.consume();
    }

    /**
     * Moves the focus of the selection to a point of the pages pane.
     *
     * @param x x in the pages pane
     * @param y y in the pages pane
     */
    private void extendTo(double x, double y) {
        double cy = clamp(y, 0, Math.max(0, totalH - 1));
        Hit h = hit(x, cy);
        boolean guessed = !layouts.containsKey(h.page);
        Caret at = caretAt(h);
        if (focus == null || at.compareTo(focus) != 0) {
            setSelection(anchor, at);
        }
        /*
         * The focus of a page without text yet is a guess, placed right when its text arrives.
         */
        focusHit = guessed ? h : null;
        focusGuess = guessed ? focus : null;
    }

    /**
     * One step of auto-scrolling: scrolls toward the pointer, faster the farther out it is, and extends the
     * selection to it.
     */
    private void autoScrollStep() {
        /*
         * A view taken off the screen mid-drag (its tab closed) never sees the release: the timer stops itself, or
         * it would run every frame for as long as the application lives and keep the view alive with it.
         */
        if (!selecting || getScene() == null || frames.isEmpty()) {
            stopAutoScroll();
            return;
        }
        Point2D p = scroll.sceneToLocal(lastSceneX, lastSceneY);
        if (p == null) {
            return;
        }
        double dy = p.getY() < 0 ? p.getY() : p.getY() > scroll.getHeight() ? p.getY() - scroll.getHeight() : 0;
        double dx = p.getX() < 0 ? p.getX() : p.getX() > scroll.getWidth() ? p.getX() - scroll.getWidth() : 0;
        if (dx == 0 && dy == 0) {
            stopAutoScroll();
            return;
        }
        setOffY(offY() + clamp(dy * 0.4, -60, 60));
        setOffX(offX() + clamp(dx * 0.4, -60, 60));
        /*
         * Where the pointer now lies in the content, with the offsets just set.
         */
        Point2D vp = new Point2D(clamp(p.getX(), 0, vpW()), clamp(p.getY(), 0, vpH()));
        extendTo(offX() + vp.getX() + dx, offY() + vp.getY() + dy);
    }

    /**
     * Stops auto-scrolling.
     */
    private void stopAutoScroll() {
        if (autoScrolling) {
            autoScrolling = false;
            autoScroll.stop();
        }
    }

    /**
     * Ends a drag; a click on a link without moving follows it.
     *
     * @param e the release
     */
    private void onReleased(MouseEvent e) {
        stopAutoScroll();
        if (panning) {
            panning = false;
            updateCursor(e);
            e.consume();
            return;
        }
        selecting = false;
        if (pendingLink != null && !dragged && e.getButton() == MouseButton.PRIMARY) {
            LinkArea link = pendingLink;
            pendingLink = null;
            /*
             * A click on a link is not a selection.
             */
            clearSelection();
            follow(link);
            e.consume();
        }
    }

    /**
     * Follows a link: inside the document it scrolls, outside it asks the app to open the address.
     *
     * @param link the link
     */
    private void follow(LinkArea link) {
        if (link.targetPage() >= 0) {
            scrollToPage(link.targetPage());
        } else if (link.uri() != null && !link.uri().isBlank() && onOpenUri != null) {
            onOpenUri.accept(link.uri());
        }
    }

    /**
     * Updates the cursor and the link tooltip as the pointer moves.
     *
     * @param e the move
     */
    private void onMoved(MouseEvent e) {
        updateCursor(e);
    }

    /**
     * Picks the cursor for the pointer position: a hand over links, the text beam over text, the open hand with
     * the hand tool.
     *
     * @param e the latest mouse event, null to keep it simple (tool changed)
     */
    private void updateCursor(MouseEvent e) {
        if (tool.get() == Tool.HAND || spaceHeld) {
            pagesPane.setCursor(Cursor.OPEN_HAND);
            hideLinkTip();
            return;
        }
        if (e == null || frames.isEmpty()) {
            pagesPane.setCursor(Cursor.DEFAULT);
            return;
        }
        Hit h = hit(e.getX(), e.getY());
        LinkArea link = linkAt(h);
        if (link != null) {
            pagesPane.setCursor(Cursor.HAND);
            String text = link.targetPage() >= 0 ? String.format(labels.pageTooltip(), link.targetPage() + 1)
                    : link.uri();
            if (text != null && !text.isBlank()) {
                linkTip.setText(text);
                if (!linkTipInstalled) {
                    Tooltip.install(pagesPane, linkTip);
                    linkTipInstalled = true;
                }
            }
            return;
        }
        hideLinkTip();
        TextLayout layout = layouts.get(h.page);
        boolean onText = layout != null && layout.charAt(h.px, h.py) >= 0;
        pagesPane.setCursor(onText ? Cursor.TEXT : Cursor.DEFAULT);
    }

    /**
     * Takes the link tooltip off the pages.
     */
    private void hideLinkTip() {
        if (linkTipInstalled) {
            Tooltip.uninstall(pagesPane, linkTip);
            linkTipInstalled = false;
        }
    }

    /**
     * The items the application adds to the context menu of the pages, shown under the view's own ones.
     *
     * @return the live list
     */
    public ObservableList<MenuItem> menuExtras() {
        return menuExtras;
    }

    /**
     * The narrowest thumbnails panel that shows one column of pictures at a size.
     *
     * @param size the size of the pictures, as a share of the usual one
     * @return the width in layout pixels
     */
    public static double thumbnailPanelWidth(double size) {
        return ThumbnailPanel.widthFor(size);
    }

    /**
     * The size of the thumbnails, as a share of the usual one (0.6 to 1.8): the panel's slider changes it, and the
     * application may keep it.
     *
     * @return the property
     */
    public DoubleProperty thumbnailSizeProperty() {
        return thumbnailSize;
    }

    /**
     * Sets the texts of the thumbnails panel.
     *
     * @param labels the texts, null for English
     */
    public void setThumbnailLabels(ThumbnailLabels labels) {
        thumbnailLabels = labels == null ? ThumbnailLabels.ENGLISH : labels;
        if (thumbnails != null) {
            thumbnails.setLabels(thumbnailLabels);
        }
    }

    /**
     * Closes the open context menu on a press anywhere in the view. The menu's own closing on an outside click never
     * comes for a press on the pages (Windows sends the window no "ungrab" for it, while it does for the toolbar or
     * the sidebar), so without this the menu stayed open over the page until the user clicked somewhere else. The
     * press only closes the menu, as a click elsewhere in the window does: it starts no selection and follows no
     * link. A right-click still opens the menu again where it was made, since that request comes on its own.
     *
     * @param e the press
     */
    private void closeMenuOnPress(MouseEvent e) {
        if (menu.isShowing()) {
            menu.hide();
            e.consume();
        }
    }

    /**
     * Shows the context menu: copy, select all, search for the selection, then the application's items.
     *
     * @param e the request
     */
    private void onContextMenu(ContextMenuEvent e) {
        if (frames.isEmpty()) {
            return;
        }
        /*
         * Built again each time, so the application may change its items between two menus.
         */
        menu.getItems().setAll(copyItem, selectAllItem, searchSeparator, searchItem);
        if (!menuExtras.isEmpty()) {
            menu.getItems().add(new SeparatorMenuItem());
            menu.getItems().addAll(menuExtras);
        }
        boolean selected = hasSelection.get();
        copyItem.setDisable(!selected || source == null || !source.allowsCopy());
        searchItem.setVisible(selected && onSearchRequest != null);
        searchSeparator.setVisible(searchItem.isVisible());
        if (selected) {
            String preview = selectedPrefix(29);
            if (preview.isEmpty()) {
                /*
                 * A selection with no text in it (a page whose text is not read yet, or a scan) offers no search.
                 */
                searchItem.setVisible(false);
                searchSeparator.setVisible(false);
            }
            if (preview.length() > 28) {
                preview = preview.substring(0, 28) + "…";
            }
            searchItem.setText(String.format(labels.searchFor(), preview));
        }
        menu.show(pagesPane, e.getScreenX(), e.getScreenY());
        e.consume();
    }

    /**
     * Ctrl+wheel zooms around the pointer.
     *
     * @param e the scroll
     */
    private void onScroll(ScrollEvent e) {
        if (!e.isControlDown() && pageMode.get() == PageMode.SINGLE && e.getDeltaY() != 0) {
            /*
             * Page by page: the wheel past the end of the page turns it, once per flick (a quarter of a second).
             */
            long now = System.nanoTime();
            if (now - lastWheelTurn > 250_000_000L && turnPage(e.getDeltaY() < 0)) {
                lastWheelTurn = now;
                e.consume();
            } else if (now - lastWheelTurn <= 250_000_000L) {
                /*
                 * The rest of the flick that turned the page does not scroll the new one.
                 */
                e.consume();
            }
            return;
        }
        if (!e.isControlDown() || frames.isEmpty() || e.getDeltaY() == 0) {
            return;
        }
        Point2D p = scroll.sceneToLocal(e.getSceneX(), e.getSceneY());
        double factor = e.getDeltaY() > 0 ? ZoomSteps.up(zoom.get()) : ZoomSteps.down(zoom.get());
        if (p == null) {
            zoomAround(factor, vpW() / 2, vpH() / 2);
        } else {
            /*
             * The viewport starts inside the scroll pane's border and padding: without them taken off, the point
             * under the pointer drifts by that much at each step.
             */
            Insets in = scroll.getInsets();
            zoomAround(factor, Math.clamp(p.getX() - in.getLeft(), 0, vpW()),
                    Math.clamp(p.getY() - in.getTop(), 0, vpH()));
        }
        e.consume();
    }

    /**
     * Keys of the view: copy, select all, zoom, paging and scrolling.
     *
     * @param e the key
     */
    private void onKeyPressed(KeyEvent e) {
        if (frames.isEmpty()) {
            return;
        }
        KeyCode code = e.getCode();
        boolean ctrl = e.isShortcutDown();
        boolean handled = true;
        if (ctrl && code == KeyCode.C) {
            copySelection();
        } else if (ctrl && code == KeyCode.A) {
            selectAll();
        } else if (ctrl && (code == KeyCode.PLUS || code == KeyCode.EQUALS || code == KeyCode.ADD)) {
            zoomIn();
        } else if (ctrl && (code == KeyCode.MINUS || code == KeyCode.SUBTRACT)) {
            zoomOut();
        } else if (ctrl && (code == KeyCode.DIGIT0 || code == KeyCode.NUMPAD0)) {
            actualSize();
        } else if (code == KeyCode.ESCAPE && hasSelection.get()) {
            clearSelection();
        } else if (code == KeyCode.PAGE_DOWN) {
            if (!turnPage(true)) {
                setOffY(offY() + vpH() * 0.9);
            }
        } else if (code == KeyCode.PAGE_UP) {
            if (!turnPage(false)) {
                setOffY(offY() - vpH() * 0.9);
            }
        } else if (code == KeyCode.HOME) {
            firstPage();
        } else if (code == KeyCode.END) {
            lastPage();
        } else if (code == KeyCode.DOWN) {
            if (!turnPage(true)) {
                setOffY(offY() + ARROW_STEP);
            }
        } else if (code == KeyCode.UP) {
            if (!turnPage(false)) {
                setOffY(offY() - ARROW_STEP);
            }
        } else if (code == KeyCode.RIGHT) {
            if (totalW > vpW()) {
                setOffX(offX() + ARROW_STEP);
            } else {
                nextPage();
            }
        } else if (code == KeyCode.LEFT) {
            if (totalW > vpW()) {
                setOffX(offX() - ARROW_STEP);
            } else {
                previousPage();
            }
        } else if (code == KeyCode.SPACE) {
            /*
             * Held: a temporary hand tool; released without a drag: a page down (up with Shift).
             */
            if (!spaceHeld) {
                spaceHeld = true;
                spaceUsed = false;
                pagesPane.setCursor(Cursor.OPEN_HAND);
            }
        } else {
            handled = false;
        }
        if (handled) {
            e.consume();
        }
    }

    /**
     * Ends the temporary hand tool of the space bar.
     *
     * @param e the key
     */
    private void onKeyReleased(KeyEvent e) {
        if (e.getCode() != KeyCode.SPACE || !spaceHeld) {
            return;
        }
        spaceHeld = false;
        if (!spaceUsed && !panning && !turnPage(!e.isShiftDown())) {
            setOffY(offY() + (e.isShiftDown() ? -1 : 1) * vpH() * 0.9);
        }
        pagesPane.setCursor(tool.get() == Tool.HAND ? Cursor.OPEN_HAND : Cursor.DEFAULT);
        e.consume();
    }

    /**
     * Shows or hides the panel on the left.
     *
     * @param panel the panel to show
     */
    private void showSidePanel(SidePanel panel) {
        if (panel == SidePanel.THUMBNAILS) {
            if (thumbnails == null) {
                /*
                 * The last real scale, as the pages use: off the screen the thumbnails are not made again at 1x.
                 */
                thumbnails = new ThumbnailPanel(workers, this::scrollToPage, this::outputScale);
                thumbnails.reset(frames.isEmpty() ? null : source, frames.size());
                thumbnails.setCurrent(currentPage.get());
                thumbnails.setLabels(thumbnailLabels);
                thumbnails.sizeProperty().bindBidirectional(thumbnailSize);
            }
            setLeft(thumbnails);
        } else if (panel == SidePanel.OUTLINE) {
            if (outline == null) {
                outline = new OutlinePanel(workers, this::scrollToPage);
                outline.setEmptyText(labels.outlineEmpty());
                outline.reset(frames.isEmpty() ? null : source);
            }
            setLeft(outline);
        } else {
            setLeft(panel == null ? null : otherPanels.get(panel));
        }
    }

    /**
     * Panels the owner supplies for the other kinds (layers, attachments).
     */
    private final Map<SidePanel, Node> otherPanels = new HashMap<>();

    /**
     * Supplies the panel shown for a kind the view does not make itself.
     *
     * @param kind  the kind of panel
     * @param panel its node, null for none
     */
    public void setSidePanelContent(SidePanel kind, Node panel) {
        if (panel == null) {
            otherPanels.remove(kind);
        } else {
            otherPanels.put(kind, panel);
        }
        if (sidePanel.get() == kind) {
            showSidePanel(kind);
        }
    }

    /**
     * Prints the document: the native print dialog of the system, then every chosen page rendered at printer
     * resolution (at most 300 dpi) and fitted to the printable area, turned to landscape for wide pages. The pages
     * are rendered and sent on a background thread; {@link #printingProperty()} is true meanwhile.
     *
     * @param owner   the window the dialog belongs to
     * @param jobName the name of the job in the printer queue
     */
    public void print(Window owner, String jobName) {
        print(owner, jobName, List.of());
    }

    /**
     * Prints through the system's dialog, which starts with the given pages chosen.
     *
     * @param owner   the window the dialog belongs to
     * @param jobName the name of the job in the printer queue
     * @param pages   zero-based pages the dialog starts with; empty for every page
     */
    public void print(Window owner, String jobName, List<Integer> pages) {
        /*
         * A document that forbids printing is honoured, as a PDF reader does.
         */
        if (source == null || frames.isEmpty() || printing.get() || !source.allowsPrint()) {
            return;
        }
        printing.set(true);
        try {
            PdfPrinting.print(source, frames.size(), owner, jobName, pages, this::printed);
        } catch (RuntimeException e) {
            /*
             * A printer driver or the layout failing before the print started: printing must not stay on for good.
             */
            printed(false);
        }
    }

    /**
     * Prints with choices made in an application's own print dialog (no native dialog). The {@link #printingProperty}
     * and {@link #setOnPrinted} work as for {@link #print(Window, String)}.
     *
     * @param settings the choices: printer, pages, copies, layout
     * @param jobName  the name of the job in the printer queue
     */
    public void print(PrintLayout.Settings settings, String jobName) {
        if (source == null || frames.isEmpty() || printing.get() || !source.allowsPrint()) {
            return;
        }
        printing.set(true);
        try {
            /*
             * Measured: the sheets are laid out here, on the FX thread, from every page's size.
             */
            PdfPrinting.print(measuredSource(), settings, jobName, this::printed);
        } catch (RuntimeException e) {
            /*
             * A printer driver or the layout failing before the print started: printing must not stay on for good.
             */
            printed(false);
        }
    }

    /**
     * Ends a print: the view prints again, and the owner is told how it went.
     *
     * @param completed true when the job reached the printer
     */
    private void printed(boolean completed) {
        printing.set(false);
        if (onPrinted != null) {
            onPrinted.accept(completed);
        }
    }

    /**
     * Keeps a value within bounds.
     */
    private static double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    /**
     * A position between two characters of a page, ordered by page and then by position.
     *
     * @param page  zero-based page
     * @param caret caret within the page (may exceed the character count to mean "the end")
     */
    private record Caret(int page, int caret) implements Comparable<Caret> {

        /**
         * Orders by page, then by caret (a caret past the end equals the end of its page).
         */
        @Override
        public int compareTo(Caret o) {
            return page != o.page ? Integer.compare(page, o.page) : Integer.compare(caret, o.caret);
        }
    }

    /**
     * A point of the document kept in place while zooming.
     *
     * @param page the page
     * @param px   x on the page in points
     * @param py   y on the page in points
     * @param vx   x in the viewport
     * @param vy   y in the viewport
     */
    private record Anchor(int page, double px, double py, double vx, double vy) {
    }

    /**
     * A point under the pointer.
     *
     * @param page the page
     * @param px   x on the page in points
     * @param py   y on the page in points
     */
    private record Hit(int page, double px, double py) {
    }

    /**
     * What a search looked for, kept to search a page again once it changed in place.
     *
     * @param query     the text to find
     * @param matchCase true to tell upper and lower case apart
     * @param wholeWord true to find whole words only
     */
    private record SearchQuery(String query, boolean matchCase, boolean wholeWord) {
    }

    /**
     * A search hit.
     *
     * @param page  the page
     * @param start first character
     * @param end   one past the last character
     */
    private record Match(int page, int start, int end) {
    }

    /**
     * The pane of the pages. Its size and the places of the frames come from the layout the view works out, so the
     * view knows where everything goes before a layout pass ran (needed to keep a point in place while zooming).
     */
    private final class PagesPane extends Pane {

        /**
         * Styles the pane.
         */
        PagesPane() {
            getStyleClass().add("jux-pdf-pages");
        }

        /**
         * The pages with their gaps.
         */
        @Override
        protected double computePrefWidth(double height) {
            return totalW;
        }

        /**
         * The pages with their gaps.
         */
        @Override
        protected double computePrefHeight(double width) {
            return totalH;
        }

        /**
         * Places every frame at its precomputed spot, centered horizontally.
         */
        @Override
        protected void layoutChildren() {
            double w = getWidth();
            double angle = viewRotation.get() * 90;
            for (int i = 0; i < frames.size(); i++) {
                /*
                 * The frame keeps the page's own size and turns about its middle, which is the middle of its place:
                 * what it holds (the picture, highlights, the application's layer) turns with it.
                 */
                double x = frameX(i, w) + (slotW[i] - widths[i]) / 2;
                double y = tops[i] + (slotH[i] - heights[i]) / 2;
                PageFrame f = frames.get(i);
                f.resizeRelocate(x, y, widths[i], heights[i]);
                f.setRotate(angle);
            }
        }
    }

    /**
     * Gives access to a node for tests and the app's focus handling: the node that takes the keyboard.
     *
     * @return the scroll pane of the pages
     */
    public Node keyTarget() {
        return scroll;
    }
}
