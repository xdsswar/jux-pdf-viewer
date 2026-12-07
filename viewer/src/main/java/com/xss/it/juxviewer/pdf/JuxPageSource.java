/*
 * JuxPageSource.java - module: viewer - author: XDSSWAR
 * Feeds the pages of a jux-pdf document to the page view and its panels.
 *
 * Copyright (c) XTREME SOFTWARE SOLUTIONS. All rights reserved.
 * This file is the property of XTREME SOFTWARE SOLUTIONS.
 */
package com.xss.it.juxviewer.pdf;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.Function;
import java.util.function.Supplier;

import com.xss.it.juxviewer.view.LinkArea;
import com.xss.it.juxviewer.view.OutlineItem;
import com.xss.it.juxviewer.view.PageBitmap;
import com.xss.it.juxviewer.view.PageSource;
import com.xss.it.juxviewer.view.TextChar;
import xss.it.pdf.PdfDocument;
import xss.it.pdf.annotations.PdfLink;
import xss.it.pdf.document.PdfLayer;
import xss.it.pdf.document.PdfPermissions;
import xss.it.pdf.geom.PdfRect;
import xss.it.pdf.outline.PdfBookmark;
import xss.it.pdf.render.PdfImage;
import xss.it.pdf.render.PdfPage;
import xss.it.pdf.render.PdfRenderOptions;
import xss.it.pdf.text.PdfTextChar;

/**
 * The bridge between jux-pdf and the engine-neutral {@link PageSource} of the page view.
 * <p>
 * jux-pdf reads one document from many threads at once, which is what the view's workers do; nothing here changes
 * the document. Every coordinate jux-pdf answers is already in top-left points of the page as displayed, the space
 * the view uses, so nothing is converted.
 * <p>
 * Every call holds a read lock and {@link #close()} takes the write lock, so a close waits for the calls in flight and
 * never pulls the document from under a render. A call after the close fails at once with an
 * {@link IllegalStateException}, which the view's workers treat as "nothing there".
 */
public final class JuxPageSource implements PageSource {

    /**
     * Deepest level of bookmarks kept: a crafted file can nest them thousands deep.
     */
    private static final int MAX_OUTLINE_DEPTH = 64;

    private final PdfDocument document;
    private final String name;
    private final ReadWriteLock lock = new ReentrantReadWriteLock();
    private boolean closed;

    /*
     * Read once: the rights of an open document never change, and the FX thread asks for them.
     */
    private final boolean copyAllowed;
    private final boolean printAllowed;
    private final boolean printHighQuality;

    /**
     * False while the viewer hides the annotations (read by the render threads).
     */
    private volatile boolean showAnnotations = true;
    /**
     * Layers shown or hidden on screen against the file's own choice, by their index.
     */
    private final Map<Integer, Boolean> layerChoices = new ConcurrentHashMap<>();

    /**
     * Takes over an open document; the source closes it.
     *
     * @param document the document
     * @param name     what to call it in messages (its file name)
     */
    public JuxPageSource(PdfDocument document, String name) {
        this.document = document;
        this.name = name;
        PdfPermissions rights;
        try {
            rights = document.permissions();
        } catch (RuntimeException e) {
            document.close();
            throw e;
        }
        this.copyAllowed = rights.copyContent();
        this.printAllowed = rights.print();
        this.printHighQuality = rights.printHighQuality();
    }

    @Override
    public boolean allowsCopy() {
        return copyAllowed;
    }

    @Override
    public boolean allowsPrint() {
        return printAllowed;
    }

    @Override
    public boolean printHighQuality() {
        return printHighQuality;
    }

    @Override
    public int pageCount() {
        return guarded(document::pageCount);
    }

    @Override
    public double pageWidth(int page) {
        /*
         * Jux-pdf already swaps width and height for a page turned sideways.
         */
        return guarded(() -> (double) document.page(page).widthPoints());
    }

    @Override
    public double pageHeight(int page) {
        return guarded(() -> (double) document.page(page).heightPoints());
    }

    /**
     * Shows or hides the annotations in pages drawn from now on. The caller draws the pages again.
     *
     * @param show false to draw the pages without their annotations
     */
    public void setShowAnnotations(boolean show) {
        showAnnotations = show;
    }

    /**
     * One layer of the document, as the layers panel lists it.
     *
     * @param index  its place among the document's layers
     * @param name   its name
     * @param shown  whether it is drawn now
     * @param inFile whether the file itself draws it
     */
    public record Layer(int index, String name, boolean shown, boolean inFile) {
    }

    /**
     * The document's layers, with whether each is drawn now.
     *
     * @return the layers, empty when there are none
     */
    public List<Layer> layers() {
        return guarded(() -> {
            List<PdfLayer> all = document.layers();
            List<Layer> out = new ArrayList<>(all.size());
            for (int i = 0; i < all.size(); i++) {
                PdfLayer layer = all.get(i);
                String layerName = layer.name() == null || layer.name().isBlank() ? "-" : layer.name();
                out.add(new Layer(i, layerName, layerChoices.getOrDefault(i, layer.visible()), layer.visible()));
            }
            return out;
        });
    }

    /**
     * Shows or hides a layer in pages drawn from now on; the file is not changed.
     *
     * @param index the layer's index
     * @param shown true to draw it
     */
    public void setLayerShown(int index, boolean shown) {
        layerChoices.put(index, shown);
    }

    /**
     * Draws every layer as the file says again.
     */
    public void resetLayers() {
        layerChoices.clear();
    }

    @Override
    public PageBitmap render(int page, int pixelWidth, int pixelHeight) {
        /*
         * Only the render holds the lock; the pixel swap after it needs no document.
         */
        return bitmap(guarded(() -> document.page(page).render(pixelWidth, pixelHeight, options())));
    }

    @Override
    public PageBitmap renderRegion(int page, double x, double y, double w, double h, int pixelWidth, int pixelHeight) {
        /*
         * No extra turn (0): the engine applies the page's own rotation itself.
         */
        PdfRect region = new PdfRect((float) x, (float) y, (float) w, (float) h);
        return bitmap(guarded(() -> document.page(page).render(pixelWidth, pixelHeight, region, 0, options())));
    }

    @Override
    public List<TextChar> chars(int page) {
        return guarded(() -> {
            List<PdfTextChar> source = document.page(page).chars();
            List<TextChar> out = new ArrayList<>(source.size());
            for (PdfTextChar c : source) {
                out.add(new TextChar(c.unicode(), c.x(), c.y(), c.width(), c.height()));
            }
            return out;
        });
    }

    @Override
    public List<LinkArea> links(int page) {
        /*
         * Converted under the lock as a whole: a link may read its destination lazily.
         */
        return guarded(() -> {
            PdfPage p = document.page(page);
            List<LinkArea> out = new ArrayList<>();
            for (PdfLink link : p.links()) {
                int target = link.targetPageIndex();
                if (target < 0 && link.destination() != null && link.destination().resolved()) {
                    target = link.destination().pageIndex();
                }
                String uri = link.uri() == null || link.uri().isBlank() ? null : link.uri();
                if (target >= 0 || uri != null) {
                    out.add(new LinkArea(link.x(), link.y(), link.width(), link.height(), target, uri));
                }
            }
            return out;
        });
    }

    @Override
    public List<OutlineItem> outline() {
        return guarded(() -> convert(document.outline(), 0));
    }

    /**
     * Asked on the FX thread (a thumbnail's caption), so it never waits: while another call holds the document the
     * page number shows instead.
     */
    @Override
    public String pageLabel(int page) {
        if (!lock.readLock().tryLock()) {
            return null;
        }
        try {
            if (closed) {
                return null;
            }
            Optional<String> label = document.pageLabel(page);
            return label.orElse(null);
        } finally {
            lock.readLock().unlock();
        }
    }

    /**
     * Reads the document under the read lock, alongside renders.
     *
     * @param work the reading
     * @param <T>  what it answers
     * @return its answer
     * @throws IllegalStateException when the source is closed
     */
    public <T> T read(Function<PdfDocument, T> work) {
        return guarded(() -> work.apply(document));
    }

    /**
     * Closes the document once the calls in flight are done. Closing twice does nothing. The wait is at most one
     * render, so owners close on a worker, not on the FX thread.
     */
    @Override
    public void close() {
        lock.writeLock().lock();
        try {
            if (!closed) {
                closed = true;
                document.close();
            }
        } finally {
            lock.writeLock().unlock();
        }
    }

    private PdfRenderOptions options() {
        PdfRenderOptions options = PdfRenderOptions.defaults();
        if (!layerChoices.isEmpty()) {
            List<PdfLayer> all = document.layers();
            for (Map.Entry<Integer, Boolean> choice : layerChoices.entrySet()) {
                if (choice.getKey() < all.size()) {
                    options = options.layerVisible(all.get(choice.getKey()), choice.getValue());
                }
            }
        }
        return showAnnotations ? options : options.renderAnnotations(false);
    }

    private <T> T guarded(Supplier<T> call) {
        lock.readLock().lock();
        try {
            if (closed) {
                throw new IllegalStateException("The document " + name + " is closed");
            }
            return call.get();
        } finally {
            lock.readLock().unlock();
        }
    }

    private static List<OutlineItem> convert(List<PdfBookmark> bookmarks, int depth) {
        if (depth >= MAX_OUTLINE_DEPTH) {
            return List.of();
        }
        List<OutlineItem> out = new ArrayList<>(bookmarks.size());
        for (PdfBookmark b : bookmarks) {
            int page = b.pageIndex();
            if (page < 0 && b.destination() != null && b.destination().resolved()) {
                page = b.destination().pageIndex();
            }
            out.add(new OutlineItem(b.title() == null ? "" : b.title(), page, convert(b.children(), depth + 1)));
        }
        return out;
    }

    /**
     * Jux-pdf answers straight RGBA in an array made for this render alone. JavaFX has no RGBA byte format, so red
     * and blue are swapped in place and no second copy of the page is made.
     */
    private static PageBitmap bitmap(PdfImage image) {
        byte[] pixels = image.rgba();
        for (int i = 0; i + 3 < pixels.length; i += 4) {
            byte r = pixels[i];
            pixels[i] = pixels[i + 2];
            pixels[i + 2] = r;
        }
        return new PageBitmap(image.width(), image.height(), pixels);
    }
}
