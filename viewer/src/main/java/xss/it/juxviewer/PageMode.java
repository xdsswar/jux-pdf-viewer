/*
 * PageMode.java - module: viewer - author: XDSSWAR
 * How the pages follow one another.
 *
 * Copyright (c) XTREME SOFTWARE SOLUTIONS. All rights reserved.
 * This file is the property of XTREME SOFTWARE SOLUTIONS.
 */
package xss.it.juxviewer;

/**
 * How the pages follow one another.
 */
public enum PageMode {
    /**
     * Every page under the one before, scrolled through as one long strip.
     */
    CONTINUOUS,
    /**
     * One page (or one spread) at a time; scrolling past its end turns to the next.
     */
    SINGLE
}
