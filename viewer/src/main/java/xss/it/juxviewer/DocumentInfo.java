/*
 * DocumentInfo.java - module: viewer - author: XDSSWAR
 * What the viewer knows about the document it shows.
 *
 * Copyright (c) XTREME SOFTWARE SOLUTIONS. All rights reserved.
 * This file is the property of XTREME SOFTWARE SOLUTIONS.
 */
package xss.it.juxviewer;

import java.nio.file.Path;
import java.time.ZonedDateTime;

/**
 * The document a {@link JuxPdfViewer} shows: where it came from, its metadata and what it allows. Text fields the
 * file leaves out are empty strings, dates it leaves out (or writes wrongly) are null.
 *
 * @param name             the file name, or the name given with the bytes
 * @param path             the file, null for a document opened from bytes
 * @param fileSize         size in bytes
 * @param pageCount        number of pages
 * @param pageWidth        width of the first page in points (1/72 inch), as displayed
 * @param pageHeight       height of the first page in points, as displayed
 * @param version          the PDF version ("1.7")
 * @param title            the title
 * @param author           the author
 * @param subject          the subject
 * @param keywords         the keywords
 * @param creator          the program that made the original document
 * @param producer         the program that wrote the PDF
 * @param created          when it was made
 * @param modified         when it was last changed
 * @param encrypted        whether the file is encrypted
 * @param printAllowed     whether the file may be printed
 * @param copyAllowed      whether its text may be copied
 */
public record DocumentInfo(String name, Path path, long fileSize, int pageCount, double pageWidth, double pageHeight,
                           String version, String title, String author, String subject, String keywords,
                           String creator, String producer, ZonedDateTime created, ZonedDateTime modified,
                           boolean encrypted, boolean printAllowed, boolean copyAllowed) {
}
