/*
 * ZoomSteps.java - module: viewer - author: XDSSWAR
 * The fixed zoom levels the zoom buttons and keys step through.
 *
 * Copyright (c) XTREME SOFTWARE SOLUTIONS. All rights reserved.
 * This file is the property of XTREME SOFTWARE SOLUTIONS.
 */
package com.xss.it.juxviewer.view;

/**
 * Zoom levels like a browser's PDF viewer: from any zoom (also a fitted one between two levels) the next step up
 * or down is the nearest level beyond it.
 */
final class ZoomSteps {

    /**
     * Smallest zoom.
     */
    static final double MIN = 0.1;
    /**
     * Largest zoom.
     */
    static final double MAX = 8.0;
    /**
     * The levels, 1.0 = 100%.
     */
    static final double[] LEVELS = {0.10, 0.25, 0.33, 0.50, 0.67, 0.75, 0.90, 1.00, 1.10, 1.25, 1.50, 1.75, 2.00,
            2.50, 3.00, 4.00, 5.00, 8.00};

    /**
     * Utility class, not instantiable.
     */
    private ZoomSteps() {
    }

    /**
     * The next level above a zoom.
     *
     * @param zoom the current zoom
     * @return the next level, or the largest
     */
    static double up(double zoom) {
        for (double level : LEVELS) {
            if (level > zoom * 1.001) {
                return level;
            }
        }
        return MAX;
    }

    /**
     * The next level below a zoom.
     *
     * @param zoom the current zoom
     * @return the next level, or the smallest
     */
    static double down(double zoom) {
        for (int i = LEVELS.length - 1; i >= 0; i--) {
            if (LEVELS[i] < zoom * 0.999) {
                return LEVELS[i];
            }
        }
        return MIN;
    }

    /**
     * Keeps a zoom between the smallest and largest.
     *
     * @param zoom the zoom
     * @return the zoom within range
     */
    static double clamp(double zoom) {
        return Double.isNaN(zoom) ? 1.0 : Math.max(MIN, Math.min(MAX, zoom));
    }
}
