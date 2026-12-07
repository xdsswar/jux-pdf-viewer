/*
 * Segmented.java - module: viewer - author: XDSSWAR
 * A row of joined toggle buttons where exactly one is chosen.
 *
 * Copyright (c) XTREME SOFTWARE SOLUTIONS. All rights reserved.
 * This file is the property of XTREME SOFTWARE SOLUTIONS.
 */
package com.xss.it.juxviewer.ui;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.value.ObservableValue;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.Toggle;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.HBox;

/**
 * Small choices shown all at once, chosen with one click. Clicking the chosen button again keeps it chosen. The
 * buttons share the row's width evenly, so rows stacked in a form line up as one column.
 *
 * @param <T> the type of the values
 */
public final class Segmented<T> {

    private final EvenRow root = new EvenRow();
    private final ToggleGroup group = new ToggleGroup();
    private final Map<T, ToggleButton> buttons = new LinkedHashMap<>();
    private final ObjectProperty<T> value = new SimpleObjectProperty<>(this, "value");

    /**
     * An empty row; add options with {@link #add}.
     */
    public Segmented() {
        root.getStyleClass().add("jux-segmented");
        root.setMaxWidth(Double.MAX_VALUE);
        group.selectedToggleProperty().addListener((o, old, now) -> {
            if (now == null && old != null) {
                old.setSelected(true);
                return;
            }
            if (now != null) {
                value.set(valueOf(now));
            }
        });
        value.addListener((o, a, b) -> {
            ToggleButton button = buttons.get(b);
            if (button != null && !button.isSelected()) {
                button.setSelected(true);
            }
        });
    }

    /**
     * Adds an option. The first one added is chosen until told otherwise.
     *
     * @param item the value
     * @param text its text, following the language
     * @return this row
     */
    public Segmented<T> add(T item, ObservableValue<String> text) {
        ToggleButton button = new ToggleButton();
        button.textProperty().bind(text);
        button.setToggleGroup(group);
        button.getStyleClass().add("jux-segment");
        button.setMaxWidth(Double.MAX_VALUE);
        buttons.put(item, button);
        root.getChildren().add(button);
        if (value.get() == null) {
            value.set(item);
            button.setSelected(true);
        }
        return this;
    }

    /**
     * The chosen value.
     *
     * @return the property
     */
    public ObjectProperty<T> valueProperty() {
        return value;
    }

    /**
     * The row.
     *
     * @return the node
     */
    public HBox node() {
        return root;
    }

    private T valueOf(Toggle toggle) {
        for (Map.Entry<T, ToggleButton> entry : buttons.entrySet()) {
            if (entry.getValue() == toggle) {
                return entry.getKey();
            }
        }
        return null;
    }

    /**
     * Lays every button out at one width, so a chosen chip is the same size whichever is chosen.
     */
    private static final class EvenRow extends HBox {

        private double widest() {
            double most = 0;
            for (Node child : getManagedChildren()) {
                most = Math.max(most, child.prefWidth(-1));
            }
            return Math.ceil(most);
        }

        private double evenWidth() {
            int n = getManagedChildren().size();
            Insets in = getInsets();
            return in.getLeft() + in.getRight() + n * widest() + Math.max(0, n - 1) * getSpacing();
        }

        @Override
        protected double computeMinWidth(double height) {
            return evenWidth();
        }

        @Override
        protected double computePrefWidth(double height) {
            return evenWidth();
        }

        @Override
        protected void layoutChildren() {
            List<Node> children = getManagedChildren();
            int n = children.size();
            if (n == 0) {
                return;
            }
            Insets in = getInsets();
            double gap = getSpacing();
            double inner = getWidth() - in.getLeft() - in.getRight() - (n - 1) * gap;
            double height = getHeight() - in.getTop() - in.getBottom();
            for (int i = 0; i < n; i++) {
                double from = snapPositionX(in.getLeft() + i * (inner / n + gap));
                double to = snapPositionX(in.getLeft() + i * gap + (i + 1) * inner / n);
                children.get(i).resizeRelocate(from, snapPositionY(in.getTop()), to - from, snapSizeY(height));
            }
        }
    }
}
