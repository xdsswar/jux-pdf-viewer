/*
 * PdfPrinting.java - module: viewer - author: XDSSWAR
 * Prints a document, through the native print dialog or with the choices of the viewer's own, at printer resolution.
 *
 * Copyright (c) XTREME SOFTWARE SOLUTIONS. All rights reserved.
 * This file is the property of XTREME SOFTWARE SOLUTIONS.
 */
package com.xss.it.juxviewer.view;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

import javafx.application.Platform;
import javafx.print.Collation;
import javafx.print.JobSettings;
import javafx.print.PageLayout;
import javafx.print.PageOrientation;
import javafx.print.PageRange;
import javafx.print.Paper;
import javafx.print.PrintColor;
import javafx.print.PrintResolution;
import javafx.print.PrinterAttributes;
import javafx.print.PrintSides;
import javafx.print.Printer;
import javafx.print.PrinterJob;
import javafx.scene.Node;
import javafx.scene.image.ImageView;
import javafx.scene.image.WritableImage;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.stage.Window;

/**
 * The print run of the {@link PdfView}. The dialog shows on the FX thread; the pages are rendered and handed to
 * the printer on a thread of their own (JavaFX allows printing a node that is not in a live scene from any thread),
 * so the window stays responsive while a long document prints. Only one page picture exists at a time.
 */
final class PdfPrinting {

    /**
     * Highest resolution a page is rendered at; more only makes the job larger, not the print sharper.
     */
    private static final int MAX_DPI = 300;
    /**
     * Most pixels of one page picture (48 MB as BGRA); a poster-sized page is rendered coarser.
     */
    private static final long MAX_PIXELS = 12_000_000L;
    /**
     * Most pixels of one page picture from a print dialog: 24 million (96 MB), a letter page near 600 dpi.
     */
    private static final long MAX_SHEET_PIXELS = 24_000_000L;
    /**
     * Highest resolution of a document that allows printing only at low quality (a draft), as PDF readers do.
     */
    static final int LOW_QUALITY_DPI = 150;

    /**
     * Utility class, not instantiable.
     */
    private PdfPrinting() {
    }

    /**
     * Rough size of the system's print dialog, to centre it.
     */
    private static final double SYSTEM_DIALOG_W = 560;
    private static final double SYSTEM_DIALOG_H = 480;

    /**
     * An invisible window over the middle of the owner, to own the system's print dialog: the system puts its
     * dialog at the top-left corner of its owner, which for a large window is far from where the user looks. It
     * is modal, so the viewer can't be used while the dialog is up.
     *
     * @param owner the viewer's window, may be null
     * @return the window, shown; null without an owner
     */
    private static Stage anchor(Window owner) {
        if (owner == null || !owner.isShowing()) {
            return null;
        }
        Stage anchor = new Stage(StageStyle.UTILITY);
        anchor.initOwner(owner);
        anchor.initModality(Modality.WINDOW_MODAL);
        anchor.setOpacity(0);
        anchor.setWidth(1);
        anchor.setHeight(1);
        anchor.setX(owner.getX() + Math.max(0, (owner.getWidth() - SYSTEM_DIALOG_W) / 2));
        anchor.setY(owner.getY() + Math.max(0, (owner.getHeight() - SYSTEM_DIALOG_H) / 2));
        anchor.show();
        return anchor;
    }

    /**
     * Asks for the printer and the pages, then prints.
     *
     * @param src     the document
     * @param n       its number of pages
     * @param owner   owner of the dialog
     * @param jobName name of the job in the queue
     * @param chosen  the pages the dialog starts with, zero-based; empty for every page
     * @param done    told on the FX thread when the run ends: true when every page went to the printer
     */
    static void print(PageSource src, int n, Window owner, String jobName, List<Integer> chosen,
                      Consumer<Boolean> done) {
        PrinterJob job = PrinterJob.createPrinterJob();
        if (job == null) {
            /*
             * No printer installed at all.
             */
            done.accept(false);
            return;
        }
        JobSettings settings = job.getJobSettings();
        if (jobName != null && !jobName.isBlank()) {
            settings.setJobName(jobName);
        }
        /*
         * Offering the page range lets the dialog show "Pages: from ... to ...", already set to the pages chosen
         * before (the current page, say) when the viewer's own dialog handed over.
         */
        PageRange[] offered = ranges(chosen, n);
        settings.setPageRanges(offered.length == 0 ? new PageRange[]{new PageRange(1, n)} : offered);
        Stage anchor = anchor(owner);
        boolean accepted;
        try {
            accepted = job.showPrintDialog(anchor == null ? owner : anchor);
        } finally {
            if (anchor != null) {
                anchor.hide();
            }
        }
        if (!accepted) {
            job.cancelJob();
            done.accept(false);
            return;
        }
        List<Integer> pages = chosenPages(job.getJobSettings().getPageRanges(), n);
        Thread.ofPlatform().daemon().name("jux-print").start(() -> {
            boolean completed = false;
            try {
                completed = run(job, src, pages);
            } finally {
                /*
                 * Always told, also when an error (out of memory) ended the run: the view stays "printing" until then.
                 */
                boolean result = completed;
                Platform.runLater(() -> done.accept(result));
            }
        });
    }

    /**
     * Prints with choices made beforehand (a print dialog): no native dialog. Sheets are laid out by
     * {@link PrintLayout}, exactly as the preview showed them.
     *
     * @param src      the pages
     * @param settings the choices
     * @param jobName  the name of the job in the printer queue
     * @param done     told on the FX thread whether the job completed
     */
    static void print(PageSource src, PrintLayout.Settings settings, String jobName, Consumer<Boolean> done) {
        PrinterJob job = settings.printer() == null ? null : PrinterJob.createPrinterJob(settings.printer());
        if (job == null || settings.pages().isEmpty()) {
            if (job != null) {
                job.cancelJob();
            }
            done.accept(false);
            return;
        }
        JobSettings js = job.getJobSettings();
        if (jobName != null && !jobName.isBlank()) {
            js.setJobName(jobName);
        }
        js.setCopies(Math.max(1, settings.copies()));
        js.setCollation(settings.collate() ? Collation.COLLATED : Collation.UNCOLLATED);
        PrinterAttributes attributes = settings.printer().getPrinterAttributes();
        PrintSides sides = switch (settings.sides()) {
            case LONG_EDGE -> PrintSides.DUPLEX;
            case SHORT_EDGE -> PrintSides.TUMBLE;
            case ONE -> PrintSides.ONE_SIDED;
        };
        Set<PrintSides> supported = attributes.getSupportedPrintSides();
        if (supported.contains(sides)) {
            js.setPrintSides(sides);
        } else if (sides != PrintSides.ONE_SIDED) {
            /*
             * Two-sided on a printer that flips only the other way: still printed on both sides (as the dialog's
             * count of sheets says), flipped as the printer can, instead of falling back to one side unsaid.
             */
            PrintSides other = sides == PrintSides.DUPLEX ? PrintSides.TUMBLE : PrintSides.DUPLEX;
            if (supported.contains(other)) {
                js.setPrintSides(other);
            }
        }
        /*
         * The quality chosen, when the printer offers it.
         */
        for (PrintResolution r : attributes.getSupportedPrintResolutions()) {
            if (settings.dpi() > 0 && Math.max(r.getCrossFeedResolution(), r.getFeedResolution()) == settings.dpi()) {
                js.setPrintResolution(r);
                break;
            }
        }
        if (!settings.color() && attributes.getSupportedPrintColors().contains(PrintColor.MONOCHROME)) {
            js.setPrintColor(PrintColor.MONOCHROME);
        }
        List<PrintLayout.Sheet> sheets = PrintLayout.sheets(src, settings);
        Thread.ofPlatform().daemon().name("jux-print").start(() -> {
            boolean completed = false;
            try {
                completed = runSheets(job, src, settings, sheets);
            } finally {
                /*
                 * Always told, also when an error (out of memory) ended the run: the view stays "printing" until then.
                 */
                boolean result = completed;
                Platform.runLater(() -> done.accept(result));
            }
        });
    }

    /**
     * Renders and prints every sheet, one at a time.
     *
     * @param job      the job
     * @param src      the pages
     * @param settings the choices
     * @param sheets   the sheets
     * @return true when the job completed
     */
    private static boolean runSheets(PrinterJob job, PageSource src, PrintLayout.Settings settings,
                                     List<PrintLayout.Sheet> sheets) {
        try {
            /*
             * Pictures at the chosen quality (up to 600 dpi), else at the printer's, within the memory budget.
             */
            int dpi = allowedDpi(src, settings.dpi() > 0 ? Math.max(72, Math.min(600, settings.dpi()))
                    : dpi(job.getJobSettings().getPrintResolution()));
            double perPoint = dpi / 72.0;
            for (PrintLayout.Sheet sheet : sheets) {
                PageLayout layout = PrintLayout.pageLayout(settings, sheet.landscape());
                Node node = PrintLayout.node(sheet, slot -> {
                    long pw = Math.max(1, Math.round(slot.w() * perPoint));
                    long ph = Math.max(1, Math.round(slot.h() * perPoint));
                    if (pw * ph > MAX_SHEET_PIXELS) {
                        double shrink = Math.sqrt((double) MAX_SHEET_PIXELS / (pw * ph));
                        pw = Math.max(1, (long) (pw * shrink));
                        ph = Math.max(1, (long) (ph * shrink));
                    }
                    PageBitmap bitmap = src.render(slot.page(), (int) pw, (int) ph);
                    return bitmap == null ? null : Bitmaps.toImage(settings.color() ? bitmap
                            : PrintLayout.grey(bitmap));
                });
                /*
                 * The node is laid out on the whole sheet; the printer draws from the printable area's corner.
                 */
                node.setTranslateX(-layout.getLeftMargin());
                node.setTranslateY(-layout.getTopMargin());
                if (!job.printPage(layout, node)) {
                    job.cancelJob();
                    return false;
                }
            }
            return job.endJob();
        } catch (RuntimeException | OutOfMemoryError failed) {
            /*
             * A page picture too large for the memory left ends the job cleanly instead of leaving it open.
             */
            job.cancelJob();
            return false;
        }
    }

    /**
     * Pages as the ranges a print dialog takes: runs of following pages, one-based. Pages past the end are left out.
     *
     * @param pages zero-based pages, in order
     * @param n     number of pages
     * @return the ranges, empty when no page is left
     */
    static PageRange[] ranges(List<Integer> pages, int n) {
        List<PageRange> out = new ArrayList<>();
        int start = -1;
        int end = -1;
        for (int p : pages) {
            if (p < 0 || p >= n) {
                continue;
            }
            if (start >= 0 && p == end + 1) {
                end = p;
                continue;
            }
            if (start >= 0) {
                out.add(new PageRange(start + 1, end + 1));
            }
            start = p;
            end = p;
        }
        if (start >= 0) {
            out.add(new PageRange(start + 1, end + 1));
        }
        return out.toArray(PageRange[]::new);
    }

    /**
     * The pages the user chose, zero-based and in order.
     *
     * @param ranges the ranges of the dialog (one-based), null or empty for all
     * @param n      number of pages
     * @return the page indices
     */
    static List<Integer> chosenPages(PageRange[] ranges, int n) {
        List<Integer> out = new ArrayList<>();
        if (ranges == null || ranges.length == 0) {
            for (int i = 0; i < n; i++) {
                out.add(i);
            }
            return out;
        }
        for (PageRange r : ranges) {
            for (int p = Math.max(1, r.getStartPage()); p <= Math.min(n, r.getEndPage()); p++) {
                out.add(p - 1);
            }
        }
        return out;
    }

    /**
     * Renders and sends every page.
     *
     * @param job   the job, after its dialog
     * @param src   the document
     * @param pages the pages to print
     * @return true when the job ended normally
     */
    private static boolean run(PrinterJob job, PageSource src, List<Integer> pages) {
        try {
            Printer printer = job.getPrinter();
            JobSettings settings = job.getJobSettings();
            Paper paper = settings.getPageLayout().getPaper();
            int dpi = allowedDpi(src, dpi(settings.getPrintResolution()));
            for (int page : pages) {
                /*
                 * A page without a usable size prints as a letter page rather than as an endless picture.
                 */
                double w = PrintLayout.pageWidth(src, page);
                double h = PrintLayout.pageHeight(src, page);
                /*
                 * A wide page goes on landscape paper; the printer turns it.
                 */
                PageOrientation orientation = w > h ? PageOrientation.LANDSCAPE : PageOrientation.PORTRAIT;
                PageLayout layout = printer.createPageLayout(paper, orientation, Printer.MarginType.DEFAULT);
                double areaW = layout.getPrintableWidth();
                double areaH = layout.getPrintableHeight();
                double fit = Math.min(areaW / w, areaH / h);
                double outW = w * fit;
                double outH = h * fit;
                /*
                 * Pixels for the printed size at the chosen resolution (sizes on paper are in points).
                 */
                double perPoint = dpi / 72.0;
                long pw = Math.max(1, Math.round(outW * perPoint));
                long ph = Math.max(1, Math.round(outH * perPoint));
                if (pw * ph > MAX_PIXELS) {
                    double shrink = Math.sqrt((double) MAX_PIXELS / (pw * ph));
                    pw = Math.max(1, (long) (pw * shrink));
                    ph = Math.max(1, (long) (ph * shrink));
                }
                WritableImage img = Bitmaps.toImage(src.render(page, (int) pw, (int) ph));
                if (img == null) {
                    continue;
                }
                ImageView view = new ImageView(img);
                view.setSmooth(true);
                view.setFitWidth(outW);
                view.setFitHeight(outH);
                if (!job.printPage(layout, view)) {
                    job.cancelJob();
                    return false;
                }
            }
            return job.endJob();
        } catch (RuntimeException | OutOfMemoryError failed) {
            /*
             * A page picture too large for the memory left ends the job cleanly instead of leaving it open.
             */
            job.cancelJob();
            return false;
        }
    }

    /**
     * The resolution a document lets its pages print at: the one wanted, or at most {@value #LOW_QUALITY_DPI} when
     * the document allows only low-quality printing.
     *
     * @param src  the document
     * @param want the resolution wanted, dots per inch
     * @return dots per inch
     */
    static int allowedDpi(PageSource src, int want) {
        return src.printHighQuality() ? want : Math.min(want, LOW_QUALITY_DPI);
    }

    /**
     * The resolution pages are rendered at: the printer's, at most {@value #MAX_DPI}, at least 150.
     *
     * @param resolution the resolution of the job, may be null
     * @return dots per inch
     */
    private static int dpi(PrintResolution resolution) {
        int asked = resolution == null ? MAX_DPI : Math.max(resolution.getCrossFeedResolution(),
                resolution.getFeedResolution());
        return Math.max(150, Math.min(MAX_DPI, asked));
    }
}
