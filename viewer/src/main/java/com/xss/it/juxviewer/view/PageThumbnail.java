/*
 * PageThumbnail.java - module: viewer - author: XDSSWAR
 * Renders one page as a small picture, off the FX thread.
 *
 * Copyright (c) XTREME SOFTWARE SOLUTIONS. All rights reserved.
 * This file is the property of XTREME SOFTWARE SOLUTIONS.
 */
package com.xss.it.juxviewer.view;

import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.BooleanSupplier;

import javafx.scene.image.Image;

/**
 * The thumbnails of the side panel.
 */
public final class PageThumbnail {

    /**
     * Utility class, not instantiable.
     */
    private PageThumbnail() {
    }

    /**
     * Renders a page to fit a box, sharp on the screen it is shown on.
     * <p>
     * The future fails when the source does (a broken page, or a document closed meanwhile); callers treat that as
     * "no picture".
     *
     * @param src         the document
     * @param page        zero-based page index
     * @param maxWidth    width of the box in layout pixels
     * @param maxHeight   height of the box in layout pixels
     * @param outputScale output scale of the screen (2 on a 200% screen)
     * @param workers     where the render runs
     * @return the picture, at {@code outputScale} pixels per layout pixel; show it with fit sizes divided by the scale
     */
    public static CompletableFuture<Image> render(PageSource src, int page, double maxWidth, double maxHeight,
                                                  double outputScale, Executor workers) {
        return render(src, page, maxWidth, maxHeight, outputScale, workers, () -> true);
    }

    /**
     * Renders a page to fit a box, unless it is no longer wanted by the time a worker gets to it.
     *
     * @param src         the document
     * @param page        zero-based page index
     * @param maxWidth    width of the box in layout pixels
     * @param maxHeight   height of the box in layout pixels
     * @param outputScale output scale of the screen (2 on a 200% screen)
     * @param workers     where the render runs
     * @param stillWanted asked on the worker just before rendering (so it must be thread safe); false skips it
     * @return the picture, or null when the render was skipped; completes with the error when the workers refused
     *         the task (a full queue, or the program ending), so a caller's clean-up runs as for any failed render
     */
    public static CompletableFuture<Image> render(PageSource src, int page, double maxWidth, double maxHeight,
                                                  double outputScale, Executor workers, BooleanSupplier stillWanted) {
        try {
            return supplyRender(src, page, maxWidth, maxHeight, outputScale, workers, stillWanted);
        } catch (RejectedExecutionException e) {
            return CompletableFuture.failedFuture(e);
        }
    }

    /**
     * Tells whether a render ended because the page can't be drawn (the engine failed on it), as opposed to the
     * workers refusing the task for now (a full queue): a caller may then stop asking for that page.
     *
     * @param error what the render's future completed with, null when it succeeded
     * @return true when the page itself failed
     */
    public static boolean failed(Throwable error) {
        Throwable cause = error instanceof CompletionException && error.getCause() != null ? error.getCause() : error;
        return cause != null && !(cause instanceof RejectedExecutionException)
                && !(cause instanceof CancellationException);
    }

    /**
     * Queues the render on the workers.
     *
     * @param src         the document
     * @param page        zero-based page index
     * @param maxWidth    width of the box in layout pixels
     * @param maxHeight   height of the box in layout pixels
     * @param outputScale output scale of the screen
     * @param workers     where the render runs
     * @param stillWanted asked on the worker just before rendering
     * @return the picture, or null when the render was skipped
     * @throws RejectedExecutionException when the workers refuse the task
     */
    private static CompletableFuture<Image> supplyRender(PageSource src, int page, double maxWidth, double maxHeight,
                                                         double outputScale, Executor workers,
                                                         BooleanSupplier stillWanted) {
        return CompletableFuture.supplyAsync(() -> {
            /*
             * A task can wait a while in the pool queue: one whose page scrolled away or whose document was swapped
             * costs nothing then.
             */
            if (!stillWanted.getAsBoolean()) {
                return null;
            }
            double w = src.pageWidth(page);
            double h = src.pageHeight(page);
            double scale = Math.min(maxWidth / Math.max(w, 1), maxHeight / Math.max(h, 1)) * Math.max(outputScale, 1);
            int pw = Math.max(1, (int) Math.round(w * scale));
            int ph = Math.max(1, (int) Math.round(h * scale));
            return Bitmaps.toImage(src.render(page, pw, ph));
        }, workers);
    }
}
