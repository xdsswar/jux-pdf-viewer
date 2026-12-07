/*
 * PageSource.java - module: viewer - author: XDSSWAR
 * Engine-neutral source of pages, text and links for the PdfView.
 *
 * Copyright (c) XTREME SOFTWARE SOLUTIONS. All rights reserved.
 * This file is the property of XTREME SOFTWARE SOLUTIONS.
 */
package com.xss.it.juxviewer.view;

import java.util.List;

/**
 * What the {@link PdfView} needs from a PDF engine, so {@code controls} stays free of the PDF library. The app
 * supplies an adapter over jux-pdf.
 * <p>
 * Every method except {@link #close()} is called from worker threads, often several at once, and must be thread
 * safe for reads. All geometry is in points (1/72 inch) measured from the <b>top-left corner of the page as it is
 * displayed</b>, with the page rotation already applied.
 * <p>
 * The view never closes a source: whoever made it closes it, after taking it out of the view.
 */
public interface PageSource extends AutoCloseable {

    /**
     * Number of pages.
     *
     * @return the page count
     */
    int pageCount();

    /**
     * Width of a page as displayed.
     *
     * @param page zero-based page index
     * @return the width in points
     */
    double pageWidth(int page);

    /**
     * Height of a page as displayed.
     *
     * @param page zero-based page index
     * @return the height in points
     */
    double pageHeight(int page);

    /**
     * Rasterises a whole page.
     *
     * @param page        zero-based page index
     * @param pixelWidth  width of the bitmap in pixels
     * @param pixelHeight height of the bitmap in pixels
     * @return the pixels
     */
    PageBitmap render(int page, int pixelWidth, int pixelHeight);

    /**
     * Rasterises a rectangle of a page, stretched over a bitmap of the given size, so a zoomed view never needs the
     * whole page at that resolution.
     *
     * @param page        zero-based page index
     * @param x           left edge of the region in points
     * @param y           top edge of the region in points
     * @param w           width of the region in points
     * @param h           height of the region in points
     * @param pixelWidth  width of the bitmap in pixels
     * @param pixelHeight height of the bitmap in pixels
     * @return the pixels of the region
     */
    PageBitmap renderRegion(int page, double x, double y, double w, double h, int pixelWidth, int pixelHeight);

    /**
     * The characters of a page in the reading order the engine gives.
     *
     * @param page zero-based page index
     * @return the characters, empty for a page without text
     */
    List<TextChar> chars(int page);

    /**
     * The links of a page.
     *
     * @param page zero-based page index
     * @return the links, empty when there are none
     */
    List<LinkArea> links(int page);

    /**
     * The bookmarks of the document.
     *
     * @return the top-level items, empty when the document has none
     */
    List<OutlineItem> outline();

    /**
     * The label the document gives a page ("iv", "A-3"), when it has one.
     *
     * @param page zero-based page index
     * @return the label, or null to show the page number
     */
    default String pageLabel(int page) {
        /*
         * Most documents number their pages plainly.
         */
        return null;
    }

    /**
     * Tells whether the document lets its text be copied. A PDF can forbid it to whoever opened it without its
     * permissions password, and the view honours that as a PDF reader does: selecting and searching still work,
     * copying does not.
     *
     * @return true when copying is allowed
     */
    default boolean allowsCopy() {
        /*
         * Most documents restrict nothing.
         */
        return true;
    }

    /**
     * Tells whether the document may be printed (see {@link #allowsCopy()} for why the view asks).
     *
     * @return true when printing is allowed
     */
    default boolean allowsPrint() {
        return true;
    }

    /**
     * Tells whether the document may be printed at full quality. A PDF can allow printing only at a low resolution
     * (a draft), and the view honours that as a PDF reader does: its pages then print at about 150 dpi.
     *
     * @return true when printing at full quality is allowed
     */
    default boolean printHighQuality() {
        /*
         * Most documents restrict nothing.
         */
        return true;
    }

    /**
     * Releases the document. Called by the owner of the source, never by the view.
     */
    @Override
    void close();
}
