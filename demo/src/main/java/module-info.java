/*
 * module-info.java - module: demo - author: XDSSWAR
 * The demo window of JuxPdfViewer.
 *
 * Copyright (c) XTREME SOFTWARE SOLUTIONS. All rights reserved.
 * This file is the property of XTREME SOFTWARE SOLUTIONS.
 */

/**
 * A window hosting the viewer, built against its public API only.
 */
module xss.it.juxviewer.demo {
    requires xss.it.juxviewer;

    /*
     * JavaFX makes the Application through reflection.
     */
    exports xss.it.juxviewer.demo to javafx.graphics;
}
