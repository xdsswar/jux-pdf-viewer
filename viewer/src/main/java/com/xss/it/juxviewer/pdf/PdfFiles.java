/*
 * PdfFiles.java - module: viewer - author: XDSSWAR
 * Reads PDF files with jux-pdf and turns its failures into ViewerException reasons.
 *
 * Copyright (c) XTREME SOFTWARE SOLUTIONS. All rights reserved.
 * This file is the property of XTREME SOFTWARE SOLUTIONS.
 */
package com.xss.it.juxviewer.pdf;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;

import xss.it.juxviewer.ViewerException;
import xss.it.juxviewer.ViewerException.Reason;
import xss.it.pdf.PdfDocument;
import xss.it.pdf.exceptions.PdfCertificateRequiredException;
import xss.it.pdf.exceptions.PdfException;
import xss.it.pdf.exceptions.PdfParseException;
import xss.it.pdf.exceptions.PdfPasswordException;

/**
 * The one way the viewer reads a PDF.
 * <p>
 * The file's bytes are read here and handed to jux-pdf, rather than letting it open the path: a document opened from
 * a path keeps a hold on the file, and on Windows another program could not write over a file the viewer shows.
 */
public final class PdfFiles {

    private PdfFiles() {
    }

    /**
     * Reads a whole file.
     *
     * @param path the file
     * @return its bytes
     * @throws ViewerException when it can not be read
     */
    public static byte[] read(Path path) {
        if (Files.isDirectory(path)) {
            throw new ViewerException(Reason.READ_FAILED, path, "Not a file: " + path, null);
        }
        /*
         * No check that the file exists first: a file the system won't let us see answers "no such file" to that
         * check, and the read below tells the two apart.
         */
        try {
            return Files.readAllBytes(path);
        } catch (NoSuchFileException e) {
            throw new ViewerException(Reason.READ_FAILED, path, "No such file: " + path, e);
        } catch (AccessDeniedException e) {
            throw new ViewerException(Reason.ACCESS_DENIED, path, "Access denied: " + path, e);
        } catch (IOException e) {
            throw new ViewerException(Reason.READ_FAILED, path, e.getMessage(), e);
        } catch (OutOfMemoryError e) {
            /*
             * Over 2 GB, or more than the memory left. The failed allocation held nothing, so the program goes on.
             */
            throw new ViewerException(Reason.TOO_LARGE, path, "The file is too large to open", e);
        }
    }

    /**
     * Opens a document from its bytes.
     *
     * @param bytes    the file's bytes
     * @param password the password, null or empty for none
     * @param path     the file, for messages; null for a document given as bytes
     * @return the document; the caller closes it
     * @throws ViewerException when it can not be opened
     */
    public static PdfDocument load(byte[] bytes, String password, Path path) {
        try {
            return password == null || password.isEmpty()
                    ? PdfDocument.load(bytes)
                    : PdfDocument.load(bytes, password);
        } catch (PdfException e) {
            throw map(e, password != null && !password.isEmpty(), path);
        } catch (StackOverflowError e) {
            /*
             * A crafted file can nest objects deep enough to overflow the parser.
             */
            throw new ViewerException(Reason.NOT_A_PDF, path, "The file is damaged", e);
        }
    }

    /**
     * Turns a jux-pdf failure into a reason.
     */
    private static ViewerException map(PdfException e, boolean hadPassword, Path path) {
        if (e instanceof PdfCertificateRequiredException) {
            return new ViewerException(Reason.CERTIFICATE_REQUIRED, path, e.getMessage(), e);
        }
        if (e instanceof PdfPasswordException) {
            return new ViewerException(hadPassword ? Reason.WRONG_PASSWORD : Reason.PASSWORD_REQUIRED, path,
                    e.getMessage(), e);
        }
        if (e instanceof PdfParseException) {
            return new ViewerException(Reason.NOT_A_PDF, path, e.getMessage(), e);
        }
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof AccessDeniedException) {
                return new ViewerException(Reason.ACCESS_DENIED, path, e.getMessage(), e);
            }
            if (t instanceof NoSuchFileException) {
                return new ViewerException(Reason.READ_FAILED, path, e.getMessage(), e);
            }
        }
        return new ViewerException(Reason.READ_FAILED, path, e.getMessage(), e);
    }
}
