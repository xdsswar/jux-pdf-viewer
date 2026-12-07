/*
 * Cards.java - module: viewer - author: XDSSWAR
 * Modal cards shown over the viewer: passwords, properties, printing, errors.
 *
 * Copyright (c) XTREME SOFTWARE SOLUTIONS. All rights reserved.
 * This file is the property of XTREME SOFTWARE SOLUTIONS.
 */
package com.xss.it.juxviewer.skin;

import java.util.ArrayList;
import java.util.List;

import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;

/**
 * A layer over the viewer that holds modal cards, newest on top. The viewer underneath takes no clicks while a card
 * shows; Escape closes the top card. Cards live inside the control rather than in windows of their own, so they
 * follow its theme and never end up behind the host's window.
 */
final class Cards extends StackPane {

    /**
     * An open card.
     */
    interface Handle {

        /**
         * Closes the card. Closing twice does nothing.
         */
        void close();
    }

    private final List<Entry> open = new ArrayList<>();

    private record Entry(StackPane scrim, Runnable onClose) {
    }

    Cards() {
        getStyleClass().add("jux-cards");
        setPickOnBounds(false);
        setVisible(false);
        addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == KeyCode.ESCAPE && !open.isEmpty()) {
                closeTop();
                e.consume();
            }
        });
    }

    /**
     * Shows a card.
     *
     * @param card    the card
     * @param onClose run when it closes in any way (Escape included); may be null
     * @return a handle to close it
     */
    Handle show(Region card, Runnable onClose) {
        StackPane scrim = new StackPane(card);
        scrim.getStyleClass().add("jux-card-scrim");
        StackPane.setAlignment(card, Pos.CENTER);
        card.getStyleClass().add("jux-card");
        /*
         * A card may size itself (the print dialog follows the window): only free sizes are set here.
         */
        if (!card.maxWidthProperty().isBound()) {
            card.setMaxWidth(Region.USE_PREF_SIZE);
        }
        if (!card.maxHeightProperty().isBound()) {
            card.setMaxHeight(Region.USE_PREF_SIZE);
        }
        /*
         * Clicks on the scrim stop here, so nothing under the card is touched.
         */
        scrim.addEventHandler(MouseEvent.ANY, MouseEvent::consume);
        Entry entry = new Entry(scrim, onClose);
        open.add(entry);
        getChildren().add(scrim);
        setVisible(true);
        card.requestFocus();
        Node first = card.lookup(".jux-autofocus");
        if (first != null) {
            first.requestFocus();
        }
        return () -> close(entry);
    }

    /**
     * Tells whether a card shows.
     *
     * @return true while one is open
     */
    boolean showing() {
        return !open.isEmpty();
    }

    /**
     * Closes every card, the newest first; each one's closing action runs as when the user closes it.
     */
    void closeAll() {
        while (!open.isEmpty()) {
            closeTop();
        }
    }

    private void closeTop() {
        close(open.getLast());
    }

    private void close(Entry entry) {
        if (!open.remove(entry)) {
            return;
        }
        getChildren().remove(entry.scrim());
        setVisible(!open.isEmpty());
        if (entry.onClose() != null) {
            entry.onClose().run();
        }
    }
}
