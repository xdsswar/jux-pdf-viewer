/*
 * Texts.java - module: viewer - author: XDSSWAR
 * The viewer's texts in its languages.
 *
 * Copyright (c) XTREME SOFTWARE SOLUTIONS. All rights reserved.
 * This file is the property of XTREME SOFTWARE SOLUTIONS.
 */
package com.xss.it.juxviewer.ui;

import java.text.MessageFormat;
import java.util.Locale;
import java.util.MissingResourceException;
import java.util.ResourceBundle;

/**
 * The texts of one language, read from {@code texts.properties} and its translations. A key missing from a
 * translation falls back to English; a key missing everywhere shows as itself, so a typo is seen, not hidden.
 */
public final class Texts {

    private static final String BUNDLE = "com.xss.it.juxviewer.ui.texts";

    private final ResourceBundle bundle;
    private final Locale locale;

    /**
     * Loads the texts for a language.
     *
     * @param locale the language; null for the default one
     */
    public Texts(Locale locale) {
        this.locale = locale == null ? Locale.getDefault() : locale;
        /*
         * Looked up from this module: a bundle in a named module is not visible to the caller's class loader.
         */
        this.bundle = ResourceBundle.getBundle(BUNDLE, this.locale, Texts.class.getModule());
    }

    /**
     * The language of these texts.
     *
     * @return the locale
     */
    public Locale locale() {
        return locale;
    }

    /**
     * One text, with its {@code {0}}-style arguments filled in.
     *
     * @param key  the key
     * @param args the arguments
     * @return the text
     */
    public String get(String key, Object... args) {
        String text;
        try {
            text = bundle.getString(key);
        } catch (MissingResourceException e) {
            return key;
        }
        return args.length == 0 ? text : new MessageFormat(text, locale).format(args);
    }
}
