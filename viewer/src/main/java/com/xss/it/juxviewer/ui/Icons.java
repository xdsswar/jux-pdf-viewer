/*
 * Icons.java - module: viewer - author: XDSSWAR
 * The shapes of the icons, by name.
 *
 * Copyright (c) XTREME SOFTWARE SOLUTIONS. All rights reserved.
 * This file is the property of XTREME SOFTWARE SOLUTIONS.
 */
package com.xss.it.juxviewer.ui;

import java.util.Map;
import java.util.Set;

/**
 * Name to SVG path lookup used by {@link Icon}. Names are plain lower-case words so views refer to them without
 * importing anything else. Every shape is drawn with a 2-unit round stroke and no fill.
 */
public final class Icons {

    /**
     * Fallback shape (a small square) shown when a name is unknown, so typos are visible in development.
     */
    private static final String MISSING = "M5 5h14v14H5z";

    /**
     * A dot drawn as a zero-length stroke with round caps.
     */
    private static final String DOT = "h.01";

    /**
     * All known icons.
     */
    private static final Map<String, String> PATHS = Map.ofEntries(
            Map.entry("file-text", "M15 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V7z M14 2v4a2 2 0 0 0 2 2h4 M10 9H8 M16 13H8 M16 17H8"),
            Map.entry("folder-open", "m6 14 1.5-2.9A2 2 0 0 1 9.24 10H20a2 2 0 0 1 1.94 2.5l-1.54 6a2 2 0 0 1-1.95 1.5H4a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h3.9a2 2 0 0 1 1.69.9l.81 1.2a2 2 0 0 0 1.67.9H18a2 2 0 0 1 2 2v2"),
            Map.entry("page-single", "M7 2h10a2 2 0 0 1 2 2v16a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2z M9 7h6 M9 11h6 M9 15h4"),
            Map.entry("page-continuous", "M4 2h16 M4 22h16 M8 6h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H8a2 2 0 0 1-2-2V8a2 2 0 0 1 2-2z"),
            Map.entry("page-one", "M8 3h8a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H8a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2z"),
            Map.entry("settings", "M12.22 2h-.44a2 2 0 0 0-2 2v.18a2 2 0 0 1-1 1.73l-.43.25a2 2 0 0 1-2 0l-.15-.08a2 2 0 0 0-2.73.73l-.22.38a2 2 0 0 0 .73 2.73l.15.1a2 2 0 0 1 1 1.72v.51a2 2 0 0 1-1 1.74l-.15.09a2 2 0 0 0-.73 2.73l.22.38a2 2 0 0 0 2.73.73l.15-.08a2 2 0 0 1 2 0l.43.25a2 2 0 0 1 1 1.73V20a2 2 0 0 0 2 2h.44a2 2 0 0 0 2-2v-.18a2 2 0 0 1 1-1.73l.43-.25a2 2 0 0 1 2 0l.15.08a2 2 0 0 0 2.73-.73l.22-.39a2 2 0 0 0-.73-2.73l-.15-.08a2 2 0 0 1-1-1.74v-.5a2 2 0 0 1 1-1.74l.15-.09a2 2 0 0 0 .73-2.73l-.22-.38a2 2 0 0 0-2.73-.73l-.15.08a2 2 0 0 1-2 0l-.43-.25a2 2 0 0 1-1-1.73V4a2 2 0 0 0-2-2z M9 12a3 3 0 1 0 6 0a3 3 0 1 0-6 0"),
            Map.entry("page-double", "M2 4h6a4 4 0 0 1 4 4v13a3 3 0 0 0-3-3H2z M22 4h-6a4 4 0 0 0-4 4v13a3 3 0 0 1 3-3h7z"),
            Map.entry("page-cover", "M14 4h7a1 1 0 0 1 1 1v14a1 1 0 0 1-1 1h-7a1 1 0 0 1-1-1V5a1 1 0 0 1 1-1z M4 4h3 M2 7v3 M2 14v3 M4 20h3"),
            Map.entry("bookmark", "m19 21-7-4-7 4V5a2 2 0 0 1 2-2h10a2 2 0 0 1 2 2v16z"),
            Map.entry("layers", "M12.83 2.18a2 2 0 0 0-1.66 0L2.6 6.08a1 1 0 0 0 0 1.83l8.58 3.91a2 2 0 0 0 1.66 0l8.58-3.9a1 1 0 0 0 0-1.83z M2 12a1 1 0 0 0 .58.91l8.6 3.91a2 2 0 0 0 1.65 0l8.58-3.9A1 1 0 0 0 22 12 M2 17a1 1 0 0 0 .58.91l8.6 3.91a2 2 0 0 0 1.65 0l8.58-3.9A1 1 0 0 0 22 17"),
            Map.entry("rotate-cw", "M21 12a9 9 0 1 1-9-9c2.52 0 4.93 1 6.74 2.74L21 8 M21 3v5h-5"),
            Map.entry("rotate-ccw", "M3 12a9 9 0 1 0 9-9 9.75 9.75 0 0 0-6.74 2.74L3 8 M3 3v5h5"),
            Map.entry("download", "M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4 M7 10l5 5 5-5 M12 15V3"),
            Map.entry("paperclip", "M21.44 11.05l-9.19 9.19a6 6 0 0 1-8.49-8.49l8.57-8.57A4 4 0 1 1 18 8.84l-8.59 8.57a2 2 0 0 1-2.83-2.83l8.49-8.48"),
            Map.entry("printer", "M6 9V2h12v7 M6 18H4a2 2 0 0 1-2-2v-5a2 2 0 0 1 2-2h16a2 2 0 0 1 2 2v5a2 2 0 0 1-2 2h-2 M6 14h12v8H6z"),
            Map.entry("copy", "M10 8h10a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H10a2 2 0 0 1-2-2V10a2 2 0 0 1 2-2z M4 16a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2h10a2 2 0 0 1 2 2"),
            Map.entry("lock", "M5 11h14v11H5z M7 11V7a5 5 0 0 1 10 0v4"),
            Map.entry("images", "M18 22H4a2 2 0 0 1-2-2V6 M22 13l-1.296-1.296a2.41 2.41 0 0 0-3.408 0L11 18 M10 8a2 2 0 1 0 4 0 2 2 0 1 0-4 0z M8 2h12a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2H8a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2z"),
            Map.entry("maximize", "M8 3H5a2 2 0 0 0-2 2v3 M21 8V5a2 2 0 0 0-2-2h-3 M3 16v3a2 2 0 0 0 2 2h3 M16 21h3a2 2 0 0 0 2-2v-3"),
            Map.entry("search", "M21 21l-4.3-4.3 M11 19a8 8 0 1 0 0-16 8 8 0 0 0 0 16z"),
            Map.entry("zoom-in", "M11 19a8 8 0 1 0 0-16 8 8 0 0 0 0 16z M21 21l-4.35-4.35 M11 8v6 M8 11h6"),
            Map.entry("zoom-out", "M11 19a8 8 0 1 0 0-16 8 8 0 0 0 0 16z M21 21l-4.35-4.35 M8 11h6"),
            Map.entry("columns", "M5 3h14a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2z M12 3v18"),
            Map.entry("panel-left", "M5 3h14a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2z M9 3v18"),
            Map.entry("hand", "M18 11V6a2 2 0 0 0-4 0v1 M14 10V4a2 2 0 0 0-4 0v2 M10 10.5V6a2 2 0 0 0-4 0v8 M18 8a2 2 0 1 1 4 0v6a8 8 0 0 1-8 8h-2c-2.8 0-4.5-.86-5.99-2.34l-3.6-3.6a2 2 0 0 1 2.83-2.82L7 15"),
            Map.entry("text-cursor", "M17 22h-1a4 4 0 0 1-4-4V6a4 4 0 0 1 4-4h1 M7 22h1a4 4 0 0 0 4-4v-1 M7 2h1a4 4 0 0 1 4 4v1"),
            Map.entry("info", "M12 22a10 10 0 1 0 0-20 10 10 0 0 0 0 20z M12 16v-4 M12 8" + DOT),
            Map.entry("circle-help", "M12 22a10 10 0 1 0 0-20 10 10 0 0 0 0 20z M9.09 9a3 3 0 0 1 5.83 1c0 2-3 3-3 3 "
                    + "M12 17h.01"),
            Map.entry("check", "M20 6 9 17l-5-5"),
            Map.entry("x", "M18 6 6 18 M6 6l12 12"),
            Map.entry("alert-triangle", "m21.73 18-8-14a2 2 0 0 0-3.48 0l-8 14A2 2 0 0 0 4 21h16a2 2 0 0 0 1.73-3 M12 9v4 M12 17" + DOT),
            Map.entry("external-link", "M15 3h6v6 M10 14 21 3 M18 13v6a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V8a2 2 0 0 1 2-2h6"),
            Map.entry("chevron-right", "m9 18 6-6-6-6"),
            Map.entry("chevron-left", "m15 18-6-6 6-6"),
            Map.entry("chevrons-left", "m11 17-5-5 5-5 M18 17l-5-5 5-5"),
            Map.entry("chevrons-right", "m6 17 5-5-5-5 M13 17l5-5-5-5"),
            Map.entry("chevron-up", "m18 15-6-6-6 6"),
            Map.entry("chevron-down", "m6 9 6 6 6-6"),
            Map.entry("arrow-up", "m5 12 7-7 7 7 M12 19V5"),
            Map.entry("arrow-down", "M12 5v14 M19 12l-7 7-7-7"),
            Map.entry("plus", "M5 12h14 M12 5v14"),
            Map.entry("minus", "M5 12h14"),
            Map.entry("text-select", "M5 3a2 2 0 0 0-2 2 M19 3a2 2 0 0 1 2 2 M21 19a2 2 0 0 1-2 2 M5 21a2 2 0 0 1-2-2"
                    + " M9 3h1 M9 21h1 M14 3h1 M14 21h1 M3 9v1 M21 9v1 M3 14v1 M21 14v1 M7 8h10 M7 12h10 M7 16h6"),
            Map.entry("actual-size", "M3 5a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z"
                    + " M7 10l2-1.5V16 M15 10l2-1.5V16 M12 10.5" + DOT + " M12 14" + DOT),
            Map.entry("more-vertical", "M12 5" + DOT + " M12 12" + DOT + " M12 19" + DOT));

    /**
     * Utility class, not instantiable.
     */
    private Icons() {
    }

    /**
     * Looks up the path data of an icon.
     *
     * @param name the icon name, e.g. {@code merge}
     * @return the SVG path content, or a visible placeholder when the name is unknown
     */
    public static String path(String name) {
        return name == null ? MISSING : PATHS.getOrDefault(name, MISSING);
    }

    /**
     * Every icon name.
     *
     * @return the names
     */
    public static Set<String> names() {
        return PATHS.keySet();
    }

    /**
     * Tells whether an icon name has a drawing.
     *
     * @param name the icon name
     * @return true when {@link #path(String)} would not fall back to the placeholder square
     */
    public static boolean has(String name) {
        return name != null && PATHS.containsKey(name);
    }
}
