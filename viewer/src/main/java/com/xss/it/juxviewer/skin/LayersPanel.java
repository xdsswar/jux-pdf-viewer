/*
 * LayersPanel.java - module: viewer - author: XDSSWAR
 * The side panel listing the document's layers, each shown or hidden on screen.
 *
 * Copyright (c) XTREME SOFTWARE SOLUTIONS. All rights reserved.
 * This file is the property of XTREME SOFTWARE SOLUTIONS.
 */
package com.xss.it.juxviewer.skin;

import java.util.List;
import java.util.concurrent.Executor;

import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import com.xss.it.juxviewer.pdf.JuxPageSource;
import com.xss.it.juxviewer.pdf.JuxPageSource.Layer;
import com.xss.it.juxviewer.ui.I18n;
import com.xss.it.juxviewer.ui.PageRanges;
import com.xss.it.juxviewer.view.PdfView;

/**
 * Lists the optional content of a document. Ticking a layer shows or hides it in the pages on screen; the file is
 * never changed. "Reset" goes back to what the file says.
 */
final class LayersPanel extends VBox {

    private final ListView<Layer> list = new ListView<>();
    private final Label empty = new Label();
    private final Executor workers;
    private final PdfView view;
    private JuxPageSource source;

    LayersPanel(I18n i18n, PdfView view, Executor workers) {
        this.view = view;
        this.workers = workers;
        getStyleClass().addAll("jux-pdf-side", "jux-side-panel");

        Label title = new Label();
        title.textProperty().bind(i18n.text("panel.layers"));
        title.getStyleClass().add("jux-side-title");
        Hyperlink reset = new Hyperlink();
        reset.textProperty().bind(i18n.text("layers.reset"));
        reset.setOnAction(e -> {
            if (source != null) {
                source.resetLayers();
                redraw();
            }
        });
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox head = new HBox(6, title, gap, reset);
        head.setAlignment(Pos.CENTER_LEFT);
        head.getStyleClass().add("jux-side-head");

        empty.textProperty().bind(i18n.text("layers.empty"));
        empty.getStyleClass().add("jux-side-empty");
        empty.setWrapText(true);
        list.setPlaceholder(empty);
        list.getStyleClass().add("jux-side-list");
        list.setCellFactory(v -> new LayerCell());
        VBox.setVgrow(list, Priority.ALWAYS);
        getChildren().addAll(head, list);
    }

    /**
     * Shows the layers of a document, read on a worker.
     *
     * @param source the document, null for none
     */
    void reset(JuxPageSource source) {
        this.source = source;
        list.getItems().clear();
        if (source == null) {
            return;
        }
        workers.execute(() -> {
            List<Layer> layers;
            try {
                layers = source.layers();
            } catch (RuntimeException closed) {
                return;
            }
            Platform.runLater(() -> {
                if (this.source == source) {
                    list.getItems().setAll(layers);
                }
            });
        });
    }

    private void redraw() {
        view.refreshPages(PageRanges.all(view.pageCountProperty().get()));
        reset(source);
    }

    private final class LayerCell extends ListCell<Layer> {

        private final CheckBox box = new CheckBox();

        LayerCell() {
            box.setOnAction(e -> {
                Layer layer = getItem();
                if (layer != null && source != null) {
                    source.setLayerShown(layer.index(), box.isSelected());
                    redraw();
                }
            });
        }

        @Override
        protected void updateItem(Layer item, boolean isEmpty) {
            super.updateItem(item, isEmpty);
            if (isEmpty || item == null) {
                setGraphic(null);
                return;
            }
            box.setText(item.name());
            box.setSelected(item.shown());
            setGraphic(box);
        }
    }
}
