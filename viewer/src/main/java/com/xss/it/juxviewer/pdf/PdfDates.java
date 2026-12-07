/*
 * PdfDates.java - module: viewer - author: XDSSWAR
 * Reads the dates PDF files write ("D:20261102105301-05'00'").
 *
 * Copyright (c) XTREME SOFTWARE SOLUTIONS. All rights reserved.
 * This file is the property of XTREME SOFTWARE SOLUTIONS.
 */
package com.xss.it.juxviewer.pdf;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * PDF dates. A file may write only part of a date ("D:2026") or none at all; what can't be read is answered as null,
 * never as a wrong date.
 */
public final class PdfDates {

    /**
     * Year, then optional month, day, hours, minutes, seconds and offset.
     */
    private static final Pattern DATE = Pattern.compile(
            "D?:?(\\d{4})(\\d{2})?(\\d{2})?(\\d{2})?(\\d{2})?(\\d{2})?([Zz+\\-])?(\\d{2})?'?(\\d{2})?'?");

    private PdfDates() {
    }

    /**
     * Reads a PDF date.
     *
     * @param pdf the date as written in the file, may be null
     * @return the moment in this computer's time zone, null when it can't be read
     */
    public static ZonedDateTime parse(String pdf) {
        if (pdf == null || pdf.isBlank()) {
            return null;
        }
        Matcher m = DATE.matcher(pdf.strip());
        /*
         * The whole text, not its start: "2026-05-01T10:00" would otherwise read as a year with the offset -05.
         */
        if (!m.matches()) {
            return null;
        }
        try {
            LocalDateTime local = LocalDateTime.of(Integer.parseInt(m.group(1)), part(m.group(2), 1),
                    part(m.group(3), 1), part(m.group(4), 0), part(m.group(5), 0), part(m.group(6), 0));
            String sign = m.group(7);
            if (sign == null) {
                /*
                 * No offset written: the file means local time where it was made, taken as this computer's.
                 */
                return local.atZone(ZoneId.systemDefault());
            }
            ZoneOffset offset = ZoneOffset.UTC;
            if ("+".equals(sign) || "-".equals(sign)) {
                int hours = part(m.group(8), 0);
                int minutes = part(m.group(9), 0);
                offset = "-".equals(sign)
                        ? ZoneOffset.ofHoursMinutes(-hours, -minutes)
                        : ZoneOffset.ofHoursMinutes(hours, minutes);
            }
            return local.atOffset(offset).atZoneSameInstant(ZoneId.systemDefault());
        } catch (RuntimeException damaged) {
            /*
             * A month 13, an hour 25.
             */
            return null;
        }
    }

    private static int part(String text, int fallback) {
        return text == null ? fallback : Integer.parseInt(text);
    }
}
