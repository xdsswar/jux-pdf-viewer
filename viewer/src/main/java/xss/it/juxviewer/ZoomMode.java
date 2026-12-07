/*
 * ZoomMode.java - module: viewer - author: XDSSWAR
 * How the viewer decides its zoom.
 *
 * Copyright (c) XTREME SOFTWARE SOLUTIONS. All rights reserved.
 * This file is the property of XTREME SOFTWARE SOLUTIONS.
 */
package xss.it.juxviewer;

/**
 * How the zoom of a {@link JuxPdfViewer} is decided.
 */
public enum ZoomMode {
    /**
     * The widest page fills the width with the view, and keeps filling it as the view is resized.
     */
    FIT_WIDTH,
    /**
     * The largest page fits the view entirely.
     */
    FIT_PAGE,
    /**
     * A fixed factor, set with {@link JuxPdfViewer#setZoom(double)}.
     */
    CUSTOM
}
