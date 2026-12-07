/*
 * Spread.java - module: viewer - author: XDSSWAR
 * How many pages sit side by side.
 *
 * Copyright (c) XTREME SOFTWARE SOLUTIONS. All rights reserved.
 * This file is the property of XTREME SOFTWARE SOLUTIONS.
 */
package xss.it.juxviewer;

/**
 * How many pages sit side by side.
 */
public enum Spread {
    /**
     * One page per row.
     */
    NONE,
    /**
     * Two pages per row: 1-2, 3-4...
     */
    TWO,
    /**
     * A cover alone, then two pages per row: 1, 2-3, 4-5..., as a book lies open.
     */
    COVER
}
