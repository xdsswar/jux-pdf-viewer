/*
 * ThumbnailPanel.java - module: viewer - author: XDSSWAR
 * The strip of page thumbnails beside the PdfView.
 *
 * Copyright (c) XTREME SOFTWARE SOLUTIONS. All rights reserved.
 * This file is the property of XTREME SOFTWARE SOLUTIONS.
 */
package com.xss.it.juxviewer.view;

import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.IntConsumer;
import java.util.function.Supplier;

import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.beans.InvalidationListener;
import javafx.beans.Observable;
import javafx.beans.property.DoubleProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.collections.FXCollections;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.Slider;
import javafx.scene.control.Tooltip;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;
import com.xss.it.juxviewer.ui.Icon;
import com.xss.it.juxviewer.list.NfxCell;
import com.xss.it.juxviewer.list.NfxListView;
import com.xss.it.juxviewer.list.SelectionModel;

/**
 * A virtualized list of small page pictures (an {@link NfxListView}): only the visible cells render, pictures are
 * rendered on the workers and kept in a bounded cache, the current page is highlighted and a click jumps to a page.
 * <p>
 * The workers are shared with the pages of the viewer, so thumbnails never flood them: the pages wanted wait in a
 * short newest-first queue on the FX thread and only one thumbnail renders at a time. A page that no cell shows
 * any more by its turn is skipped, so flinging the list of a thousand pages renders only where it stops.
 * <p>
 * <b>Size.</b> A slider over the list makes the pictures smaller or larger ({@link #sizeProperty()}, 0.6 to 1.8 of
 * the usual size); the panel grows with them, and the pictures are drawn again at the new size.
 * <p>
 * A click on a thumbnail goes to its page.
 */
final class ThumbnailPanel extends StackPane {

    /**
     * Width of the picture box in layout pixels.
     */
    private static final double BOX_W = 116;
    /**
     * Height of the picture box in layout pixels.
     */
    private static final double BOX_H = 150;
    /**
     * The smallest size of the pictures, as a share of the usual one.
     */
    static final double MIN_SIZE = 0.6;
    /**
     * The largest size of the pictures, as a share of the usual one.
     */
    static final double MAX_SIZE = 1.8;
    /**
     * The texts of the panel, English until the application sets its own.
     */
    private ThumbnailLabels labels = ThumbnailLabels.ENGLISH;
    /**
     * The size of the pictures, as a share of the usual one.
     */
    private final DoubleProperty size = new SimpleDoubleProperty(this, "size", 1);
    /**
     * The slider of the pictures' size.
     */
    private final Slider sizeSlider = new Slider(MIN_SIZE, MAX_SIZE, 1);
    /**
     * Increases with every new size, so pictures made at an older size are not kept.
     */
    private int sizeToken;
    /**
     * Pictures kept in memory; a long document only keeps the ones seen last.
     */
    private static final int CACHE = 160;
    /**
     * Pages waiting for a picture; older wishes beyond this are dropped (a cell still showing one asks again).
     */
    private static final int QUEUE = 48;

    /**
     * Renders the pictures.
     */
    private final Executor workers;
    /**
     * Told when the user picks a page.
     */
    private final IntConsumer onPick;
    /**
     * The output scale of the screen.
     */
    private final Supplier<Number> outputScale;
    /**
     * The list of page numbers.
     */
    private final NfxListView<Integer> list = new NfxListView<>();
    /**
     * LRU of page to picture.
     */
    private final Map<Integer, Image> cache = new LinkedHashMap<>(32, 0.75f, true);
    /**
     * Pages waiting in {@link #queue} or being rendered, so a page is asked for once.
     */
    private final Set<Integer> pending = new HashSet<>();
    /**
     * Pages waiting for their picture, the newest wish first; FX thread only.
     */
    private final Deque<Integer> queue = new ArrayDeque<>();
    /**
     * Starts the queue again a moment after the workers refused a render (they were full).
     */
    private final PauseTransition retry = new PauseTransition(Duration.millis(400));
    /**
     * Times in a row the reveal found the list not laid out yet.
     */
    private int revealTries;
    /**
     * True from a new document until the current page is first shown: the list lays out its new pages only in the
     * next pulse, and until then it measures a scroll against the rows of the old document.
     */
    private boolean revealAfterReset;
    /**
     * True while a scroll to the current page waits for the end of the next layout.
     */
    private boolean revealPosted;
    /**
     * Pages whose picture failed, so the sweep for missing pictures does not try them over and over.
     */
    private final Set<Integer> failed = new HashSet<>();
    /**
     * How many times each page's look changed (a form filled in), so a picture rendered before the change is not
     * cached as the page's: it would hide the filled field until the cache let it go.
     */
    private final Map<Integer, Integer> versions = new HashMap<>();
    /**
     * True while a thumbnail renders on the workers; at most one does at a time.
     */
    private boolean running;
    /**
     * True while a {@link #pump()} is posted to the FX thread, so a burst of cell updates posts it once.
     */
    private boolean pumpPosted;
    /**
     * The output scale the cached pictures were made for.
     */
    private double cacheScale = 1;
    /**
     * The cells that exist (weakly: the list drops cells it no longer needs), so a picture reaches its cell.
     */
    private final Set<ThumbCell> cells = Collections.newSetFromMap(new WeakHashMap<>());
    /**
     * The document, null while empty.
     */
    private PageSource source;
    /**
     * Increases with every document, so pictures of an older one are dropped; read by the workers.
     */
    private volatile int token;

    /**
     * Makes the panel.
     *
     * @param workers     renders the pictures
     * @param onPick      told when the user picks a page
     * @param outputScale the output scale of the screen
     */
    ThumbnailPanel(Executor workers, IntConsumer onPick, Supplier<Number> outputScale) {
        this.workers = workers;
        this.onPick = onPick;
        this.outputScale = outputScale;
        retry.setOnFinished(e -> pump());
        getStyleClass().add("jux-pdf-side");
        list.getStyleClass().addAll("jux-flat-list", "jux-pdf-thumbs");
        list.setCellHeight(BOX_H + 44);
        list.setSelectionMode(SelectionModel.Mode.SINGLE);
        list.setCellFactory(ThumbCell::new);
        list.setMaxCellsPerRow(12);

        /*
         * The size: smaller and larger at either end of a slider.
         */
        Icon smaller = new Icon("minus");
        Icon larger = new Icon("plus");
        smaller.getStyleClass().add("jux-pdf-thumbs-size-icon");
        larger.getStyleClass().add("jux-pdf-thumbs-size-icon");
        smaller.setOnMouseClicked(e -> size.set(Math.max(MIN_SIZE, size.get() - 0.2)));
        larger.setOnMouseClicked(e -> size.set(Math.min(MAX_SIZE, size.get() + 0.2)));
        sizeSlider.getStyleClass().add("jux-pdf-thumbs-size");
        sizeSlider.setFocusTraversable(false);
        sizeSlider.valueProperty().bindBidirectional(size);
        HBox.setHgrow(sizeSlider, Priority.ALWAYS);
        HBox sizeRow = new HBox(6, smaller, sizeSlider, larger);
        sizeRow.setAlignment(Pos.CENTER);

        sizeSlider.setId("thumbs-size");
        sizeSlider.skinProperty().addListener(o -> fillTrack());
        sizeSlider.valueProperty().addListener(o -> fillTrack());
        VBox head = new VBox(sizeRow);
        head.getStyleClass().add("jux-pdf-thumbs-head");

        VBox.setVgrow(list, Priority.ALWAYS);
        getChildren().add(new VBox(head, list));
        applyLabels();

        size.addListener((o, was, now) -> resize());
        resize();
        /*
         * Shown again (another panel was open meanwhile): the current page may have changed while it was away.
         */
        sceneProperty().addListener((o, was, now) -> {
            if (now != null) {
                revealAfterLayout();
            }
        });
    }

    /**
     * The size of the pictures, as a share of the usual one (0.6 to 1.8).
     *
     * @return the property
     */
    DoubleProperty sizeProperty() {
        return size;
    }

    /**
     * Sets the panel's texts.
     *
     * @param labels the texts, null for English
     */
    void setLabels(ThumbnailLabels labels) {
        this.labels = labels == null ? ThumbnailLabels.ENGLISH : labels;
        applyLabels();
    }

    /**
     * Puts the texts in place.
     */
    private void applyLabels() {
        Tooltip tip = new Tooltip(labels.size());
        tip.getStyleClass().add("jux-tooltip");
        Tooltip.install(sizeSlider, tip);
    }

    /**
     * Paints the slider's track in the accent up to the knob: a slider has no filled part of its own.
     */
    private void fillTrack() {
        if (sizeSlider.lookup(".track") instanceof Region track) {
            double at = (sizeSlider.getValue() - MIN_SIZE) / (MAX_SIZE - MIN_SIZE) * 100;
            track.setStyle(String.format(Locale.ROOT, "-fx-background-color: linear-gradient(to right, "
                    + "-jux-accent %.1f%%, -jux-border-strong %.1f%%);", at, at));
        }
    }

    /**
     * The narrowest panel that shows one column of pictures at a size.
     *
     * @param size the size of the pictures, as a share of the usual one
     * @return the width in layout pixels
     */
    static double widthFor(double size) {
        return Math.round(BOX_W * size + 80);
    }

    /**
     * Follows a new size: the rows' height, the width a column takes, and pictures drawn again at the new size.
     */
    private void resize() {
        double s = size.get();
        list.setCellHeight(Math.round(BOX_H * s + 44));
        /*
         * A wider panel lays the pages out in as many columns as fit.
         */
        list.setMinCellWidthBreakPoint(Math.round(BOX_W * s + 28));
        cache.clear();
        pending.clear();
        queue.clear();
        failed.clear();
        /*
         * Answers of renders made at the old size are dropped (see render).
         */
        sizeToken++;
        for (ThumbCell cell : cells) {
            if (cell.getItem() != null) {
                cell.setPicture(picture(cell.getItem()));
            }
        }
    }

    /**
     * Shows the pages of a document, or nothing.
     *
     * @param src the document, null for none
     * @param n   number of pages
     */
    void reset(PageSource src, int n) {
        token++;
        source = src;
        cache.clear();
        pending.clear();
        queue.clear();
        failed.clear();
        /*
         * A new document starts its count over (the token already drops answers about the old one).
         */
        versions.clear();
        list.getSelectionModel().clearSelection();
        Integer[] pages = new Integer[src == null ? 0 : n];
        for (int i = 0; i < pages.length; i++) {
            pages[i] = i;
        }
        list.setItems(FXCollections.observableArrayList(pages));
        revealAfterReset = true;
    }

    /**
     * Highlights the current page and keeps it in view.
     *
     * @param page the current page
     */
    void setCurrent(int page) {
        if (page < 0 || page >= list.getItems().size()) {
            return;
        }
        List<Integer> selected = list.getSelectionModel().getSelectedItems();
        if (selected.size() == 1 && selected.getFirst() == page && !revealAfterReset) {
            return;
        }
        revealAfterReset = false;
        list.getSelectionModel().select(page);
        /*
         * Scrolled to only after the next layout: before it, the list may still measure the old document's rows
         * or have no viewport at all (the panel just opened), and the page would end up out of view. Off the
         * screen, the panel reveals it when it is shown again (see the constructor).
         */
        revealAfterLayout();
    }

    /**
     * Brings the selected page into view once the next layout is done.
     */
    private void revealAfterLayout() {
        Scene scene = getScene();
        if (scene == null || revealPosted) {
            /*
             * Not on the screen: the first size of the list brings it into view (see setCurrent).
             */
            return;
        }
        revealPosted = true;
        Runnable[] once = new Runnable[1];
        once[0] = () -> {
            if (!revealPosted) {
                return;
            }
            revealPosted = false;
            /*
             * Taken off after this pulse, not while the scene walks its listeners.
             */
            Platform.runLater(() -> scene.removePostLayoutPulseListener(once[0]));
            List<Integer> now = list.getSelectionModel().getSelectedItems();
            if (now.size() == 1 && list.getHeight() > 0) {
                revealTries = 0;
                list.ensureVisible(now.getFirst());
            } else if (now.size() == 1 && revealTries++ < 3) {
                /*
                 * Not laid out in this pulse yet: tried again a few pulses later, not for ever (a hidden panel
                 * never gets a size).
                 */
                Platform.runLater(this::revealAfterLayout);
            }
        };
        scene.addPostLayoutPulseListener(once[0]);
        /*
         * A pulse comes anyway after new items, but not necessarily at once.
         */
        Platform.requestNextPulse();
    }

    /**
     * Tells whether a render failed because the workers refused it (a full queue), not because of the page.
     *
     * @param error the failure, or null
     * @return true for a refused task
     */
    private static boolean refused(Throwable error) {
        Throwable cause = error instanceof CompletionException && error.getCause() != null ? error.getCause() : error;
        return cause instanceof RejectedExecutionException;
    }

    /**
     * Forgets the pictures of pages whose look changed (a form filled in): they are drawn again, the old picture
     * staying on its cell until the new one is ready.
     *
     * @param pages zero-based pages
     */
    void invalidate(Iterable<Integer> pages) {
        for (Integer page : pages) {
            cache.remove(page);
            failed.remove(page);
            versions.merge(page, 1, Integer::sum);
        }
        /*
         * With the queue empty, the pump looks the cells over for pages without a picture: these ones now.
         */
        schedulePump();
    }

    /**
     * Gives a cell its picture: from the cache, or asked for and rendered when its turn comes.
     *
     * @param page the page
     * @return the picture when it is ready now, otherwise null
     */
    private Image picture(int page) {
        double renderScale = scale();
        if (renderScale != cacheScale) {
            /*
             * The window moved to a screen with another scale: the pictures made for the old one would show at
             * the wrong size (a cell sizes its picture by the scale in use now), so they are made again.
             */
            cache.clear();
            pending.clear();
            queue.clear();
            failed.clear();
            cacheScale = renderScale;
        }
        Image known = cache.get(page);
        if (known != null || source == null) {
            return known;
        }
        if (pending.contains(page)) {
            /*
             * Asked again (scrolled back to it): it moves to the front, unless it is rendering already.
             */
            if (queue.remove(page)) {
                queue.addFirst(page);
            }
        } else {
            pending.add(page);
            queue.addFirst(page);
            while (queue.size() > QUEUE) {
                pending.remove(queue.removeLast());
            }
        }
        schedulePump();
        return null;
    }

    /**
     * Runs {@link #pump()} after the current pulse. A cell asks for its picture before the list puts it on itself,
     * so judging "shown" right away would drop the very page it asked for.
     */
    private void schedulePump() {
        if (!pumpPosted) {
            pumpPosted = true;
            Platform.runLater(() -> {
                pumpPosted = false;
                pump();
            });
        }
    }

    /**
     * Starts the next thumbnail render when none is running: the newest wish whose page a cell still shows. When
     * the queue runs dry, the cells are looked over once for pictures still missing (a wish dropped from a full
     * queue, or one made before the scale changed), so no shown cell is left blank.
     */
    private void pump() {
        if (running || source == null) {
            return;
        }
        boolean swept = false;
        Integer next = null;
        while (next == null) {
            Integer candidate = queue.pollFirst();
            if (candidate == null) {
                if (swept || !sweep()) {
                    return;
                }
                swept = true;
                continue;
            }
            if (cache.containsKey(candidate)) {
                /*
                 * Already drawn by an earlier wish for the same page.
                 */
                pending.remove(candidate);
            } else if (shown(candidate)) {
                next = candidate;
            } else {
                /*
                 * Scrolled away before its turn: no render; a cell that shows it again asks again.
                 */
                pending.remove(candidate);
            }
        }
        render(next);
    }

    /**
     * Queues the pages that cells on the list show but have no picture for yet.
     *
     * @return true when something was queued
     */
    private boolean sweep() {
        boolean any = false;
        for (ThumbCell cell : cells) {
            Integer page = cell.getItem();
            if (page != null && cell.getParent() != null && !cache.containsKey(page) && !failed.contains(page)
                    && pending.add(page)) {
                queue.addLast(page);
                any = true;
            }
        }
        return any;
    }

    /**
     * Tells whether a cell on the list shows a page now. The list takes the cells it recycles off itself, so the
     * old page of a recycled cell does not count.
     *
     * @param page the page
     * @return true when a cell on the list shows it
     */
    private boolean shown(int page) {
        for (ThumbCell cell : cells) {
            if (cell.getParent() != null && Objects.equals(cell.getItem(), page)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Renders one thumbnail on the workers and hands it to the cells showing its page, then starts the next one.
     *
     * @param page the page
     */
    private void render(int page) {
        running = true;
        int myToken = token;
        double renderScale = cacheScale;
        int myVersion = versions.getOrDefault(page, 0);
        int mySize = sizeToken;
        /*
         * A new document while this waited in the pool means nobody wants it: the worker skips it.
         */
        PageThumbnail.render(source, page, BOX_W * size.get(), BOX_H * size.get(), renderScale, workers,
                        () -> myToken == token)
                .whenComplete((img, error) -> Platform.runLater(() -> {
                    running = false;
                    if (mySize != sizeToken) {
                        /*
                         * Made at an older size: dropped. Its page's mark is left alone: the cells asked again at
                         * the new size, so the mark is that newer wish's, and taking it would queue the page twice.
                         */
                    } else if (myToken == token && renderScale == cacheScale) {
                        pending.remove(page);
                        if (refused(error)) {
                            /*
                             * The workers were full (or the program is ending): not a broken page. Left out of the
                             * cache and of the broken ones, and asked again after a pause: at once, the full queue
                             * would refuse it again and again, spinning the FX thread.
                             */
                            retry.playFromStart();
                            return;
                        } else if (img == null) {
                            /*
                             * A broken page (or a closed document): left blank rather than tried forever.
                             */
                            failed.add(page);
                        } else if (myVersion != versions.getOrDefault(page, 0)) {
                            /*
                             * Drawn before the page changed: shown for now, never cached, so the sweep for pages
                             * without a picture asks for it again.
                             */
                            for (ThumbCell cell : cells) {
                                if (Objects.equals(cell.getItem(), page)) {
                                    cell.setPicture(img);
                                }
                            }
                        } else {
                            cache.put(page, img);
                            while (cache.size() > CACHE) {
                                cache.remove(cache.keySet().iterator().next());
                            }
                            for (ThumbCell cell : cells) {
                                if (Objects.equals(cell.getItem(), page)) {
                                    cell.setPicture(img);
                                }
                            }
                        }
                    }
                    /*
                     * Also after a stale answer: the wishes of the new document or scale may be waiting.
                     */
                    pump();
                }));
    }

    /**
     * Follows a change of screen density: the cells shown ask for their pictures again, made for the new scale.
     * Without this, only cells that scrolled in later would.
     */
    void rescale() {
        if (scale() == cacheScale) {
            return;
        }
        for (ThumbCell cell : cells) {
            if (cell.getItem() != null) {
                cell.setPicture(picture(cell.getItem()));
            }
        }
    }

    /**
     * The output scale of the screen, at least 1.
     */
    private double scale() {
        Number s = outputScale.get();
        return s == null ? 1 : Math.max(1, s.doubleValue());
    }

    /**
     * One page in the list: its picture on a sheet of paper and its number.
     */
    private final class ThumbCell extends NfxCell<Integer> {

        /**
         * The picture.
         */
        private final ImageView view = new ImageView();
        /**
         * The sheet behind the picture.
         */
        private final StackPane sheet = new StackPane(view);
        /**
         * The page number.
         */
        private final Label number = new Label();
        /**
         * Picture above number.
         */
        private final VBox box = new VBox(6, sheet, number);

        /**
         * Builds the cell.
         *
         * @param owner the list
         */
        ThumbCell(NfxListView<Integer> owner) {
            super(owner);
            getStyleClass().add("jux-pdf-thumb-cell");
            sheet.getStyleClass().add("jux-pdf-thumb");
            sheet.setMaxSize(StackPane.USE_PREF_SIZE, StackPane.USE_PREF_SIZE);
            number.getStyleClass().add("jux-pdf-thumb-number");
            view.setPreserveRatio(true);
            view.setSmooth(true);
            box.setAlignment(Pos.CENTER);
            setGraphics(box);
            addEventHandler(MouseEvent.MOUSE_CLICKED, e -> {
                Integer page = getItem();
                if (e.getButton() == MouseButton.PRIMARY && page != null && e.isStillSincePress()) {
                    onPick.accept(page);
                }
            });
            cells.add(this);
        }

        /**
         * Shows a page.
         *
         * @param item the page
         */
        @Override
        public void update(Integer item) {
            super.update(item);
            if (item == null) {
                view.setImage(null);
                number.setText("");
                return;
            }
            String label = source == null ? null : source.pageLabel(item);
            number.setText(label != null && !label.isBlank() ? label : String.valueOf(item + 1));
            setPicture(picture(item));
        }

        /**
         * Puts a picture on the sheet, or an empty sheet of the size of a letter page while it renders.
         *
         * @param img the picture, null while it renders
         */
        void setPicture(Image img) {
            view.setImage(img);
            if (img == null) {
                sheet.setPrefSize(BOX_H * size.get() * 0.77, BOX_H * size.get());
                return;
            }
            double dev = scale();
            double w = img.getWidth() / dev;
            double h = img.getHeight() / dev;
            view.setFitWidth(w);
            view.setFitHeight(h);
            sheet.setPrefSize(w, h);
        }
    }
}
