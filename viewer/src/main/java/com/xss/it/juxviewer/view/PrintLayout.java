/*
 * PrintLayout.java - module: viewer - author: XDSSWAR
 * Where every page goes on the printed sheets: paper, orientation, margins, pages per sheet and scale.
 *
 * Copyright (c) XTREME SOFTWARE SOLUTIONS. All rights reserved.
 * This file is the property of XTREME SOFTWARE SOLUTIONS.
 */
package com.xss.it.juxviewer.view;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import javafx.print.PageLayout;
import javafx.print.PageOrientation;
import javafx.print.Paper;
import javafx.print.Printer;
import javafx.scene.Node;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.Pane;
import javafx.scene.shape.Rectangle;

/**
 * One arithmetic for the print preview and the print itself, so what the preview shows is what comes out. All sizes
 * are in points (1/72 inch), the unit of JavaFX's paper and of PDF pages. A sheet holds one or more pages in a grid
 * inside its printable area; each page is fitted, shown at its actual size, or scaled, and centred in its cell.
 */
public final class PrintLayout {

    /**
     * How the sheet is turned.
     */
    public enum Orientation {
        /**
         * Follows the first page of each sheet: a wide page prints on landscape paper.
         */
        AUTO,
        /**
         * Always portrait.
         */
        PORTRAIT,
        /**
         * Always landscape.
         */
        LANDSCAPE
    }

    /**
     * How much paper is left around the printed area (as in a browser's print dialog).
     */
    public enum Margins {
        /**
         * The printer's usual margins.
         */
        DEFAULT,
        /**
         * No margins: the whole sheet (the printer still cannot print its own unprintable edge).
         */
        NONE,
        /**
         * As little as the printer can do.
         */
        MINIMUM,
        /**
         * The four margins given in {@link Settings#customMargins()}.
         */
        CUSTOM
    }

    /**
     * Printing on both sides of the paper.
     */
    public enum Sides {
        /**
         * One side only.
         */
        ONE,
        /**
         * Both sides, turned over the long edge (like a book).
         */
        LONG_EDGE,
        /**
         * Both sides, turned over the short edge (like a notepad).
         */
        SHORT_EDGE
    }

    /**
     * How big each page prints.
     */
    public enum Scale {
        /**
         * As large as fits the printable area (inside the margins).
         */
        FIT,
        /**
         * As large as fits the whole paper, margins ignored (the printer may cut its unprintable edge).
         */
        FIT_PAPER,
        /**
         * Its true size (a page larger than its place is cut at the edges).
         */
        ACTUAL,
        /**
         * A percentage of its true size.
         */
        CUSTOM
    }

    /**
     * The pages per sheet offered, and the grid of each: columns and rows on a portrait sheet.
     */
    public static final int[] PAGES_PER_SHEET = {1, 2, 4, 6, 9, 16};

    /**
     * Space between the pages of a sheet holding several, in points.
     */
    private static final double GUTTER = 6;
    /**
     * Margin used when no printer can tell its own (no printer installed), in points: half an inch.
     */
    private static final double FALLBACK_MARGIN = 36;

    /**
     * Everything the print dialog decides.
     *
     * @param printer       the printer, null when none is installed (the preview still works)
     * @param paper         the paper
     * @param pages         zero-based pages to print, in order
     * @param copies        number of copies, at least 1
     * @param collate       true to print whole copies one after the other
     * @param orientation   how the sheet is turned
     * @param color         false to print in shades of grey
     * @param margins       how much paper is left around
     * @param scale         how big each page prints
     * @param scalePercent  the percentage for {@link Scale#CUSTOM}
     * @param pagesPerSheet 1, 2, 4, 6, 9 or 16
     * @param sides         one side, or both and how the sheet turns
     * @param customMargins top, right, bottom and left margins in points, for {@link Margins#CUSTOM}
     * @param dpi           the print quality in dots per inch, 0 for the printer's own
     */
    public record Settings(Printer printer, Paper paper, List<Integer> pages, int copies, boolean collate,
                           Orientation orientation, boolean color, Margins margins, Scale scale, int scalePercent,
                           int pagesPerSheet, Sides sides, double[] customMargins, int dpi) {
    }

    /**
     * One page placed on a sheet.
     *
     * @param page zero-based page index
     * @param x    left edge on the sheet, points
     * @param y    top edge on the sheet, points
     * @param w    width on the sheet, points
     * @param h    height on the sheet, points
     * @param clipX left edge of the page's cell (a page larger than its cell is cut to it)
     * @param clipY top edge of the cell
     * @param clipW width of the cell
     * @param clipH height of the cell
     */
    public record Slot(int page, double x, double y, double w, double h, double clipX, double clipY, double clipW,
                       double clipH) {
    }

    /**
     * One printed sheet.
     *
     * @param width     sheet width, points (already turned)
     * @param height    sheet height, points
     * @param landscape true when the sheet is turned
     * @param slots     the pages on it
     */
    public record Sheet(double width, double height, boolean landscape, List<Slot> slots) {
    }

    /**
     * Utility class, not instantiable.
     */
    private PrintLayout() {
    }

    /**
     * Works out every sheet.
     *
     * @param source   the pages (their sizes)
     * @param settings the choices
     * @return the sheets in printing order (one copy)
     */
    public static List<Sheet> sheets(PageSource source, Settings settings) {
        List<Sheet> sheets = new ArrayList<>();
        /*
         * As many pages as the grid has cells: a number the grid does not know (3, say) gets a 1 x 1 grid, and
         * grouping by the number itself would put pages below the sheet.
         */
        int[] grid = grid(settings.pagesPerSheet());
        int perSheet = grid[0] * grid[1];
        List<Integer> pages = settings.pages();
        for (int from = 0; from < pages.size(); from += perSheet) {
            List<Integer> group = pages.subList(from, Math.min(pages.size(), from + perSheet));
            sheets.add(sheet(source, settings, group));
        }
        return sheets;
    }

    /**
     * The grid of a number of pages per sheet: columns and rows on a portrait sheet.
     *
     * @param perSheet pages per sheet
     * @return columns, rows
     */
    public static int[] grid(int perSheet) {
        return switch (perSheet) {
            case 2 -> new int[]{1, 2};
            case 4 -> new int[]{2, 2};
            case 6 -> new int[]{2, 3};
            case 9 -> new int[]{3, 3};
            case 16 -> new int[]{4, 4};
            default -> new int[]{1, 1};
        };
    }

    /**
     * Whether a sheet is turned: the setting, or for {@link Orientation#AUTO} the shape of its first page. Two or
     * six pages per sheet print side by side on a turned sheet, as most print dialogs do.
     *
     * @param source   the pages
     * @param settings the choices
     * @param first    the first page of the sheet
     * @return true for landscape
     */
    public static boolean landscape(PageSource source, Settings settings, int first) {
        boolean wide = switch (settings.orientation()) {
            case PORTRAIT -> false;
            case LANDSCAPE -> true;
            case AUTO -> pageWidth(source, first) > pageHeight(source, first);
        };
        int perSheet = settings.pagesPerSheet();
        return perSheet == 2 || perSheet == 6 ? !wide : wide;
    }

    /**
     * The printer's page layout for a sheet.
     *
     * @param settings  the choices
     * @param landscape true for a turned sheet
     * @return the layout, null when no printer is installed
     */
    public static PageLayout pageLayout(Settings settings, boolean landscape) {
        if (settings.printer() == null) {
            return null;
        }
        /*
         * Anything but the default margins prints from the printer's smallest margins; the sheet's own layout
         * (sheets()) decides where the pages go on the paper.
         */
        Printer.MarginType type = settings.margins() == Margins.DEFAULT && settings.scale() != Scale.FIT_PAPER
                ? Printer.MarginType.DEFAULT : Printer.MarginType.HARDWARE_MINIMUM;
        return settings.printer().createPageLayout(settings.paper(),
                landscape ? PageOrientation.LANDSCAPE : PageOrientation.PORTRAIT, type);
    }

    /**
     * Lays out one sheet.
     *
     * @param source   the pages
     * @param settings the choices
     * @param group    the pages on this sheet
     * @return the sheet
     */
    private static Sheet sheet(PageSource source, Settings settings, List<Integer> group) {
        boolean landscape = landscape(source, settings, group.getFirst());
        double paperW = settings.paper().getWidth();
        double paperH = settings.paper().getHeight();
        double sheetW = landscape ? Math.max(paperW, paperH) : Math.min(paperW, paperH);
        double sheetH = landscape ? Math.min(paperW, paperH) : Math.max(paperW, paperH);
        PageLayout layout = pageLayout(settings, landscape);
        double left = layout == null ? FALLBACK_MARGIN : layout.getLeftMargin();
        double top = layout == null ? FALLBACK_MARGIN : layout.getTopMargin();
        double areaW = layout == null ? sheetW - 2 * FALLBACK_MARGIN : layout.getPrintableWidth();
        double areaH = layout == null ? sheetH - 2 * FALLBACK_MARGIN : layout.getPrintableHeight();
        if (settings.margins() == Margins.NONE || settings.scale() == Scale.FIT_PAPER) {
            /*
             * The whole sheet.
             */
            left = 0;
            top = 0;
            areaW = sheetW;
            areaH = sheetH;
        } else if (settings.margins() == Margins.CUSTOM && settings.customMargins() != null
                && settings.customMargins().length >= 4) {
            double[] m = settings.customMargins();
            areaW = Math.max(36, sheetW - m[1] - m[3]);
            areaH = Math.max(36, sheetH - m[0] - m[2]);
            /*
             * Margins wider than a small sheet (100 mm on A6) would put the page off it: the left and top margins
             * give way so the area kept for the page stays on the sheet.
             */
            left = Math.clamp(m[3], 0, Math.max(0, sheetW - areaW));
            top = Math.clamp(m[0], 0, Math.max(0, sheetH - areaH));
        }

        int[] grid = grid(settings.pagesPerSheet());
        /*
         * On a turned sheet the grid turns with it: two pages side by side instead of one above the other.
         */
        int cols = landscape ? grid[1] : grid[0];
        int rows = landscape ? grid[0] : grid[1];
        /*
         * Laid out for a PDF (no printer), the sheet is split edge to edge, as the engine writes it: a gap here
         * would show the preview other than the file.
         */
        double gutter = cols * rows > 1 && settings.printer() != null ? GUTTER : 0;
        /*
         * At least a point: a tiny paper with sixteen pages per sheet would otherwise get negative cells and turn
         * every page upside down through a negative scale.
         */
        double cellW = Math.max(1, (areaW - gutter * (cols - 1)) / cols);
        double cellH = Math.max(1, (areaH - gutter * (rows - 1)) / rows);

        List<Slot> slots = new ArrayList<>();
        for (int i = 0; i < group.size(); i++) {
            int page = group.get(i);
            double cx = left + (i % cols) * (cellW + gutter);
            double cy = top + (i / cols) * (cellH + gutter);
            double pw = pageWidth(source, page);
            double ph = pageHeight(source, page);
            double factor = switch (settings.scale()) {
                case FIT, FIT_PAPER -> Math.min(cellW / pw, cellH / ph);
                case ACTUAL -> 1;
                case CUSTOM -> Math.max(10, settings.scalePercent()) / 100.0;
            };
            double w = pw * factor;
            double h = ph * factor;
            /*
             * Centred in its cell; anything past the cell is cut away.
             */
            slots.add(new Slot(page, cx + (cellW - w) / 2, cy + (cellH - h) / 2, w, h, cx, cy, cellW, cellH));
        }
        return new Sheet(sheetW, sheetH, landscape, slots);
    }

    /**
     * The width of a page for printing: the source's, or a letter page's when it has no usable one (zero, not a
     * number, or a page the source can not read any more). A size of zero would make the fitted scale infinite.
     *
     * @param source the pages
     * @param page   zero-based page index
     * @return the width in points
     */
    static double pageWidth(PageSource source, int page) {
        try {
            return usable(source.pageWidth(page), 612);
        } catch (RuntimeException unreadable) {
            return 612;
        }
    }

    /**
     * The height of a page for printing (see {@link #pageWidth}).
     *
     * @param source the pages
     * @param page   zero-based page index
     * @return the height in points
     */
    static double pageHeight(PageSource source, int page) {
        try {
            return usable(source.pageHeight(page), 792);
        } catch (RuntimeException unreadable) {
            return 792;
        }
    }

    /**
     * Keeps a page size usable, as the viewer does.
     *
     * @param size     the size given
     * @param fallback the size used instead of a missing or absurd one
     * @return the size in points
     */
    private static double usable(double size, double fallback) {
        return Double.isFinite(size) && size > 1 && size < 200_000 ? size : fallback;
    }

    /**
     * Builds the picture of a sheet's printed area as nodes, in points, from page pictures. The node covers the whole
     * sheet; the white of the paper is left to whoever shows it.
     *
     * @param sheet  the sheet
     * @param images the picture of each slot, null to leave it blank (not rendered yet)
     * @return the node, sized to the sheet in points
     */
    public static Node node(Sheet sheet, Function<Slot, Image> images) {
        Pane pane = new Pane();
        pane.setPrefSize(sheet.width(), sheet.height());
        pane.setMinSize(sheet.width(), sheet.height());
        pane.setMaxSize(sheet.width(), sheet.height());
        for (Slot slot : sheet.slots()) {
            Image image = images.apply(slot);
            if (image == null) {
                continue;
            }
            ImageView view = new ImageView(image);
            view.setSmooth(true);
            view.setFitWidth(slot.w());
            view.setFitHeight(slot.h());
            view.relocate(slot.x(), slot.y());
            /*
             * A page larger than its cell (actual size, a large scale) is cut at the cell's edges.
             */
            view.setClip(new Rectangle(slot.clipX() - slot.x(), slot.clipY() - slot.y(), slot.clipW(), slot.clipH()));
            pane.getChildren().add(view);
        }
        return pane;
    }

    /**
     * A page picture as an image for the preview.
     *
     * @param bitmap the page picture
     * @return the image, null when the bitmap is unusable
     */
    public static Image image(PageBitmap bitmap) {
        return Bitmaps.toImage(bitmap);
    }

    /**
     * Turns page pixels into shades of grey in place (for printing without colour).
     *
     * @param bitmap the page picture
     * @return the same bitmap, grey
     */
    public static PageBitmap grey(PageBitmap bitmap) {
        byte[] p = bitmap.bgra();
        for (int i = 0; i + 3 < p.length; i += 4) {
            int b = p[i] & 0xFF;
            int g = p[i + 1] & 0xFF;
            int r = p[i + 2] & 0xFF;
            /*
             * The usual luma weights, so text keeps its contrast.
             */
            byte y = (byte) Math.round(0.299 * r + 0.587 * g + 0.114 * b);
            p[i] = y;
            p[i + 1] = y;
            p[i + 2] = y;
        }
        return bitmap;
    }
}
