/*
 * PdfDatesTest.java - module: viewer - author: XDSSWAR
 * Reading the dates written in PDF files.
 *
 * Copyright (c) XTREME SOFTWARE SOLUTIONS. All rights reserved.
 * This file is the property of XTREME SOFTWARE SOLUTIONS.
 */
package com.xss.it.juxviewer.pdf;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;

import org.junit.jupiter.api.Test;

/**
 * Dates as files write them, and texts that must give no date rather than a wrong one.
 */
class PdfDatesTest {

    @Test
    void readsAFullDateWithItsOffset() {
        ZonedDateTime date = PdfDates.parse("D:20260501103000+05'30'");
        assertNotNull(date);
        assertEquals(OffsetDateTime.of(2026, 5, 1, 10, 30, 0, 0, ZoneOffset.ofHoursMinutes(5, 30)).toInstant(),
                date.toInstant());
    }

    @Test
    void readsUtcAndPartialDates() {
        assertEquals(OffsetDateTime.of(2026, 5, 1, 0, 0, 0, 0, ZoneOffset.UTC).toInstant(),
                PdfDates.parse("D:20260501000000Z").toInstant());
        assertEquals(2026, PdfDates.parse("D:2026").getYear());
    }

    @Test
    void givesNoDateForTextsItCannotRead() {
        assertNull(PdfDates.parse(null));
        assertNull(PdfDates.parse(""));
        assertNull(PdfDates.parse("D:20261301"));
        assertNull(PdfDates.parse("2026-05-01T10:00"));
    }
}
