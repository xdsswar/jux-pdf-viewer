/*
 * PasswordHandler.java - module: viewer - author: XDSSWAR
 * Asks for the password of a protected file.
 *
 * Copyright (c) XTREME SOFTWARE SOLUTIONS. All rights reserved.
 * This file is the property of XTREME SOFTWARE SOLUTIONS.
 */
package xss.it.juxviewer;

import java.util.concurrent.CompletableFuture;

/**
 * Asks for the password of a protected file. Set one with {@link JuxPdfViewer#setPasswordHandler} to use your own
 * dialog; without one the viewer shows its own.
 */
@FunctionalInterface
public interface PasswordHandler {

    /**
     * Asks for a password. Called on the FX thread.
     *
     * @param name  the document's name
     * @param wrong true when the password given before did not open it
     * @return completes with the password, or with null to give up
     */
    CompletableFuture<String> ask(String name, boolean wrong);
}
