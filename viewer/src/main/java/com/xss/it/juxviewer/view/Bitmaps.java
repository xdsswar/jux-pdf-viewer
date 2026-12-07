/*
 * Bitmaps.java - module: viewer - author: XDSSWAR
 * Turns rendered page pixels into JavaFX images.
 *
 * Copyright (c) XTREME SOFTWARE SOLUTIONS. All rights reserved.
 * This file is the property of XTREME SOFTWARE SOLUTIONS.
 */
package com.xss.it.juxviewer.view;

import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;

/**
 * Conversion of {@link PageBitmap} to {@link WritableImage}. A writable image may be made and filled on any thread
 * while it is not shown, so the conversion runs on the worker that rendered the page.
 */
final class Bitmaps {

    /**
     * Utility class, not instantiable.
     */
    private Bitmaps() {
    }

    /**
     * Copies the pixels of a render into a new image.
     *
     * @param bmp the render
     * @return the image, or null for an empty render
     */
    static WritableImage toImage(PageBitmap bmp) {
        if (bmp == null || bmp.width() <= 0 || bmp.height() <= 0 || bmp.bgra() == null) {
            return null;
        }
        /*
         * Counted in long: a width times a height times four can pass the largest int, and an engine that answered
         * fewer bytes than the size says would make the pixel writer read past the end of the array.
         */
        if ((long) bmp.width() * 4 > Integer.MAX_VALUE
                || (long) bmp.width() * bmp.height() * 4 > bmp.bgra().length) {
            return null;
        }
        WritableImage img = new WritableImage(bmp.width(), bmp.height());
        img.getPixelWriter().setPixels(0, 0, bmp.width(), bmp.height(), PixelFormat.getByteBgraInstance(),
                bmp.bgra(), 0, bmp.width() * 4);
        return img;
    }
}
