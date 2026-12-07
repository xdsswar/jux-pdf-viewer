/*
 * TextChar.java - module: viewer - author: XDSSWAR
 * One character of a page with its box.
 *
 * Copyright (c) XTREME SOFTWARE SOLUTIONS. All rights reserved.
 * This file is the property of XTREME SOFTWARE SOLUTIONS.
 */
package com.xss.it.juxviewer.view;

/**
 * A character and the box it occupies, in top-left points of the page as displayed.
 *
 * @param codePoint the Unicode code point
 * @param x         left edge
 * @param y         top edge
 * @param width     width
 * @param height    height
 */
public record TextChar(int codePoint, double x, double y, double width, double height) {
}
