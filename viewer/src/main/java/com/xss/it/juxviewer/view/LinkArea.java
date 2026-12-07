/*
 * LinkArea.java - module: viewer - author: XDSSWAR
 * A clickable link rectangle of a page.
 *
 * Copyright (c) XTREME SOFTWARE SOLUTIONS. All rights reserved.
 * This file is the property of XTREME SOFTWARE SOLUTIONS.
 */
package com.xss.it.juxviewer.view;

/**
 * A link of a page, in top-left points of the page as displayed.
 *
 * @param x          left edge
 * @param y          top edge
 * @param width      width
 * @param height     height
 * @param targetPage zero-based page it jumps to, -1 when it is not an internal link
 * @param uri        the address it opens, null when it is not an external link
 */
public record LinkArea(double x, double y, double width, double height, int targetPage, String uri) {

    /**
     * Tells whether a point lies on the link.
     *
     * @param px x in points
     * @param py y in points
     * @return true when inside
     */
    public boolean contains(double px, double py) {
        return px >= x && px <= x + width && py >= y && py <= y + height;
    }
}
