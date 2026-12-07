/*
 * ViewerTheme.java - module: viewer - author: XDSSWAR
 * Light, dark, or as the system is set.
 *
 * Copyright (c) XTREME SOFTWARE SOLUTIONS. All rights reserved.
 * This file is the property of XTREME SOFTWARE SOLUTIONS.
 */
package xss.it.juxviewer;

/**
 * The colours of a {@link JuxPdfViewer}. The pages themselves are always drawn as printed.
 */
public enum ViewerTheme {
    /**
     * Light colours.
     */
    LIGHT,
    /**
     * Dark colours.
     */
    DARK,
    /**
     * Light or dark as the operating system is set, following it when it changes.
     */
    SYSTEM
}
