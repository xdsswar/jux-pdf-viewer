/*
 * Workers.java - module: viewer - author: XDSSWAR
 * The threads that render pages, read text and open files.
 *
 * Copyright (c) XTREME SOFTWARE SOLUTIONS. All rights reserved.
 * This file is the property of XTREME SOFTWARE SOLUTIONS.
 */
package com.xss.it.juxviewer.pdf;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Two pools shared by every viewer of the program: one for pages (renders, text, search), one for files (opening,
 * closing). Opening a large file must not hold up the pages of another viewer, and closing waits for renders in
 * flight, so the two never share threads.
 * <p>
 * Every thread is a daemon, so a host that never closes its viewers still exits, and idle threads end after a while.
 */
public final class Workers {

    private static final ExecutorService PAGES = pool("jux-viewer-pages",
            Math.clamp(Runtime.getRuntime().availableProcessors() / 2, 2, 4));
    private static final ExecutorService FILES = pool("jux-viewer-files", 2);
    private static final ExecutorService PRINTING = pool("jux-viewer-printing", 2);

    private Workers() {
    }

    /**
     * Renders, text reading and search.
     *
     * @return the pool
     */
    public static ExecutorService pages() {
        return PAGES;
    }

    /**
     * Opening and closing documents.
     *
     * @return the pool
     */
    public static ExecutorService files() {
        return FILES;
    }

    /**
     * The print dialog: asking the system for printers, which can wait seconds on a sleeping network printer, and
     * its previews. Kept apart so a slow printer never holds up opening a file.
     *
     * @return the pool
     */
    public static ExecutorService printing() {
        return PRINTING;
    }

    private static ExecutorService pool(String name, int threads) {
        AtomicInteger count = new AtomicInteger();
        ThreadFactory factory = task -> {
            Thread thread = new Thread(task, name + "-" + count.incrementAndGet());
            thread.setDaemon(true);
            /*
             * Below the FX thread, so scrolling stays smooth while pages render.
             */
            thread.setPriority(Thread.NORM_PRIORITY - 1);
            return thread;
        };
        ThreadPoolExecutor executor = new ThreadPoolExecutor(threads, threads, 30, TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(), factory);
        executor.allowCoreThreadTimeOut(true);
        return executor;
    }
}
