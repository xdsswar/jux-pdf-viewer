/*
 * MeasuredSource.java - module: viewer - author: XDSSWAR
 * A page source whose page count and sizes are known ahead, so they can be asked on the FX thread.
 *
 * Copyright (c) XTREME SOFTWARE SOLUTIONS. All rights reserved.
 * This file is the property of XTREME SOFTWARE SOLUTIONS.
 */
package com.xss.it.juxviewer.view;

import java.util.List;

/**
 * Wraps a page source and answers its page count and page sizes from numbers measured before (the viewer has them
 * for its layout). The print dialog lays out every sheet on the FX thread at each change of a setting: asked of the
 * document itself, each size takes its lock and calls the engine, and waits behind every render. Everything
 * else (pictures, text, links, rights) is asked of the document, on the thread that asks.
 */
public final class MeasuredSource implements PageSource {

    /**
     * The document.
     */
    private final PageSource source;
    /**
     * Width of every page in points.
     */
    private final double[] widths;
    /**
     * Height of every page in points.
     */
    private final double[] heights;

    /**
     * Wraps a document with sizes measured before.
     *
     * @param source  the document
     * @param widths  width of every page in points
     * @param heights height of every page in points (as many as widths)
     */
    MeasuredSource(PageSource source, double[] widths, double[] heights) {
        this.source = source;
        this.widths = widths.clone();
        this.heights = heights.clone();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public int pageCount() {
        return widths.length;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public double pageWidth(int page) {
        return widths[page];
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public double pageHeight(int page) {
        return heights[page];
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public PageBitmap render(int page, int pixelWidth, int pixelHeight) {
        return source.render(page, pixelWidth, pixelHeight);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public PageBitmap renderRegion(int page, double x, double y, double w, double h, int pixelWidth,
                                   int pixelHeight) {
        return source.renderRegion(page, x, y, w, h, pixelWidth, pixelHeight);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public List<TextChar> chars(int page) {
        return source.chars(page);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public List<LinkArea> links(int page) {
        return source.links(page);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public List<OutlineItem> outline() {
        return source.outline();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String pageLabel(int page) {
        return source.pageLabel(page);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean allowsCopy() {
        return source.allowsCopy();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean allowsPrint() {
        return source.allowsPrint();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean printHighQuality() {
        /*
         * The print code asks this wrapper: without it a document allowing only draft prints would print sharp.
         */
        return source.printHighQuality();
    }

    /**
     * Does nothing: the wrapper owns nothing, the document stays its owner's to close.
     */
    @Override
    public void close() {
        /*
         * The document belongs to whoever made it (the viewer's tab), not to this view of its sizes.
         */
    }
}
