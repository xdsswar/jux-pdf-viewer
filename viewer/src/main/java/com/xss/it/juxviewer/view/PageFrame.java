/*
 * PageFrame.java - module: viewer - author: XDSSWAR
 * One page of the PdfView: the paper, its rendered picture and the highlight overlay.
 *
 * Copyright (c) XTREME SOFTWARE SOLUTIONS. All rights reserved.
 * This file is the property of XTREME SOFTWARE SOLUTIONS.
 */
package com.xss.it.juxviewer.view;

import javafx.scene.Group;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.Region;
import javafx.scene.transform.Scale;

/**
 * The paper of one page. The picture covers either the whole page or a region of it; its place is kept as a share
 * of the page, so when the zoom changes the old picture stretches with the frame until the new one comes.
 * Highlights live in a group drawn in page points and scaled to the frame, so a zoom never rebuilds them.
 */
final class PageFrame extends Region {

    /**
     * Zero-based page index.
     */
    final int page;
    /**
     * Width of the page in points.
     */
    final double pageW;
    /**
     * Height of the page in points.
     */
    final double pageH;
    /**
     * The rendered picture.
     */
    final ImageView view = new ImageView();
    /**
     * Search hits, below the selection.
     */
    final Group searchLayer = new Group();
    /**
     * The selection.
     */
    final Group selectionLayer = new Group();
    /**
     * Points to layout pixels.
     */
    private final Scale overlayScale = new Scale(1, 1, 0, 0);

    /**
     * True while a render of this page is in flight.
     */
    boolean busy;
    /**
     * Generation of the picture shown, -1 when none.
     */
    int shownGeneration = -1;
    /**
     * Generation whose render failed, so it is not asked again and again.
     */
    int failedGeneration = -1;
    /**
     * True when the picture shown is the whole page.
     */
    boolean whole;
    /**
     * Left edge of the picture as a share of the page width.
     */
    double fx;
    /**
     * Top edge of the picture as a share of the page height.
     */
    double fy;
    /**
     * Width of the picture as a share of the page width.
     */
    double fw = 1;
    /**
     * Height of the picture as a share of the page height.
     */
    double fh = 1;
    /**
     * True when the highlights must be built again before the frame is seen.
     */
    boolean overlayDirty = true;
    /**
     * Counts changes to what the page shows (annotations shown or hidden): a render begun before a change is out of date.
     */
    int version;

    /**
     * Makes the frame of a page.
     *
     * @param page  zero-based index
     * @param pageW width in points
     * @param pageH height in points
     */
    PageFrame(int page, double pageW, double pageH) {
        this.page = page;
        this.pageW = pageW;
        this.pageH = pageH;
        getStyleClass().add("jux-pdf-page");
        view.setManaged(false);
        view.setMouseTransparent(true);
        Group overlay = new Group(searchLayer, selectionLayer);
        overlay.setManaged(false);
        overlay.setMouseTransparent(true);
        overlay.getTransforms().add(overlayScale);
        getChildren().addAll(view, overlay);
    }

    /**
     * Follows a new scale of the view: the highlights scale, the picture stretches (smoothed, as it is now
     * resampled) until a new render replaces it.
     *
     * @param scale layout pixels per point
     */
    void setScale(double scale) {
        overlayScale.setX(scale);
        overlayScale.setY(scale);
        view.setSmooth(true);
        requestLayout();
    }

    /**
     * Shows a picture.
     *
     * @param image      the picture
     * @param generation the generation it was rendered for
     * @param wholePage  true for the whole page
     * @param x          left edge as a share of the page width
     * @param y          top edge as a share of the page height
     * @param w          width as a share of the page width
     * @param h          height as a share of the page height
     */
    void show(Image image, int generation, boolean wholePage, double x, double y, double w, double h) {
        view.setImage(image);
        /*
         * One picture pixel is one screen pixel now: no resampling wanted.
         */
        view.setSmooth(false);
        shownGeneration = generation;
        whole = wholePage;
        fx = x;
        fy = y;
        fw = w;
        fh = h;
        requestLayout();
    }

    /**
     * Drops the picture (the page scrolled far away) to free its memory.
     */
    void clearImage() {
        view.setImage(null);
        shownGeneration = -1;
        whole = false;
    }

    /**
     * Places the picture on its share of the frame.
     */
    @Override
    protected void layoutChildren() {
        double w = getWidth();
        double h = getHeight();
        view.relocate(fx * w, fy * h);
        view.setFitWidth(fw * w);
        view.setFitHeight(fh * h);
    }
}
