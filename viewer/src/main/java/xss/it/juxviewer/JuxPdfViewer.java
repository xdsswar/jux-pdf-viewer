/*
 * JuxPdfViewer.java - module: viewer - author: XDSSWAR
 * A PDF viewer control for JavaFX, built on jux-pdf.
 *
 * Copyright (c) XTREME SOFTWARE SOLUTIONS. All rights reserved.
 * This file is the property of XTREME SOFTWARE SOLUTIONS.
 */
package xss.it.juxviewer;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;

import javafx.application.ColorScheme;
import javafx.application.Platform;
import javafx.beans.Observable;
import javafx.beans.InvalidationListener;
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
import javafx.beans.property.SimpleIntegerProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.css.CssMetaData;
import javafx.css.PseudoClass;
import javafx.css.SimpleStyleableBooleanProperty;
import javafx.css.SimpleStyleableDoubleProperty;
import javafx.css.SimpleStyleableObjectProperty;
import javafx.css.Styleable;
import javafx.css.StyleableBooleanProperty;
import javafx.css.StyleableDoubleProperty;
import javafx.css.StyleableObjectProperty;
import javafx.css.StyleableProperty;
import javafx.css.converter.BooleanConverter;
import javafx.css.converter.PaintConverter;
import javafx.css.converter.SizeConverter;
import javafx.scene.control.Control;
import javafx.scene.control.Skin;
import javafx.scene.paint.Paint;

import com.xss.it.juxviewer.pdf.JuxPageSource;
import com.xss.it.juxviewer.pdf.PdfDates;
import com.xss.it.juxviewer.pdf.PdfFiles;
import com.xss.it.juxviewer.pdf.Workers;
import com.xss.it.juxviewer.skin.JuxPdfViewerSkin;
import com.xss.it.juxviewer.ui.I18n;
import com.xss.it.juxviewer.ui.PageRanges;
import com.xss.it.juxviewer.view.PdfView;
import com.xss.it.juxviewer.view.ThumbnailLabels;
import xss.it.juxviewer.ViewerException.Reason;
import xss.it.pdf.PdfDocument;
import xss.it.pdf.document.PdfPermissions;

/**
 * A PDF viewer: a toolbar, a rail of side panels (thumbnails, bookmarks, layers, attachments), the pages, a search
 * bar, and its own dialogs for passwords, properties and printing.
 * <pre>{@code
 * JuxPdfViewer viewer = new JuxPdfViewer();
 * root.setCenter(viewer);
 * viewer.open(Path.of("report.pdf")).thenAccept(info -> viewer.goToPage(2));
 * }</pre>
 * <p>
 * It only ever reads a document. Pages can be shown one after the other or one at a time, alone, two-up or two-up
 * after a cover, turned, zoomed, searched; text can be selected and copied when the file allows it.
 * <p>
 * Everything here is used on the FX thread, and every future it answers completes there. Pages are rendered on
 * daemon worker threads shared by every viewer of the program.
 * <p>
 * <b>Styling.</b> The style class is {@code jux-pdf-viewer}, and the control has the pseudo-class {@code :dark}
 * while it shows dark colours. Besides the usual rules, these properties can be set from CSS:
 * <table>
 *   <caption>CSS properties</caption>
 *   <tr><th>Property</th><th>Values</th><th>Default</th></tr>
 *   <tr><td>-jux-toolbar-visible</td><td>boolean</td><td>true</td></tr>
 *   <tr><td>-jux-rail-visible</td><td>boolean</td><td>true</td></tr>
 *   <tr><td>-jux-open-button-visible</td><td>boolean</td><td>true</td></tr>
 *   <tr><td>-jux-print-button-visible</td><td>boolean</td><td>true</td></tr>
 *   <tr><td>-jux-sidebar-width</td><td>size</td><td>220</td></tr>
 *   <tr><td>-jux-thumbnail-scale</td><td>number, 0.6 to 1.8</td><td>1</td></tr>
 *   <tr><td>-jux-accent-color</td><td>paint</td><td>the theme's</td></tr>
 *   <tr><td>-jux-canvas-color</td><td>paint</td><td>the theme's</td></tr>
 *   <tr><td>-jux-selection-color</td><td>paint</td><td>the theme's</td></tr>
 *   <tr><td>-jux-match-color</td><td>paint</td><td>the theme's</td></tr>
 *   <tr><td>-jux-current-match-color</td><td>paint</td><td>the theme's</td></tr>
 * </table>
 */
public final class JuxPdfViewer extends Control {

    private static final PseudoClass DARK = PseudoClass.getPseudoClass("dark");
    private static final String STYLESHEET = Objects.requireNonNull(
            JuxPdfViewerSkin.class.getResource("juxviewer.css")).toExternalForm();

    /**
     * Follows the system's light or dark setting while the theme says so.
     */
    private final InvalidationListener systemScheme = o -> applyTheme();
    private final PdfView view = new PdfView(Workers.pages());
    private final I18n i18n = new I18n();
    private final ReadOnlyObjectWrapper<JuxPageSource> source = new ReadOnlyObjectWrapper<>(this, "source");
    /**
     * Raised by every open and close, so a slow open finishing late does not replace a newer document.
     */
    private int openToken;

    /**
     * An empty viewer.
     */
    public JuxPdfViewer() {
        getStyleClass().add("jux-pdf-viewer");
        setFocusTraversable(false);

        currentPage.bind(view.currentPageProperty());
        pageCount.bind(view.pageCountProperty());
        zoom.bind(view.zoomProperty());
        zoomMode.bind(view.zoomModeProperty());
        hasSelection.bind(view.hasSelectionProperty());
        matchCount.bind(view.matchCountProperty());
        currentMatch.bind(view.currentMatchProperty());
        searching.bind(view.searchingProperty());
        printing.bind(view.printingProperty());
        loading.bind(view.loadingProperty());
        tool.bindBidirectional(view.toolProperty());
        sidePanel.bindBidirectional(view.sidePanelProperty());
        pageMode.bindBidirectional(view.pageModeProperty());
        spread.bindBidirectional(view.spreadProperty());
        viewRotation.bindBidirectional(view.viewRotationProperty());
        thumbnailScale.bindBidirectional(view.thumbnailSizeProperty());

        view.setOnOpenUri(uri -> {
            Consumer<String> handler = getOnOpenLink();
            if (handler != null) {
                handler.accept(uri);
            }
        });
        view.setOnSearchRequest(this::search);
        showAnnotations.addListener((o, was, now) -> {
            JuxPageSource shown = source.get();
            if (shown != null) {
                shown.setShowAnnotations(now);
                view.refreshPages(PageRanges.all(getPageCount()));
            }
        });

        locale.addListener((o, was, now) -> applyLocale());
        applyLocale();
        theme.addListener(o -> applyTheme());
        /*
         * The platform's preferences live as long as the program: followed only while the viewer is in a scene,
         * so a viewer its host drops is not kept alive (with its document) by them.
         */
        sceneProperty().subscribe(scene -> {
            Platform.getPreferences().colorSchemeProperty().removeListener(systemScheme);
            if (scene != null) {
                Platform.getPreferences().colorSchemeProperty().addListener(systemScheme);
                applyTheme();
            }
        });
        applyTheme();
    }

    /**
     * A viewer that opens a file at once.
     *
     * @param file the file
     */
    public JuxPdfViewer(Path file) {
        this();
        open(file);
    }

    @Override
    protected Skin<?> createDefaultSkin() {
        return new JuxPdfViewerSkin(this, view, i18n, source.getReadOnlyProperty());
    }

    @Override
    public String getUserAgentStylesheet() {
        return STYLESHEET;
    }

    /**
     * Opens a file, asking for its password when it needs one.
     *
     * @param file the file
     * @return completes with the document's details once it shows; fails with a {@link ViewerException}, or is
     *         cancelled when no password was given or another document was opened meanwhile
     */
    public CompletableFuture<DocumentInfo> open(Path file) {
        return open(file, null);
    }

    /**
     * Opens a file with a password.
     *
     * @param file     the file
     * @param password the password; null or empty to try without one (and ask if it is needed)
     * @return as {@link #open(Path)}
     */
    public CompletableFuture<DocumentInfo> open(Path file, String password) {
        Objects.requireNonNull(file, "file");
        Path name = file.getFileName();
        return start(file, name == null ? file.toString() : name.toString(), null, password);
    }

    /**
     * Opens a document held in memory.
     *
     * @param bytes the document
     * @param name  what to call it (in the title, the print queue, the password card)
     * @return as {@link #open(Path)}
     */
    public CompletableFuture<DocumentInfo> open(byte[] bytes, String name) {
        Objects.requireNonNull(bytes, "bytes");
        return start(null, name == null ? "" : name, bytes, null);
    }

    /**
     * Closes the document shown, if any. The viewer is empty afterwards.
     */
    public void close() {
        openToken++;
        if (getSkin() instanceof JuxPdfViewerSkin skin) {
            skin.closeCards();
        }
        show(null, null);
    }

    private CompletableFuture<DocumentInfo> start(Path path, String name, byte[] bytes, String password) {
        CompletableFuture<DocumentInfo> result = new CompletableFuture<>();
        int token = ++openToken;
        if (getSkin() instanceof JuxPdfViewerSkin skin) {
            skin.closeCards();
        }
        view.clearSearch();
        view.loadingProperty().set(true);
        try {
            Workers.files().execute(() -> {
                try {
                    byte[] data = bytes != null ? bytes : PdfFiles.read(path);
                    attempt(token, path, name, data, password, false, result);
                } catch (ViewerException e) {
                    Platform.runLater(() -> failed(token, e, result));
                } catch (RuntimeException | Error e) {
                    ViewerException wrapped = new ViewerException(Reason.READ_FAILED, path, e.getMessage(), e);
                    Platform.runLater(() -> failed(token, wrapped, result));
                }
            });
        } catch (RejectedExecutionException e) {
            view.loadingProperty().set(false);
            result.cancel(false);
        }
        return result;
    }

    /**
     * Tries to open the bytes with a password, on a file worker; asks for another password when it does not fit.
     */
    private void attempt(int token, Path path, String name, byte[] data, String password, boolean retry,
                         CompletableFuture<DocumentInfo> result) {
        JuxPageSource opened = null;
        PdfDocument document = null;
        DocumentInfo info;
        try {
            document = PdfFiles.load(data, password, path);
            opened = new JuxPageSource(document, name);
            info = describe(document, name, path, data.length);
        } catch (ViewerException e) {
            Platform.runLater(() -> {
                if (token != openToken) {
                    result.cancel(false);
                } else if (e.reason() == Reason.PASSWORD_REQUIRED || e.reason() == Reason.WRONG_PASSWORD) {
                    askPassword(token, path, name, data, retry || e.reason() == Reason.WRONG_PASSWORD, result);
                } else {
                    failed(token, e, result);
                }
            });
            return;
        } catch (RuntimeException | Error e) {
            /*
             * An error too (out of memory on a huge file, a stack overflow on a deeply nested one): otherwise the
             * viewer would stay "loading" and the open would never finish. A document read before it fails is let go.
             */
            closeQuietly(opened, document);
            ViewerException wrapped = new ViewerException(Reason.READ_FAILED, path, e.getMessage(), e);
            Platform.runLater(() -> failed(token, wrapped, result));
            return;
        }
        JuxPageSource ready = opened;
        Platform.runLater(() -> {
            if (token != openToken) {
                Workers.files().execute(ready::close);
                result.cancel(false);
                return;
            }
            ready.setShowAnnotations(isShowAnnotations());
            show(ready, info);
            result.complete(info);
        });
    }

    private void askPassword(int token, Path path, String name, byte[] data, boolean wrong,
                             CompletableFuture<DocumentInfo> result) {
        PasswordHandler handler = getPasswordHandler();
        CompletableFuture<String> answer;
        if (handler != null) {
            answer = handler.ask(name, wrong);
        } else if (getSkin() instanceof JuxPdfViewerSkin skin) {
            answer = skin.askPassword(name, wrong);
        } else {
            answer = CompletableFuture.completedFuture(null);
        }
        answer.whenComplete((password, error) -> Platform.runLater(() -> {
            if (token != openToken || error != null || password == null) {
                if (token == openToken) {
                    view.loadingProperty().set(false);
                }
                result.cancel(false);
                return;
            }
            Workers.files().execute(() -> attempt(token, path, name, data, password, true, result));
        }));
    }

    private static void closeQuietly(JuxPageSource opened, PdfDocument document) {
        try {
            if (opened != null) {
                opened.close();
            } else if (document != null) {
                document.close();
            }
        } catch (RuntimeException ignored) {
            /*
             * Already failing: the first error is the one reported.
             */
        }
    }

    private void failed(int token, ViewerException e, CompletableFuture<DocumentInfo> result) {
        if (token != openToken) {
            /*
             * Another document was opened meanwhile: this open is cancelled, as promised, not an error.
             */
            result.cancel(false);
            return;
        }
        view.loadingProperty().set(false);
        Consumer<ViewerException> handler = getOnError();
        if (handler != null) {
            handler.accept(e);
        } else if (getSkin() instanceof JuxPdfViewerSkin skin) {
            skin.showError(e);
        }
        result.completeExceptionally(e);
    }

    /**
     * Puts a document in the view (null to empty it) and closes the old one on a worker.
     */
    private void show(JuxPageSource next, DocumentInfo info) {
        JuxPageSource old = source.get();
        view.setSource(next);
        source.set(next);
        documentInfo.set(info);
        if (next == null) {
            view.loadingProperty().set(false);
        }
        if (old != null) {
            closeAfterPrinting(old);
        }
    }

    /**
     * Closes a document no longer shown, once a print that still renders its pages has ended.
     */
    private void closeAfterPrinting(JuxPageSource old) {
        if (!view.printingProperty().get()) {
            Workers.files().execute(old::close);
            return;
        }
        view.printingProperty().addListener(new InvalidationListener() {
            @Override
            public void invalidated(Observable o) {
                if (!view.printingProperty().get()) {
                    view.printingProperty().removeListener(this);
                    Workers.files().execute(old::close);
                }
            }
        });
    }

    private static DocumentInfo describe(PdfDocument document, String name, Path path, long size) {
        int pages = document.pageCount();
        double w = 0;
        double h = 0;
        if (pages > 0) {
            w = document.page(0).widthPoints();
            h = document.page(0).heightPoints();
        }
        PdfPermissions rights = document.permissions();
        return new DocumentInfo(name, path, size, pages, w, h, text(document.version()), text(document.title()),
                text(document.author()), text(document.subject()), text(document.keywords()),
                text(document.creator()), text(document.producer()), PdfDates.parse(document.creationDate()),
                PdfDates.parse(document.modificationDate()), document.encrypted(), rights.print(),
                rights.copyContent());
    }

    private static String text(String value) {
        return value == null ? "" : value.strip();
    }

    /**
     * Shows a page.
     *
     * @param page zero-based page; kept within the document
     */
    public void goToPage(int page) {
        if (getPageCount() > 0) {
            view.scrollToPage(Math.clamp(page, 0, getPageCount() - 1));
        } else if (source.get() != null) {
            /*
             * Right after an open the pages are still being measured: the view keeps the page until they are.
             */
            view.scrollToPage(Math.max(0, page));
        }
    }

    /**
     * Shows the next page.
     */
    public void nextPage() {
        view.nextPage();
    }

    /**
     * Shows the previous page.
     */
    public void previousPage() {
        view.previousPage();
    }

    /**
     * Shows the first page.
     */
    public void firstPage() {
        view.firstPage();
    }

    /**
     * Shows the last page.
     */
    public void lastPage() {
        view.lastPage();
    }

    /**
     * Zooms to a factor.
     *
     * @param factor 1 for 100 %
     */
    public void setZoom(double factor) {
        view.setZoom(factor);
    }

    /**
     * Zooms in one step.
     */
    public void zoomIn() {
        view.zoomIn();
    }

    /**
     * Zooms out one step.
     */
    public void zoomOut() {
        view.zoomOut();
    }

    /**
     * Zooms to 100 %.
     */
    public void actualSize() {
        view.actualSize();
    }

    /**
     * Fits the widest page to the width of the view.
     */
    public void fitWidth() {
        view.fitWidth();
    }

    /**
     * Fits the largest page in the view.
     */
    public void fitPage() {
        view.fitPage();
    }

    /**
     * Turns the view a quarter clockwise; the file is not changed.
     */
    public void rotateClockwise() {
        view.rotateViewClockwise();
    }

    /**
     * Turns the view a quarter counter-clockwise; the file is not changed.
     */
    public void rotateCounterClockwise() {
        view.rotateViewCounterClockwise();
    }

    /**
     * Searches the document. Hits stream in page by page; the first one is shown as soon as it is found.
     *
     * @param query     the text to find; blank clears the search
     * @param matchCase true to tell upper and lower case apart
     * @param wholeWord true to find whole words only
     */
    public void search(String query, boolean matchCase, boolean wholeWord) {
        if (query == null || query.isBlank()) {
            view.clearSearch();
        } else {
            view.search(query, matchCase, wholeWord);
        }
    }

    /**
     * Searches the document, ignoring case, and shows the search bar with the query.
     *
     * @param query the text to find
     */
    public void search(String query) {
        if (getSkin() instanceof JuxPdfViewerSkin skin) {
            skin.showSearch(query);
        } else {
            search(query, false, false);
        }
    }

    /**
     * Shows the next search hit.
     */
    public void nextMatch() {
        view.nextMatch();
    }

    /**
     * Shows the previous search hit.
     */
    public void previousMatch() {
        view.previousMatch();
    }

    /**
     * Clears the search hits and closes the search bar.
     */
    public void clearSearch() {
        if (getSkin() instanceof JuxPdfViewerSkin skin) {
            skin.closeSearch();
        } else {
            view.clearSearch();
        }
    }

    /**
     * The selected text.
     *
     * @return the text, empty when nothing is selected
     */
    public String getSelectedText() {
        return view.selectedText();
    }

    /**
     * Copies the selected text, when the file allows copying.
     */
    public void copySelection() {
        view.copySelection();
    }

    /**
     * Selects all the text of the document.
     */
    public void selectAll() {
        view.selectAll();
    }

    /**
     * Lets the selection go.
     */
    public void clearSelection() {
        view.clearSelection();
    }

    /**
     * Opens the print dialog, when the file allows printing.
     */
    public void print() {
        if (getSkin() instanceof JuxPdfViewerSkin skin) {
            skin.print();
        } else if (getScene() != null) {
            DocumentInfo info = getDocumentInfo();
            view.print(getScene().getWindow(), info == null ? "" : info.name());
        }
    }

    /**
     * Shows the document's properties.
     */
    public void showProperties() {
        if (getSkin() instanceof JuxPdfViewerSkin skin && getDocumentInfo() != null) {
            skin.showProperties(getDocumentInfo());
        }
    }

    /**
     * Shows the viewer's settings: theme, language, accent colour and annotations. The same card opens from the
     * toolbar's menu.
     */
    public void showSettings() {
        if (getSkin() instanceof JuxPdfViewerSkin skin) {
            skin.showSettings();
        }
    }

    private final ReadOnlyObjectWrapper<DocumentInfo> documentInfo = new ReadOnlyObjectWrapper<>(this,
            "documentInfo");

    /**
     * The document shown, null while empty.
     *
     * @return the property
     */
    public ReadOnlyObjectProperty<DocumentInfo> documentInfoProperty() {
        return documentInfo.getReadOnlyProperty();
    }

    /**
     * @return the document shown, null while empty
     */
    public DocumentInfo getDocumentInfo() {
        return documentInfo.get();
    }

    private final ReadOnlyIntegerWrapper currentPage = new ReadOnlyIntegerWrapper(this, "currentPage");

    /**
     * The page in the upper middle of the view, zero-based.
     *
     * @return the property
     */
    public ReadOnlyIntegerProperty currentPageProperty() {
        return currentPage.getReadOnlyProperty();
    }

    /**
     * @return the current page, zero-based
     */
    public int getCurrentPage() {
        return currentPage.get();
    }

    private final ReadOnlyIntegerWrapper pageCount = new ReadOnlyIntegerWrapper(this, "pageCount");

    /**
     * The number of pages, 0 while empty or opening.
     *
     * @return the property
     */
    public ReadOnlyIntegerProperty pageCountProperty() {
        return pageCount.getReadOnlyProperty();
    }

    /**
     * @return the number of pages
     */
    public int getPageCount() {
        return pageCount.get();
    }

    private final ReadOnlyDoubleWrapper zoom = new ReadOnlyDoubleWrapper(this, "zoom", 1);

    /**
     * The zoom in effect, 1 for 100 % (96 pixels per inch).
     *
     * @return the property
     */
    public ReadOnlyDoubleProperty zoomProperty() {
        return zoom.getReadOnlyProperty();
    }

    /**
     * @return the zoom in effect
     */
    public double getZoom() {
        return zoom.get();
    }

    private final ReadOnlyObjectWrapper<ZoomMode> zoomMode = new ReadOnlyObjectWrapper<>(this, "zoomMode");

    /**
     * How the zoom is decided now; change it with {@link #fitWidth()}, {@link #fitPage()} or {@link #setZoom}.
     *
     * @return the property
     */
    public ReadOnlyObjectProperty<ZoomMode> zoomModeProperty() {
        return zoomMode.getReadOnlyProperty();
    }

    /**
     * @return how the zoom is decided
     */
    public ZoomMode getZoomMode() {
        return zoomMode.get();
    }

    private final ReadOnlyBooleanWrapper loading = new ReadOnlyBooleanWrapper(this, "loading");

    /**
     * True while a document is being opened.
     *
     * @return the property
     */
    public ReadOnlyBooleanProperty loadingProperty() {
        return loading.getReadOnlyProperty();
    }

    /**
     * @return true while a document is being opened
     */
    public boolean isLoading() {
        return loading.get();
    }

    private final ReadOnlyBooleanWrapper hasSelection = new ReadOnlyBooleanWrapper(this, "hasSelection");

    /**
     * True while text is selected.
     *
     * @return the property
     */
    public ReadOnlyBooleanProperty hasSelectionProperty() {
        return hasSelection.getReadOnlyProperty();
    }

    private final ReadOnlyIntegerWrapper matchCount = new ReadOnlyIntegerWrapper(this, "matchCount");

    /**
     * The number of search hits found so far.
     *
     * @return the property
     */
    public ReadOnlyIntegerProperty matchCountProperty() {
        return matchCount.getReadOnlyProperty();
    }

    private final ReadOnlyIntegerWrapper currentMatch = new ReadOnlyIntegerWrapper(this, "currentMatch", -1);

    /**
     * The search hit shown, zero-based, -1 when none.
     *
     * @return the property
     */
    public ReadOnlyIntegerProperty currentMatchProperty() {
        return currentMatch.getReadOnlyProperty();
    }

    private final ReadOnlyBooleanWrapper searching = new ReadOnlyBooleanWrapper(this, "searching");

    /**
     * True while a search runs.
     *
     * @return the property
     */
    public ReadOnlyBooleanProperty searchingProperty() {
        return searching.getReadOnlyProperty();
    }

    private final ReadOnlyBooleanWrapper printing = new ReadOnlyBooleanWrapper(this, "printing");

    /**
     * True while pages are being sent to the printer.
     *
     * @return the property
     */
    public ReadOnlyBooleanProperty printingProperty() {
        return printing.getReadOnlyProperty();
    }

    private final ObjectProperty<Tool> tool = new SimpleObjectProperty<>(this, "tool", Tool.SELECT);

    /**
     * What the primary mouse button does on the pages.
     *
     * @return the property
     */
    public ObjectProperty<Tool> toolProperty() {
        return tool;
    }

    public Tool getTool() {
        return tool.get();
    }

    public void setTool(Tool value) {
        tool.set(value);
    }

    private final ObjectProperty<SidePanel> sidePanel = new SimpleObjectProperty<>(this, "sidePanel",
            SidePanel.NONE);

    /**
     * The panel shown beside the pages.
     *
     * @return the property
     */
    public ObjectProperty<SidePanel> sidePanelProperty() {
        return sidePanel;
    }

    public SidePanel getSidePanel() {
        return sidePanel.get();
    }

    public void setSidePanel(SidePanel value) {
        sidePanel.set(value);
    }

    private final ObjectProperty<PageMode> pageMode = new SimpleObjectProperty<>(this, "pageMode",
            PageMode.CONTINUOUS);

    /**
     * Pages one after the other, or one page (one spread) at a time.
     *
     * @return the property
     */
    public ObjectProperty<PageMode> pageModeProperty() {
        return pageMode;
    }

    public PageMode getPageMode() {
        return pageMode.get();
    }

    public void setPageMode(PageMode value) {
        pageMode.set(value);
    }

    private final ObjectProperty<Spread> spread = new SimpleObjectProperty<>(this, "spread", Spread.NONE);

    /**
     * How many pages sit side by side.
     *
     * @return the property
     */
    public ObjectProperty<Spread> spreadProperty() {
        return spread;
    }

    public Spread getSpread() {
        return spread.get();
    }

    public void setSpread(Spread value) {
        spread.set(value);
    }

    private final IntegerProperty viewRotation = new SimpleIntegerProperty(this, "viewRotation");

    /**
     * Quarter turns clockwise the pages are shown with, 0 to 3. The file is never changed.
     *
     * @return the property
     */
    public IntegerProperty viewRotationProperty() {
        return viewRotation;
    }

    public int getViewRotation() {
        return viewRotation.get();
    }

    public void setViewRotation(int value) {
        viewRotation.set(value);
    }

    private final BooleanProperty showAnnotations = new SimpleBooleanProperty(this, "showAnnotations", true);

    /**
     * Whether the document's annotations (comments, highlights, stamps) are drawn.
     *
     * @return the property
     */
    public BooleanProperty showAnnotationsProperty() {
        return showAnnotations;
    }

    public boolean isShowAnnotations() {
        return showAnnotations.get();
    }

    public void setShowAnnotations(boolean value) {
        showAnnotations.set(value);
    }

    private final ObjectProperty<ViewerTheme> theme = new SimpleObjectProperty<>(this, "theme", ViewerTheme.SYSTEM);

    /**
     * Light, dark, or as the system is set.
     *
     * @return the property
     */
    public ObjectProperty<ViewerTheme> themeProperty() {
        return theme;
    }

    public ViewerTheme getTheme() {
        return theme.get();
    }

    public void setTheme(ViewerTheme value) {
        theme.set(value);
    }

    private final ObjectProperty<Locale> locale = new SimpleObjectProperty<>(this, "locale", Locale.getDefault());

    /**
     * The language of the viewer's texts. English and Spanish are built in; any other language shows English.
     *
     * @return the property
     */
    public ObjectProperty<Locale> localeProperty() {
        return locale;
    }

    public Locale getLocale() {
        return locale.get();
    }

    public void setLocale(Locale value) {
        locale.set(value);
    }

    private final ObjectProperty<PasswordHandler> passwordHandler = new SimpleObjectProperty<>(this,
            "passwordHandler");

    /**
     * Asks for the passwords of protected files; null for the viewer's own card.
     *
     * @return the property
     */
    public ObjectProperty<PasswordHandler> passwordHandlerProperty() {
        return passwordHandler;
    }

    public PasswordHandler getPasswordHandler() {
        return passwordHandler.get();
    }

    public void setPasswordHandler(PasswordHandler value) {
        passwordHandler.set(value);
    }

    private final ObjectProperty<Consumer<String>> onOpenLink = new SimpleObjectProperty<>(this, "onOpenLink");

    /**
     * Told when a link to outside the document is clicked (a web address, a mail address). Without one such links
     * do nothing; a JavaFX application usually hands them to {@code HostServices.showDocument}.
     *
     * @return the property
     */
    public ObjectProperty<Consumer<String>> onOpenLinkProperty() {
        return onOpenLink;
    }

    public Consumer<String> getOnOpenLink() {
        return onOpenLink.get();
    }

    public void setOnOpenLink(Consumer<String> value) {
        onOpenLink.set(value);
    }

    private final ObjectProperty<Consumer<ViewerException>> onError = new SimpleObjectProperty<>(this, "onError");

    /**
     * Told when a document can't be opened; null for the viewer's own message.
     *
     * @return the property
     */
    public ObjectProperty<Consumer<ViewerException>> onErrorProperty() {
        return onError;
    }

    public Consumer<ViewerException> getOnError() {
        return onError.get();
    }

    public void setOnError(Consumer<ViewerException> value) {
        onError.set(value);
    }

    private final StyleableBooleanProperty toolbarVisible = new SimpleStyleableBooleanProperty(
            StyleableProperties.TOOLBAR_VISIBLE, this, "toolbarVisible", true);

    /**
     * Whether the toolbar shows. CSS: {@code -jux-toolbar-visible}.
     *
     * @return the property
     */
    public BooleanProperty toolbarVisibleProperty() {
        return toolbarVisible;
    }

    public boolean isToolbarVisible() {
        return toolbarVisible.get();
    }

    public void setToolbarVisible(boolean value) {
        toolbarVisible.set(value);
    }

    private final StyleableBooleanProperty railVisible = new SimpleStyleableBooleanProperty(
            StyleableProperties.RAIL_VISIBLE, this, "railVisible", true);

    /**
     * Whether the rail of side panels shows. CSS: {@code -jux-rail-visible}.
     *
     * @return the property
     */
    public BooleanProperty railVisibleProperty() {
        return railVisible;
    }

    public boolean isRailVisible() {
        return railVisible.get();
    }

    public void setRailVisible(boolean value) {
        railVisible.set(value);
    }

    private final StyleableBooleanProperty openButtonVisible = new SimpleStyleableBooleanProperty(
            StyleableProperties.OPEN_BUTTON_VISIBLE, this, "openButtonVisible", true);

    /**
     * Whether the toolbar offers to open a file. CSS: {@code -jux-open-button-visible}.
     *
     * @return the property
     */
    public BooleanProperty openButtonVisibleProperty() {
        return openButtonVisible;
    }

    public boolean isOpenButtonVisible() {
        return openButtonVisible.get();
    }

    public void setOpenButtonVisible(boolean value) {
        openButtonVisible.set(value);
    }

    private final StyleableBooleanProperty printButtonVisible = new SimpleStyleableBooleanProperty(
            StyleableProperties.PRINT_BUTTON_VISIBLE, this, "printButtonVisible", true);

    /**
     * Whether the toolbar offers to print. CSS: {@code -jux-print-button-visible}.
     *
     * @return the property
     */
    public BooleanProperty printButtonVisibleProperty() {
        return printButtonVisible;
    }

    public boolean isPrintButtonVisible() {
        return printButtonVisible.get();
    }

    public void setPrintButtonVisible(boolean value) {
        printButtonVisible.set(value);
    }

    private final StyleableDoubleProperty sidebarWidth = new SimpleStyleableDoubleProperty(
            StyleableProperties.SIDEBAR_WIDTH, this, "sidebarWidth", 220.0);

    /**
     * Width of the side panel, in pixels. CSS: {@code -jux-sidebar-width}.
     *
     * @return the property
     */
    public DoubleProperty sidebarWidthProperty() {
        return sidebarWidth;
    }

    public double getSidebarWidth() {
        return sidebarWidth.get();
    }

    public void setSidebarWidth(double value) {
        sidebarWidth.set(value);
    }

    private final StyleableDoubleProperty thumbnailScale = new SimpleStyleableDoubleProperty(
            StyleableProperties.THUMBNAIL_SCALE, this, "thumbnailScale", 1.0);

    /**
     * Size of the thumbnails as a share of the usual one, 0.6 to 1.8. CSS: {@code -jux-thumbnail-scale}.
     *
     * @return the property
     */
    public DoubleProperty thumbnailScaleProperty() {
        return thumbnailScale;
    }

    public double getThumbnailScale() {
        return thumbnailScale.get();
    }

    public void setThumbnailScale(double value) {
        thumbnailScale.set(value);
    }

    private final StyleableObjectProperty<Paint> accentColor = new SimpleStyleableObjectProperty<>(
            StyleableProperties.ACCENT_COLOR, this, "accentColor");

    /**
     * The accent of buttons, selections and the current thumbnail; null for the theme's. CSS:
     * {@code -jux-accent-color}.
     *
     * @return the property
     */
    public ObjectProperty<Paint> accentColorProperty() {
        return accentColor;
    }

    public Paint getAccentColor() {
        return accentColor.get();
    }

    public void setAccentColor(Paint value) {
        accentColor.set(value);
    }

    private final StyleableObjectProperty<Paint> canvasColor = new SimpleStyleableObjectProperty<>(
            StyleableProperties.CANVAS_COLOR, this, "canvasColor");

    /**
     * The background behind the pages; null for the theme's. CSS: {@code -jux-canvas-color}.
     *
     * @return the property
     */
    public ObjectProperty<Paint> canvasColorProperty() {
        return canvasColor;
    }

    public Paint getCanvasColor() {
        return canvasColor.get();
    }

    public void setCanvasColor(Paint value) {
        canvasColor.set(value);
    }

    private final StyleableObjectProperty<Paint> selectionColor = new SimpleStyleableObjectProperty<>(
            StyleableProperties.SELECTION_COLOR, this, "selectionColor");

    /**
     * The fill over selected text; null for the theme's. CSS: {@code -jux-selection-color}.
     *
     * @return the property
     */
    public ObjectProperty<Paint> selectionColorProperty() {
        return selectionColor;
    }

    public Paint getSelectionColor() {
        return selectionColor.get();
    }

    public void setSelectionColor(Paint value) {
        selectionColor.set(value);
    }

    private final StyleableObjectProperty<Paint> matchColor = new SimpleStyleableObjectProperty<>(
            StyleableProperties.MATCH_COLOR, this, "matchColor");

    /**
     * The fill over search hits; null for the theme's. CSS: {@code -jux-match-color}.
     *
     * @return the property
     */
    public ObjectProperty<Paint> matchColorProperty() {
        return matchColor;
    }

    public Paint getMatchColor() {
        return matchColor.get();
    }

    public void setMatchColor(Paint value) {
        matchColor.set(value);
    }

    private final StyleableObjectProperty<Paint> currentMatchColor = new SimpleStyleableObjectProperty<>(
            StyleableProperties.CURRENT_MATCH_COLOR, this, "currentMatchColor");

    /**
     * The fill over the search hit shown; null for the theme's. CSS: {@code -jux-current-match-color}.
     *
     * @return the property
     */
    public ObjectProperty<Paint> currentMatchColorProperty() {
        return currentMatchColor;
    }

    public Paint getCurrentMatchColor() {
        return currentMatchColor.get();
    }

    public void setCurrentMatchColor(Paint value) {
        currentMatchColor.set(value);
    }

    /**
     * The CSS properties of this class and of {@link Control}.
     *
     * @return the list
     */
    public static List<CssMetaData<? extends Styleable, ?>> getClassCssMetaData() {
        return StyleableProperties.STYLEABLES;
    }

    @Override
    protected List<CssMetaData<? extends Styleable, ?>> getControlCssMetaData() {
        return getClassCssMetaData();
    }

    private void applyLocale() {
        i18n.setLocale(getLocale());
        view.setLabels(new PdfView.Labels(i18n.get("view.copy"), i18n.get("view.selectAll"),
                i18n.get("view.searchFor"), i18n.get("view.outlineEmpty"), i18n.get("view.loading"),
                i18n.get("view.pageTooltip")));
        view.setThumbnailLabels(new ThumbnailLabels(i18n.get("thumbs.size")));
    }

    private void applyTheme() {
        boolean dark = switch (getTheme() == null ? ViewerTheme.SYSTEM : getTheme()) {
            case LIGHT -> false;
            case DARK -> true;
            case SYSTEM -> Platform.getPreferences().getColorScheme() == ColorScheme.DARK;
        };
        pseudoClassStateChanged(DARK, dark);
    }

    /**
     * The CSS metadata, made once for the class as the JavaFX controls do.
     */
    private static final class StyleableProperties {

        static final CssMetaData<JuxPdfViewer, Boolean> TOOLBAR_VISIBLE = flag("-jux-toolbar-visible",
                v -> v.toolbarVisible);
        static final CssMetaData<JuxPdfViewer, Boolean> RAIL_VISIBLE = flag("-jux-rail-visible",
                v -> v.railVisible);
        static final CssMetaData<JuxPdfViewer, Boolean> OPEN_BUTTON_VISIBLE = flag("-jux-open-button-visible",
                v -> v.openButtonVisible);
        static final CssMetaData<JuxPdfViewer, Boolean> PRINT_BUTTON_VISIBLE = flag("-jux-print-button-visible",
                v -> v.printButtonVisible);

        static final CssMetaData<JuxPdfViewer, Number> SIDEBAR_WIDTH = new CssMetaData<>("-jux-sidebar-width",
                SizeConverter.getInstance(), 220.0) {
            @Override
            public boolean isSettable(JuxPdfViewer viewer) {
                return !viewer.sidebarWidth.isBound();
            }

            @Override
            public StyleableProperty<Number> getStyleableProperty(JuxPdfViewer viewer) {
                return viewer.sidebarWidth;
            }
        };

        static final CssMetaData<JuxPdfViewer, Number> THUMBNAIL_SCALE = new CssMetaData<>("-jux-thumbnail-scale",
                SizeConverter.getInstance(), 1.0) {
            @Override
            public boolean isSettable(JuxPdfViewer viewer) {
                return !viewer.thumbnailScale.isBound();
            }

            @Override
            public StyleableProperty<Number> getStyleableProperty(JuxPdfViewer viewer) {
                return viewer.thumbnailScale;
            }
        };

        static final CssMetaData<JuxPdfViewer, Paint> ACCENT_COLOR = paint("-jux-accent-color", v -> v.accentColor);
        static final CssMetaData<JuxPdfViewer, Paint> CANVAS_COLOR = paint("-jux-canvas-color", v -> v.canvasColor);
        static final CssMetaData<JuxPdfViewer, Paint> SELECTION_COLOR = paint("-jux-selection-color",
                v -> v.selectionColor);
        static final CssMetaData<JuxPdfViewer, Paint> MATCH_COLOR = paint("-jux-match-color", v -> v.matchColor);
        static final CssMetaData<JuxPdfViewer, Paint> CURRENT_MATCH_COLOR = paint("-jux-current-match-color",
                v -> v.currentMatchColor);

        static final List<CssMetaData<? extends Styleable, ?>> STYLEABLES;

        static {
            List<CssMetaData<? extends Styleable, ?>> all = new ArrayList<>(Control.getClassCssMetaData());
            Collections.addAll(all, TOOLBAR_VISIBLE, RAIL_VISIBLE, OPEN_BUTTON_VISIBLE, PRINT_BUTTON_VISIBLE,
                    SIDEBAR_WIDTH, THUMBNAIL_SCALE, ACCENT_COLOR, CANVAS_COLOR, SELECTION_COLOR, MATCH_COLOR,
                    CURRENT_MATCH_COLOR);
            STYLEABLES = Collections.unmodifiableList(all);
        }

        private interface Field<T> {
            StyleableProperty<T> of(JuxPdfViewer viewer);
        }

        private static CssMetaData<JuxPdfViewer, Boolean> flag(String name, Field<Boolean> field) {
            return new CssMetaData<>(name, BooleanConverter.getInstance(), true) {
                @Override
                public boolean isSettable(JuxPdfViewer viewer) {
                    return !((BooleanProperty) field.of(viewer)).isBound();
                }

                @Override
                public StyleableProperty<Boolean> getStyleableProperty(JuxPdfViewer viewer) {
                    return field.of(viewer);
                }
            };
        }

        private static CssMetaData<JuxPdfViewer, Paint> paint(String name, Field<Paint> field) {
            return new CssMetaData<>(name, PaintConverter.getInstance()) {
                @Override
                public boolean isSettable(JuxPdfViewer viewer) {
                    return !((ObjectProperty<?>) field.of(viewer)).isBound();
                }

                @Override
                public StyleableProperty<Paint> getStyleableProperty(JuxPdfViewer viewer) {
                    return field.of(viewer);
                }
            };
        }
    }
}
