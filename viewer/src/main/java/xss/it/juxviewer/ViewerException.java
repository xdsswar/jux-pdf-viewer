/*
 * ViewerException.java - module: viewer - author: XDSSWAR
 * Why a document could not be shown.
 *
 * Copyright (c) XTREME SOFTWARE SOLUTIONS. All rights reserved.
 * This file is the property of XTREME SOFTWARE SOLUTIONS.
 */
package xss.it.juxviewer;

import java.nio.file.Path;

/**
 * Thrown, or handed to the error handler of a {@link JuxPdfViewer}, when a document can not be opened.
 */
public final class ViewerException extends RuntimeException {

    /**
     * Why the document could not be opened.
     */
    public enum Reason {
        /**
         * The file needs a password and none was given.
         */
        PASSWORD_REQUIRED,
        /**
         * The password given does not open the file.
         */
        WRONG_PASSWORD,
        /**
         * The file is encrypted for a certificate, not with a password.
         */
        CERTIFICATE_REQUIRED,
        /**
         * The file is not a PDF, or is damaged past repair.
         */
        NOT_A_PDF,
        /**
         * The system refused to let the file be read.
         */
        ACCESS_DENIED,
        /**
         * The file is larger than the memory left.
         */
        TOO_LARGE,
        /**
         * Any other failure to read the file.
         */
        READ_FAILED
    }

    private final Reason reason;
    private final transient Path file;

    /**
     * Creates the exception.
     *
     * @param reason  why
     * @param file    the file, null for a document given as bytes
     * @param message the detail
     * @param cause   the failure underneath, may be null
     */
    public ViewerException(Reason reason, Path file, String message, Throwable cause) {
        super(message, cause);
        this.reason = reason;
        this.file = file;
    }

    /**
     * Why the document could not be opened.
     *
     * @return the reason
     */
    public Reason reason() {
        return reason;
    }

    /**
     * The file that failed.
     *
     * @return the file, null for a document given as bytes
     */
    public Path file() {
        return file;
    }
}
