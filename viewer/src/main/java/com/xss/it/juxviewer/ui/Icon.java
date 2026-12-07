/*
 * Icon.java - module: viewer - author: XDSSWAR
 * Small control that draws a stroke icon from {@link Icons}, sized in em and colored by CSS.
 *
 * Copyright (c) XTREME SOFTWARE SOLUTIONS. All rights reserved.
 * This file is the property of XTREME SOFTWARE SOLUTIONS.
 */
package com.xss.it.juxviewer.ui;

import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.scene.layout.Region;
import javafx.scene.shape.SVGPath;
import javafx.scene.transform.Scale;

/**
 * Renders one icon. The stroke color comes from the looked-up color {@code -jux-icon-color}, so a parent rule
 * (an accent button, a danger row...) can recolor every icon inside it. The size is set by CSS in em
 * ({@code .jux-icon}), so icons scale with the text size.
 */
public class Icon extends Region {

    /**
     * Drawing grid of the catalog.
     */
    private static final double GRID = 24;

    /**
     * Icon name; changing it swaps the path.
     */
    private final StringProperty name = new SimpleStringProperty(this, "name");

    /**
     * The drawn shape.
     */
    private final SVGPath path = new SVGPath();

    /**
     * Scale from the 24 grid to the real size; updated on layout.
     */
    private final Scale scale = new Scale(1, 1, 0, 0);

    /**
     * Creates an icon.
     *
     * @param iconName catalog name, see {@link Icons}
     */
    public Icon(String iconName) {
        /*
         * Style hooks: the region (size) and the path (stroke).
         */
        getStyleClass().add("jux-icon");
        path.getStyleClass().add("jux-icon-path");
        /*
         * The path is drawn in grid coordinates and scaled, so layout must not move it.
         */
        path.setManaged(false);
        path.getTransforms().add(scale);
        getChildren().add(path);
        /*
         * Swap the shape whenever the name changes.
         */
        name.addListener((o, a, b) -> path.setContent(Icons.path(b)));
        name.set(iconName);
        path.setContent(Icons.path(iconName));
        /*
         * Icons never take mouse events; the surrounding button or row does.
         */
        setMouseTransparent(true);
    }

    /**
     * Returns the name property.
     *
     * @return the icon name property
     */
    public StringProperty nameProperty() {
        /*
         * Exposed so a view can swap the icon (e.g. moon/sun).
         */
        return name;
    }

    /**
     * Swaps the icon.
     *
     * @param iconName catalog name
     */
    public void setName(String iconName) {
        name.set(iconName);
    }

    /**
     * Scales the grid to the current size.
     */
    @Override
    protected void layoutChildren() {
        /*
         * Use the smaller side so non-square regions keep the proportions.
         */
        double k = Math.min(getWidth(), getHeight()) / GRID;
        scale.setX(k);
        scale.setY(k);
    }
}
