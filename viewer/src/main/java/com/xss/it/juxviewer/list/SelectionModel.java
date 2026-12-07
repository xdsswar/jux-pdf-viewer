/*
 * SelectionModel.java - module: viewer - author: XDSSWAR
 * Part of NfxListView, the virtualized list of the controls (ported from nfx-listview by way of Tiky).
 *
 * Copyright (c) XTREME SOFTWARE SOLUTIONS. All rights reserved.
 * This file is the property of XTREME SOFTWARE SOLUTIONS.
 */
package com.xss.it.juxviewer.list;

import javafx.collections.FXCollections;
import javafx.collections.ListChangeListener;
import javafx.collections.ObservableList;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * @author XDSSWAR
 * Created on 06/23/2024
 */
public final class SelectionModel<T> {
    /**
     * Selection mode
     */
    public enum Mode {
        /**
         * Single mode.
         */
        SINGLE,

        /**
         * Multiple mode.
         */
        MULTIPLE
    }

    /**
     * The list of selected items.
     */
    private final ObservableList<T> selectedItems = FXCollections.observableArrayList();

    /**
     * Mirror of {@link #selectedItems} that provides O(1) membership checks.
     * <p>
     * Kept in sync through a change listener installed on {@link #selectedItems},
     * so it stays correct even when callers mutate the observable list directly
     * (e.g. {@code getSelectedItems().remove(...)}).
     */
    private final Set<T> selectedSet = new HashSet<>();

    /**
     * The selection mode.
     */
    private Mode mode = Mode.SINGLE;

    /**
     * Creates a selection model and wires the fast-lookup mirror set.
     */
    public SelectionModel() {
        selectedItems.addListener((ListChangeListener<T>) c -> {
            /*
             * The mirror follows the steps of the change: rebuilt whole at every step, selecting a few thousand
             * tiles one by one cost millions of inserts. A size that disagrees (equal items, a missed step) rebuilds.
             */
            while (c.next()) {
                if (c.wasRemoved()) {
                    c.getRemoved().forEach(selectedSet::remove);
                }
                if (c.wasAdded()) {
                    selectedSet.addAll(c.getAddedSubList());
                }
            }
            if (selectedSet.size() != selectedItems.size()) {
                syncMirror();
            }
        });
    }

    /**
     * Returns the list of selected items.
     * @return the observable list of selected items
     */
    public ObservableList<T> getSelectedItems() {
        return selectedItems;
    }

    /**
     * Sets the selection mode.
     * @param mode the new selection mode
     */
    public void setSelectionMode(Mode mode) {
        this.mode = mode;
    }

    /**
     * Returns the current selection mode.
     * @return the current selection mode
     */
    public Mode getSelectionMode() {
        return mode;
    }

    /**
     * Selects an item.
     * @param item the item to be selected
     */
    public void select(T item) {
        if (mode == Mode.SINGLE) {
            /*
             * One change, not a clear and an add: listeners never see an empty selection in between.
             */
            selectedItems.setAll(Collections.singletonList(item));
        } else {
            if (!isSelected(item)) {
                selectedItems.add(item);
            }
        }
    }

    /**
     * Selects multiple items.
     * @param items the list of items to select
     */
    public void select(List<T> items) {
        if (mode == Mode.SINGLE) {
            /*
             * A single selection keeps one item: the last one asked for.
             */
            if (items.isEmpty()) {
                selectedItems.clear();
            } else {
                selectedItems.setAll(Collections.singletonList(items.getLast()));
            }
            return;
        }
        /*
         * Duplicates are left out first (in order, in one pass), then the whole selection changes at once.
         */
        selectedItems.setAll(new ArrayList<>(new LinkedHashSet<>(items)));
    }


    /**
     * Unselects an item.
     * @param item the item to be unselected
     */
    public void unselect(T item) {
        selectedItems.remove(item);
    }

    /**
     * Clears the selection.
     */
    public void clearSelection() {
        selectedItems.clear();
    }

    /**
     * Checks if an item is selected.
     * @param item the item to check
     * @return true if the item is selected, false otherwise
     */
    public boolean isSelected(T item) {
        /*
         * The mirror only hears of changes that are announced. A listener that clears the selection
         * while it is told about a new row (pages do, so the same row can be opened again) changes the list inside
         * the first change, and JavaFX then cancels the two against each other and announces nothing. The mirror
         * kept the row, a list that was read again selected it by itself and the page opened it again: the back
         * arrow of a document led straight back into the document. A different size shows the missed change.
         */
        if (selectedSet.size() != selectedItems.size()) {
            syncMirror();
        }
        return selectedSet.contains(item);
    }

    /**
     * Makes the mirror hold exactly what the list of selected items holds now.
     */
    private void syncMirror() {
        /*
         * Rebuilt from scratch: the list is the truth.
         */
        selectedSet.clear();
        selectedSet.addAll(selectedItems);
    }

}
