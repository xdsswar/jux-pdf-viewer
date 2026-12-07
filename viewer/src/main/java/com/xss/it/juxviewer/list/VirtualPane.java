/*
 * VirtualPane.java - module: viewer - author: XDSSWAR
 * Part of NfxListView, the virtualized list of the controls (ported from nfx-listview by way of Tiky).
 *
 * Copyright (c) XTREME SOFTWARE SOLUTIONS. All rights reserved.
 * This file is the property of XTREME SOFTWARE SOLUTIONS.
 */
package com.xss.it.juxviewer.list;

import javafx.beans.InvalidationListener;
import javafx.beans.WeakInvalidationListener;
import javafx.collections.ObservableList;
import javafx.scene.Node;
import javafx.scene.layout.Pane;
import javafx.scene.shape.Rectangle;

/**
 * @author XDSSWAR
 * Created on 06/22/2024
 * <p>
 *
 * Lightweight, manually laid-out container for virtualized cells.
 * <p>
 * Key characteristics:
 * <ul>
 *   <li>No layout work of its own: {@link #layoutChildren()} is a no-op.</li>
 *   <li>Pixel-snapped and clipped to the viewport to avoid shimmer or overdraw.</li>
 *   <li>Size setters are guarded to reduce layout churn and redundant passes.</li>
 *   <li>Optional batch mode to coalesce {@link #requestLayout()} calls while
 *       updating children, reducing redundant invalidations.</li>
 * </ul>
 */
public final class VirtualPane extends Pane {
    /**
     * Clip node that always matches the pane's bounds.
     * <p>
     * Ensures content is not drawn outside the viewport, preventing
     * visual artifacts and flicker at the edges.
     */
    private final Rectangle clip = new Rectangle();

    /**
     * Tracks the last content height applied.
     * <p>
     * Used to avoid redundant {@code setPrefHeight} and
     * {@code setMinHeight} calls when the height has not meaningfully changed.
     */
    private double lastContentHeight = -1;

    /**
     * Flag indicating whether batch mode is active.
     * <p>
     * While {@code true}, calls to {@link #requestLayout()} become cheap
     * no-ops. Layout will only be requested once when {@link #endBatch()} is called.
     */
    private boolean batching;

    /**
     * Listener that keeps the clip rectangle in sync with the pane's size.
     * <p>
     * Updates width and height whenever the pane's dimensions change.
     */
    private final InvalidationListener sizeListener = obs -> {
        clip.setWidth(getWidth());
        clip.setHeight(getHeight());
    };


    /**
     * Weak wrapper around {@link #sizeListener} to prevent memory leaks.
     */
    private final WeakInvalidationListener weakSizeListener = new WeakInvalidationListener(sizeListener);

    /**
     * Creates a new {@code VirtualPane}.
     * <p>
     * Configures pixel snapping, disables event picking in empty space,
     * and installs the clip/size listeners.
     */
    public VirtualPane() {
        setSnapToPixel(true);
        setPickOnBounds(false);

        /*
         * Clipped to its own size: rows half scrolled out would otherwise draw over the list's border.
         */
        setClip(clip);
        widthProperty().addListener(weakSizeListener);
        heightProperty().addListener(weakSizeListener);
    }


    /**
     * Efficiently sets the virtual content height (e.g., totalRows * cellHeight).
     * <p>
     * Applies the new value only if it differs significantly from the last applied
     * height, to prevent layout thrashing on small floating-point deltas.
     *
     * @param contentHeight the total virtual content height
     */
    public void setContentHeight(double contentHeight) {
        /*
         * Guard & threshold to avoid thrashing on tiny floating deltas
         */
        final double h = Math.max(0.0, contentHeight);
        if (Math.abs(h - lastContentHeight) > 0.5) {
            setMinHeight(h);
            setPrefHeight(h);
            lastContentHeight = h;
        }
    }

    /**
     * Begins a batch mutation session.
     * <p>
     * While batching, calls to {@link #requestLayout()} are suppressed.
     * Call {@link #endBatch()} to finish the batch and trigger a single layout pass.
     */
    public void beginBatch() { batching = true; }

    /**
     * Ends a batch mutation session and requests a single layout pass.
     */
    public void endBatch() {
        if (!batching) return;
        batching = false;
        super.requestLayout();
    }


    /**
     * Overrides {@link Pane#requestLayout()} to suppress redundant
     * layout requests while in batch mode.
     */
    @Override
    public void requestLayout() {
        if (batching) return;
        super.requestLayout();
    }

    /**
     * Provides public access to the list of child nodes.
     * <p>
     * Although {@link Pane} already exposes {@code getChildren()}, this
     * explicit override improves clarity and allows for future customization.
     *
     * @return the observable list of child nodes
     */
    @Override
    public ObservableList<Node> getChildren() {
        return super.getChildren();
    }


    /**
     * No-op layout method.
     * <p>
     * Children are positioned manually by the parent logic outside of this class,
     * so the default layout mechanism is intentionally bypassed.
     */
    @Override
    protected void layoutChildren() {
        /*
         * No-op; cells are positioned by the parent logic
         */
    }

    /**
     * Clears all child nodes and resets internal counters.
     * <p>
     * Useful for hard resets or when reloading content.
     * Resets the content height and requests a layout pass at the end of the batch.
     */
    public void reset() {
        beginBatch();
        try {
            getChildren().clear();
            lastContentHeight = -1;
            setMinHeight(0);
            setPrefHeight(0);
        } finally {
            endBatch();
        }
    }
}
