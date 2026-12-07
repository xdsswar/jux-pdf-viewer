/*
 * NfxCell.java - module: viewer - author: XDSSWAR
 * Part of NfxListView, the virtualized list of the controls (ported from nfx-listview by way of Tiky).
 *
 * Copyright (c) XTREME SOFTWARE SOLUTIONS. All rights reserved.
 * This file is the property of XTREME SOFTWARE SOLUTIONS.
 */
package com.xss.it.juxviewer.list;

import javafx.beans.property.*;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.WeakChangeListener;
import javafx.css.PseudoClass;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.Region;

/**
 * @author XDSSWAR
 * Created on 06/23/2024
 */
public class NfxCell<T> extends Region {
    /**
     * The style class for the cell.
     */
    private static final String STYLE_CLASS = "nfx-cell";

    /**
     * The item property.
     */
    private ObjectProperty<T> item;

    /**
     * The list view that contains the cell.
     */
    private final NfxListView<T> listView;

    /**
     * The pseudo-class for the selected state.
     */
    private static final PseudoClass PSEUDO_CLASS_SELECTED = PseudoClass.getPseudoClass("selected");

    /**
     * Flag indicating whether the index is being updated.
     */
    private volatile boolean updatingIndex = false;

    /**
     * Flag indicating whether the item was previously selected.
     */
    private volatile boolean wasSelected = false;

    /**
     * The index of the item this cell currently represents.
     * <p>
     * Maintained by the control as cells are recycled, allowing the cell to
     * report its position in O(1) instead of an {@code indexOf} scan.
     */
    private int index = -1;

    /**
     * Reusable label used by {@link #setText(String)}.
     * <p>
     * Created lazily and kept across updates so that recycling a cell does
     * not allocate a new {@link Label} (and re-run CSS) on every rebind.
     */
    private Label textLabel;

    /**
     * Leaves editing mode when the list stops editing. Kept in a field because it is registered
     * through a {@link WeakChangeListener}, which holds it only weakly; the cell is its only strong owner.
     */
    private final ChangeListener<Number> editingIndexListener = (observable, was, now) -> {
        if (now.intValue() == -1) {
            setEditing(false);
            updatingIndex = false;
        }
    };

    /**
     * Constructs an NfxCell with the specified list view.
     * @param listView the list view that contains the cell
     */
    public NfxCell(NfxListView<T> listView) {
        super();
        this.listView = listView;

        initialize();
    }

    /**
     * Initializes the list view or virtual flow.
     */
    private void initialize() {
        getStyleClass().add(STYLE_CLASS);

        setOnMouseClicked(event -> click(getListView().getSelectionModel(), getItem(),
                event.isControlDown(), getListView().isAllowUnselectOnClick()));

        selectedProperty().addListener((obs, o, selected) -> {
            if (selected){
                if (!getListView().getSelectionModel().getSelectedItems().contains(getItem())){
                    getListView().getSelectionModel().select(getItem());
                }
            }
        });

        /*
         * Registered weakly. The list outlives its cells (cells are dropped when the pool is full or the
         * cell factory changes), and a strong listener on the list's property would keep every dropped cell alive.
         */
        listView.editingIndexProperty().addListener(new WeakChangeListener<>(editingIndexListener));
    }

    /**
     * Applies a mouse click on a row to the selection. The mode of the list decides, not the state
     * of the keyboard at some earlier time: in a SINGLE list a click always leaves at most one row selected, in a
     * MULTIPLE list a plain click selects only that row and Ctrl+click adds or removes it.
     *
     * @param model         the selection model of the list
     * @param item          the clicked item
     * @param controlDown   whether Ctrl was held during the click
     * @param allowUnselect whether clicking a selected row may unselect it (the list's allowUnselectOnClick)
     * @param <T>           the item type
     */
    public static <T> void click(SelectionModel<T> model, T item, boolean controlDown, boolean allowUnselect) {
        boolean multiple = model.getSelectionMode() == SelectionModel.Mode.MULTIPLE;
        boolean selected = model.isSelected(item);
        if (multiple && controlDown) {
            /*
             * Ctrl+click toggles one row and leaves the others alone.
             */
            if (selected) {
                model.unselect(item);
            } else {
                model.select(item);
            }
            return;
        }
        if (!selected) {
            /*
             * A plain click replaces the selection; in MULTIPLE mode select(item) alone would add to it.
             */
            if (multiple) {
                model.clearSelection();
            }
            model.select(item);
            return;
        }
        if (multiple && model.getSelectedItems().size() > 1) {
            /*
             * A plain click on one of several selected rows narrows the selection to that row.
             */
            model.clearSelection();
            model.select(item);
            return;
        }
        if (allowUnselect) {
            /*
             * Ctrl+click unselects, a plain click selects the row again.
             */
            if (controlDown) {
                model.unselect(item);
            } else {
                model.clearSelection();
                model.select(item);
            }
        }
    }

    /**
     * The selected property.
     */
    private final BooleanProperty selected = new BooleanPropertyBase() {
        /*
         * The object that owns this property.
         */
        @Override
        public Object getBean() {
            return NfxCell.this;
        }

        /*
         * The name of this property.
         */
        @Override
        public String getName() {
            return "selected";
        }

        /*
         * Applies the new value as soon as it changes.
         */
        @Override
        protected void invalidated() {
            NfxCell.this.pseudoClassStateChanged(PSEUDO_CLASS_SELECTED, isSelected());
        }
    };

    /**
     * The editing property.
     */
    private volatile BooleanProperty editing;

    /**
     * Returns whether the list view is in editing mode.
     * @return true if the list view is in editing mode, false otherwise
     */
    public final boolean isEditing() {
        return editingProperty().get();
    }

    /**
     * Returns the editing property.
     * @return the boolean property for editing
     */
    private BooleanProperty editingProperty() {
        if (editing == null) {
            editing = new SimpleBooleanProperty(this, "editing", false);
        }
        return editing;
    }

    /**
     * Returns the read-only editing property.
     * @return the read-only boolean property for editing
     */
    private ReadOnlyBooleanProperty readOnlyEditingProperty() {
        return editingProperty();
    }

    /**
     * Sets whether the list view is in editing mode.
     * @param editing true to enable editing mode, false otherwise
     */
    public final void setEditing(boolean editing) {
        editingProperty().set(editing);
    }


    /**
     * Sets the selected state of the cell.
     * @param selected the new selected state
     */
    public final void setSelected(boolean selected) {
        this.selected.set(selected);
    }

    /**
     * Returns whether the cell is selected.
     * @return true if the cell is selected, false otherwise
     */
    public final boolean isSelected() {
        return selected.get();
    }

    /**
     * Returns the selected property.
     * @return the read-only boolean property for the selected state
     */
    public final ReadOnlyBooleanProperty selectedProperty() {
        return selected;
    }

    /**
     * Returns the item property.
     * @return the object property for the item
     */
    private ObjectProperty<T> itemProperty() {
        if (item == null) {
            item = new SimpleObjectProperty<>(this, "item");
        }
        return item;
    }

    /**
     * Returns the item in the cell.
     * @return the item
     */
    public final T getItem() {
        return itemProperty().get();
    }

    /**
     * Sets the item in the cell.
     * @param item the item to set
     */
    final void setItem(T item) {
        itemProperty().set(item);
    }

    /**
     * Updates the cell with the given item.
     * @param item the item to update the cell with
     */
    public void update(T item) {
        setItem(item);
        setSelected(isSelectable(item));
        setEditing(getListView().getEditingIndex() == index);
    }

    /**
     * Updates the index this cell represents.
     * <p>
     * Called by the list control when a (possibly recycled) cell is bound to
     * a new position. It is not intended to be invoked by application code.
     *
     * @param index the new item index, or {@code -1} when the cell is unbound
     */
    public final void updateIndex(int index) {
        this.index = index;
    }

    /**
     * Returns the index of the item this cell currently represents.
     * @return the cached item index, or {@code -1} if the cell is unbound
     */
    public final int getIndex() {
        return index;
    }

    /**
     * Starts the edit process for the cell.
     * Fires an edit start event if the list view is editable.
     */
    public final void startEdit() {
        if (getListView().isEditable() && !updatingIndex) {
            updatingIndex = true;
            setEditing(true);
            getListView().setEditingIndex(index);
            getListView().fireEvent(
                    new NfxEditEvent<>(
                            getListView(),
                            NfxEditEvent.NFX_EDIT_START,
                            null,
                            index
                    )
            );
            requestFocus();
        }
    }

    /**
     * Commits the edit for the specified item.
     * Fires an edit commit event if the cell is in editing mode.
     * @param item the item being edited
     */
    public final void commitEdit(T item) {
        int index = getListView().getEditingIndex();
        wasSelected = getListView().getSelectionModel().isSelected(getItem());
        if (isEditing() && updatingIndex && index == this.index) {
            getListView().fireEvent(
                    new NfxEditEvent<>(
                            getListView(),
                            NfxEditEvent.NFX_EDIT_COMMIT,
                            item,
                            index
                    )
            );
            setEditing(false);

            getListView().getSelectionModel().getSelectedItems().remove(getItem());

            getListView().getItems().set(index, item);

            if (wasSelected) {
                getListView().getSelectionModel().getSelectedItems().add(item);
            }
            update(item);
            getListView().setEditingIndex(-1);
            wasSelected = false;
        }
    }

    /**
     * Cancels the edit process.
     * Fires an edit cancel event.
     */
    public final void cancelEdit() {
        if (getListView().getEditingIndex() != -1 &&  getListView().getEditingIndex() == index && isEditing()){
            setEditing(false);
            updatingIndex = false;
            getListView().setEditingIndex(-1);
            getListView().fireEvent(
                    new NfxEditEvent<>(
                            getListView(),
                            NfxEditEvent.NFX_EDIT_CANCEL,
                            null,
                            index
                    )
            );
        }
    }


    /**
     * Returns the list view that contains the cell.
     * @return the list view
     */
    public final NfxListView<T> getListView() {
        return listView;
    }

    /**
     * Returns the index of the specified item in the list view.
     * @param item the item to find the index of
     * @return the index of the item, or -1 if the list is empty or the item is not found
     */
    public final int getIndex(T item){
        return getListView().getItems().isEmpty() ? -1 : getListView().getItems().indexOf(item);
    }

    /**
     * Sets the text for the cell.
     * <p>
     * Reuses a single {@link Label} instance across calls so that recycling a
     * cell does not allocate a new node or re-run a full CSS pass each time.
     *
     * @param text the text to set
     */
    public final void setText(String text) {
        if (text == null) {
            return;
        }
        if (textLabel == null) {
            textLabel = new Label();
            textLabel.getStyleClass().add("nfx-factory-label");
        }
        textLabel.setText(text);
        setGraphics(textLabel);
    }

    /**
     * Sets the graphics for the cell.
     * <p>
     * If the given node is already the cell's only child this is a no-op,
     * avoiding a redundant children mutation (and layout pass) on rebind.
     *
     * @param graphics the graphics node to set
     */
    public final void setGraphics(Node graphics) {
        if (graphics == null) {
            return;
        }
        if (getChildren().size() == 1 && getChildren().get(0) == graphics) {
            return;
        }
        getChildren().setAll(graphics);
    }

    /**
     * Determines if the specified item is currently selected.
     * @param item the item to check
     * @return true if the item is selected, false otherwise
     */
    protected final boolean isSelectable(T item) {
        return getListView().getSelectionModel().isSelected(item);
    }

    /**
     * Lays out the children nodes within the cell.
     */
    @Override
    protected final void layoutChildren() {
        for (Node child : getChildren()) {
            child.resizeRelocate(0,0, getWidth(), getHeight());
        }
    }
}
