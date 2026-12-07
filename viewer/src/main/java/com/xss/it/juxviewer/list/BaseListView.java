/*
 * BaseListView.java - module: viewer - author: XDSSWAR
 * Part of NfxListView, the virtualized list of the controls (ported from nfx-listview by way of Tiky).
 *
 * Copyright (c) XTREME SOFTWARE SOLUTIONS. All rights reserved.
 * This file is the property of XTREME SOFTWARE SOLUTIONS.
 */
package com.xss.it.juxviewer.list;

import javafx.animation.*;
import javafx.application.Platform;
import javafx.beans.DefaultProperty;
import javafx.beans.property.*;
import javafx.beans.value.ChangeListener;
import javafx.collections.FXCollections;
import javafx.collections.ListChangeListener;
import javafx.collections.ObservableList;
import javafx.css.*;
import javafx.css.converter.SizeConverter;
import javafx.event.EventHandler;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.ScrollPane;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.util.Callback;
import javafx.util.Duration;

import java.util.*;
import java.util.function.DoubleSupplier;

/**
 * @author XDSSWAR
 * Created on 06/23/2024
 */
@DefaultProperty("items")
public final class BaseListView<T> extends ScrollPane {
    /**
     * The style class for the content.
     */
    private static final String CONTENT_STYLE_CLASS = "nfx-content";

    /**
     * The selection model for the list view.
     */
    private final SelectionModel<T> selectionModel;

    /**
     * Pixel offset a wheel glide is heading for, in a one-element array so the animation and the
     * wheel handler can share it; a negative value means no glide is under way.
     */
    private final double[] glideTarget = { -1 };

    /**
     * Number of extra rows rendered above and below the visible viewport.
     * <p>
     * This buffer helps minimize flicker during fast scrolling by ensuring that
     * nearby rows are already prepared when the viewport changes.
     * Adjust the value to balance rendering performance and memory use.
     */
    private static final int BUFFER_ROWS = 2;

    /**
     * Easing curve used by {@link #scrollToItemInternal(Object)}: fast start,
     * gentle finish. Shared (stateless) so no allocation per scroll request.
     */
    private static final Interpolator EASE_OUT = new Interpolator() {
        /*
         * Fast start, gentle finish.
         */
        @Override
        protected double curve(double t) {
            return 1 - Math.pow(1 - t, 7);
        }
    };

    /**
     * Pixels of scroll travel per unit of wheel/trackpad delta.
     * <p>
     * Higher feels faster. The smoothing animation glides to wherever this
     * lands, so this only controls the distance, not the smoothness.
     */
    private static final double SCROLL_WHEEL_FACTOR = 3.0;

    /**
     * Exponential approach rate, per second, of the scroll animation.
     * <p>
     * Higher snaps to the target sooner (tighter); lower glides longer
     * (floatier). Frame-rate independent, see {@link #installSmoothScrolling()}.
     */
    private static final double SCROLL_STIFFNESS = 18.0;

    /**
     * Pool of detached {@link NfxCell} nodes available for reuse.
     * <p>
     * Cells that scroll out of the viewport are returned here instead of being
     * discarded, so scrolling rebinds a small fixed set of nodes rather than
     * allocating (and retaining) one node per item.
     */
    private final Deque<NfxCell<T>> cellPool = new ArrayDeque<>();

    /**
     * Cells currently attached to the viewport, keyed by item index.
     */
    private final Map<Integer, NfxCell<T>> activeCells = new HashMap<>();

    /**
     * Reusable scratch buffer for cells detached during a layout pass.
     * Cleared and refilled each pass to avoid per-frame allocation.
     */
    private final List<NfxCell<T>> scratchRemove = new ArrayList<>();

    /**
     * Reusable scratch buffer for cells attached during a layout pass.
     */
    private final List<NfxCell<T>> scratchAdd = new ArrayList<>();

    /**
     * Upper bound on how many cells {@link #cellPool} may retain. Refreshed on
     * each layout pass to roughly one screenful so memory stays bounded.
     */
    private int poolCapacity = 0;

    /**
     * First item index bound in the previous layout pass (layout gate).
     */
    private int lastStartIndex = -1;

    /**
     * Exclusive last item index bound in the previous layout pass (layout gate).
     */
    private int lastEndIndex = -1;

    /**
     * Cell width applied in the previous layout pass (layout gate).
     */
    private double lastCellWidth = -1;

    /**
     * Cells per row applied in the previous layout pass (layout gate): a wider list can fit more columns of the same
     * cell width, and the cells must then move to their new rows and columns.
     */
    private int lastCellsPerRow = -1;

    /**
     * Cell height applied in the previous layout pass (layout gate).
     */
    private double lastCellHeight = -1;

    /**
     * When true every row is as tall as its content needs at the width of the list (a note or a
     * message that wraps over several lines), instead of every row having the one fixed cell height. The cell height
     * is then the smallest height a row can have and the height a row is assumed to have until it was measured.
     * Such a list has one column. False by default: the fixed-height layout is used and nothing below applies.
     */
    private final BooleanProperty variableRowHeight = new SimpleBooleanProperty(this, "variableRowHeight", false);

    /**
     * Height of every row in variable mode, measured or still assumed; one entry per item.
     */
    private double[] rowHeights = new double[0];

    /**
     * Top of every row in variable mode; one entry more than rows, the last is the total height.
     */
    private double[] rowTops = new double[1];

    /**
     * True when {@link #rowTops} has to be summed up again from {@link #rowHeights}.
     */
    private boolean rowTopsDirty = true;

    /**
     * True while the variable layout runs, so a scroll position it sets does not start it again.
     */
    private boolean placingRows;

    /**
     * The total height of all rows as last laid out, for a list that sizes itself to its content.
     * It follows every change of the items at once, also while the cells wait to be rebuilt (see
     * {@link #markItemsDirty()}).
     */
    private final ReadOnlyDoubleWrapper contentHeightValue = new ReadOnlyDoubleWrapper(this, "contentHeight", 0);

    /**
     * True when the items changed and the cells were not rebuilt yet. A page of fifty rows arrives
     * as fifty changes of one row; rebuilding every cell in view for each of them bound the visible rows fifty
     * times before a single frame was drawn. The rebuild is done once: at the next layout, when the list is asked
     * to scroll to a row, or right after the code that changed the items has finished.
     */
    private boolean itemsDirty;

    /**
     * True when items were removed while some were selected: on the next rebuild the selection drops what is no
     * longer in the list.
     */
    private boolean selectionPrunePending;

    /**
     * True while a rebuild is already queued for the end of the current burst of changes.
     */
    private boolean flushQueued;

    /**
     * Most rounds of "measure, then place again" in one variable layout pass.
     */
    private static final int MEASURE_PASSES = 4;

    /**
     * The content pane.
     */
    private final VirtualPane contentPane;

    /**
     * The current number of cells per row.
     */
    private final IntegerProperty currentCellsPerRow;

    /**
     * Listener for changes in the selection model.
     */
    private final ListChangeListener<T> selectionModelChangeListener;

    /**
     * Listener for changes in the list of items.
     */
    private final ListChangeListener<T> listChangeListener;

    /**
     * The {@link ObservableList} currently holding {@link #listChangeListener}.
     * <p>
     * Maintained by identity so that reassigning {@link #itemsProperty()} to a
     * different (but content-equal) list still moves the listener;
     * a content-based {@code ChangeListener} would miss that case because
     * {@code ObservableList.equals()} compares contents, not identity.
     */
    private ObservableList<T> trackedItems;

    /**
     * Event handler property for the edit start event.
     */
    private ObjectProperty<EventHandler<NfxEditEvent<?>>> onEditStart;

    /**
     * Event handler property for the edit commit event.
     */
    private ObjectProperty<EventHandler<NfxEditEvent<?>>> onEditCommit;

    /**
     * Event handler property for the edit cancel event.
     */
    private ObjectProperty<EventHandler<NfxEditEvent<?>>> onEditCancel;

    /**
     * Parent ListView Container
     */
    private final NfxListView<T> parent;

    /**
     * How far ahead the next page is asked for, in heights of the list. Two screens: at wheel or
     * key speed the rows are there before the user reaches them, however long the list already is. (It used to be
     * "past 80% of the content", which in a list of two thousand rows asked four hundred rows early, and in a
     * list of fifty rows only ten rows before the end.)
     */
    private static final double NEAR_END_SCREENS = 2.0;

    /**
     * Tells whether a scroll position is near the end of the content.
     *
     * @param vvalue   scroll position, 0 at the top to 1 at the end
     * @param content  height of all rows together
     * @param viewport height of the list
     * @return true when less than {@link #NEAR_END_SCREENS} heights of the list are left below what is shown
     */
    public static boolean nearEnd(double vvalue, double content, double viewport) {
        if (viewport <= 0 || content <= viewport) {
            /*
             * Nothing to scroll: the wrapper asks by itself when the rows do not fill the list.
             */
            return false;
        }
        double left = (1 - vvalue) * (content - viewport);
        return left <= NEAR_END_SCREENS * viewport;
    }

    /**
     * Callback run when the user scrolls down into the last part of the content; may be null.
     */
    private Runnable onNearEnd;

    /**
     * Sets the near-end callback.
     *
     * @param onNearEnd the callback, or null to remove it
     */
    public void setOnNearEnd(Runnable onNearEnd) {
        /*
         * Stored as-is; the wrapper guards against repeated calls.
         */
        this.onNearEnd = onNearEnd;
    }

    /**
     * Constructs an BaseListView.
     */
    public BaseListView(NfxListView<T> parent) {
        super();
        this.parent = parent;
        this.selectionModel = new SelectionModel<>();
        this.contentPane = new VirtualPane();
        this.currentCellsPerRow = new SimpleIntegerProperty(1);

        /*
         * Only the cells on screen take the new selected state; rows off screen get it when they are shown.
         */
        selectionModelChangeListener = c -> refreshSelectionStates();

        this.listChangeListener = c -> {
            while (c.next()) {
                /*
                 * Measured row heights are kept by index, so they move with their rows.
                 */
                if (variableRowHeight.get() && !c.wasPermutated()) {
                    moveRowHeights(c.getFrom(), c.getRemovedSize(), c.getAddedSize());
                }
                if (c.wasRemoved() && !getSelectionModel().getSelectedItems().isEmpty()) {
                    /*
                     * The selection is pruned once the burst is over, not here: a move is a removal followed by
                     * an add of the same items (setAll, set(i, same)), and they must stay selected.
                     */
                    selectionPrunePending = true;
                }
            }

            /*
             * The cells are rebuilt once for a burst of changes, not once per change.
             */
            markItemsDirty();
        };

        initialize();
    }

    /**
     * Initializes the BaseListView.
     */
    private void initialize(){
        contentPane.getStyleClass().add(CONTENT_STYLE_CLASS);
        setContent(contentPane);
        setFitToWidth(true);
        /*
         * The pane itself never takes the keyboard focus. The control that wraps the list is the one
         * focus stop and handles the navigation keys; a focused scroll pane would take the arrow keys for itself.
         */
        setFocusTraversable(false);
        widthProperty().addListener((obs, oldVal, newVal) -> handleResize());
        heightProperty().addListener((obs, oldVal, newVal) -> handleResize());
        /*
         * The skin sets the viewport after the size changed (border, padding, scroll bars): the visible rows follow it.
         */
        viewportBoundsProperty().addListener((obs, oldVal, newVal) -> updateCells());
        vvalueProperty().addListener((obs, oldVal, newVal) -> {
            updateCells();
            /*
             * Tell the wrapper when the user scrolls down into the last part of the content.
             */
            if (onNearEnd != null && newVal.doubleValue() > oldVal.doubleValue()
                    && nearEnd(newVal.doubleValue(), contentPane.getHeight(), viewportHeight())) {
                onNearEnd.run();
            }
        });

        maxCellsPerRowProperty().addListener((obs, oldVal, newVal) -> handleResize());
        minCellWidthBreakPointProperty().addListener((obs, oldVal, newVal) -> handleResize());
        rightGapProperty().addListener((obs, oldVal, newVal) -> handleResize());
        leftGapProperty().addListener((obs, oldVal, newVal) -> handleResize());
        currentCellsPerRow.addListener((obs, oldVal, newVal) -> updateCells());

        handleSelectionMode(getSelectionMode());
        selectionModeProperty().addListener((obs, o, mode) -> handleSelectionMode(mode));
        getSelectionModel().getSelectedItems().addListener(selectionModelChangeListener);

        /*
         * The list listener moves with the items property. Compared by identity, not with a ChangeListener:
         * ObservableList.equals() compares contents, so a new empty list in place of an empty one would never
         * get the listener.
         */
        trackedItems = getItems();
        if (trackedItems != null) {
            trackedItems.addListener(listChangeListener);
        }
        itemsProperty().addListener(obs -> {
            ObservableList<T> current = getItems();
            if (current == trackedItems) {
                return;
            }
            if (trackedItems != null) {
                trackedItems.removeListener(listChangeListener);
            }
            trackedItems = current;
            if (trackedItems != null) {
                trackedItems.addListener(listChangeListener);
            }
            getSelectionModel().clearSelection();
            onUpdate();
        });

        cellFactoryProperty().addListener(obs -> {
            /*
             * The reset below rebuilds everything; nothing is left to catch up with.
             */
            itemsDirty = false;
            /*
             * A new factory makes every cell obsolete, pooled or shown: they are thrown away, not recycled,
             * or the next layout would reuse cells of the old factory.
             */
            hardReset();
            handleResize();
        });

        cellHeightProperty().addListener(obs -> onUpdate());
        /*
         * Switching between fixed and measured rows lays everything out again.
         */
        variableRowHeight.addListener(obs -> onUpdate());

        installSmoothScrolling();

        onUpdate();
    }



    /**
     * Installs frame-rate-independent smooth scrolling on the viewport.
     * <p>
     * Wheel and trackpad events push a pixel-space {@code target} offset; an
     * {@link AnimationTimer} then eases the actual offset towards that target
     * along an exponential curve. Because the easing is driven by the real
     * elapsed time between frames, the feel is identical at 60 Hz, 120 Hz or
     * under load. The timer runs only while a scroll is in progress, so there
     * is no idle cost.
     * <p>
     * Successive scroll events accumulate onto the in-flight target, so fast
     * scrolling stays responsive while a single notch still glides smoothly.
     */
    private void installSmoothScrolling() {
        final String KEY_INSTALLED      = "__smooth_scroll_installed__";
        final String KEY_SCROLL_HANDLER = "__smooth_scroll_wh__";
        final String KEY_DRAG_HANDLER   = "__smooth_scroll_drag__";
        if (Boolean.TRUE.equals(getProperties().get(KEY_INSTALLED))) {
            return;
        }

        final DoubleProperty vprop = vvalueProperty();

        /*
         * Scroll animation state, all in pixel space.
         * the destination lives in a field, so scrollByRows can move it together with the content.
         */
        /*
         * Destination offset; < 0 means idle.
         */
        final double[] target    = glideTarget;
        final long[]   lastNanos = { 0 };

        /*
         * Total scrollable distance in pixels (content height minus viewport).
         */
        final DoubleSupplier maxOffset = () -> {
            final double contentH = Math.max(contentPane.getHeight(), contentPane.prefHeight(-1));
            return Math.max(0, contentH - viewportHeight());
        };

        final AnimationTimer animator = new AnimationTimer() {
            /*
             * One frame of the wheel glide.
             */
            @Override
            public void handle(long now) {
                final double max = maxOffset.getAsDouble();
                if (max <= 0 || target[0] < 0) {
                    stop();
                    lastNanos[0] = 0;
                    target[0] = -1;
                    return;
                }

                /*
                 * Real elapsed time, clamped so a stalled frame cannot jump.
                 */
                double dt = (lastNanos[0] == 0) ? (1.0 / 60.0) : (now - lastNanos[0]) / 1e9;
                lastNanos[0] = now;
                dt = Math.min(dt, 1.0 / 30.0);

                final double current = vprop.get() * max;
                final double goal    = Math.min(max, Math.max(0, target[0]));

                /*
                 * Exponential approach: the fraction covered scales with dt,
                 * so the time constant is frame-rate independent.
                 */
                final double alpha = 1 - Math.exp(-SCROLL_STIFFNESS * dt);
                final double next  = current + (goal - current) * alpha;

                if (Math.abs(goal - next) < 0.5) {
                    vprop.set(goal / max);
                    stop();
                    lastNanos[0] = 0;
                    target[0] = -1;
                    return;
                }
                /*
                 * The vvalue listener rebinds cells.
                 */
                vprop.set(next / max);
            }
        };

        /*
         * Wheel / trackpad: nudge the target offset and (re)start the animation.
         */
        final EventHandler<ScrollEvent> wheelHandler = evt -> {
            if (evt.getEventType() != ScrollEvent.SCROLL) {
                return;
            }
            final double max = maxOffset.getAsDouble();
            if (max <= 0) {
                /*
                 * A list that shows all its rows has nothing to scroll, so no position can ever
                 * tell the wrapper that the end was reached. A wheel turn towards the end says it instead; the
                 * wrapper decides whether more rows exist.
                 */
                if (onNearEnd != null && evt.getDeltaY() < 0) {
                    onNearEnd.run();
                }
                return;
            }

            /*
             * Accumulate onto any in-flight target so fast scrolls feel snappy.
             */
            final double base = (target[0] >= 0) ? target[0] : vprop.get() * max;
            final double goal = Math.min(max, Math.max(0, base - evt.getDeltaY() * SCROLL_WHEEL_FACTOR));
            if (goal == base) {
                /*
                 * A wheel turn towards the end while already resting there asks for more rows. The
                 * near-end callback normally fires when the position moves, and at the very end it can not move;
                 * after a page that failed to load, nothing would ever ask for it again.
                 */
                if (onNearEnd != null && evt.getDeltaY() < 0 && base >= max) {
                    onNearEnd.run();
                }
                /*
                 * Already at the edge: an ancestor scrolls instead.
                 */
                return;
            }

            target[0] = goal;
            animator.start();
            evt.consume();
        };

        /*
         * Dragging the scrollbar thumb takes over: cancel the animation.
         */
        final EventHandler<MouseEvent> dragHandler = evt -> {
            animator.stop();
            lastNanos[0] = 0;
            target[0] = -1;
        };

        getProperties().put(KEY_SCROLL_HANDLER, wheelHandler);
        getProperties().put(KEY_DRAG_HANDLER,   dragHandler);

        /*
         * Attach to the viewport once the skin has created it.
         */
        Runnable attach = () -> {
            final Node viewport = lookup(".viewport");
            final Parent contentParent = contentPane.getParent();
            final Node host = (viewport != null) ? viewport
                    : (contentParent != null ? contentParent : contentPane);
            host.addEventHandler(ScrollEvent.ANY,          wheelHandler);
            host.addEventHandler(MouseEvent.DRAG_DETECTED, dragHandler);

            updateCells();
            getProperties().put(KEY_INSTALLED, Boolean.TRUE);
        };

        if (getSkin() == null) {
            /*
             * Defer until the skin (and its viewport) exist.
             */
            skinProperty().addListener((obs, ov, nv) -> {
                if (nv != null) {
                    Platform.runLater(attach);
                }
            });
        } else {
            Platform.runLater(attach);
        }
    }




    /**
     * The items' property.
     */
    private ObjectProperty<ObservableList<T>> items;

    /**
     * Returns the items property.
     * @return the object property for the items
     */
    public ObjectProperty<ObservableList<T>> itemsProperty() {
        if (items == null) {
            items = new SimpleObjectProperty<>(this, "items", FXCollections.observableArrayList());
        }
        return items;
    }

    /**
     * Returns the list of items.
     * @return the observable list of items
     */
    public ObservableList<T> getItems() {
        return itemsProperty().get();
    }

    /**
     * Sets the list of items.
     * @param items the new list of items
     */
    public void setItems(ObservableList<T> items) {
        itemsProperty().set(items);
    }

    /**
     * The cell factory property.
     */
    private ObjectProperty<Callback<NfxListView<T>, NfxCell<T>>> cellFactory;

    /**
     * Returns the cell factory.
     * @return the callback used to create cells
     */
    public Callback<NfxListView<T>, NfxCell<T>> getCellFactory() {
        return cellFactoryProperty().get();
    }

    /**
     * Returns the cell factory property.
     * @return the object property for the cell factory
     */
    public ObjectProperty<Callback<NfxListView<T>, NfxCell<T>>> cellFactoryProperty() {
        if (cellFactory == null) {
            cellFactory = new SimpleObjectProperty<>(this, "cellFactory", defaultCellFactory());
        }
        return cellFactory;
    }

    /**
     * Sets the cell factory.
     * @param cellFactory the new cell factory callback
     */
    public void setCellFactory(Callback<NfxListView<T>, NfxCell<T>> cellFactory) {
        cellFactoryProperty().set(cellFactory);
    }

    /**
     * The selection mode property.
     */
    private ObjectProperty<SelectionModel.Mode> selectionMode;

    /**
     * Returns the selection mode.
     * @return the selection mode
     */
    public SelectionModel.Mode getSelectionMode() {
        return selectionModeProperty().get();
    }

    /**
     * Returns the selection mode property.
     * @return the object property for the selection mode
     */
    public ObjectProperty<SelectionModel.Mode> selectionModeProperty() {
        if (selectionMode == null) {
            selectionMode = new SimpleObjectProperty<>(this, "selectionMode", SelectionModel.Mode.SINGLE);
        }
        return selectionMode;
    }

    /**
     * Sets the selection mode.
     * @param selectionMode the new selection mode
     */
    public void setSelectionMode(SelectionModel.Mode selectionMode) {
        selectionModeProperty().set(selectionMode);
    }

    /**
     * Allow un-select on click property.
     */
    private BooleanProperty allowUnselectOnClick;

    /**
     * Returns whether unselect on click is allowed.
     * @return true if unselect on click is allowed, false otherwise
     */
    public boolean isAllowUnselectOnClick() {
        return allowUnselectOnClickProperty().get();
    }

    /**
     * Returns allow un-select on click property.
     * @return the boolean property for allow un-select on click
     */
    public BooleanProperty allowUnselectOnClickProperty() {
        if (allowUnselectOnClick == null) {
            allowUnselectOnClick = new SimpleBooleanProperty(this, "allowUnselectOnClick", false);
        }
        return allowUnselectOnClick;
    }

    /**
     * Sets whether unselect on click is allowed.
     * @param allowUnselectOnClick true to allow un-select on click, false otherwise
     */
    public void setAllowUnselectOnClick(boolean allowUnselectOnClick) {
        allowUnselectOnClickProperty().set(allowUnselectOnClick);
    }

    /**
     * The editable property.
     */
    private BooleanProperty editable;

    /**
     * Returns whether the list view is editable.
     * @return true if the list view is editable, false otherwise
     */
    public boolean isEditable() {
        return editableProperty().get();
    }

    /**
     * Returns the editable property.
     * @return the boolean property for editable
     */
    public BooleanProperty editableProperty() {
        if (editable == null) {
            editable = new SimpleBooleanProperty(this, "editable", false);
        }
        return editable;
    }

    /**
     * Sets whether the list view is editable.
     * @param editable true to make the list view editable, false otherwise
     */
    public void setEditable(boolean editable) {
        editableProperty().set(editable);
    }

    /**
     * The editing index property.
     */
    private IntegerProperty editingIndex;

    /**
     * Returns the index of the item currently being edited.
     * @return the editing index
     */
    public int getEditingIndex() {
        return editingIndexProperty().get();
    }

    /**
     * Returns the editing index property.
     * @return the integer property for the editing index
     */
    public IntegerProperty editingIndexProperty() {
        if (editingIndex == null){
            editingIndex = new SimpleIntegerProperty(this, "editingIndex", -1);
        }
        return editingIndex;
    }

    /**
     * Sets the index of the item currently being edited.
     * @param editingIndex the new editing index
     */
    public void setEditingIndex(int editingIndex) {
        editingIndexProperty().set(editingIndex);
    }

    /**
     * Returns the event handler for the edit commit event.
     * @return the event handler for the edit commit event
     */
    public EventHandler<NfxEditEvent<?>> getOnEditCommit() {
        return onEditCommitProperty().get();
    }

    /**
     * Returns the property for the edit commit event handler.
     * @return the object property for the edit commit event handler
     */
    public ObjectProperty<EventHandler<NfxEditEvent<?>>> onEditCommitProperty() {
        if (onEditCommit == null) {
            onEditCommit = new ObjectPropertyBase<>() {
                /*
                 * The object that owns this property.
                 */
                @Override
                public Object getBean() {
                    return BaseListView.this;
                }

                /*
                 * The name of this property.
                 */
                @Override
                public String getName() {
                    return "onEditCommit";
                }

                /*
                 * Applies the new value as soon as it changes.
                 */
                @Override
                protected void invalidated() {
                    BaseListView.this.setEventHandler(NfxEditEvent.NFX_EDIT_COMMIT, this.get());
                }
            };
        }
        return onEditCommit;
    }

    /**
     * Sets the event handler for the edit commit event.
     * @param onEditCommit the event handler for the edit commit event
     */
    public void setOnEditCommit(EventHandler<NfxEditEvent<?>> onEditCommit) {
        onEditCommitProperty().set(onEditCommit);
    }

    /**
     * Returns the event handler for the edit start event.
     * @return the event handler for the edit start event
     */
    public EventHandler<NfxEditEvent<?>> getOnEditStart() {
        return onEditStartProperty().get();
    }

    /**
     * Returns the property for the edit start event handler.
     * @return the object property for the edit start event handler
     */
    public ObjectProperty<EventHandler<NfxEditEvent<?>>> onEditStartProperty() {
        if (onEditStart == null) {
            onEditStart = new ObjectPropertyBase<>() {
                /*
                 * The object that owns this property.
                 */
                @Override
                public Object getBean() {
                    return BaseListView.this;
                }

                /*
                 * The name of this property.
                 */
                @Override
                public String getName() {
                    return "onEditStart";
                }

                /*
                 * Applies the new value as soon as it changes.
                 */
                @Override
                protected void invalidated() {
                    BaseListView.this.setEventHandler(NfxEditEvent.NFX_EDIT_START, this.get());
                }
            };
        }
        return onEditStart;
    }

    /**
     * Sets the event handler for the edit start event.
     * @param onEditStart the event handler for the edit start event
     */
    public void setOnEditStart(EventHandler<NfxEditEvent<?>> onEditStart) {
        onEditStartProperty().set(onEditStart);
    }

    /**
     * Returns the event handler for the edit cancel event.
     * @return the event handler for the edit cancel event
     */
    public EventHandler<NfxEditEvent<?>> getOnEditCancel() {
        return onEditCancelProperty().get();
    }

    /**
     * Returns the property for the edit cancel event handler.
     * @return the object property for the edit cancel event handler
     */
    public ObjectProperty<EventHandler<NfxEditEvent<?>>> onEditCancelProperty() {
        if (onEditCancel == null) {
            onEditCancel = new ObjectPropertyBase<>() {
                /*
                 * The object that owns this property.
                 */
                @Override
                public Object getBean() {
                    return BaseListView.this;
                }

                /*
                 * The name of this property.
                 */
                @Override
                public String getName() {
                    return "onEditCancel";
                }

                /*
                 * Applies the new value as soon as it changes.
                 */
                @Override
                protected void invalidated() {
                    BaseListView.this.setEventHandler(NfxEditEvent.NFX_EDIT_CANCEL, this.get());
                }
            };
        }
        return onEditCancel;
    }

    /**
     * Sets the event handler for the edit cancel event.
     * @param onEditCancel the event handler for the edit cancel event
     */
    public void setOnEditCancel(EventHandler<NfxEditEvent<?>> onEditCancel) {
        onEditCancelProperty().set(onEditCancel);
    }


    /*
     * =================================== STYLEABLES ==================================================================
     */

    /**
     * The cell height property.
     */
    private StyleableDoubleProperty cellHeight;

    /**
     * Returns the cell height.
     * @return the cell height
     */
    public double getCellHeight() {
        return cellHeightProperty().get();
    }

    /**
     * Sets the cell height.
     * @param value the new cell height
     */
    public void setCellHeight(double value) {
        cellHeightProperty().set(value);
    }

    /**
     * Returns the cell height property.
     * @return the styleable double property for cell height
     */
    public StyleableDoubleProperty cellHeightProperty() {
        if (cellHeight == null) {
            cellHeight = new SimpleStyleableDoubleProperty(
                    StyleableProperties.CELL_HEIGHT,
                    BaseListView.this,
                    "cellHeight",
                    50.0
            );
        }
        return cellHeight;
    }

    /**
     * The minimum cell width property.
     */
    private StyleableDoubleProperty minCellWidthBreakPoint;

    /**
     * Returns the minimum cell width.
     * @return the minimum cell width
     */
    public double getMinCellWidthBreakPoint() {
        return minCellWidthBreakPointProperty().get();
    }

    /**
     * Sets the minimum cell width.
     * @param value the new minimum cell width
     */
    public void setMinCellWidthBreakPoint(double value) {
        minCellWidthBreakPointProperty().set(value);
    }

    /**
     * Returns the minimum cell width property.
     * @return the styleable double property for minimum cell width
     */
    public StyleableDoubleProperty minCellWidthBreakPointProperty() {
        if (minCellWidthBreakPoint == null) {
            minCellWidthBreakPoint = new SimpleStyleableDoubleProperty(
                    StyleableProperties.MIN_CELL_WIDTH_BREAK_POINT,
                    BaseListView.this,
                    "minCellWidthBreakPoint",
                    100.0
            );
        }
        return minCellWidthBreakPoint;
    }

    /**
     * The maximum cells per row property.
     */
    private StyleableIntegerProperty maxCellsPerRow;

    /**
     * Returns the maximum cells per row.
     * @return the maximum cells per row
     */
    public int getMaxCellsPerRow() {
        return maxCellsPerRowProperty().get();
    }

    /**
     * Returns the maximum cells per row property.
     * @return the styleable integer property for maximum cells per row
     */
    public StyleableIntegerProperty maxCellsPerRowProperty() {
        if (maxCellsPerRow == null) {
            maxCellsPerRow = new SimpleStyleableIntegerProperty(
                    StyleableProperties.MAX_CELLS_PER_ROW,
                    BaseListView.this,
                    "maxCellsPerRow",
                    12
            );
        }
        return maxCellsPerRow;
    }

    /**
     * Sets the maximum cells per row.
     * @param maxCellsPerRow the new maximum cells per row
     */
    public void setMaxCellsPerRow(int maxCellsPerRow) {
        maxCellsPerRowProperty().set(maxCellsPerRow);
    }


    /**
     * The right gap property.
     */
    private StyleableDoubleProperty rightGap;

    /**
     * Returns the right gap.
     * @return the right gap
     */
    public double getRightGap() {
        return rightGapProperty().get();
    }

    /**
     * Returns the right gap property.
     * @return the styleable double property for right gap
     */
    public StyleableDoubleProperty rightGapProperty() {
        if (rightGap == null) {
            rightGap = new SimpleStyleableDoubleProperty(
                    StyleableProperties.RIGHT_GAP,
                    BaseListView.this,
                    "rightGap",
                    15.0
            );
        }
        return rightGap;
    }

    /**
     * Sets the right gap.
     * @param rightGap the new right gap
     */
    public void setRightGap(double rightGap) {
        rightGapProperty().set(rightGap);
    }

    /**
     * The left gap property.
     */
    private StyleableDoubleProperty leftGap;

    /**
     * Returns the left gap.
     * @return the left gap
     */
    public double getLeftGap() {
        return leftGapProperty().get();
    }

    /**
     * Returns the left gap property.
     * @return the styleable double property for left gap
     */
    public StyleableDoubleProperty leftGapProperty() {
        if (leftGap == null) {
            leftGap = new SimpleStyleableDoubleProperty(
                    StyleableProperties.LEFT_GAP,
                    BaseListView.this,
                    "leftGap",
                    5.0
            );
        }
        return leftGap;
    }

    /**
     * Sets the left gap.
     * @param leftGap the new left gap
     */
    public void setLeftGap(double leftGap) {
        leftGapProperty().set(leftGap);
    }


    /*
     * ============================================= UTILS =============================================================
     */

    /**
     * Scrolls to the cell containing the specified item.
     * @param item the item to scroll to
     */
    public void scrollToItem(T item) {
        scrollToItemInternal(item);
    }

    /**
     * Immediately scrolls so that the row holding the item at {@code index}
     * is brought to the top of the viewport, without any animation.
     * <p>
     * Unlike {@link #scrollToItem(Object)}, which animates the move over a
     * short duration, this performs an instant jump, for programmatic
     * navigation, keyboard handling and benchmarking. The index is clamped to
     * the valid range; calling it on an empty list does nothing.
     *
     * @param index the item index to scroll into view
     */
    public void scrollToIndex(int index) {
        /*
         * The row may have been added a moment ago.
         */
        flushItems();
        final int total = getItems().size();
        if (total == 0) {
            return;
        }
        final int clamped = Math.max(0, Math.min(index, total - 1));
        final int cellsPerRow = Math.max(1, currentCellsPerRow.get());
        final int row = clamped / cellsPerRow;
        final double contentHeight = Math.max(contentPane.getHeight(), contentPane.prefHeight(-1));
        final double scrollable = contentHeight - viewportHeight();
        if (scrollable <= 0) {
            /*
             * Everything already fits; pin to the top.
             */
            setVvalue(0);
            return;
        }
        /*
         * SetVvalue fires the vvalue listener, which runs updateCells().
         * the top of the row comes from rowTop, which knows measured rows.
         */
        setVvalue(Math.max(0.0, Math.min(1.0, rowTop(row, total) / scrollable)));
    }

    /**
     * Scrolls just far enough to show the row of an item, and not at all when that row is already
     * in view. A row above the view comes in at the top, a row below it at the bottom, so moving through a list
     * with the arrow keys never makes the whole list jump (which {@link #scrollToIndex(int)} does: it always
     * puts the row at the top).
     *
     * @param index the item index, clamped to the list; an empty list is left alone
     */
    public void ensureIndexVisible(int index) {
        /*
         * The row may have been added a moment ago.
         */
        flushItems();
        final int total = getItems().size();
        if (total == 0) {
            return;
        }
        final int clamped = Math.max(0, Math.min(index, total - 1));
        final int row = clamped / Math.max(1, currentCellsPerRow.get());
        final double scrollable = laidOutScrollable();
        if (scrollable <= 0) {
            return;
        }
        final double viewport = viewportHeight();
        final double top = rowTop(row, total);
        final double bottom = top + rowExtent(row, total);
        final double y = Math.min(1, Math.max(0, getVvalue())) * scrollable;
        double wanted = y;
        if (top < y) {
            wanted = top;
        } else if (bottom > y + viewport) {
            /*
             * A row taller than the view shows its beginning.
             */
            wanted = Math.min(top, bottom - viewport);
        }
        if (wanted == y) {
            return;
        }
        /*
         * A wheel glide that is still under way would carry the view away from the row again.
         */
        glideTarget[0] = -1;
        setVvalue(Math.max(0.0, Math.min(1.0, wanted / scrollable)));
    }

    /**
     * Tells which item is at the top of the view. The wrapper asks before it removes the oldest
     * rows, so it does not take away rows the user is looking at.
     *
     * @return index of the first item that is (partly) in view; 0 for an empty list and when nothing can scroll
     */
    public int firstVisibleIndex() {
        final int total = getItems().size();
        final double scrollable = laidOutScrollable();
        if (total == 0 || scrollable <= 0) {
            return 0;
        }
        final double y = Math.min(1, Math.max(0, getVvalue())) * scrollable;
        if (variableRowHeight.get() && rowTops.length == total + 1) {
            return rowAt(y, total);
        }
        final int row = (int) Math.floor(y / rowHeight());
        return Math.max(0, Math.min(total - 1, row * Math.max(1, currentCellsPerRow.get())));
    }

    /**
     * Tells whether the rows, as they are laid out right now, reach beyond the view.
     *
     * @return true when there is something to scroll
     */
    public boolean isScrollable() {
        return laidOutScrollable() > 0;
    }

    /**
     * The distance that can be scrolled, measured against the content height that is laid out right
     * now, because that is what the current scroll position refers to (see {@link #scrollByRows(int)}).
     *
     * @return the scrollable distance in pixels; zero or less when every row is in view
     */
    private double laidOutScrollable() {
        final double laidOut = contentPane.getHeight() > 0 ? contentPane.getHeight() : contentPane.prefHeight(-1);
        return laidOut - viewportHeight();
    }

    /**
     * The height of a visual row.
     *
     * @param row   index of the visual row
     * @param total number of items
     * @return the measured height in variable mode, the cell height otherwise
     */
    private double rowExtent(int row, int total) {
        if (variableRowHeight.get() && rowHeights.length == total && row >= 0 && row < total) {
            return rowHeights[row];
        }
        return rowHeight();
    }

    /**
     * Keeps the measured row heights with their rows when items are removed or added. The heights
     * are stored by index; without this a row removed at the top left every row behind it with the height of
     * its former neighbour (a short row after a removed tall one was taken for tall) until it came into view and
     * was measured again, and the scroll bar was wrong in the meantime.
     *
     * @param from    index where the change starts
     * @param removed number of items removed there
     * @param added   number of items added there
     */
    private void moveRowHeights(int from, int removed, int added) {
        final double[] known = rowHeights;
        /*
         * Heights that do not belong to the list as it was before this change can not be moved; the layout then
         * starts from assumed heights, as it always did.
         */
        if (from < 0 || from + removed > known.length || (removed == 0 && added == 0)) {
            return;
        }
        final double[] moved = new double[known.length - removed + added];
        System.arraycopy(known, 0, moved, 0, from);
        /*
         * New rows are assumed to have the cell height until they are measured.
         */
        Arrays.fill(moved, from, from + added, rowHeight());
        System.arraycopy(known, from + removed, moved, from + added, known.length - from - removed);
        rowHeights = moved;
        rowTopsDirty = true;
    }

    /**
     * Returns the selection model for the list view.
     * @return the selection model
     */
    public SelectionModel<T> getSelectionModel() {
        return selectionModel;
    }

    /**
     * Refreshes the list view: every visible cell is rebound to its item.
     * <p>
     * the selection is kept. A refresh only redraws the rows (for example after a language change);
     * the items are the same, so there is no reason to lose what the user selected. Rebinding re-applies the
     * selected state to each cell from the selection model.
     */
    public void refresh() {
        onUpdate();
    }

    /**
     * Moves the scroll position by a number of rows without animation, keeping the pixel offset
     * otherwise. Used after rows were removed from the top of the list, so the rows on screen stay where they are.
     *
     * @param rows items to move by (one row each in a single-column list); negative moves towards the top
     */
    public void scrollByRows(int rows) {
        /*
         * Measured against the content height that is laid out right now, because that is what the current
         * vvalue refers to; the scroll pane itself rescales vvalue when the content height changes afterwards.
         */
        final double laidOut = contentPane.getHeight() > 0 ? contentPane.getHeight() : contentPane.prefHeight(-1);
        final double scrollable = laidOut - viewportHeight();
        if (scrollable <= 0) {
            /*
             * Everything fits; there is no position to keep.
             */
            return;
        }
        /*
         * Items per visual row: a tiled list moves one row for every cellsPerRow items.
         */
        final double visualRows = rows / (double) Math.max(1, currentCellsPerRow.get());
        final double offset = getVvalue() * scrollable + visualRows * rowHeight();
        setVvalue(Math.max(0.0, Math.min(1.0, offset / scrollable)));
        /*
         * A wheel glide that is under way heads for a pixel offset measured before the rows moved: it is shifted
         * by the same distance, otherwise the glide would carry the view that many rows past where it was going.
         */
        if (glideTarget[0] >= 0) {
            glideTarget[0] = Math.max(0, glideTarget[0] + visualRows * rowHeight());
        }
    }

    /**
     * The row height in whole pixels. The CSS value may be given in em and come out fractional
     * (3.85em of a 13px font is 50.05px); rows placed at fractional positions would blur their hairlines.
     *
     * @return the rounded cell height, at least 1
     */
    private double rowHeight() {
        return Math.max(1, Math.round(getCellHeight()));
    }


    /*
     * ========================================= INTERNALS =============================================================
     */

    /**
     * Handles changes to the selection mode.
     * @param selectionMode the new selection mode
     */
    private void handleSelectionMode(SelectionModel.Mode selectionMode) {
        Objects.requireNonNull(selectionMode);
        selectionModel.setSelectionMode(selectionMode);
    }




    /**
     * The height of the visible area, inside the border, the padding and any horizontal scroll bar. The control's own
     * height is a little more, so a last row hidden under the border would count as visible against it.
     *
     * @return the viewport height in pixels, never negative
     */
    private double viewportHeight() {
        final Bounds viewport = getViewportBounds();
        if (viewport != null && viewport.getHeight() > 0) {
            return viewport.getHeight();
        }
        /*
         * No skin layout yet: the best guess is the height inside the insets.
         */
        return Math.max(0, getHeight() - snappedTopInset() - snappedBottomInset());
    }

    /**
     * Handles the resizing logic of the virtual flow.
     */
    private void handleResize() {
        double availableWidth = getWidth() - getRightGap()- getLeftGap();
        int calculatedCellsPerRow = Math.min(maxCellsPerRow.get(), Math.max(1, (int) (availableWidth / minCellWidthBreakPoint.get())));
        /*
         * Rows of different heights can not be tiled side by side.
         */
        if (variableRowHeight.get()) {
            calculatedCellsPerRow = 1;
        }
        if (currentCellsPerRow.get() != calculatedCellsPerRow) {
            currentCellsPerRow.set(calculatedCellsPerRow);
        }
        updateCells();
    }


    /**
     * Synchronises the on-screen cells with the current scroll position and
     * viewport size.
     * <p>
     * Only the rows intersecting the viewport (plus {@link #BUFFER_ROWS} on
     * each side) are bound to cell nodes. Cells that scroll away are recycled
     * into {@link #cellPool} and later rebound rather than recreated, so both
     * memory and per-frame cost stay O(visible) instead of O(total items).
     * <p>
     * A row/geometry gate makes the common "invoked every frame, nothing
     * changed" case a cheap early return.
     */
    private void updateCells() {
        /*
         * While changes of the items wait to be applied, the cells are about to be rebuilt as a
         * whole; placing them for a scroll position or a size in between would be work for nothing.
         */
        if (itemsDirty) {
            return;
        }
        /*
         * Measured rows have a layout of their own; the fixed layout below is untouched by it.
         */
        if (variableRowHeight.get()) {
            updateCellsVariable();
            return;
        }
        final double leftGap  = getLeftGap();
        final double rightGap = getRightGap();

        /*
         * Guard against zero/negative sizes while the control is initializing.
         */
        final double viewportW   = Math.max(0, getWidth() - rightGap - leftGap);
        final double viewportH   = Math.max(0, viewportHeight());
        final int    cellsPerRow = Math.max(1, currentCellsPerRow.get());

        final double cellWidth  = viewportW / cellsPerRow;
        final double cellHeight = rowHeight();

        final ObservableList<T> items = getItems();
        final int totalItems = items.size();

        if (totalItems == 0) {
            if (!activeCells.isEmpty() || !contentPane.getChildren().isEmpty()) {
                contentPane.beginBatch();
                try {
                    recycleAll();
                    contentPane.getChildren().clear();
                } finally {
                    contentPane.endBatch();
                }
            }
            contentPane.setContentHeight(0);
            contentHeightValue.set(0);
            invalidateGate();
            return;
        }

        /*
         * Total virtual height, applied once (not per child).
         */
        final int    rowCount      = (int) Math.ceil((double) totalItems / cellsPerRow);
        final double contentHeight = rowCount * cellHeight;
        contentPane.setContentHeight(contentHeight);
        contentHeightValue.set(contentHeight);

        /*
         * Visible row window, padded with a buffer on both sides.
         */
        /*
         * Avoid /0
         */
        final double scrollable      = Math.max(1, contentHeight - viewportH);
        final double v               = Math.min(1, Math.max(0, getVvalue()));
        final int    firstVisibleRow = (int) Math.floor((v * scrollable) / cellHeight);
        final int    visibleRowCount = (int) Math.ceil(viewportH / cellHeight);

        final int firstRow         = Math.max(0, firstVisibleRow - BUFFER_ROWS);
        final int lastRowExclusive = Math.min(rowCount, firstVisibleRow + visibleRowCount + BUFFER_ROWS);

        final int startIndex        = firstRow * cellsPerRow;
        final int endIndexExclusive = Math.min(totalItems, lastRowExclusive * cellsPerRow);

        /*
         * Gate: nothing to do if the window and cell geometry are unchanged.
         */
        if (startIndex == lastStartIndex
                && endIndexExclusive == lastEndIndex
                && cellWidth == lastCellWidth
                && cellHeight == lastCellHeight
                && cellsPerRow == lastCellsPerRow) {
            return;
        }

        /*
         * Keep the pool to about one screenful so memory stays bounded.
         */
        poolCapacity = (endIndexExclusive - startIndex) + cellsPerRow;

        contentPane.beginBatch();
        try {
            /*
             * 1) Recycle cells that fell outside the window.
             */
            scratchRemove.clear();
            final Iterator<Map.Entry<Integer, NfxCell<T>>> it = activeCells.entrySet().iterator();
            while (it.hasNext()) {
                final Map.Entry<Integer, NfxCell<T>> entry = it.next();
                final int idx = entry.getKey();
                if (idx < startIndex || idx >= endIndexExclusive) {
                    scratchRemove.add(entry.getValue());
                    recycle(entry.getValue());
                    it.remove();
                }
            }
            if (!scratchRemove.isEmpty()) {
                contentPane.getChildren().removeAll(scratchRemove);
            }

            /*
             * 2) Bind and position every cell inside the window.
             */
            scratchAdd.clear();
            for (int idx = startIndex; idx < endIndexExclusive; idx++) {
                NfxCell<T> cell = activeCells.get(idx);
                if (cell == null) {
                    cell = obtainCell();
                    cell.updateIndex(idx);
                    cell.update(items.get(idx));
                    activeCells.put(idx, cell);
                    scratchAdd.add(cell);
                }
                final int row = idx / cellsPerRow;
                final int col = idx % cellsPerRow;
                cell.resizeRelocate(leftGap + col * cellWidth, row * cellHeight, cellWidth, cellHeight);
            }
            if (!scratchAdd.isEmpty()) {
                contentPane.getChildren().addAll(scratchAdd);
            }

            lastStartIndex = startIndex;
            lastEndIndex   = endIndexExclusive;
            lastCellWidth  = cellWidth;
            lastCellHeight = cellHeight;
            lastCellsPerRow = cellsPerRow;
        } finally {
            contentPane.endBatch();
        }
    }


    /**
     * The layout for rows that are as tall as their content.
     * <p>
     * The height of a row is only known once a cell shows it, so the list works with assumed heights (the cell
     * height) for rows it has not shown yet and replaces them with measured ones as rows come into view. A pass
     * binds the rows in view, measures them, and when a measurement changed the picture it places everything again;
     * the row at the top of the viewport stays where it is while the heights around it settle, so the content does
     * not jump under the user. Still only the rows in view (plus a buffer) have cells.
     */
    private void updateCellsVariable() {
        if (placingRows) {
            return;
        }
        placingRows = true;
        try {
            placeVariableRows();
        } finally {
            placingRows = false;
        }
    }

    /**
     * Does the work of {@link #updateCellsVariable()}.
     */
    private void placeVariableRows() {
        final double leftGap   = getLeftGap();
        final double rightGap  = getRightGap();
        final double cellWidth = Math.max(0, getWidth() - rightGap - leftGap);
        final double viewportH = Math.max(0, viewportHeight());
        final ObservableList<T> items = getItems();
        final int total = items.size();

        if (total == 0) {
            if (!activeCells.isEmpty() || !contentPane.getChildren().isEmpty()) {
                contentPane.beginBatch();
                try {
                    recycleAll();
                    contentPane.getChildren().clear();
                } finally {
                    contentPane.endBatch();
                }
            }
            rowHeights = new double[0];
            rowTopsDirty = true;
            contentPane.setContentHeight(0);
            contentHeightValue.set(0);
            invalidateGate();
            return;
        }

        /*
         * One height per item. Rows that are new get the assumed height; the heights already known are kept, so a
         * page appended at the end does not make the rows above forget what was measured.
         */
        final double assumed = rowHeight();
        if (rowHeights.length != total) {
            final double[] known = rowHeights;
            rowHeights = new double[total];
            Arrays.fill(rowHeights, assumed);
            System.arraycopy(known, 0, rowHeights, 0, Math.min(known.length, total));
            rowTopsDirty = true;
        }
        sumRowTops(total);

        double content    = rowTops[total];
        double scrollable = Math.max(0, content - viewportH);
        double y          = Math.min(1, Math.max(0, getVvalue())) * scrollable;
        int start = 0;
        int end   = 0;

        contentPane.beginBatch();
        try {
            for (int pass = 0; pass < MEASURE_PASSES; pass++) {
                /*
                 * The row at the top of the viewport, and how far it is scrolled out of it.
                 */
                final int first = rowAt(y, total);
                final double within = y - rowTops[first];
                start = Math.max(0, first - BUFFER_ROWS);
                end = first;
                final double bottom = y + viewportH;
                while (end < total && rowTops[end] < bottom) {
                    end++;
                }
                end = Math.min(total, end + BUFFER_ROWS);

                /*
                 * 1) Recycle cells that fell outside the window.
                 */
                scratchRemove.clear();
                final Iterator<Map.Entry<Integer, NfxCell<T>>> it = activeCells.entrySet().iterator();
                while (it.hasNext()) {
                    final Map.Entry<Integer, NfxCell<T>> entry = it.next();
                    final int idx = entry.getKey();
                    if (idx < start || idx >= end) {
                        scratchRemove.add(entry.getValue());
                        recycle(entry.getValue());
                        it.remove();
                    }
                }
                if (!scratchRemove.isEmpty()) {
                    contentPane.getChildren().removeAll(scratchRemove);
                }

                /*
                 * 2) Bind the rows of the window and measure them.
                 */
                boolean changed = false;
                for (int idx = start; idx < end; idx++) {
                    NfxCell<T> cell = activeCells.get(idx);
                    if (cell == null) {
                        cell = obtainCell();
                        cell.updateIndex(idx);
                        cell.update(items.get(idx));
                        activeCells.put(idx, cell);
                        /*
                         * In the scene before it is measured: a node outside it has no styles and no size.
                         */
                        contentPane.getChildren().add(cell);
                        cell.applyCss();
                    }
                    final double height = measureRow(cell, cellWidth, assumed);
                    if (Math.abs(height - rowHeights[idx]) > 0.5) {
                        rowHeights[idx] = height;
                        changed = true;
                    }
                }
                if (!changed) {
                    break;
                }
                /*
                 * Heights moved: sum up again and keep the top row where it was.
                 */
                rowTopsDirty = true;
                sumRowTops(total);
                content    = rowTops[total];
                scrollable = Math.max(0, content - viewportH);
                y          = Math.min(scrollable, rowTops[first] + within);
            }

            /*
             * 3) Place every bound row at its measured top with its measured height.
             */
            for (Map.Entry<Integer, NfxCell<T>> entry : activeCells.entrySet()) {
                final int idx = entry.getKey();
                entry.getValue().resizeRelocate(leftGap, rowTops[idx], cellWidth, rowHeights[idx]);
            }
        } finally {
            contentPane.endBatch();
        }

        poolCapacity = (end - start) + 1;
        contentPane.setContentHeight(content);
        contentHeightValue.set(content);
        /*
         * The scroll position is a fraction of the scrollable height. That height just changed, so the fraction that
         * shows the same rows is another one.
         */
        final double v = scrollable <= 0 ? 0 : Math.min(1, y / scrollable);
        if (Math.abs(v - getVvalue()) > 1e-6) {
            setVvalue(v);
        }
    }

    /**
     * Sums the row heights into the row tops when they are out of date.
     *
     * @param total number of rows
     */
    private void sumRowTops(int total) {
        if (!rowTopsDirty && rowTops.length == total + 1) {
            return;
        }
        if (rowTops.length != total + 1) {
            rowTops = new double[total + 1];
        }
        double top = 0;
        for (int i = 0; i < total; i++) {
            rowTops[i] = top;
            top += rowHeights[i];
        }
        rowTops[total] = top;
        rowTopsDirty = false;
    }

    /**
     * Finds the row that covers a vertical position, by binary search over the row tops.
     *
     * @param y     position in the content, in pixels
     * @param total number of rows, at least 1
     * @return index of the row whose top is at or above the position and whose bottom is below it
     */
    private int rowAt(double y, int total) {
        int low = 0;
        int high = total - 1;
        while (low < high) {
            final int middle = (low + high + 1) >>> 1;
            if (rowTops[middle] <= y) {
                low = middle;
            } else {
                high = middle - 1;
            }
        }
        return low;
    }

    /**
     * Measures how tall a cell wants to be at a width. The content of a cell is asked directly,
     * with the width, because that is what makes a wrapping text answer with the height of all its lines.
     *
     * @param cell     the bound cell, attached to the scene
     * @param width    the width the row gets
     * @param smallest the smallest height a row may have
     * @return the height in whole pixels
     */
    private double measureRow(NfxCell<T> cell, double width, double smallest) {
        final double inner = Math.max(0, width - cell.snappedLeftInset() - cell.snappedRightInset());
        double tallest = 0;
        for (Node child : cell.getChildrenUnmodifiable()) {
            if (!child.isManaged()) {
                continue;
            }
            tallest = Math.max(tallest, child.prefHeight(inner));
        }
        final double height = tallest + cell.snappedTopInset() + cell.snappedBottomInset();
        return Math.max(smallest, Math.ceil(height));
    }

    /**
     * Tells whether rows are as tall as their content.
     *
     * @return the property; false by default
     */
    public BooleanProperty variableRowHeightProperty() {
        return variableRowHeight;
    }

    /**
     * The total height of all rows as last laid out (measured rows count with their real height,
     * rows not shown yet with the assumed one).
     *
     * @return the read-only property
     */
    public ReadOnlyDoubleProperty contentHeightProperty() {
        return contentHeightValue.getReadOnlyProperty();
    }

    /**
     * The top of a row in the content, for scrolling to it.
     *
     * @param row   index of the visual row
     * @param total number of items
     * @return the top in pixels: the measured one in variable mode, row times cell height otherwise
     */
    private double rowTop(int row, int total) {
        if (variableRowHeight.get() && rowTops.length == total + 1 && row >= 0 && row <= total) {
            return rowTops[row];
        }
        return row * rowHeight();
    }

    /**
     * Obtains a cell ready to be bound to an item.
     * <p>
     * Reuses a node from {@link #cellPool} when one is available, otherwise
     * creates a fresh one via the cell factory.
     *
     * @return a cell node, not yet bound to any item
     */
    private NfxCell<T> obtainCell() {
        NfxCell<T> cell = cellPool.poll();
        if (cell == null) {
            cell = createCellNode();
        }
        return cell;
    }

    /**
     * Creates a brand-new cell node from the current cell factory.
     * @return the created cell
     */
    private NfxCell<T> createCellNode() {
        NfxCell<T> cell = getCellFactory().call(this.parent);
        /*
         * The viewport positions cells manually; opt them out of parent layout.
         */
        cell.setManaged(false);
        return cell;
    }

    /**
     * Returns a cell to {@link #cellPool} for later reuse.
     * <p>
     * Cells beyond {@link #poolCapacity} are dropped so the pool cannot grow
     * without bound (for example after the viewport has been shrunk).
     *
     * @param cell the cell to recycle
     */
    private void recycle(NfxCell<T> cell) {
        if (cellPool.size() < poolCapacity) {
            cellPool.push(cell);
        }
    }

    /**
     * Recycles every currently active cell back into the pool and clears the
     * active map. Does not detach nodes from the scene graph.
     */
    private void recycleAll() {
        for (NfxCell<T> cell : activeCells.values()) {
            recycle(cell);
        }
        activeCells.clear();
    }

    /**
     * Re-applies the selected state to every on-screen cell from the current
     * selection model. Runs in O(visible cells).
     */
    private void refreshSelectionStates() {
        for (NfxCell<T> cell : activeCells.values()) {
            cell.setSelected(getSelectionModel().isSelected(cell.getItem()));
        }
    }

    /**
     * Invalidates the layout gate so the next {@link #updateCells()} call
     * performs a full rebind instead of being skipped.
     */
    private void invalidateGate() {
        lastStartIndex = -1;
        lastEndIndex   = -1;
        lastCellWidth  = -1;
        lastCellHeight = -1;
        lastCellsPerRow = -1;
    }


    /**
     * Returns the first item in the virtual flow.
     * @return the first item, or null if the list is empty
     */
    public T getFirstItem() {
        return getItems().isEmpty() ? null : getItems().getFirst();
    }

    /**
     * Returns the last item in the virtual flow.
     * @return the last item, or null if the list is empty
     */
    public T getLastItem() {
        return getItems().isEmpty() ? null : getItems().getLast();
    }

    /**
     * Scrolls to the cell containing the specified item.
     * @param item the item to scroll to
     */
    private void scrollToItemInternal(T item) {
        final int index = getItems().indexOf(item);
        if (index < 0) {
            return;
        }
        final int cellsPerRow = Math.max(1, currentCellsPerRow.get());
        final int row = index / cellsPerRow;
        final double scrollable = contentPane.getHeight() - viewportHeight();
        if (scrollable <= 0) {
            /*
             * Content already fits the viewport; nothing to scroll.
             */
            return;
        }
        /*
         * The top of the row comes from rowTop, which knows measured rows.
         */
        final double value = Math.min(rowTop(row, getItems().size()) / scrollable, 1.0);

        /*
         * A scroll still under way is stopped first: two timelines on the same value would pull against each other
         * until the older one ends, and the list would land on the older item.
         */
        if (scrollAnimation != null) {
            scrollAnimation.stop();
        }
        glideTarget[0] = -1;
        Timeline timeline = new Timeline(
                new KeyFrame(Duration.seconds(.5),
                        new KeyValue(vvalueProperty(), value, EASE_OUT)));
        timeline.setOnFinished(event -> {
            scrollAnimation = null;
            updateCells();
        });
        scrollAnimation = timeline;
        timeline.play();
    }


    /**
     * The animated scroll of {@link #scrollToItemInternal(Object)} under way, null when none.
     */
    private Timeline scrollAnimation;

    /**
     * Called when an update is needed.
     * Resets the state and handles resizing.
     */
    private void onUpdate() {
        /*
         * A full rebuild leaves nothing to catch up with.
         */
        itemsDirty = false;
        pruneSelection();
        reset();
        handleResize();
    }

    /**
     * Notes that the items changed and makes sure the cells are rebuilt soon, once. "Soon" is the
     * next layout of the list (a frame of the window) or the moment the running code has finished, whichever
     * comes first; a caller that needs the list up to date earlier gets it through {@link #flushItems()}.
     */
    private void markItemsDirty() {
        if (variableRowHeight.get()) {
            /*
             * Rows of their own height are measured while they are built, and their heights decide the size of
             * lists that are as tall as their content; such lists are short (notes, a timeline) and do not get
             * pages of rows, so they are rebuilt at once as before.
             */
            onUpdate();
            return;
        }
        /*
         * The height of the content is a matter of counting rows. It is brought up to date now, not with the
         * cells: a list that is as tall as its content must get its new size here, outside a layout pass (a size
         * that changes in the middle of a pass is not laid out until something else asks for a layout).
         */
        final int total = getItems() == null ? 0 : getItems().size();
        final int rows = (int) Math.ceil((double) total / Math.max(1, currentCellsPerRow.get()));
        contentPane.setContentHeight(rows * rowHeight());
        contentHeightValue.set(rows * rowHeight());
        itemsDirty = true;
        /*
         * The frame that follows rebuilds the cells in its layout pass.
         */
        requestLayout();
        if (flushQueued) {
            return;
        }
        flushQueued = true;
        try {
            /*
             * Not every change is followed by a frame (a list that is not shown, a change that keeps the size).
             */
            Platform.runLater(() -> {
                flushQueued = false;
                flushItems();
            });
        } catch (IllegalStateException noToolkit) {
            /*
             * Without a running toolkit (a list built in a plain unit test) nothing can be queued: rebuild now.
             */
            flushQueued = false;
            flushItems();
        }
    }

    /**
     * Rebuilds the cells now if changes of the items are waiting. Cheap when nothing waits.
     */
    public void flushItems() {
        if (itemsDirty) {
            onUpdate();
        }
    }

    /**
     * Applies waiting changes of the items before the list is laid out, so a frame always shows
     * the rows of the list as it is.
     */
    @Override
    protected void layoutChildren() {
        flushItems();
        super.layoutChildren();
    }

    /**
     * Takes out of the selection the items that left the list for good.
     */
    private void pruneSelection() {
        if (!selectionPrunePending) {
            return;
        }
        selectionPrunePending = false;
        ObservableList<T> items = getItems();
        Set<T> present = items == null ? Set.of() : new HashSet<>(items);
        List<T> gone = new ArrayList<>();
        for (T item : getSelectionModel().getSelectedItems()) {
            if (!present.contains(item)) {
                gone.add(item);
            }
        }
        if (!gone.isEmpty()) {
            getSelectionModel().getSelectedItems().removeAll(gone);
        }
    }

    /**
     * Resets the viewport: recycles all active cells into the pool and clears
     * the content pane. The pool itself is intentionally kept so the recycled
     * cells can be reused by the layout pass that follows.
     */
    private void reset() {
        recycleAll();
        contentPane.reset();
        invalidateGate();
    }

    /**
     * Fully resets the viewport, discarding every cell, shown or
     * pooled, instead of recycling them.
     * <p>
     * Used when the cell factory changes: cells built by the previous factory
     * must not be reused, so the next layout pass is forced to create fresh
     * ones.
     */
    private void hardReset() {
        activeCells.clear();
        cellPool.clear();
        contentPane.reset();
        invalidateGate();
    }


    /**
     * Styleables class
     */
    private static class StyleableProperties {
        /**
         * CssMetaData for cell height.
         */
        private static final CssMetaData<BaseListView<?>, Number> CELL_HEIGHT =
                new CssMetaData<>("-nfx-cell-height", SizeConverter.getInstance(), 50.0) {
                    /*
                     * CSS may set the value unless the property is bound.
                     */
                    @Override
                    public boolean isSettable(BaseListView<?> n) {
                        return n.cellHeight == null || !n.cellHeight.isBound();
                    }

                    /*
                     * The property CSS writes to.
                     */
                    @Override
                    public StyleableProperty<Number> getStyleableProperty(BaseListView<?> n) {
                        return n.cellHeightProperty();
                    }
                };

        /**
         * CssMetaData for minimum cell width.
         */
        private static final CssMetaData<BaseListView<?>, Number> MIN_CELL_WIDTH_BREAK_POINT =
                new CssMetaData<>("-nfx-min-cell-width-break-point", SizeConverter.getInstance(), 100.0) {
                    /*
                     * CSS may set the value unless the property is bound.
                     */
                    @Override
                    public boolean isSettable(BaseListView<?> n) {
                        return n.minCellWidthBreakPoint == null || !n.minCellWidthBreakPoint.isBound();
                    }

                    /*
                     * The property CSS writes to.
                     */
                    @Override
                    public StyleableProperty<Number> getStyleableProperty(BaseListView<?> n) {
                        return n.minCellWidthBreakPointProperty();
                    }
                };

        /**
         * CssMetaData for maximum cells per row.
         */
        private static final CssMetaData<BaseListView<?>, Number> MAX_CELLS_PER_ROW =
                new CssMetaData<>("-nfx-max-cells-per-row", SizeConverter.getInstance(), 12) {
                    /*
                     * CSS may set the value unless the property is bound.
                     */
                    @Override
                    public boolean isSettable(BaseListView<?> n) {
                        return n.maxCellsPerRow == null || !n.maxCellsPerRow.isBound();
                    }

                    /*
                     * The property CSS writes to.
                     */
                    @Override
                    public StyleableProperty<Number> getStyleableProperty(BaseListView<?> n) {
                        return n.maxCellsPerRowProperty();
                    }
                };

        /**
         * CssMetaData for right gap.
         */
        private static final CssMetaData<BaseListView<?>, Number> RIGHT_GAP =
                new CssMetaData<>("-nfx-right-gap", SizeConverter.getInstance(), 15) {
                    /*
                     * CSS may set the value unless the property is bound.
                     */
                    @Override
                    public boolean isSettable(BaseListView<?> n) {
                        return n.rightGap == null || !n.rightGap.isBound();
                    }

                    /*
                     * The property CSS writes to.
                     */
                    @Override
                    public StyleableProperty<Number> getStyleableProperty(BaseListView<?> n) {
                        return n.rightGapProperty();
                    }
                };

        /**
         * CssMetaData for left gap.
         */
        private static final CssMetaData<BaseListView<?>, Number> LEFT_GAP =
                new CssMetaData<>("-nfx-left-gap", SizeConverter.getInstance(), 5d) {
                    /*
                     * CSS may set the value unless the property is bound.
                     */
                    @Override
                    public boolean isSettable(BaseListView<?> n) {
                        return n.leftGap == null || !n.leftGap.isBound();
                    }

                    /*
                     * The property CSS writes to.
                     */
                    @Override
                    public StyleableProperty<Number> getStyleableProperty(BaseListView<?> n) {
                        return n.leftGapProperty();
                    }
                };

        /**
         * List of all styleable properties.
         */
        private static final List<CssMetaData<? extends Styleable, ?>> STYLEABLES;
        static {
            final List<CssMetaData<? extends Styleable, ?>> cssMetaData = new ArrayList<>(ScrollPane.getClassCssMetaData());
            cssMetaData.add(CELL_HEIGHT);
            cssMetaData.add(MIN_CELL_WIDTH_BREAK_POINT);
            cssMetaData.add(MAX_CELLS_PER_ROW);
            cssMetaData.add(RIGHT_GAP);
            cssMetaData.add(LEFT_GAP);
            STYLEABLES = Collections.unmodifiableList(cssMetaData);
        }
    }

    /**
     * Returns the class-level CSS metadata.
     * @return the list of CssMetaData
     */
    public static List<CssMetaData<? extends Styleable, ?>> getClassCssMetaData() {
        return StyleableProperties.STYLEABLES;
    }

    /**
     * Returns the control-level CSS metadata.
     * @return the list of CssMetaData
     */
    @Override
    public List<CssMetaData<? extends Styleable, ?>> getControlCssMetaData() {
        return getClassCssMetaData();
    }

    /**
     * Returns the default cell factory.
     * @return the callback used to create cells
     */
    private Callback<NfxListView<T>, NfxCell<T>> defaultCellFactory() {
        return new Callback<>() {
            /*
             * Makes a cell that shows the item as text.
             */
            @Override
            public NfxCell<T> call(NfxListView<T> listView) {
                return new NfxCell<>(listView) {
                    /*
                     * Shows the item as text.
                     */
                    @Override
                    public void update(T item) {
                        super.update(item);
                        setText(String.format("%s", item));
                    }
                };
            }
        };
    }
}
