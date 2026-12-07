/*
 * TextLayout.java - module: viewer - author: XDSSWAR
 * The text of one page arranged in lines: hit testing, selection text, highlight boxes and search.
 *
 * Copyright (c) XTREME SOFTWARE SOLUTIONS. All rights reserved.
 * This file is the property of XTREME SOFTWARE SOLUTIONS.
 */
package com.xss.it.juxviewer.view;

import java.util.ArrayList;
import java.util.List;

/**
 * Groups the characters of a page into lines and answers the questions of text selection and search. Pure Java and
 * immutable, so it is built on a worker thread, shared with the FX thread and tested without a display.
 * <p>
 * A <b>caret</b> is a position between characters: caret {@code i} lies before character {@code i}, caret
 * {@code size()} after the last one. A selection is the characters between two carets.
 * <p>
 * The engine gives the boxes as the page is displayed, so on a page turned a quarter (or text written right to left)
 * the characters do not run left to right. The layout finds the direction the text runs and works in an upright
 * frame where it does: lines, carets, words and gaps are judged there, and the highlight boxes are turned back.
 */
public final class TextLayout {

    /**
     * An empty page.
     */
    public static final TextLayout EMPTY = new TextLayout(List.of());

    /**
     * A horizontal gap wider than this share of the character height reads as a space.
     */
    private static final double SPACE_GAP = 0.25;
    /**
     * Slack in points around a character box when asking whether the pointer is on text.
     */
    private static final double HIT_SLACK = 1.0;

    /**
     * The characters as the engine gave them (displayed page space).
     */
    private final List<TextChar> original;
    /**
     * Quarter turns from the displayed page to the upright frame where the text runs left to right.
     */
    private final int turn;
    /**
     * The characters in the upright frame, in the order the engine gave: every judgement is made on these.
     */
    private final List<TextChar> chars;
    /**
     * Line of every character.
     */
    private final int[] lineOf;
    /**
     * First character of every line.
     */
    private final int[] lineStart;
    /**
     * One past the last character of every line.
     */
    private final int[] lineEnd;
    /**
     * Top edge of every line in points.
     */
    private final double[] lineTop;
    /**
     * Bottom edge of every line in points.
     */
    private final double[] lineBottom;
    /**
     * Left edge of every line in points.
     */
    private final double[] lineLeft;
    /**
     * Right edge of every line in points.
     */
    private final double[] lineRight;

    /**
     * Arranges the characters of a page.
     *
     * @param chars the characters in reading order
     */
    public TextLayout(List<TextChar> chars) {
        this.original = List.copyOf(chars);
        this.turn = direction(original);
        List<TextChar> upright = new ArrayList<>(original.size());
        for (TextChar c : original) {
            double[] box = toUpright(turn, c.x(), c.y(), c.width(), c.height());
            upright.add(new TextChar(c.codePoint(), box[0], box[1], box[2], box[3]));
        }
        this.chars = List.copyOf(upright);
        int n = this.chars.size();
        lineOf = new int[n];
        List<int[]> spans = new ArrayList<>();
        int start = 0;
        double bandTop = 0;
        double bandBottom = 0;
        double lastRight = 0;
        for (int i = 0; i < n; i++) {
            TextChar c = this.chars.get(i);
            boolean sized = c.height() > 0;
            if (i == start) {
                bandTop = c.y();
                bandBottom = c.y() + Math.max(c.height(), 0);
                lastRight = c.x() + c.width();
                continue;
            }
            if (sized && newLine(c, bandTop, bandBottom, lastRight)) {
                spans.add(new int[]{start, i});
                start = i;
                bandTop = c.y();
                bandBottom = c.y() + c.height();
                lastRight = c.x() + c.width();
                continue;
            }
            if (sized) {
                bandTop = Math.min(bandTop, c.y());
                bandBottom = Math.max(bandBottom, c.y() + c.height());
                lastRight = c.x() + c.width();
            }
        }
        if (n > 0) {
            spans.add(new int[]{start, n});
        }
        int lines = spans.size();
        lineStart = new int[lines];
        lineEnd = new int[lines];
        lineTop = new double[lines];
        lineBottom = new double[lines];
        lineLeft = new double[lines];
        lineRight = new double[lines];
        for (int l = 0; l < lines; l++) {
            int[] span = spans.get(l);
            lineStart[l] = span[0];
            lineEnd[l] = span[1];
            double top = Double.MAX_VALUE;
            double bottom = -Double.MAX_VALUE;
            double left = Double.MAX_VALUE;
            double right = -Double.MAX_VALUE;
            for (int i = span[0]; i < span[1]; i++) {
                lineOf[i] = l;
                TextChar c = this.chars.get(i);
                if (c.height() > 0) {
                    top = Math.min(top, c.y());
                    bottom = Math.max(bottom, c.y() + c.height());
                }
                left = Math.min(left, c.x());
                right = Math.max(right, c.x() + c.width());
            }
            if (top == Double.MAX_VALUE) {
                /*
                 * A line of zero-height characters only (rare): give it the place of its first character.
                 */
                TextChar c = this.chars.get(span[0]);
                top = c.y();
                bottom = c.y();
            }
            lineTop[l] = top;
            lineBottom[l] = bottom;
            lineLeft[l] = left;
            lineRight[l] = right;
        }
    }

    /**
     * Finds the direction the text runs: each pair of neighbouring characters votes for right, down, left or up, and
     * the most votes win. Right is an upright page; down a page turned a quarter clockwise; left a page upside down
     * (or text written right to left); up a page turned three quarters.
     *
     * @param chars the characters as displayed
     * @return quarter turns 0 to 3
     */
    private static int direction(List<TextChar> chars) {
        int[] votes = new int[4];
        for (int i = 1; i < chars.size(); i++) {
            TextChar a = chars.get(i - 1);
            TextChar b = chars.get(i);
            double size = Math.max(Math.max(a.width(), a.height()), Math.max(b.width(), b.height()));
            if (a.width() <= 0 || a.height() <= 0 || b.width() <= 0 || b.height() <= 0) {
                continue;
            }
            double dx = (b.x() + b.width() / 2) - (a.x() + a.width() / 2);
            double dy = (b.y() + b.height() / 2) - (a.y() + a.height() / 2);
            /*
             * Only neighbours on one line count: the jump to the next line says nothing about the direction.
             */
            if (Math.hypot(dx, dy) > size * 3 || (dx == 0 && dy == 0)) {
                continue;
            }
            votes[Math.abs(dx) >= Math.abs(dy) ? (dx > 0 ? 0 : 2) : (dy > 0 ? 1 : 3)]++;
        }
        int best = 0;
        for (int d = 1; d < 4; d++) {
            if (votes[d] > votes[best]) {
                best = d;
            }
        }
        return best;
    }

    /**
     * Turns a displayed box into the upright frame (a pure rotation: the frame's origin does not matter, only the
     * order and size of things).
     *
     * @param turn quarter turns found by {@link #direction}
     * @param x    left in points
     * @param y    top in points
     * @param w    width
     * @param h    height
     * @return {x, y, width, height} in the upright frame
     */
    private static double[] toUpright(int turn, double x, double y, double w, double h) {
        return switch (turn) {
            case 1 -> new double[]{y, -x - w, h, w};
            case 2 -> new double[]{-x - w, -y - h, w, h};
            case 3 -> new double[]{-y - h, x, h, w};
            default -> new double[]{x, y, w, h};
        };
    }

    /**
     * Turns an upright box back onto the displayed page (the inverse of {@link #toUpright}).
     *
     * @param x left in the upright frame
     * @param y top in the upright frame
     * @param w width
     * @param h height
     * @return {x, y, width, height} in displayed points
     */
    private double[] toDisplayed(double x, double y, double w, double h) {
        return switch (turn) {
            case 1 -> new double[]{-y - h, x, h, w};
            case 2 -> new double[]{-x - w, -y - h, w, h};
            case 3 -> new double[]{y, -x - w, h, w};
            default -> new double[]{x, y, w, h};
        };
    }

    /**
     * Turns a displayed point into the upright frame.
     *
     * @param x x in points
     * @param y y in points
     * @return {x, y} upright
     */
    private double[] pointUpright(double x, double y) {
        double[] box = toUpright(turn, x, y, 0, 0);
        return new double[]{box[0], box[1]};
    }

    /**
     * Decides whether a character starts a new line: its vertical middle lies outside the band of the line so far,
     * or it jumps back to the left (a new column or a wrapped line at the same height).
     */
    private static boolean newLine(TextChar c, double bandTop, double bandBottom, double lastRight) {
        double middle = c.y() + c.height() / 2;
        double bandHeight = Math.max(bandBottom - bandTop, c.height());
        double bandMiddle = (bandTop + bandBottom) / 2;
        if (Math.abs(middle - bandMiddle) > bandHeight / 2) {
            return true;
        }
        return c.x() + c.width() < lastRight - Math.max(c.height(), 1) * 3;
    }

    /**
     * Number of characters.
     *
     * @return the count
     */
    public int size() {
        return chars.size();
    }

    /**
     * The characters.
     *
     * @return the characters in reading order, as the engine gave them
     */
    public List<TextChar> chars() {
        return original;
    }

    /**
     * Number of lines.
     *
     * @return the line count
     */
    public int lineCount() {
        return lineStart.length;
    }

    /**
     * Line of a character.
     *
     * @param index character index
     * @return the line index
     */
    public int lineOf(int index) {
        return lineOf[index];
    }

    /**
     * The character under a point, when the point is on text.
     *
     * @param px x in points
     * @param py y in points
     * @return the character index, -1 when the point is not on a character
     */
    public int charAt(double px, double py) {
        double[] at = pointUpright(px, py);
        double x = at[0];
        double y = at[1];
        for (int l = 0; l < lineStart.length; l++) {
            if (y < lineTop[l] - HIT_SLACK || y > lineBottom[l] + HIT_SLACK
                    || x < lineLeft[l] - HIT_SLACK || x > lineRight[l] + HIT_SLACK) {
                continue;
            }
            for (int i = lineStart[l]; i < lineEnd[l]; i++) {
                TextChar c = chars.get(i);
                if (x >= c.x() - HIT_SLACK && x <= c.x() + c.width() + HIT_SLACK) {
                    return i;
                }
            }
        }
        return -1;
    }

    /**
     * The caret nearest a point: the line under the point (or the nearest line), then the side of the character the
     * point is on.
     *
     * @param px x in points
     * @param py y in points
     * @return a caret between 0 and {@link #size()}
     */
    public int caretAt(double px, double py) {
        if (lineStart.length == 0) {
            return 0;
        }
        double[] at = pointUpright(px, py);
        double x = at[0];
        double y = at[1];
        int line = nearestLine(x, y);
        for (int i = lineStart[line]; i < lineEnd[line]; i++) {
            TextChar c = chars.get(i);
            if (x < c.x() + c.width() / 2) {
                return i;
            }
        }
        return lineEnd[line];
    }

    /**
     * The line a point belongs to: a line whose band holds the point (the one nearest horizontally when several
     * do, as in columns), otherwise the line nearest vertically.
     */
    private int nearestLine(double x, double y) {
        int best = -1;
        double bestDistance = Double.MAX_VALUE;
        for (int l = 0; l < lineStart.length; l++) {
            if (y >= lineTop[l] && y <= lineBottom[l]) {
                double dx = x < lineLeft[l] ? lineLeft[l] - x : x > lineRight[l] ? x - lineRight[l] : 0;
                if (dx < bestDistance) {
                    bestDistance = dx;
                    best = l;
                }
            }
        }
        if (best >= 0) {
            return best;
        }
        bestDistance = Double.MAX_VALUE;
        for (int l = 0; l < lineStart.length; l++) {
            double dy = y < lineTop[l] ? lineTop[l] - y : y - lineBottom[l];
            double dx = x < lineLeft[l] ? lineLeft[l] - x : x > lineRight[l] ? x - lineRight[l] : 0;
            /*
             * Vertical distance decides; the horizontal one only breaks near ties (side by side columns).
             */
            double distance = dy * 4 + dx;
            if (distance < bestDistance) {
                bestDistance = distance;
                best = l;
            }
        }
        /*
         * Every distance was not a number (an engine that gave characters NaN positions): the first line, rather
         * than an index of -1 that would throw out of a mouse handler.
         */
        return Math.max(best, 0);
    }

    /**
     * The word around a character: letters, digits and joiners, within its line.
     *
     * @param index character index
     * @return start and end (exclusive) character indices
     */
    public int[] wordAt(int index) {
        if (chars.isEmpty()) {
            return new int[]{0, 0};
        }
        int i = Math.max(0, Math.min(index, chars.size() - 1));
        if (!wordChar(chars.get(i).codePoint())) {
            return new int[]{i, i + 1};
        }
        int line = lineOf[i];
        int start = i;
        while (start > lineStart[line] && wordChar(chars.get(start - 1).codePoint()) && !gapBefore(start)) {
            start--;
        }
        int end = i + 1;
        while (end < lineEnd[line] && wordChar(chars.get(end).codePoint()) && !gapBefore(end)) {
            end++;
        }
        return new int[]{start, end};
    }

    /**
     * The line around a character.
     *
     * @param index character index
     * @return start and end (exclusive) character indices
     */
    public int[] lineRange(int index) {
        if (chars.isEmpty()) {
            return new int[]{0, 0};
        }
        int line = lineOf[Math.max(0, Math.min(index, chars.size() - 1))];
        return new int[]{lineStart[line], lineEnd[line]};
    }

    /**
     * The text between two carets, with line breaks where the line changes and spaces where the gap between two
     * characters is wide (many PDFs place words apart without writing a space).
     *
     * @param from first caret
     * @param to   last caret
     * @return the text
     */
    public String text(int from, int to) {
        StringBuilder out = new StringBuilder();
        assemble(clamp(from), clamp(to), out, null);
        return out.toString();
    }

    /**
     * Builds the text of a range; when {@code map} is given, it receives the character index of every code unit
     * written (-1 for an inserted space or line break).
     */
    private void assemble(int from, int to, StringBuilder out, List<Integer> map) {
        for (int i = from; i < to; i++) {
            if (i > from) {
                if (lineOf[i] != lineOf[i - 1]) {
                    out.append('\n');
                    if (map != null) {
                        map.add(-1);
                    }
                } else if (gapBefore(i) && !Character.isWhitespace(chars.get(i - 1).codePoint())
                        && !Character.isWhitespace(chars.get(i).codePoint())) {
                    out.append(' ');
                    if (map != null) {
                        map.add(-1);
                    }
                }
            }
            int cp = chars.get(i).codePoint();
            /*
             * Control characters are left out: the engine ends each line with a line feed of its own, which
             * the break written above already stands for (kept, it doubled every line break of a copy).
             */
            if (cp <= 0 || !Character.isValidCodePoint(cp) || (cp < 0x20 && cp != '\t')) {
                continue;
            }
            char[] units = Character.toChars(cp);
            out.append(units);
            if (map != null) {
                for (int u = 0; u < units.length; u++) {
                    map.add(i);
                }
            }
        }
    }

    /**
     * Tells whether a wide horizontal gap separates a character from the one before it on its line.
     */
    private boolean gapBefore(int i) {
        TextChar prev = chars.get(i - 1);
        TextChar c = chars.get(i);
        double height = Math.max(Math.max(prev.height(), c.height()), 1);
        return c.x() - (prev.x() + prev.width()) > height * SPACE_GAP;
    }

    /**
     * The boxes that cover the characters between two carets, merged into one box per line, each as tall as its
     * line so a highlight looks even.
     *
     * @param from first caret
     * @param to   last caret
     * @return boxes as {x, y, width, height} in points
     */
    public List<double[]> boxes(int from, int to) {
        int a = clamp(from);
        int b = clamp(to);
        List<double[]> out = new ArrayList<>();
        if (a >= b) {
            return out;
        }
        int line = lineOf[a];
        double left = Double.MAX_VALUE;
        double right = -Double.MAX_VALUE;
        for (int i = a; i < b; i++) {
            if (lineOf[i] != line) {
                addBox(out, line, left, right);
                line = lineOf[i];
                left = Double.MAX_VALUE;
                right = -Double.MAX_VALUE;
            }
            TextChar c = chars.get(i);
            left = Math.min(left, c.x());
            right = Math.max(right, c.x() + c.width());
        }
        addBox(out, line, left, right);
        return out;
    }

    /**
     * Adds the box of one line when it has a width, turned back onto the displayed page.
     */
    private void addBox(List<double[]> out, int line, double left, double right) {
        if (right > left) {
            out.add(toDisplayed(left, lineTop[line], right - left, Math.max(lineBottom[line] - lineTop[line], 1)));
        }
    }

    /**
     * Finds every occurrence of a text on this page. Runs of white space (also the spaces and breaks the layout
     * inserts) count as one space on both sides, so "total  amount" finds "Total amount" split over two lines.
     *
     * @param query     the text to find
     * @param matchCase true to tell upper and lower case apart
     * @param wholeWord true to find only whole words
     * @return the matches as {start, end} character indices (end exclusive), in reading order
     */
    public List<int[]> find(String query, boolean matchCase, boolean wholeWord) {
        List<int[]> out = new ArrayList<>();
        String needle = normalise(query == null ? "" : query, matchCase, null, null).strip();
        if (needle.isEmpty() || chars.isEmpty()) {
            return out;
        }
        StringBuilder raw = new StringBuilder();
        List<Integer> rawMap = new ArrayList<>();
        assemble(0, chars.size(), raw, rawMap);
        List<Integer> map = new ArrayList<>();
        String hay = normalise(raw.toString(), matchCase, rawMap, map);
        int from = 0;
        while (true) {
            int at = hay.indexOf(needle, from);
            if (at < 0) {
                break;
            }
            int end = at + needle.length();
            from = at + 1;
            if (wholeWord && (at > 0 && Character.isLetterOrDigit(hay.charAt(at - 1))
                    || end < hay.length() && Character.isLetterOrDigit(hay.charAt(end)))) {
                continue;
            }
            int first = -1;
            for (int k = at; k < end && first < 0; k++) {
                first = map.get(k);
            }
            int last = -1;
            for (int k = end - 1; k >= at && last < 0; k--) {
                last = map.get(k);
            }
            if (first >= 0 && last >= first) {
                out.add(new int[]{first, last + 1});
                /*
                 * The next search starts after this match, so matches never overlap.
                 */
                from = end;
            }
        }
        return out;
    }

    /**
     * Collapses white space to single spaces and lower-cases unless the case matters, keeping the length of every
     * code unit so the map stays aligned.
     *
     * @param text    the text
     * @param keep    true to keep the case
     * @param mapIn   the character index of every code unit of {@code text}, or null
     * @param mapOut  receives the character index of every code unit of the result, or null
     * @return the normalised text
     */
    private static String normalise(String text, boolean keep, List<Integer> mapIn, List<Integer> mapOut) {
        StringBuilder out = new StringBuilder(text.length());
        boolean space = false;
        for (int k = 0; k < text.length(); k++) {
            char ch = text.charAt(k);
            if (Character.isWhitespace(ch) || ch == ' ') {
                if (!space) {
                    out.append(' ');
                    if (mapOut != null) {
                        mapOut.add(-1);
                    }
                    space = true;
                }
                continue;
            }
            space = false;
            out.append(keep ? ch : Character.toLowerCase(ch));
            if (mapOut != null) {
                mapOut.add(mapIn == null ? k : mapIn.get(k));
            }
        }
        return out.toString();
    }

    /**
     * Characters that belong to a word for a double-click.
     */
    private static boolean wordChar(int cp) {
        return Character.isLetterOrDigit(cp) || cp == '_' || cp == '\'' || cp == '’' || cp == '-';
    }

    /**
     * Keeps a caret within the text.
     */
    private int clamp(int caret) {
        return Math.max(0, Math.min(caret, chars.size()));
    }
}
