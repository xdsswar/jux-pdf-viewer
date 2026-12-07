/*
 * I18n.java - module: viewer - author: XDSSWAR
 * The texts of one viewer, following its language as it changes.
 *
 * Copyright (c) XTREME SOFTWARE SOLUTIONS. All rights reserved.
 * This file is the property of XTREME SOFTWARE SOLUTIONS.
 */
package com.xss.it.juxviewer.ui;

import java.util.Locale;

import javafx.beans.binding.Bindings;
import javafx.beans.binding.StringBinding;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleObjectProperty;

/**
 * One per viewer, since two viewers in one window may speak different languages. A text bound through
 * {@link #text} changes by itself when the language does.
 */
public final class I18n {

    private final ObjectProperty<Texts> texts = new SimpleObjectProperty<>(this, "texts", new Texts(null));

    /**
     * Switches language.
     *
     * @param locale the language; null for the default one
     */
    public void setLocale(Locale locale) {
        if (!texts.get().locale().equals(locale == null ? Locale.getDefault() : locale)) {
            texts.set(new Texts(locale));
        }
    }

    /**
     * The language now.
     *
     * @return the locale
     */
    public Locale locale() {
        return texts.get().locale();
    }

    /**
     * The current texts, to listen for a change of language.
     *
     * @return the property
     */
    public ObjectProperty<Texts> textsProperty() {
        return texts;
    }

    /**
     * One text now.
     *
     * @param key  the key
     * @param args its arguments
     * @return the text
     */
    public String get(String key, Object... args) {
        return texts.get().get(key, args);
    }

    /**
     * One text that follows the language.
     *
     * @param key  the key
     * @param args its arguments
     * @return the binding
     */
    public StringBinding text(String key, Object... args) {
        return Bindings.createStringBinding(() -> texts.get().get(key, args), texts);
    }
}
