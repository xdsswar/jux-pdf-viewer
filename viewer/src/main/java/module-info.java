/*
 * module-info.java - module: viewer - author: XDSSWAR
 * The JuxPdfViewer control.
 *
 * Copyright (c) XTREME SOFTWARE SOLUTIONS. All rights reserved.
 * This file is the property of XTREME SOFTWARE SOLUTIONS.
 */

/**
 * A PDF viewer control for JavaFX, built on jux-pdf. The API is the package {@code xss.it.juxviewer}; everything
 * under {@code com.xss.it.juxviewer} is internal and not exported.
 */
module xss.it.juxviewer {
    /*
     * The control is a JavaFX node, so a host gets JavaFX with it. jux-pdf stays out of the API.
     */
    requires transitive javafx.controls;
    requires xss.it.pdf;

    exports xss.it.juxviewer;

    /*
     * The stylesheets are read by the JavaFX CSS loader, which lives in javafx.graphics.
     */
    opens com.xss.it.juxviewer.skin to javafx.graphics;
    opens com.xss.it.juxviewer.list to javafx.graphics;
}
