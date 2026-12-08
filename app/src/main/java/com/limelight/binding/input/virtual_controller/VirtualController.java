/**
 * Created by Karim Mreisi.
 */

package com.limelight.binding.input.virtual_controller;

import android.app.AlertDialog;
import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.util.DisplayMetrics;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.Toast;


import com.limelight.LimeLog;
import com.limelight.R;
import com.limelight.binding.input.ControllerHandler;
import com.limelight.preferences.PreferenceConfiguration;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class VirtualController {
    public static class ControllerInputContext {
//        public short inputMap = 0x0000;
        public int inputMap = 0;
        public byte leftTrigger = 0x00;
        public byte rightTrigger = 0x00;
        public short rightStickX = 0x0000;
        public short rightStickY = 0x0000;
        public short leftStickX = 0x0000;
        public short leftStickY = 0x0000;
    }

    public enum ControllerMode {
        Active,
        MoveButtons,
        ResizeButtons,
        DisableEnableButtons
    }

    private static final boolean _PRINT_DEBUG_INFORMATION = false;

    private final ControllerHandler controllerHandler;
    private final Context context;
    private final Handler handler;

    private final Runnable delayedRetransmitRunnable = new Runnable() {
        @Override
        public void run() {
            sendControllerInputContextInternal();
        }
    };

    private FrameLayout frame_layout = null;

    ControllerMode currentMode = ControllerMode.Active;
    ControllerInputContext inputContext = new ControllerInputContext();

    private Button buttonConfigure = null;

    // Edit mode: the floating toolbar, the button last touched, and whether anything changed
    private OscEditBar editBar;
    private VirtualControllerElement selected;
    private boolean dirty;
    private Runnable onEditEnd;

    // Undo/redo: layout copies taken before each change, newest first; cleared when editing ends
    private static final int HISTORY_LIMIT = 50;
    private final ArrayDeque<Map<String, String>> undoStack = new ArrayDeque<>();
    private final ArrayDeque<Map<String, String>> redoStack = new ArrayDeque<>();
    // A run of arrow nudges on one button is one undo step
    private VirtualControllerElement lastNudged;

    private List<VirtualControllerElement> elements = new ArrayList<>();

    private Vibrator vibrator;

    private final VibrationEffect defaultVibrationEffect;

    public VirtualController(final ControllerHandler controllerHandler, FrameLayout layout, final Context context) {
        this.controllerHandler = controllerHandler;
        this.frame_layout = layout;
        this.context = context;
        this.handler = new Handler(Looper.getMainLooper());

        this.vibrator = (Vibrator) context.getSystemService(Context.VIBRATOR_SERVICE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            defaultVibrationEffect = VibrationEffect.createOneShot(10, VibrationEffect.DEFAULT_AMPLITUDE);
        } else {
            defaultVibrationEffect = null;
        }

        buttonConfigure = new Button(context);
        buttonConfigure.setAlpha(0.25f);
        buttonConfigure.setFocusable(false);
        buttonConfigure.setText("\u2630");
        buttonConfigure.setTextColor(0xFFFFFFFF);
        buttonConfigure.setPadding(0, 0, 0, 0);
        buttonConfigure.setBackgroundColor(0xFF333333);
        buttonConfigure.setContentDescription(context.getString(R.string.osc_editor_menu));
        buttonConfigure.setOnClickListener(v -> {
            if (currentMode == ControllerMode.Active) {
                startEditing();
            } else {
                editBar.setVisibility(editBar.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
            }
        });
    }

    Handler getHandler() {
        return handler;
    }

    public void hide() {
        for (VirtualControllerElement element : elements) {
            element.setVisibility(View.GONE);
        }

        buttonConfigure.setVisibility(View.GONE);
        if (editBar != null) {
            editBar.setVisibility(View.GONE);
        }
    }

    public void show() {
        if (currentMode == ControllerMode.DisableEnableButtons) {
            showElements();
        } else {
            showEnabledElements();
        }

        buttonConfigure.setVisibility(View.VISIBLE);
    }

    public int switchShowHide() {
        if (buttonConfigure.getVisibility() == View.VISIBLE) {
            hide();
            return 0;
        } else {
            show();
            return 1;
        }
    }

    public void showElements(){
        for(VirtualControllerElement element : elements){
            element.setVisibility(View.VISIBLE);
        }
    }

    public void showEnabledElements(){
        for(VirtualControllerElement element: elements){
            element.setVisibility( element.enabled ? View.VISIBLE : View.GONE );
        }
    }

    public void removeElements() {
        for (VirtualControllerElement element : elements) {
            frame_layout.removeView(element);
        }
        elements.clear();

        frame_layout.removeView(buttonConfigure);
        removeEditBar();
        currentMode = ControllerMode.Active;
        selected = null;
        dirty = false;
        clearHistory();
    }

    public void setOpacity(int opacity) {
        for (VirtualControllerElement element : elements) {
            element.setOpacity(opacity);
        }
    }


    public void addElement(VirtualControllerElement element, int x, int y, int width, int height) {
        elements.add(element);
        FrameLayout.LayoutParams layoutParams = new FrameLayout.LayoutParams(width, height);
        layoutParams.setMargins(x, y, 0, 0);

        frame_layout.addView(element, layoutParams);
    }

    public List<VirtualControllerElement> getElements() {
        return elements;
    }

    private static final void _DBG(String text) {
        if (_PRINT_DEBUG_INFORMATION) {
            LimeLog.info("VirtualController: " + text);
        }
    }

    public void refreshLayout() {
        // Rebuilt buttons start visible, so remember whether the user had hidden the controller
        boolean hidden = buttonConfigure.getVisibility() != View.VISIBLE;
        removeElements();

        DisplayMetrics screen = context.getResources().getDisplayMetrics();

        int buttonSize = (int)(screen.heightPixels*0.06f);
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(buttonSize, buttonSize);
        params.leftMargin = 15;
        params.topMargin = 15;
        frame_layout.addView(buttonConfigure, params);

        // Start with the default layout
        VirtualControllerConfigurationLoader.createDefaultLayout(this, context);

        // Apply user preferences onto the default layout
        VirtualControllerConfigurationLoader.loadFromPreferences(this, context);

        if (hidden) {
            hide();
        }
    }

    public ControllerMode getControllerMode() {
        return currentMode;
    }

    public void setControllerMode(ControllerMode mode) {
        currentMode = mode;
        if (mode == ControllerMode.DisableEnableButtons) {
            showElements();
        } else {
            showEnabledElements();
        }

        if (editBar != null) {
            editBar.refresh();
        }
        for (VirtualControllerElement element : elements) {
            element.invalidate();
        }
    }

    public void startEditing() {
        if (editBar == null) {
            editBar = new OscEditBar(this, context);
            frame_layout.addView(editBar, OscEditBar.defaultParams(context));
        }
        editBar.setVisibility(View.VISIBLE);
        buttonConfigure.setVisibility(View.VISIBLE);
        setControllerMode(ControllerMode.MoveButtons);
    }

    /** Runs after edit mode ends through Save, Save as new or Exit. */
    public void setOnEditEnd(Runnable onEditEnd) {
        this.onEditEnd = onEditEnd;
    }

    private void removeEditBar() {
        if (editBar != null) {
            frame_layout.removeView(editBar);
            editBar = null;
        }
    }

    private void endEditing() {
        removeEditBar();
        VirtualControllerElement previous = selected;
        selected = null;
        if (previous != null) {
            previous.invalidate();
        }
        dirty = false;
        clearHistory();
        setControllerMode(ControllerMode.Active);
        if (onEditEnd != null) {
            onEditEnd.run();
        }
    }

    VirtualControllerElement getSelected() {
        return selected;
    }

    void select(VirtualControllerElement element) {
        VirtualControllerElement previous = selected;
        selected = element;
        if (previous != null) {
            previous.invalidate();
        }
        element.invalidate();
    }

    /** Call right before a change, so Undo can return to the layout as it is now. */
    void beginChange() {
        undoStack.push(VirtualControllerConfigurationLoader.buildProfileMap(this, context));
        if (undoStack.size() > HISTORY_LIMIT) {
            undoStack.removeLast();
        }
        redoStack.clear();
        lastNudged = null;
        dirty = true;
        if (editBar != null) {
            editBar.refresh();
        }
    }

    boolean canUndo() {
        return !undoStack.isEmpty();
    }

    boolean canRedo() {
        return !redoStack.isEmpty();
    }

    void undo() {
        if (canUndo()) {
            redoStack.push(VirtualControllerConfigurationLoader.buildProfileMap(this, context));
            restore(undoStack.pop());
        }
    }

    void redo() {
        if (canRedo()) {
            undoStack.push(VirtualControllerConfigurationLoader.buildProfileMap(this, context));
            restore(redoStack.pop());
        }
    }

    private void restore(Map<String, String> layout) {
        VirtualControllerConfigurationLoader.applyLayout(this, layout);
        lastNudged = null;
        dirty = true;
        // Re-applies visibility for the mode and refreshes the bar
        setControllerMode(currentMode);
    }

    private void clearHistory() {
        undoStack.clear();
        redoStack.clear();
        lastNudged = null;
    }

    void requestReset() {
        new AlertDialog.Builder(context)
                .setMessage(R.string.osc_editor_reset_confirm)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.osc_editor_reset_ok, (d, w) -> resetToDefault())
                .show();
    }

    /** Rebuilds the built-in layout; nothing is saved until Save. */
    void resetToDefault() {
        beginChange();
        for (VirtualControllerElement element : elements) {
            frame_layout.removeView(element);
        }
        elements.clear();
        selected = null;
        VirtualControllerConfigurationLoader.createDefaultLayout(this, context);
        if (editBar != null) {
            // New buttons were added on top; keep the bar above them
            editBar.bringToFront();
        }
        setControllerMode(currentMode);
    }

    void nudgeSelected(int dx, int dy) {
        if (selected == null) {
            toast(R.string.osc_editor_select_first);
            return;
        }
        if (selected != lastNudged) {
            beginChange();
            lastNudged = selected;
        }
        selected.nudge(dx, dy);
    }

    /** Brings the lowest button stacked on the selected one to the front and selects it. */
    void raiseNext() {
        if (selected == null) {
            toast(R.string.osc_editor_select_first);
            return;
        }
        List<int[]> boxes = new ArrayList<>();
        for (VirtualControllerElement element : elements) {
            boolean shown = element.enabled || currentMode == ControllerMode.DisableEnableButtons;
            boxes.add(shown ? element.box() : null);
        }
        VirtualControllerElement next = elements.get(lowestStacked(boxes, elements.indexOf(selected)));
        beginChange();
        raise(next);
        select(next);
        toast(context.getString(R.string.osc_editor_raised, next.label()));
    }

    /** The element list is kept in stacking order, bottom first. */
    private void raise(VirtualControllerElement element) {
        List<VirtualControllerElement> order = new ArrayList<>(elements);
        order.remove(element);
        order.add(element);
        applyOrder(order);
    }

    void applyOrder(List<VirtualControllerElement> order) {
        if (order.equals(elements)) {
            return;
        }
        // Re-insert in the same slot, so other views in the stream layout keep their place
        int slot = Integer.MAX_VALUE;
        for (VirtualControllerElement element : elements) {
            slot = Math.min(slot, frame_layout.indexOfChild(element));
        }
        for (VirtualControllerElement element : elements) {
            frame_layout.removeView(element);
        }
        elements.clear();
        for (VirtualControllerElement element : order) {
            frame_layout.addView(element, slot + elements.size(), element.getLayoutParams());
            elements.add(element);
        }
    }

    static boolean intersects(int[] a, int[] b) {
        return a[0] < b[0] + b[2] && b[0] < a[0] + a[2] && a[1] < b[1] + b[3] && b[1] < a[1] + a[3];
    }

    /** Boxes are {left, top, width, height} bottom first, null when hidden. */
    static int lowestStacked(List<int[]> boxes, int selectedIndex) {
        if (boxes.get(selectedIndex) == null) {
            return selectedIndex;
        }
        for (int i = 0; i < boxes.size(); i++) {
            if (i != selectedIndex && boxes.get(i) != null && intersects(boxes.get(i), boxes.get(selectedIndex))) {
                return Math.min(i, selectedIndex);
            }
        }
        return selectedIndex;
    }

    static List<int[]> overlappingPairs(List<int[]> boxes) {
        List<int[]> pairs = new ArrayList<>();
        for (int i = 0; i < boxes.size(); i++) {
            for (int j = i + 1; j < boxes.size(); j++) {
                if (boxes.get(i) != null && boxes.get(j) != null && intersects(boxes.get(i), boxes.get(j))) {
                    pairs.add(new int[] { i, j });
                }
            }
        }
        return pairs;
    }

    /**
     * Moves the upper button of each overlapping pair out the shortest way that stays on screen
     * (maxW/maxH 0 = no limit). Returns new boxes; buttons that cannot be freed keep overlapping.
     */
    static List<int[]> separate(List<int[]> boxes, int maxW, int maxH) {
        List<int[]> out = new ArrayList<>();
        for (int[] box : boxes) {
            out.add(box == null ? null : box.clone());
        }
        for (int pass = 0; pass < 20; pass++) {
            List<int[]> pairs = overlappingPairs(out);
            if (pairs.isEmpty()) {
                break;
            }
            for (int[] pair : pairs) {
                int[] a = out.get(pair[0]);
                int[] b = out.get(pair[1]);
                if (!intersects(a, b)) {
                    continue;
                }
                int[][] moves = {
                        {a[0] + a[2] - b[0], 0}, {a[0] - b[0] - b[2], 0},
                        {0, a[1] + a[3] - b[1]}, {0, a[1] - b[1] - b[3]}};
                java.util.Arrays.sort(moves, (m, n) -> Integer.compare(
                        Math.abs(m[0]) + Math.abs(m[1]), Math.abs(n[0]) + Math.abs(n[1])));
                for (int[] move : moves) {
                    int x = b[0] + move[0];
                    int y = b[1] + move[1];
                    if (x >= 0 && y >= 0 && (maxW <= 0 || x + b[2] <= maxW) && (maxH <= 0 || y + b[3] <= maxH)) {
                        b[0] = x;
                        b[1] = y;
                        break;
                    }
                }
            }
        }
        return out;
    }

    private void checkOverlaps(Runnable save) {
        List<int[]> boxes = new ArrayList<>();
        for (VirtualControllerElement element : elements) {
            boxes.add(element.enabled ? element.box() : null);
        }
        List<int[]> pairs = overlappingPairs(boxes);
        if (pairs.isEmpty()) {
            save.run();
            return;
        }
        StringBuilder names = new StringBuilder();
        for (int[] pair : pairs) {
            names.append('\n').append(elements.get(pair[0]).label())
                    .append(" + ").append(elements.get(pair[1]).label());
        }
        VirtualControllerElement first = elements.get(pairs.get(0)[0]);
        new AlertDialog.Builder(context)
                .setTitle(R.string.osc_editor_overlap_title)
                .setMessage(context.getString(R.string.osc_editor_overlap_message, names.toString()))
                .setPositiveButton(R.string.osc_editor_overlap_fix, (d, w) -> {
                    startEditing();
                    beginChange();
                    List<int[]> moved = separate(boxes, frame_layout.getWidth(), frame_layout.getHeight());
                    for (int i = 0; i < elements.size(); i++) {
                        if (boxes.get(i) != null) {
                            elements.get(i).nudge(moved.get(i)[0] - boxes.get(i)[0], moved.get(i)[1] - boxes.get(i)[1]);
                        }
                    }
                    select(first);
                })
                .setNegativeButton(R.string.osc_editor_overlap_save, (d, w) -> save.run())
                .show();
    }

    /** Default is the built-in layout: it can only be saved as a new layout. */
    boolean isDefaultLayout() {
        return GamepadLayouts.DEFAULT.equals(GamepadLayouts.active(context));
    }

    void requestSave() {
        if (isDefaultLayout()) {
            requestSaveAsNew();
            return;
        }
        checkOverlaps(() -> {
            VirtualControllerConfigurationLoader.saveProfile(this, context);
            toast(R.string.osc_editor_saved);
            endEditing();
        });
    }

    void requestSaveAsNew() {
        checkOverlaps(() -> {
            EditText input = new EditText(context);
            input.setSingleLine(true);
            // Landscape full-screen keyboard would cover the dialog's OK button
            input.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI | EditorInfo.IME_ACTION_DONE);
            input.setHint(R.string.osc_layout_name);
            new AlertDialog.Builder(context)
                    .setTitle(R.string.osc_layout_name)
                    .setView(input)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(android.R.string.ok, (d, w) -> {
                        String name = input.getText().toString().trim();
                        if (name.isEmpty()) return;
                        String file = GamepadLayouts.add(context, name,
                                VirtualControllerConfigurationLoader.buildProfileMap(this, context));
                        // Used for the rest of this stream; the settings editor also saves it as the pick
                        GamepadLayouts.setSessionLayout(file);
                        toast(R.string.osc_editor_saved);
                        endEditing();
                    })
                    .show();
        });
    }

    /** Leaves edit mode without saving, asking first if something changed. */
    public void requestExit() {
        if (!dirty) {
            leaveUnsaved();
            return;
        }
        new AlertDialog.Builder(context)
                .setMessage(R.string.osc_editor_discard_confirm)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.osc_editor_discard, (d, w) -> leaveUnsaved())
                .show();
    }

    private void leaveUnsaved() {
        if (!dirty) {
            endEditing();
            return;
        }
        // Reload the saved layout, which also leaves edit mode
        refreshLayout();
        show();
        if (onEditEnd != null) {
            onEditEnd.run();
        }
    }

    private void toast(int text) {
        toast(context.getString(text));
    }

    private void toast(String text) {
        Toast.makeText(context, text, Toast.LENGTH_SHORT).show();
    }

    public ControllerInputContext getControllerInputContext() {
        return inputContext;
    }

    private void sendControllerInputContextInternal() {
        _DBG("INPUT_MAP + " + inputContext.inputMap);
        _DBG("LEFT_TRIGGER " + inputContext.leftTrigger);
        _DBG("RIGHT_TRIGGER " + inputContext.rightTrigger);
        _DBG("LEFT STICK X: " + inputContext.leftStickX + " Y: " + inputContext.leftStickY);
        _DBG("RIGHT STICK X: " + inputContext.rightStickX + " Y: " + inputContext.rightStickY);

        if (controllerHandler != null) {
            controllerHandler.reportOscState(
                    inputContext.inputMap,
                    inputContext.leftStickX,
                    inputContext.leftStickY,
                    inputContext.rightStickX,
                    inputContext.rightStickY,
                    inputContext.leftTrigger,
                    inputContext.rightTrigger
            );
        }
    }

    public void sendControllerInputContext(long vibrationDuration, int vibrationAmplitude) {
        // Cancel retransmissions of prior gamepad inputs
        handler.removeCallbacks(delayedRetransmitRunnable);

        sendControllerInputContextInternal();
        if (frame_layout != null && PreferenceConfiguration.readPreferences(context).enableKeyboardVibrate) {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                VibrationEffect effect;
                if (vibrationDuration == 0) {
                    effect = defaultVibrationEffect;
                } else {
                    effect = VibrationEffect.createOneShot(vibrationDuration, vibrationAmplitude);
                }
                vibrator.vibrate(effect);
            } else {
                if (vibrationDuration == 0) {
                    vibrationDuration = 10;
                }
                vibrator.vibrate(vibrationDuration);
            }
        }
        // HACK: GFE sometimes discards gamepad packets when they are received
        // very shortly after another. This can be critical if an axis zeroing packet
        // is lost and causes an analog stick to get stuck. To avoid this, we retransmit
        // the gamepad state a few times unless another input event happens before then.
        handler.postDelayed(delayedRetransmitRunnable, 25);
        handler.postDelayed(delayedRetransmitRunnable, 50);
        handler.postDelayed(delayedRetransmitRunnable, 75);
    }

    public void sendControllerInputContext() {
        sendControllerInputContext(0, 0);
    }
}
