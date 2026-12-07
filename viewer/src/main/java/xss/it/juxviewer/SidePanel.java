/*
 * SidePanel.java - module: viewer - author: XDSSWAR
 * The panel shown beside the pages.
 *
 * Copyright (c) XTREME SOFTWARE SOLUTIONS. All rights reserved.
 * This file is the property of XTREME SOFTWARE SOLUTIONS.
 */
package xss.it.juxviewer;

/**
 * The panel shown on the left of the pages.
 */
public enum SidePanel {
    /**
     * No panel.
     */
    NONE,
    /**
     * Small pictures of the pages.
     */
    THUMBNAILS,
    /**
     * The bookmarks of the document.
     */
    OUTLINE,
    /**
     * The layers (optional content) of the document, each shown or hidden on screen.
     */
    LAYERS,
    /**
     * The files attached to the document.
     */
    ATTACHMENTS
}
