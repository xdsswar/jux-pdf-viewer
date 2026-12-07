/*
 * OutlineItem.java - module: viewer - author: XDSSWAR
 * One bookmark of a document.
 *
 * Copyright (c) XTREME SOFTWARE SOLUTIONS. All rights reserved.
 * This file is the property of XTREME SOFTWARE SOLUTIONS.
 */
package com.xss.it.juxviewer.view;

import java.util.List;

/**
 * A bookmark and the bookmarks below it.
 *
 * @param title    the title shown
 * @param page     zero-based page it jumps to, -1 when it has none
 * @param children the bookmarks nested under it
 */
public record OutlineItem(String title, int page, List<OutlineItem> children) {

    /**
     * Copies the children so the record stays unchanged.
     */
    public OutlineItem {
        children = children == null ? List.of() : List.copyOf(children);
        title = title == null ? "" : title;
    }
}
