/*
 * ThumbnailLabels.java - module: viewer - author: XDSSWAR
 * The texts of the thumbnails panel, supplied translated by the application.
 *
 * Copyright (c) XTREME SOFTWARE SOLUTIONS. All rights reserved.
 * This file is the property of XTREME SOFTWARE SOLUTIONS.
 */
package com.xss.it.juxviewer.view;

/**
 * The texts of the thumbnails panel.
 *
 * @param size the size slider's tooltip
 */
public record ThumbnailLabels(String size) {

    /**
     * English, until the application sets its own.
     */
    public static final ThumbnailLabels ENGLISH = new ThumbnailLabels("Thumbnail size");
}
