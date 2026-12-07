/*
 * OutlinePanel.java - module: viewer - author: XDSSWAR
 * The bookmarks of a document beside the PdfView, as a flat list with indentation.
 *
 * Copyright (c) XTREME SOFTWARE SOLUTIONS. All rights reserved.
 * This file is the property of XTREME SOFTWARE SOLUTIONS.
 */
package com.xss.it.juxviewer.view;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.IntConsumer;

import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import com.xss.it.juxviewer.ui.Icon;
import com.xss.it.juxviewer.list.NfxCell;
import com.xss.it.juxviewer.list.NfxListView;
import com.xss.it.juxviewer.list.SelectionModel;

/**
 * The bookmark tree flattened into an {@link NfxListView}: each visible bookmark is one row, indented by its depth,
 * with a chevron that opens or closes its children. The outline is read on a worker when a document comes in; a
 * click on a row jumps to its page. A document without bookmarks shows a short note instead.
 */
final class OutlinePanel extends StackPane {

    /**
     * Indentation per level in layout pixels.
     */
    private static final double INDENT = 14;
    /**
     * Height of a row in layout pixels.
     */
    private static final double ROW_HEIGHT = 30;
    /**
     * A first level with more children than this starts closed, so a huge outline does not flood the list.
     */
    private static final int OPEN_LIMIT = 30;

    /**
     * Reads the outline.
     */
    private final Executor workers;
    /**
     * Told when the user picks a bookmark.
     */
    private final IntConsumer onPick;
    /**
     * The visible rows.
     */
    private final NfxListView<Row> list = new NfxListView<>();
    /**
     * Shown when there are no bookmarks.
     */
    private final Label empty = new Label();
    /**
     * The bookmarks that are open, by identity (two bookmarks may be equal records).
     */
    private final Set<OutlineItem> open = Collections.newSetFromMap(new IdentityHashMap<>());
    /**
     * The top-level bookmarks of the document.
     */
    private List<OutlineItem> roots = List.of();
    /**
     * Increases with every document, so the outline of an older one is dropped.
     */
    private int token;

    /**
     * Makes the panel.
     *
     * @param workers reads the outline
     * @param onPick  told with the page of a picked bookmark
     */
    OutlinePanel(Executor workers, IntConsumer onPick) {
        this.workers = workers;
        this.onPick = onPick;
        getStyleClass().add("jux-pdf-side");
        list.getStyleClass().addAll("jux-flat-list", "jux-pdf-outline");
        list.setCellHeight(ROW_HEIGHT);
        list.setSelectionMode(SelectionModel.Mode.SINGLE);
        list.setCellFactory(OutlineCell::new);
        empty.getStyleClass().add("jux-pdf-outline-empty");
        empty.setWrapText(true);
        empty.setVisible(false);
        getChildren().addAll(list, empty);
    }

    /**
     * Sets the note shown when there are no bookmarks.
     *
     * @param text the note
     */
    void setEmptyText(String text) {
        empty.setText(text);
    }

    /**
     * Shows the bookmarks of a document, or nothing.
     *
     * @param src the document, null for none
     */
    void reset(PageSource src) {
        int myToken = ++token;
        roots = List.of();
        open.clear();
        list.getSelectionModel().clearSelection();
        list.setItems(FXCollections.observableArrayList());
        empty.setVisible(false);
        if (src == null) {
            return;
        }
        try {
            load(src, myToken);
        } catch (RejectedExecutionException refused) {
            /*
             * The workers are full: the panel says the document has no bookmarks, and the view that asked for them
             * goes on laying out its pages instead of failing halfway.
             */
            empty.setVisible(true);
        }
    }

    /**
     * Reads the bookmarks of a document on a worker and shows them, unless another document came meanwhile.
     *
     * @param src     the document
     * @param myToken the document token when asked
     * @throws RejectedExecutionException when the workers refuse the task
     */
    private void load(PageSource src, int myToken) {
        workers.execute(() -> {
            List<OutlineItem> items;
            try {
                items = src.outline();
            } catch (RuntimeException | Error failed) {
                items = List.of();
            }
            List<OutlineItem> found = items == null ? List.of() : List.copyOf(items);
            Platform.runLater(() -> {
                if (myToken != token) {
                    return;
                }
                roots = found;
                /*
                 * The first level starts open unless it is very long.
                 */
                for (OutlineItem item : found) {
                    if (!item.children().isEmpty() && item.children().size() <= OPEN_LIMIT) {
                        open.add(item);
                    }
                }
                rebuild();
                empty.setVisible(found.isEmpty());
            });
        });
    }

    /**
     * Opens or closes the children of a bookmark.
     *
     * @param item the bookmark
     */
    private void toggle(OutlineItem item) {
        if (!open.remove(item)) {
            open.add(item);
        }
        /*
         * The list keeps its scroll as a share of its height, which the new rows change: the bookmark at the top
         * is put back at the top, so the row just clicked stays where it was.
         */
        List<Row> before = list.getItems();
        int first = list.firstVisibleIndex();
        OutlineItem top = first < before.size() ? before.get(first).item : null;
        rebuild();
        if (top != null && first > 0) {
            List<Row> after = list.getItems();
            for (int i = 0; i < after.size(); i++) {
                if (after.get(i).item == top) {
                    list.applyCss();
                    list.layout();
                    list.scrollTo(i);
                    break;
                }
            }
        }
    }

    /**
     * Lists the rows that are visible now: every bookmark whose parents are all open.
     */
    private void rebuild() {
        /*
         * The bookmark highlighted stays highlighted: new rows replace the old ones, and a new item list clears the
         * selection, so its row is found again by its bookmark.
         */
        List<Row> was = list.getSelectionModel().getSelectedItems();
        OutlineItem chosen = was.isEmpty() ? null : was.getFirst().item;
        List<Row> rows = new ArrayList<>();
        for (OutlineItem item : roots) {
            collect(item, 0, rows);
        }
        list.setItems(FXCollections.observableArrayList(rows));
        if (chosen != null) {
            rows.stream().filter(r -> r.item == chosen).findFirst().ifPresent(r -> list.getSelectionModel().select(r));
        }
    }

    /**
     * Adds a bookmark and, when it is open, its children.
     *
     * @param item  the bookmark
     * @param depth its depth
     * @param rows  where the rows go
     */
    private void collect(OutlineItem item, int depth, List<Row> rows) {
        rows.add(new Row(item, depth));
        if (open.contains(item)) {
            for (OutlineItem child : item.children()) {
                collect(child, depth + 1, rows);
            }
        }
    }

    /**
     * One visible bookmark. A class and not a record: two equal bookmarks must still be two rows for the selection.
     */
    private static final class Row {

        /**
         * The bookmark.
         */
        final OutlineItem item;
        /**
         * Its depth, 0 for the first level.
         */
        final int depth;

        /**
         * Makes a row.
         *
         * @param item  the bookmark
         * @param depth its depth
         */
        Row(OutlineItem item, int depth) {
            this.item = item;
            this.depth = depth;
        }
    }

    /**
     * One row: indentation, the chevron (or an empty slot), the title.
     */
    private final class OutlineCell extends NfxCell<Row> {

        /**
         * Keeps the indentation.
         */
        private final Region indent = new Region();
        /**
         * Opens or closes the children.
         */
        private final Button chevron = new Button();
        /**
         * The icon of the chevron.
         */
        private final Icon chevronIcon = new Icon("chevron-right");
        /**
         * The title.
         */
        private final Label title = new Label();
        /**
         * The row.
         */
        private final HBox box = new HBox(2, indent, chevron, title);

        /**
         * Builds the cell.
         *
         * @param owner the list
         */
        OutlineCell(NfxListView<Row> owner) {
            super(owner);
            getStyleClass().add("jux-pdf-outline-cell");
            chevron.getStyleClass().add("jux-pdf-outline-chevron");
            chevron.setGraphic(chevronIcon);
            chevron.setFocusTraversable(false);
            chevron.setOnAction(e -> {
                Row row = getItem();
                if (row != null) {
                    toggle(row.item);
                }
            });
            /*
             * A click on the chevron only opens or closes; it does not jump.
             */
            chevron.addEventHandler(MouseEvent.MOUSE_CLICKED, MouseEvent::consume);
            title.getStyleClass().add("jux-pdf-outline-title");
            title.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(title, Priority.ALWAYS);
            box.setAlignment(Pos.CENTER_LEFT);
            setGraphics(box);
            addEventHandler(MouseEvent.MOUSE_CLICKED, e -> {
                Row row = getItem();
                if (e.getButton() == MouseButton.PRIMARY && row != null && row.item.page() >= 0) {
                    onPick.accept(row.item.page());
                }
            });
        }

        /**
         * Shows a bookmark.
         *
         * @param row the row
         */
        @Override
        public void update(Row row) {
            super.update(row);
            if (row == null) {
                title.setText("");
                return;
            }
            indent.setMinWidth(row.depth * INDENT);
            indent.setPrefWidth(row.depth * INDENT);
            boolean parent = !row.item.children().isEmpty();
            /*
             * A leaf keeps the slot of the chevron, so titles of one level line up.
             */
            chevron.setVisible(parent);
            chevronIcon.setName(open.contains(row.item) ? "chevron-down" : "chevron-right");
            title.setText(row.item.title());
        }
    }
}
