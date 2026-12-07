/*
 * NfxListViewSkin.java - module: viewer - author: XDSSWAR
 * Part of NfxListView, the virtualized list of the controls (ported from nfx-listview by way of Tiky).
 *
 * Copyright (c) XTREME SOFTWARE SOLUTIONS. All rights reserved.
 * This file is the property of XTREME SOFTWARE SOLUTIONS.
 */
package com.xss.it.juxviewer.list;


import javafx.scene.control.SkinBase;
import javafx.scene.layout.Region;


/**
 * @author XDSSWAR
 * Created on 06/28/2024
 */
public class NfxListViewSkin<T> extends SkinBase<NfxListView<T>> {
    /**
     * The style class for the NfxListViewSkin.
     */
    private static final String STYLE_CLASS = "nfx-base";

    /**
     * The delegate BaseListView.
     */
    private final BaseListView<T> delegate;

    /**
     * Constructs an NfxListViewSkin.
     * @param listView the NfxListView to be skinned
     * @param delegate the delegate BaseListView
     */
    public NfxListViewSkin(NfxListView<T> listView, BaseListView<T> delegate) {
        super(listView);
        this.delegate = delegate;

        initialize();
    }

    /**
     * Initializes the skin.
     * Adds the style class and the delegate to the children.
     */
    private void initialize() {
        if (!getSkinnable().getStyleClass().contains(STYLE_CLASS)) {
            getSkinnable().getStyleClass().add(STYLE_CLASS);
        }
        getChildren().add(delegate);
        /*
         * A default size only where the app set none of its own: a size set before the skin was built (or by CSS)
         * is kept, and setting a bound size would throw, after which JavaFX builds the skin again with the delegate
         * already attached ("duplicate children added").
         */
        if (!getSkinnable().prefWidthProperty().isBound()
                && getSkinnable().getPrefWidth() == Region.USE_COMPUTED_SIZE) {
            getSkinnable().setPrefWidth(200);
        }
        if (!getSkinnable().prefHeightProperty().isBound()
                && getSkinnable().getPrefHeight() == Region.USE_COMPUTED_SIZE) {
            getSkinnable().setPrefHeight(200);
        }
    }

}
