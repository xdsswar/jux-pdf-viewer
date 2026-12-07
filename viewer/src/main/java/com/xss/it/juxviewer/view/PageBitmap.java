/*
 * PageBitmap.java - module: viewer - author: XDSSWAR
 * A rendered page (or region) as pixels JavaFX can take.
 *
 * Copyright (c) XTREME SOFTWARE SOLUTIONS. All rights reserved.
 * This file is the property of XTREME SOFTWARE SOLUTIONS.
 */
package com.xss.it.juxviewer.view;

/**
 * Pixels of a render.
 *
 * @param width  width in pixels
 * @param height height in pixels
 * @param bgra   four bytes per pixel, blue first, tightly packed, not premultiplied, top row first
 */
public record PageBitmap(int width, int height, byte[] bgra) {
}
