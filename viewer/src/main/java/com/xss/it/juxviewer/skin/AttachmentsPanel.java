/*
 * AttachmentsPanel.java - module: viewer - author: XDSSWAR
 * The side panel listing the files attached to the document.
 *
 * Copyright (c) XTREME SOFTWARE SOLUTIONS. All rights reserved.
 * This file is the property of XTREME SOFTWARE SOLUTIONS.
 */
package com.xss.it.juxviewer.skin;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

import javafx.beans.value.ObservableValue;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;

import com.xss.it.juxviewer.pdf.JuxPageSource;
import com.xss.it.juxviewer.ui.I18n;
import com.xss.it.juxviewer.ui.Icon;
import xss.it.pdf.PdfDocument;
import xss.it.pdf.document.PdfAttachment;

/**
 * Lists the files embedded in a document, with a button to save each one to disk. Saving copies the attachment's
 * bytes out; the PDF itself is not touched.
 */
final class AttachmentsPanel extends VBox {

    private final ListView<PdfAttachment> list = new ListView<>();
    private final I18n i18n;
    private final Executor workers;
    private final Consumer<ObservableValue<String>> onFailure;
    private JuxPageSource source;

    AttachmentsPanel(I18n i18n, Executor workers, Consumer<ObservableValue<String>> onFailure) {
        this.i18n = i18n;
        this.workers = workers;
        this.onFailure = onFailure;
        getStyleClass().addAll("jux-pdf-side", "jux-side-panel");

        Label title = new Label();
        title.textProperty().bind(i18n.text("panel.attachments"));
        title.getStyleClass().add("jux-side-title");
        HBox head = new HBox(title);
        head.setAlignment(Pos.CENTER_LEFT);
        head.getStyleClass().add("jux-side-head");

        Label empty = new Label();
        empty.textProperty().bind(i18n.text("attachments.empty"));
        empty.getStyleClass().add("jux-side-empty");
        empty.setWrapText(true);
        list.setPlaceholder(empty);
        list.getStyleClass().add("jux-side-list");
        list.setCellFactory(v -> new AttachmentCell());
        VBox.setVgrow(list, Priority.ALWAYS);
        getChildren().addAll(head, list);
    }

    /**
     * Shows the attachments of a document, read on a worker.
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
            List<PdfAttachment> found;
            try {
                found = source.read(PdfDocument::attachments);
            } catch (RuntimeException closed) {
                return;
            }
            Platform.runLater(() -> {
                if (this.source == source) {
                    list.getItems().setAll(found);
                }
            });
        });
    }

    private void save(PdfAttachment attachment) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(i18n.get("attachments.save"));
        chooser.setInitialFileName(attachment.name());
        File target = chooser.showSaveDialog(getScene() == null ? null : getScene().getWindow());
        if (target == null) {
            return;
        }
        workers.execute(() -> {
            try {
                byte[] data = attachment.data();
                if (data == null || !attachment.readable()) {
                    throw new IOException("unreadable");
                }
                Files.write(target.toPath(), data);
            } catch (IOException | RuntimeException e) {
                Platform.runLater(() -> onFailure.accept(i18n.text("attachments.failed", attachment.name())));
            }
        });
    }

    private static String size(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        if (bytes < 1024 * 1024) {
            return String.format("%.1f KB", bytes / 1024.0);
        }
        return String.format("%.1f MB", bytes / (1024.0 * 1024.0));
    }

    private final class AttachmentCell extends ListCell<PdfAttachment> {

        private final Label name = new Label();
        private final Label detail = new Label();
        private final Button saveButton = new Button();
        private final HBox row;

        AttachmentCell() {
            name.getStyleClass().add("jux-attachment-name");
            detail.getStyleClass().add("jux-hint");
            saveButton.setGraphic(new Icon("download"));
            saveButton.getStyleClass().addAll("jux-icon-button", "jux-flat");
            Tooltip tip = new Tooltip();
            tip.getStyleClass().add("jux-tooltip");
            tip.textProperty().bind(i18n.text("attachments.save"));
            saveButton.setTooltip(tip);
            saveButton.setOnAction(e -> {
                if (getItem() != null) {
                    save(getItem());
                }
            });
            VBox text = new VBox(2, name, detail);
            text.setMinWidth(0);
            HBox.setHgrow(text, Priority.ALWAYS);
            Icon icon = new Icon("paperclip");
            row = new HBox(8, icon, text, new Region(), saveButton);
            row.setAlignment(Pos.CENTER_LEFT);
            setOnMouseClicked(e -> {
                if (e.getClickCount() == 2 && getItem() != null) {
                    save(getItem());
                }
            });
        }

        @Override
        protected void updateItem(PdfAttachment item, boolean isEmpty) {
            super.updateItem(item, isEmpty);
            if (isEmpty || item == null) {
                setGraphic(null);
                return;
            }
            name.setText(item.name());
            String description = item.description() == null || item.description().isBlank()
                    ? "" : " · " + item.description();
            detail.setText(size(item.size()) + description);
            setGraphic(row);
        }
    }
}
