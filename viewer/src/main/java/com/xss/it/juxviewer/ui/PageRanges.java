/*
 * PageRanges.java - module: viewer - author: XDSSWAR
 * Reads page range texts such as "1-3, 5, 8-".
 *
 * Copyright (c) XTREME SOFTWARE SOLUTIONS. All rights reserved.
 * This file is the property of XTREME SOFTWARE SOLUTIONS.
 */
package com.xss.it.juxviewer.ui;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Page ranges as people type them, 1-based, turned into zero-based page indexes in the order written.
 * <p>
 * Terms are separated by commas, semicolons or blanks: {@code 5}, {@code 1-3}, {@code 8-} (to the end), {@code -4}
 * (from the start), {@code 5-3} (backwards), {@code last}, {@code 3-last}, {@code odd}, {@code even}, {@code all}.
 * The Spanish words are understood too: {@code impares}, {@code pares}, {@code todas}, {@code última}.
 * An empty text means every page. Blanks around a dash count on both sides or not at all: {@code 1 - 3} is one range,
 * {@code 10 -3} is page 10 then pages 1 to 3.
 */
public final class PageRanges {

    private PageRanges() {
    }

    /**
     * Thrown for a text that is not a page range, or names a page the document does not have.
     */
    public static final class Invalid extends IllegalArgumentException {

        /**
         * Creates the exception.
         *
         * @param message what is wrong
         */
        Invalid(String message) {
            super(message);
        }
    }

    /**
     * Reads a page range text.
     *
     * @param text      what was typed; null or blank for every page
     * @param pageCount pages of the document
     * @return zero-based page indexes in the order written
     * @throws Invalid when the text is not a range of this document
     */
    public static List<Integer> parse(String text, int pageCount) {
        String source = text == null ? "" : text;
        if (source.isBlank()) {
            return all(pageCount);
        }
        List<Integer> pages = new ArrayList<>();
        int to = source.length();
        int i = 0;
        boolean anyTerm = false;
        while (i < to) {
            char c = source.charAt(i);
            if (separator(c)) {
                i++;
                continue;
            }
            anyTerm = true;
            int atomEnd = atomEnd(source, i, to);
            String first = source.substring(i, atomEnd);
            i = skipBlanks(source, atomEnd, to);
            boolean dash = i < to && source.charAt(i) == '-';
            if (dash && i > atomEnd && !first.isEmpty() && !endsTerm(source, i + 1, to)) {
                dash = false;
            }
            String second = null;
            if (dash) {
                i = skipBlanks(source, i + 1, to);
                int secondEnd = atomEnd(source, i, to);
                second = source.substring(i, secondEnd);
                i = secondEnd;
            } else {
                i = atomEnd;
            }
            if (i < to && !separator(source.charAt(i))) {
                throw new Invalid("Unexpected character '" + source.charAt(i) + "'");
            }
            if (first.isEmpty() && !dash) {
                throw new Invalid("Unexpected character '" + c + "'");
            }
            addTerm(pages, first, dash, second, pageCount);
        }
        if (!anyTerm) {
            throw new Invalid("No pages given");
        }
        return pages;
    }

    /**
     * Every page of a document.
     *
     * @param pageCount pages of the document
     * @return 0 to pageCount - 1
     */
    public static List<Integer> all(int pageCount) {
        List<Integer> pages = new ArrayList<>(pageCount);
        for (int i = 0; i < pageCount; i++) {
            pages.add(i);
        }
        return pages;
    }

    private static void addTerm(List<Integer> pages, String first, boolean dash, String second, int pageCount) {
        String word = first.toLowerCase(Locale.ROOT);
        if (!dash) {
            switch (word) {
                case "all", "todas" -> pages.addAll(all(pageCount));
                case "odd", "impares" -> {
                    if (pageCount == 0) {
                        throw new Invalid("The document has no pages");
                    }
                    for (int p = 0; p < pageCount; p += 2) {
                        pages.add(p);
                    }
                }
                case "even", "pares" -> {
                    if (pageCount < 2) {
                        throw new Invalid("The document has no even pages");
                    }
                    for (int p = 1; p < pageCount; p += 2) {
                        pages.add(p);
                    }
                }
                default -> pages.add(page(word, pageCount) - 1);
            }
            return;
        }
        if (pageCount == 0) {
            throw new Invalid("The document has no pages");
        }
        int from = first.isEmpty() ? 1 : page(word, pageCount);
        int to = second.isEmpty() ? pageCount : page(second.toLowerCase(Locale.ROOT), pageCount);
        int step = from <= to ? 1 : -1;
        for (int p = from; ; p += step) {
            pages.add(p - 1);
            if (p == to) {
                break;
            }
        }
    }

    private static int page(String atom, int pageCount) {
        if (atom.equals("last") || atom.equals("end") || atom.equals("última") || atom.equals("ultima")) {
            if (pageCount == 0) {
                throw new Invalid("The document has no pages");
            }
            return pageCount;
        }
        int number;
        try {
            number = Integer.parseInt(atom);
        } catch (NumberFormatException e) {
            throw new Invalid("Not a page number: " + atom);
        }
        if (number < 1 || number > pageCount) {
            throw new Invalid("Page " + number + " is outside 1-" + pageCount);
        }
        return number;
    }

    private static boolean separator(char c) {
        return c == ',' || c == ';' || Character.isWhitespace(c);
    }

    private static boolean endsTerm(String text, int i, int to) {
        return i >= to || separator(text.charAt(i));
    }

    private static int atomEnd(String text, int i, int to) {
        while (i < to && Character.isLetterOrDigit(text.charAt(i))) {
            i++;
        }
        return i;
    }

    private static int skipBlanks(String text, int i, int to) {
        while (i < to && Character.isWhitespace(text.charAt(i))) {
            i++;
        }
        return i;
    }
}
