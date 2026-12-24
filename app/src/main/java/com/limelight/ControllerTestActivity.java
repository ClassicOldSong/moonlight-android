package com.limelight;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import com.limelight.binding.input.GameSirBleRumble;
import com.limelight.binding.input.ShizukuHidRumble;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class ControllerTestActivity extends Activity {

    private static final String[] COMBO_BTN_LABELS = {
            "A", "B", "X", "Y", "L1", "R1", "L2", "R2",
            "L3", "R3", "Up", "Down", "Left", "Right", "Start", "Select"
    };
    private static final int[] COMBO_BTN_HID_CODES = {
            436, 437, 439, 440, 442, 443, 446, 447,
            448, 449, 432, 433, 434, 435, 445, 444
    };

    private GameSirBleRumble gameSirBleRumble;
    private ShizukuHidRumble shizukuHidRumble;

    private int simulatedAmplitude = 200;
    private int leftGripIntensity = 4;
    private int rightGripIntensity = 4;
    private int ljsInner = 5;
    private int ljsOuter = 100;
    private int rjsInner = 5;
    private int rjsOuter = 100;
    private int ltFront = 5;
    private int rtFront = 5;
    private boolean triggerTestEnabled = false;
    private boolean rumbleActive = false;

    private final List<Integer> l4Selection = new ArrayList<>();
    private final List<Integer> r4Selection = new ArrayList<>();

    private TextView statusText;
    private TextView pollRateText;
    private TextView triggerReadout;
    private GamepadVisualView gamepadVisualView;

    private long lastMotionEventTimeMs = -1L;
    private final long[] recentDeltasMs = new long[64];
    private int deltaIndex = 0;
    private int deltaCount = 0;
    private long lastPollUiUpdateMs = 0L;

    private interface IntConsumer {
        void accept(int value);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        gameSirBleRumble = new GameSirBleRumble();
        shizukuHidRumble = new ShizukuHidRumble();

        initConnectedBackends();

        ScrollView scrollView = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        root.setPadding(pad, pad, pad, pad);
        scrollView.addView(root);

        TextView title = new TextView(this);
        title.setText("Controller & GameSir G8+ Control Center");
        title.setTextSize(20f);
        title.setTypeface(null, Typeface.BOLD);
        root.addView(title);

        statusText = new TextView(this);
        statusText.setPadding(0, dp(8), 0, dp(4));
        updateStatusText();
        root.addView(statusText);

        pollRateText = new TextView(this);
        pollRateText.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        pollRateText.setText("Polling: move a stick continuously to measure Hz / ms...");
        pollRateText.setPadding(0, dp(4), 0, dp(8));
        root.addView(pollRateText);

        Button refreshBtn = new Button(this);
        refreshBtn.setText("Refresh / Reconnect BLE");
        refreshBtn.setOnClickListener(v -> {
            if (ensureBluetoothPermission()) {
                initConnectedBackends();
                Handler h = new Handler(Looper.getMainLooper());
                h.postDelayed(this::updateStatusText, 1200);
                h.postDelayed(this::updateStatusText, 2400);
            }
        });
        root.addView(refreshBtn);

        if (ensureBluetoothPermission()) {
            Handler h = new Handler(Looper.getMainLooper());
            h.postDelayed(this::updateStatusText, 1200);
            h.postDelayed(this::updateStatusText, 2400);
        }

        CheckBox shizukuMasterSwitch = new CheckBox(this);
        shizukuMasterSwitch.setText("Enable Shizuku HID Fallback (when BLE is unavailable)");
        shizukuMasterSwitch.setChecked(ShizukuHidRumble.isShizukuEnabled(this));
        shizukuMasterSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            ShizukuHidRumble.setShizukuEnabled(this, isChecked);
            if (!isChecked && shizukuHidRumble != null) {
                shizukuHidRumble.close();
            } else {
                initConnectedBackends();
            }
            updateStatusText();
        });
        root.addView(shizukuMasterSwitch);

        // 1. Live Rumble & Trigger Test
        addSectionHeader(root, "1. Rumble & Trigger Test");
        addSeekBarRow(root, "Test Amplitude", 0, 255, simulatedAmplitude, "/ 255", value -> {
            simulatedAmplitude = value;
            if (rumbleActive && !triggerTestEnabled) {
                short val = (short) (simulatedAmplitude << 8);
                sendRumble(val, val);
            }
        });

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setPadding(0, dp(4), 0, dp(8));

        Button testBtn = new Button(this);
        testBtn.setText("Test Rumble");
        testBtn.setOnClickListener(v -> {
            initConnectedBackends();
            rumbleActive = true;
            short val = (short) (simulatedAmplitude << 8);
            sendRumble(val, val);
        });
        btnRow.addView(testBtn);

        Button stopBtn = new Button(this);
        stopBtn.setText("Stop Rumble");
        stopBtn.setOnClickListener(v -> stopRumble());
        btnRow.addView(stopBtn);
        root.addView(btnRow);

        CheckBox triggerCheck = new CheckBox(this);
        triggerCheck.setText("Live LT / RT Trigger Rumble Test");
        triggerCheck.setOnCheckedChangeListener((buttonView, isChecked) -> {
            triggerTestEnabled = isChecked;
            if (!isChecked) {
                stopRumble();
                triggerReadout.setText("LT: 0%  |  RT: 0%");
            } else {
                initConnectedBackends();
            }
        });
        root.addView(triggerCheck);

        triggerReadout = new TextView(this);
        triggerReadout.setText("LT: 0%  |  RT: 0%");
        triggerReadout.setPadding(0, dp(4), 0, dp(12));
        root.addView(triggerReadout);

        // 2. Vibration Intensity (BLE Hardware)
        addSectionHeader(root, "2. Vibration Intensity (BLE Hardware)");
        addSeekBarRow(root, "Left Grip Motor", 0, 4, leftGripIntensity, "/ 4", v -> leftGripIntensity = v);
        addSeekBarRow(root, "Right Grip Motor", 0, 4, rightGripIntensity, "/ 4", v -> rightGripIntensity = v);
        Button applyVibBtn = new Button(this);
        applyVibBtn.setText("Apply Vibration Intensity (BLE)");
        applyVibBtn.setOnClickListener(v -> showBleResult(
                gameSirBleRumble.setHardwareVibrationIntensity(leftGripIntensity, rightGripIntensity),
                "Vibration intensity applied (" + leftGripIntensity + "/4, " + rightGripIntensity + "/4)"));
        root.addView(applyVibBtn);

        // 3. Joystick Settings (BLE)
        addSectionHeader(root, "3. Joystick Settings (BLE)");
        addSeekBarRow(root, "Left Stick Inner Deadzone", 0, 50, ljsInner, "%", v -> ljsInner = v);
        addSeekBarRow(root, "Left Stick Outer Deadzone", 50, 100, ljsOuter, "%", v -> ljsOuter = v);
        addSeekBarRow(root, "Right Stick Inner Deadzone", 0, 50, rjsInner, "%", v -> rjsInner = v);
        addSeekBarRow(root, "Right Stick Outer Deadzone", 50, 100, rjsOuter, "%", v -> rjsOuter = v);
        Button applyJsBtn = new Button(this);
        applyJsBtn.setText("Apply Joystick Deadzones (BLE)");
        applyJsBtn.setOnClickListener(v -> {
            boolean ok = gameSirBleRumble.setDeadzone(GameSirBleRumble.DEADZONE_LJS_INNER, ljsInner)
                    && gameSirBleRumble.setDeadzone(GameSirBleRumble.DEADZONE_LJS_OUTER, ljsOuter)
                    && gameSirBleRumble.setDeadzone(GameSirBleRumble.DEADZONE_RJS_INNER, rjsInner)
                    && gameSirBleRumble.setDeadzone(GameSirBleRumble.DEADZONE_RJS_OUTER, rjsOuter);
            showBleResult(ok, "Joystick deadzones applied");
        });
        root.addView(applyJsBtn);

        // 4. Trigger Settings (BLE)
        addSectionHeader(root, "4. Trigger Settings (BLE)");
        CheckBox ltQuickCheck = new CheckBox(this);
        ltQuickCheck.setText("LT Hair-Trigger (Quick Mode)");
        root.addView(ltQuickCheck);

        CheckBox rtQuickCheck = new CheckBox(this);
        rtQuickCheck.setText("RT Hair-Trigger (Quick Mode)");
        root.addView(rtQuickCheck);

        addSeekBarRow(root, "LT Front Deadzone", 0, 50, ltFront, "%", v -> ltFront = v);
        addSeekBarRow(root, "RT Front Deadzone", 0, 50, rtFront, "%", v -> rtFront = v);
        Button applyTrigBtn = new Button(this);
        applyTrigBtn.setText("Apply Trigger Settings (BLE)");
        applyTrigBtn.setOnClickListener(v -> {
            boolean ok = gameSirBleRumble.setTriggerQuickMode(ltQuickCheck.isChecked(), rtQuickCheck.isChecked())
                    && gameSirBleRumble.setDeadzone(GameSirBleRumble.DEADZONE_LT_FRONT, ltFront)
                    && gameSirBleRumble.setDeadzone(GameSirBleRumble.DEADZONE_RT_FRONT, rtFront);
            showBleResult(ok, "Trigger settings applied");
        });
        root.addView(applyTrigBtn);

        // 5. Button Layout (BLE)
        addSectionHeader(root, "5. Button Layout (BLE)");
        RadioGroup layoutGroup = new RadioGroup(this);
        RadioButton xboxRadio = new RadioButton(this);
        xboxRadio.setText("Xbox Layout (A/B/X/Y)");
        xboxRadio.setId(View.generateViewId());
        RadioButton switchRadio = new RadioButton(this);
        switchRadio.setText("Switch Layout (B/A/Y/X)");
        switchRadio.setId(View.generateViewId());
        layoutGroup.addView(xboxRadio);
        layoutGroup.addView(switchRadio);
        layoutGroup.check(xboxRadio.getId());
        root.addView(layoutGroup);

        Button applyLayoutBtn = new Button(this);
        applyLayoutBtn.setText("Apply Button Layout (BLE)");
        applyLayoutBtn.setOnClickListener(v -> {
            boolean isSwitch = layoutGroup.getCheckedRadioButtonId() == switchRadio.getId();
            showBleResult(gameSirBleRumble.setKeyLayout(isSwitch),
                    isSwitch ? "Switch layout applied" : "Xbox layout applied");
        });
        root.addView(applyLayoutBtn);

        // 6. Back Buttons L4 / R4 Combo Mapping (BLE)
        addSectionHeader(root, "6. Back Buttons L4 / R4 (Combo up to 2 buttons)");
        Button l4Btn = new Button(this);
        l4Btn.setText("L4: Unmapped");
        l4Btn.setOnClickListener(v -> openComboDialog("L4", l4Selection, l4Btn));
        root.addView(l4Btn);

        Button r4Btn = new Button(this);
        r4Btn.setText("R4: Unmapped");
        r4Btn.setOnClickListener(v -> openComboDialog("R4", r4Selection, r4Btn));
        root.addView(r4Btn);

        Button applyBackBtn = new Button(this);
        applyBackBtn.setText("Apply Back Buttons (BLE)");
        applyBackBtn.setOnClickListener(v -> {
            boolean ok = gameSirBleRumble.setBackButtonCombo(GameSirBleRumble.BACK_BTN_L4, toHidArray(l4Selection))
                    && gameSirBleRumble.setBackButtonCombo(GameSirBleRumble.BACK_BTN_R4, toHidArray(r4Selection));
            showBleResult(ok, "Back buttons (L4/R4) mapped");
        });
        root.addView(applyBackBtn);

        // 7. Live Animated Gamepad Tester
        addSectionHeader(root, "7. Live Gamepad Tester");
        gamepadVisualView = new GamepadVisualView(this);
        LinearLayout.LayoutParams visParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(310));
        visParams.topMargin = dp(6);
        gamepadVisualView.setLayoutParams(visParams);
        root.addView(gamepadVisualView);

        setContentView(scrollView);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            scrollView.requestUnbufferedDispatch(
                    InputDevice.SOURCE_CLASS_JOYSTICK | InputDevice.SOURCE_CLASS_BUTTON);
        }
    }

    private void openComboDialog(String btnName, List<Integer> selection, Button targetBtn) {
        boolean[] checked = new boolean[COMBO_BTN_LABELS.length];
        for (int idx : selection) {
            if (idx >= 0 && idx < checked.length) {
                checked[idx] = true;
            }
        }
        new AlertDialog.Builder(this)
                .setTitle(btnName + " Mapping (max 2 buttons)")
                .setMultiChoiceItems(COMBO_BTN_LABELS, checked, (dialog, which, isChecked) -> {
                    if (isChecked) {
                        int count = 0;
                        for (boolean c : checked) {
                            if (c) count++;
                        }
                        if (count > 2) {
                            checked[which] = false;
                            ((AlertDialog) dialog).getListView().setItemChecked(which, false);
                            Toast.makeText(this, "Max 2 buttons per combo", Toast.LENGTH_SHORT).show();
                        }
                    }
                })
                .setNeutralButton("Unmap", (dialog, which) -> {
                    selection.clear();
                    targetBtn.setText(btnName + ": Unmapped");
                })
                .setPositiveButton("OK", (dialog, which) -> {
                    selection.clear();
                    StringBuilder label = new StringBuilder();
                    for (int i = 0; i < checked.length; i++) {
                        if (checked[i]) {
                            selection.add(i);
                            if (label.length() > 0) label.append(" + ");
                            label.append(COMBO_BTN_LABELS[i]);
                        }
                    }
                    targetBtn.setText(btnName + ": " + (label.length() == 0 ? "Unmapped" : label.toString()));
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private int[] toHidArray(List<Integer> indices) {
        int[] out = new int[indices.size()];
        for (int i = 0; i < indices.size(); i++) {
            out[i] = COMBO_BTN_HID_CODES[indices.get(i)];
        }
        return out;
    }

    private void addSectionHeader(LinearLayout root, String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(16f);
        tv.setTypeface(null, Typeface.BOLD);
        tv.setPadding(0, dp(16), 0, dp(6));
        root.addView(tv);
    }

    private void addSeekBarRow(LinearLayout root, String labelPrefix, int min, int max, int initial,
                               String suffix, IntConsumer onChange) {
        TextView label = new TextView(this);
        label.setText(labelPrefix + ": " + initial + suffix);
        root.addView(label);

        SeekBar sb = new SeekBar(this);
        sb.setMax(max - min);
        sb.setProgress(initial - min);
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int val = min + progress;
                label.setText(labelPrefix + ": " + val + suffix);
                onChange.accept(val);
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {}

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {}
        });
        root.addView(sb);
    }

    private boolean ensureBluetoothPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT}, 1002);
            return false;
        }
        return true;
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == 1002 && grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            initConnectedBackends();
            new Handler(Looper.getMainLooper()).postDelayed(this::updateStatusText, 1200);
        } else {
            updateStatusText();
        }
    }

    private void showBleResult(boolean ok, String successMsg) {
        Toast.makeText(this,
                ok ? successMsg : "BLE GATT not ready (connect GameSir-G8+ first)",
                Toast.LENGTH_SHORT).show();
        updateStatusText();
    }

    private void initConnectedBackends() {
        boolean hasPairedBle = GameSirBleRumble.hasPairedGameSirBleDevice(this);
        boolean isActiveGameSirBle = false;
        boolean shizukuEnabled = ShizukuHidRumble.isShizukuEnabled(this);
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice dev = InputDevice.getDevice(id);
            if (dev == null) {
                continue;
            }
            if (GameSirBleRumble.isGameSirController(dev)) {
                isActiveGameSirBle = true;
                gameSirBleRumble.connect(this, true);
            }
            if (shizukuEnabled && !hasPairedBle && ShizukuHidRumble.isSupportedHidController(dev)) {
                shizukuHidRumble.connect(this, dev);
            }
        }
        if (hasPairedBle && !isActiveGameSirBle) {
            gameSirBleRumble.connect(this, false);
        }
        if (statusText != null) {
            updateStatusText();
        }
    }

    private void updateStatusText() {
        StringBuilder sb = new StringBuilder();
        boolean hasBtPerm = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED;
        sb.append("Nearby Devices (BT) Permission: ").append(hasBtPerm ? "Granted" : "MISSING").append("\n");
        sb.append("GameSir BLE GATT: ").append(gameSirBleRumble.getLinkSummary()).append("\n");
        sb.append("Detected controllers:\n");
        boolean any = false;
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice dev = InputDevice.getDevice(id);
            if (dev == null) {
                continue;
            }
            boolean isGamepad = (dev.getSources() & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
                    || (dev.getSources() & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK;
            if (!isGamepad) {
                continue;
            }
            any = true;
            sb.append("• ").append(dev.getName())
              .append(String.format(" (0x%04x:0x%04x)", dev.getVendorId(), dev.getProductId()))
              .append("\n");
        }
        if (!any) {
            sb.append("• None");
        }
        statusText.setText(sb.toString().trim());
    }

    private void sendRumble(short left, short right) {
        if (gamepadVisualView != null) {
            gamepadVisualView.setRumble((left & 0xFFFF) >>> 8, (right & 0xFFFF) >>> 8);
        }
        boolean bleSent = false;
        if (gameSirBleRumble != null && gameSirBleRumble.isReady()) {
            gameSirBleRumble.rumble(left, right);
            bleSent = true;
        }
        if (!bleSent && ShizukuHidRumble.isShizukuEnabled(this) && shizukuHidRumble != null) {
            for (int id : InputDevice.getDeviceIds()) {
                InputDevice dev = InputDevice.getDevice(id);
                if (dev != null && ShizukuHidRumble.isSupportedHidController(dev)) {
                    shizukuHidRumble.connect(this, dev);
                    break;
                }
            }
            shizukuHidRumble.rumble(left, right);
        }
    }

    private void stopRumble() {
        rumbleActive = false;
        if (gamepadVisualView != null) {
            gamepadVisualView.setRumble(0, 0);
        }
        if (gameSirBleRumble != null && gameSirBleRumble.isReady()) {
            gameSirBleRumble.rumble((short) 0, (short) 0);
        }
        if (shizukuHidRumble != null) {
            shizukuHidRumble.rumble((short) 0, (short) 0);
        }
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if ((event.getSource() & InputDevice.SOURCE_GAMEPAD) != 0
                || (event.getSource() & InputDevice.SOURCE_DPAD) != 0) {
            if (gamepadVisualView != null) {
                gamepadVisualView.setKeyPressed(event.getKeyCode(), event.getAction() == KeyEvent.ACTION_DOWN);
            }
            if (event.getKeyCode() != KeyEvent.KEYCODE_BACK) {
                return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }

    private void recordMotionSample(long eventTimeMs) {
        if (lastMotionEventTimeMs > 0L) {
            long delta = eventTimeMs - lastMotionEventTimeMs;
            if (delta > 0L && delta < 250L) {
                recentDeltasMs[deltaIndex] = delta;
                deltaIndex = (deltaIndex + 1) % recentDeltasMs.length;
                if (deltaCount < recentDeltasMs.length) {
                    deltaCount++;
                }
            } else if (delta >= 250L) {
                deltaCount = 0;
                deltaIndex = 0;
            }
        }
        lastMotionEventTimeMs = eventTimeMs;

        if (pollRateText != null && deltaCount >= 5 && (eventTimeMs - lastPollUiUpdateMs) >= 120L) {
            lastPollUiUpdateMs = eventTimeMs;
            long sum = 0L;
            long min = Long.MAX_VALUE;
            long max = 0L;
            for (int i = 0; i < deltaCount; i++) {
                long d = recentDeltasMs[i];
                sum += d;
                if (d < min) min = d;
                if (d > max) max = d;
            }
            double avg = (double) sum / deltaCount;
            double hz = avg > 0.0 ? (1000.0 / avg) : 0.0;
            pollRateText.setText(String.format(java.util.Locale.US,
                    "Polling: %.0f Hz  |  Avg: %.1f ms  |  Min: %d ms  |  Max: %d ms",
                    hz, avg, min, max));
        }
    }

    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent event) {
        if ((event.getSource() & InputDevice.SOURCE_JOYSTICK) != 0) {
            int hist = event.getHistorySize();
            for (int i = 0; i < hist; i++) {
                recordMotionSample(event.getHistoricalEventTime(i));
            }
            recordMotionSample(event.getEventTime());

            float lx = event.getAxisValue(MotionEvent.AXIS_X);
            float ly = event.getAxisValue(MotionEvent.AXIS_Y);
            float rx = event.getAxisValue(MotionEvent.AXIS_Z);
            float ry = event.getAxisValue(MotionEvent.AXIS_RZ);
            float hatX = event.getAxisValue(MotionEvent.AXIS_HAT_X);
            float hatY = event.getAxisValue(MotionEvent.AXIS_HAT_Y);
            float lt = Math.max(
                    event.getAxisValue(MotionEvent.AXIS_LTRIGGER),
                    event.getAxisValue(MotionEvent.AXIS_BRAKE));
            float rt = Math.max(
                    event.getAxisValue(MotionEvent.AXIS_RTRIGGER),
                    event.getAxisValue(MotionEvent.AXIS_GAS));
            lt = Math.max(0f, Math.min(1f, lt));
            rt = Math.max(0f, Math.min(1f, rt));

            if (gamepadVisualView != null) {
                gamepadVisualView.updateAxes(lx, ly, rx, ry, lt, rt, hatX, hatY);
            }

            if (triggerTestEnabled) {
                int leftAmp = Math.round(lt * simulatedAmplitude);
                int rightAmp = Math.round(rt * simulatedAmplitude);
                sendRumble((short) (leftAmp << 8), (short) (rightAmp << 8));
                triggerReadout.setText(String.format("LT: %d%%  |  RT: %d%%",
                        Math.round(lt * 100f), Math.round(rt * 100f)));
            }
        }
        return super.dispatchGenericMotionEvent(event);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (gameSirBleRumble != null) {
            gameSirBleRumble.close();
        }
        if (shizukuHidRumble != null) {
            shizukuHidRumble.close();
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private static class GamepadVisualView extends View {
        private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint activePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint barBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint barFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        private final Set<Integer> pressedKeys = new HashSet<>();
        private float lx, ly, rx, ry, lt, rt, hatX, hatY;
        private int rumbleL, rumbleR;

        GamepadVisualView(Context context) {
            super(context);
            bgPaint.setColor(Color.parseColor("#181C24"));
            strokePaint.setColor(Color.parseColor("#4A5568"));
            strokePaint.setStyle(Paint.Style.STROKE);
            strokePaint.setStrokeWidth(3f);
            activePaint.setColor(Color.parseColor("#38BDF8"));
            textPaint.setColor(Color.WHITE);
            textPaint.setTextAlign(Paint.Align.CENTER);
            textPaint.setTextSize(28f);
            barBgPaint.setColor(Color.parseColor("#2D3748"));
            barFillPaint.setColor(Color.parseColor("#22C55E"));
        }

        void setKeyPressed(int keyCode, boolean down) {
            if (down) {
                pressedKeys.add(keyCode);
            } else {
                pressedKeys.remove(keyCode);
            }
            invalidate();
        }

        void updateAxes(float lx, float ly, float rx, float ry, float lt, float rt, float hatX, float hatY) {
            this.lx = lx;
            this.ly = ly;
            this.rx = rx;
            this.ry = ry;
            this.lt = lt;
            this.rt = rt;
            this.hatX = hatX;
            this.hatY = hatY;
            invalidate();
        }

        void setRumble(int left, int right) {
            this.rumbleL = left;
            this.rumbleR = right;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth();
            float h = getHeight();
            canvas.drawRoundRect(new RectF(0, 0, w, h), 24f, 24f, bgPaint);

            // LT & RT bars
            drawBar(canvas, w * 0.06f, h * 0.08f, w * 0.36f, 26f, lt, String.format("LT %d%%", Math.round(lt * 100)));
            drawBar(canvas, w * 0.58f, h * 0.08f, w * 0.36f, 26f, rt, String.format("RT %d%%", Math.round(rt * 100)));

            // LB / RB pills
            drawButtonPill(canvas, w * 0.16f, h * 0.24f, "LB", pressedKeys.contains(KeyEvent.KEYCODE_BUTTON_L1));
            drawButtonPill(canvas, w * 0.84f, h * 0.24f, "RB", pressedKeys.contains(KeyEvent.KEYCODE_BUTTON_R1));

            // Select / Home / Start
            drawButtonPill(canvas, w * 0.40f, h * 0.24f, "SEL", pressedKeys.contains(KeyEvent.KEYCODE_BUTTON_SELECT));
            drawButtonPill(canvas, w * 0.50f, h * 0.24f, "HOME", pressedKeys.contains(KeyEvent.KEYCODE_BUTTON_MODE));
            drawButtonPill(canvas, w * 0.60f, h * 0.24f, "STR", pressedKeys.contains(KeyEvent.KEYCODE_BUTTON_START));

            // Left Stick & Right Stick
            float stickRadius = Math.min(w, h) * 0.14f;
            drawStick(canvas, w * 0.22f, h * 0.52f, stickRadius, lx, ly, "L3",
                    pressedKeys.contains(KeyEvent.KEYCODE_BUTTON_THUMBL));
            drawStick(canvas, w * 0.78f, h * 0.52f, stickRadius, rx, ry, "R3",
                    pressedKeys.contains(KeyEvent.KEYCODE_BUTTON_THUMBR));

            // D-Pad
            float dCx = w * 0.41f;
            float dCy = h * 0.52f;
            float dOff = 36f;
            drawButtonCircle(canvas, dCx, dCy - dOff, 22f, "↑", hatY < -0.5f || pressedKeys.contains(KeyEvent.KEYCODE_DPAD_UP));
            drawButtonCircle(canvas, dCx, dCy + dOff, 22f, "↓", hatY > 0.5f || pressedKeys.contains(KeyEvent.KEYCODE_DPAD_DOWN));
            drawButtonCircle(canvas, dCx - dOff, dCy, 22f, "←", hatX < -0.5f || pressedKeys.contains(KeyEvent.KEYCODE_DPAD_LEFT));
            drawButtonCircle(canvas, dCx + dOff, dCy, 22f, "→", hatX > 0.5f || pressedKeys.contains(KeyEvent.KEYCODE_DPAD_RIGHT));

            // ABXY
            float fCx = w * 0.59f;
            float fCy = h * 0.52f;
            drawButtonCircle(canvas, fCx, fCy - dOff, 22f, "Y", pressedKeys.contains(KeyEvent.KEYCODE_BUTTON_Y));
            drawButtonCircle(canvas, fCx, fCy + dOff, 22f, "A", pressedKeys.contains(KeyEvent.KEYCODE_BUTTON_A));
            drawButtonCircle(canvas, fCx - dOff, fCy, 22f, "X", pressedKeys.contains(KeyEvent.KEYCODE_BUTTON_X));
            drawButtonCircle(canvas, fCx + dOff, fCy, 22f, "B", pressedKeys.contains(KeyEvent.KEYCODE_BUTTON_B));

            // Rumble live bars
            drawBar(canvas, w * 0.06f, h * 0.84f, w * 0.36f, 24f, rumbleL / 255f, "Rumble L: " + rumbleL);
            drawBar(canvas, w * 0.58f, h * 0.84f, w * 0.36f, 24f, rumbleR / 255f, "Rumble R: " + rumbleR);
        }

        private void drawBar(Canvas canvas, float x, float y, float width, float height, float frac, String label) {
            frac = Math.max(0f, Math.min(1f, frac));
            canvas.drawRoundRect(new RectF(x, y, x + width, y + height), 10f, 10f, barBgPaint);
            if (frac > 0f) {
                canvas.drawRoundRect(new RectF(x, y, x + width * frac, y + height), 10f, 10f, barFillPaint);
            }
            textPaint.setTextSize(22f);
            canvas.drawText(label, x + width / 2f, y + height * 0.78f, textPaint);
        }

        private void drawButtonPill(Canvas canvas, float cx, float cy, String label, boolean active) {
            RectF r = new RectF(cx - 42f, cy - 20f, cx + 42f, cy + 20f);
            canvas.drawRoundRect(r, 12f, 12f, active ? activePaint : barBgPaint);
            canvas.drawRoundRect(r, 12f, 12f, strokePaint);
            textPaint.setTextSize(22f);
            canvas.drawText(label, cx, cy + 8f, textPaint);
        }

        private void drawButtonCircle(Canvas canvas, float cx, float cy, float r, String label, boolean active) {
            canvas.drawCircle(cx, cy, r, active ? activePaint : barBgPaint);
            canvas.drawCircle(cx, cy, r, strokePaint);
            textPaint.setTextSize(22f);
            canvas.drawText(label, cx, cy + 8f, textPaint);
        }

        private void drawStick(Canvas canvas, float cx, float cy, float radius, float x, float y, String label, boolean pressed) {
            canvas.drawCircle(cx, cy, radius, pressed ? activePaint : barBgPaint);
            canvas.drawCircle(cx, cy, radius, strokePaint);
            float dotX = cx + x * (radius * 0.75f);
            float dotY = cy + y * (radius * 0.75f);
            canvas.drawCircle(dotX, dotY, radius * 0.28f, activePaint);
            textPaint.setTextSize(20f);
            canvas.drawText(String.format("%s (%.2f, %.2f)", label, x, y), cx, cy + radius + 24f, textPaint);
        }
    }
}
