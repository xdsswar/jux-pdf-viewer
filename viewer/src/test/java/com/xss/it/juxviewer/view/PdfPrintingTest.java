/*
 * PdfPrintingTest.java - module: viewer - author: XDSSWAR
 * The pages handed to and taken from the system's print dialog.
 *
 * Copyright (c) XTREME SOFTWARE SOLUTIONS. All rights reserved.
 * This file is the property of XTREME SOFTWARE SOLUTIONS.
 */
package com.xss.it.juxviewer.view;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Arrays;
import java.util.List;

import javafx.print.PageRange;

import org.junit.jupiter.api.Test;

/**
 * The current page offered to the system's dialog comes back as the same page.
 */
class PdfPrintingTest {

    @Test
    void offersRunsOfPagesOneBased() {
        PageRange[] ranges = PdfPrinting.ranges(List.of(0, 1, 2, 5, 7, 8), 10);
        assertEquals("[1-3, 6-6, 8-9]", Arrays.toString(Arrays.stream(ranges)
                .map(r -> r.getStartPage() + "-" + r.getEndPage()).toArray()));
    }

    @Test
    void theCurrentPageComesBackAsItself() {
        PageRange[] offered = PdfPrinting.ranges(List.of(4), 660);
        assertEquals(List.of(4), PdfPrinting.chosenPages(offered, 660));
    }

    @Test
    void leavesOutPagesPastTheEnd() {
        assertEquals(0, PdfPrinting.ranges(List.of(12), 10).length);
        assertEquals(List.of(0, 1, 2), PdfPrinting.chosenPages(new PageRange[0], 3));
    }
}
