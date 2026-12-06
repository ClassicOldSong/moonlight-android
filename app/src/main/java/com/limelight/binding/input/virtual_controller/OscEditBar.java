package com.limelight.binding.input.virtual_controller;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import com.limelight.R;

/**
 * Floating toolbar for editing the on-screen gamepad, used live in a stream and in the settings editor.
 * The ✥ button unlocks dragging it from anywhere; only the ☰ button hides or shows it.
 */
@SuppressLint({"ViewConstructor", "ClickableViewAccessibility"})
class OscEditBar extends LinearLayout {
    private static final int REPEAT_DELAY_MS = 400;
    private static final int REPEAT_INTERVAL_MS = 40;

    private final VirtualController controller;
    private final Button toggle;
    private final Button move;
    private final Button resize;
    private final Button undo;
    private final Button redo;
    private final int touchSlop;
    private final int activeBg;
    private final int activeText;
    private float downX, downY, startX, startY;
    private boolean dragging;
    private final Button grip;
    private boolean movable;

    OscEditBar(VirtualController controller, Context context) {
        super(context);
        this.controller = controller;
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        activeBg = accent(context, com.google.android.material.R.attr.colorPrimaryContainer, 0xFF4F378B);
        activeText = accent(context, com.google.android.material.R.attr.colorOnPrimaryContainer, 0xFFEADDFF);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setBackground(rounded(0xE01A1A1A, 8));
        setPadding(dp(8), dp(6), dp(8), dp(6));
        setElevation(dp(8));

        // Moving the bar starts locked, so a slip while pressing a button can't move it
        grip = icon(this, "✥", R.string.osc_editor_drag_unlock, v -> {
            movable = !movable;
            refresh();
        });

        // Arrow keys laid out like a keyboard: up on top, left/down/right below
        LinearLayout arrows = column(this);
        LinearLayout up = row(arrows);
        LinearLayout lower = row(arrows);
        arrow(up, "▲", R.string.osc_editor_nudge_up, 0, -1);
        arrow(lower, "◀", R.string.osc_editor_nudge_left, -1, 0);
        arrow(lower, "▼", R.string.osc_editor_nudge_down, 0, 1);
        arrow(lower, "▶", R.string.osc_editor_nudge_right, 1, 0);

        LinearLayout rows = column(this);
        // Right-aligned rows put Reset above Exit
        rows.setGravity(Gravity.END);
        LinearLayout modes = row(rows);
        toggle = button(modes, context.getString(R.string.osc_editor_toggle),
                v -> setMode(VirtualController.ControllerMode.DisableEnableButtons));
        move = button(modes, context.getString(R.string.osc_editor_move),
                v -> setMode(VirtualController.ControllerMode.MoveButtons));
        resize = button(modes, context.getString(R.string.osc_editor_resize),
                v -> setMode(VirtualController.ControllerMode.ResizeButtons));
        button(modes, context.getString(R.string.osc_editor_to_top), v -> controller.raiseNext());
        undo = icon(modes, "↶", R.string.osc_editor_undo, v -> controller.undo());
        redo = icon(modes, "↷", R.string.osc_editor_redo, v -> controller.redo());
        icon(modes, "⟲", R.string.osc_editor_reset, v -> controller.requestReset());

        LinearLayout actions = row(rows);
        // Default is read-only: only Save as new
        enable(button(actions, context.getString(R.string.save), v -> controller.requestSave()), !controller.isDefaultLayout());
        button(actions, context.getString(R.string.osc_editor_save_as), v -> controller.requestSaveAsNew());
        button(actions, context.getString(R.string.osc_editor_exit), v -> controller.requestExit());

        refresh();
    }

    void refresh() {
        style(grip, movable);
        grip.setContentDescription(getContext().getString(
                movable ? R.string.osc_editor_drag_lock : R.string.osc_editor_drag_unlock));
        VirtualController.ControllerMode mode = controller.getControllerMode();
        style(toggle, mode == VirtualController.ControllerMode.DisableEnableButtons);
        style(move, mode == VirtualController.ControllerMode.MoveButtons);
        style(resize, mode == VirtualController.ControllerMode.ResizeButtons);
        enable(undo, controller.canUndo());
        enable(redo, controller.canRedo());
    }

    private static void enable(Button btn, boolean on) {
        btn.setEnabled(on);
        btn.setAlpha(on ? 1f : 0.35f);
    }

    private Button icon(LinearLayout row, String symbol, int description, OnClickListener listener) {
        Button btn = button(row, symbol, listener);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        btn.setPadding(dp(10), dp(2), dp(10), dp(2));
        btn.setContentDescription(getContext().getString(description));
        return btn;
    }

    private void setMode(VirtualController.ControllerMode mode) {
        controller.setControllerMode(mode);
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent event) {
        if (!movable) {
            return false;
        }
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            startDrag(event);
        } else if (event.getActionMasked() == MotionEvent.ACTION_MOVE && pastSlop(event)) {
            dragging = true;
        }
        return dragging;
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        // Taps on the background do nothing; only ☰ hides the bar. Still consumed so they don't reach the stream.
        if (!movable) {
            return true;
        }
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                startDrag(event);
                break;
            case MotionEvent.ACTION_MOVE:
                if (dragging || pastSlop(event)) {
                    dragging = true;
                    View parent = (View) getParent();
                    setX(clamp(startX + event.getRawX() - downX, parent.getWidth() - getWidth()));
                    setY(clamp(startY + event.getRawY() - downY, parent.getHeight() - getHeight()));
                }
                break;
            default:
                break;
        }
        return true;
    }

    private void startDrag(MotionEvent event) {
        dragging = false;
        downX = event.getRawX();
        downY = event.getRawY();
        startX = getX();
        startY = getY();
    }

    private boolean pastSlop(MotionEvent event) {
        return Math.hypot(event.getRawX() - downX, event.getRawY() - downY) > touchSlop;
    }

    private static float clamp(float value, int max) {
        return Math.max(0, Math.min(max, value));
    }

    private LinearLayout column(LinearLayout parent) {
        LinearLayout column = new LinearLayout(getContext());
        column.setOrientation(VERTICAL);
        column.setGravity(Gravity.CENTER_HORIZONTAL);
        LayoutParams lp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(4), 0, dp(4), 0);
        parent.addView(column, lp);
        return column;
    }

    private LinearLayout row(LinearLayout parent) {
        LinearLayout row = new LinearLayout(getContext());
        row.setGravity(Gravity.CENTER_VERTICAL);
        LayoutParams lp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(2), 0, dp(2));
        parent.addView(row, lp);
        return row;
    }

    /** Artemis theme color (Material3 on Android 10+), with the Material3 dark default as fallback. */
    static int accent(Context context, int attr, int fallback) {
        TypedValue value = new TypedValue();
        return context.getTheme().resolveAttribute(attr, value, true) && value.type >= TypedValue.TYPE_FIRST_COLOR_INT
                && value.type <= TypedValue.TYPE_LAST_COLOR_INT ? value.data : fallback;
    }

    private Button button(LinearLayout row, String text, OnClickListener listener) {
        Button btn = new Button(getContext());
        btn.setText(text);
        btn.setAllCaps(false);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        btn.setMinHeight(0);
        btn.setMinimumHeight(0);
        btn.setMinWidth(0);
        btn.setMinimumWidth(0);
        btn.setPadding(dp(10), dp(6), dp(10), dp(6));
        btn.setStateListAnimator(null);
        btn.setOnClickListener(listener);
        style(btn, false);
        LayoutParams lp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(2), 0, dp(2), 0);
        row.addView(btn, lp);
        return btn;
    }

    // One pixel per tap, repeating while held
    private void arrow(LinearLayout row, String symbol, int description, int dx, int dy) {
        Button btn = button(row, symbol, v -> controller.nudgeSelected(dx, dy));
        btn.setWidth(dp(40));
        btn.setGravity(Gravity.CENTER);
        btn.setContentDescription(getContext().getString(description));
        Runnable repeat = new Runnable() {
            @Override
            public void run() {
                controller.nudgeSelected(dx, dy);
                btn.setTag(Boolean.TRUE);
                btn.postDelayed(this, REPEAT_INTERVAL_MS);
            }
        };
        btn.setOnTouchListener((v, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                btn.setTag(null);
                btn.postDelayed(repeat, REPEAT_DELAY_MS);
            } else if (event.getActionMasked() == MotionEvent.ACTION_UP
                    || event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                btn.removeCallbacks(repeat);
            }
            return false;
        });
        // A long hold already nudged; skip the extra click on release
        btn.setOnClickListener(v -> {
            if (btn.getTag() == null) controller.nudgeSelected(dx, dy);
            btn.setTag(null);
        });
    }

    private void style(Button btn, boolean active) {
        btn.setBackground(rounded(active ? activeBg : 0xFF333333, 6));
        btn.setTextColor(active ? activeText : 0xFFDDDDDD);
    }

    private GradientDrawable rounded(int color, int radius) {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(radius));
        bg.setColor(color);
        return bg;
    }

    static FrameLayout.LayoutParams defaultParams(Context context) {
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        params.topMargin = Math.round(8 * context.getResources().getDisplayMetrics().density);
        return params;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
