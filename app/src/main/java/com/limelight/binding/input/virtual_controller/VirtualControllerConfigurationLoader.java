/**
 * Created by Karim Mreisi.
 */

package com.limelight.binding.input.virtual_controller;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.util.DisplayMetrics;
import android.view.WindowManager;

import com.limelight.R;
import com.limelight.nvstream.input.ControllerPacket;
import com.limelight.preferences.PreferenceConfiguration;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class VirtualControllerConfigurationLoader {
    public static final String OSC_PREFERENCE = "OSC";
    public static final String SCREEN_KEY = "SCREEN";

    private static int getPercent(
            int percent,
            int total) {
        return (int) (((float) total / (float) 100) * (float) percent);
    }

    // The default controls are specified using a grid of 128*72 cells at 16:9
    private static int screenScale(int units, int height) {
        return (int) (((float) height / (float) 72) * (float) units);
    }

    private static DigitalPad createDigitalPad(
            final VirtualController controller,
            final Context context) {

        DigitalPad digitalPad = new DigitalPad(controller, context);
        digitalPad.addDigitalPadListener(new DigitalPad.DigitalPadListener() {
            @Override
            public void onDirectionChange(int direction) {
                VirtualController.ControllerInputContext inputContext =
                        controller.getControllerInputContext();

                if ((direction & DigitalPad.DIGITAL_PAD_DIRECTION_LEFT) != 0) {
                    inputContext.inputMap |= ControllerPacket.LEFT_FLAG;
                }
                else {
                    inputContext.inputMap &= ~ControllerPacket.LEFT_FLAG;
                }
                if ((direction & DigitalPad.DIGITAL_PAD_DIRECTION_RIGHT) != 0) {
                    inputContext.inputMap |= ControllerPacket.RIGHT_FLAG;
                }
                else {
                    inputContext.inputMap &= ~ControllerPacket.RIGHT_FLAG;
                }
                if ((direction & DigitalPad.DIGITAL_PAD_DIRECTION_UP) != 0) {
                    inputContext.inputMap |= ControllerPacket.UP_FLAG;
                }
                else {
                    inputContext.inputMap &= ~ControllerPacket.UP_FLAG;
                }
                if ((direction & DigitalPad.DIGITAL_PAD_DIRECTION_DOWN) != 0) {
                    inputContext.inputMap |= ControllerPacket.DOWN_FLAG;
                }
                else {
                    inputContext.inputMap &= ~ControllerPacket.DOWN_FLAG;
                }

                controller.sendControllerInputContext(10, 0x22);
            }
        });

        return digitalPad;
    }

    private static DigitalButton createDigitalButton(
            final int elementId,
            final int keyShort,
            final int keyLong,
            final int layer,
            final String text,
            final int icon,
            final int iconPress,
            final VirtualController controller,
            final Context context) {
        DigitalButton button = new DigitalButton(controller, elementId, layer, context);
        button.setText(text);
        button.setIcon(icon);
        button.setIconPress(iconPress);
        button.addDigitalButtonListener(new DigitalButton.DigitalButtonListener() {
            @Override
            public void onClick() {
                VirtualController.ControllerInputContext inputContext =
                        controller.getControllerInputContext();
                inputContext.inputMap |= keyShort;

                controller.sendControllerInputContext();
            }

            @Override
            public void onLongClick() {
                VirtualController.ControllerInputContext inputContext =
                        controller.getControllerInputContext();
                inputContext.inputMap |= keyLong;

                controller.sendControllerInputContext();
            }

            @Override
            public void onRelease() {
                VirtualController.ControllerInputContext inputContext =
                        controller.getControllerInputContext();
                inputContext.inputMap &= ~keyShort;
                inputContext.inputMap &= ~keyLong;

                controller.sendControllerInputContext();
            }
        });

        return button;
    }

    private static DigitalButton createLeftTrigger(
            final int layer,
            final String text,
            final int icon,
            final int iconPress,
            final VirtualController controller,
            final Context context) {
        LeftTrigger button = new LeftTrigger(controller, layer, context);
        button.setText(text);
        button.setIcon(icon);
        button.setIconPress(iconPress);
        return button;
    }

    private static DigitalButton createRightTrigger(
            final int layer,
            final String text,
            final int icon,
            final int iconPress,
            final VirtualController controller,
            final Context context) {
        RightTrigger button = new RightTrigger(controller, layer, context);
        button.setText(text);
        button.setIcon(icon);
        button.setIconPress(iconPress);
        return button;
    }

    private static AnalogStick createLeftStick(
            final VirtualController controller,
            final Context context) {
        return new LeftAnalogStick(controller, context);
    }

    private static AnalogStick createRightStick(
            final VirtualController controller,
            final Context context) {
        return new RightAnalogStick(controller, context);
    }

    private static AnalogStickFree createLeftStick2(
            final VirtualController controller,
            final Context context) {
        return new LeftAnalogStickFree(controller, context);
    }

    private static AnalogStickFree createRightStick2(
            final VirtualController controller,
            final Context context) {
        return new RightAnalogStickFree(controller, context);
    }


    private static final int TRIGGER_L_BASE_X = 1;
    private static final int TRIGGER_R_BASE_X = 92;
    private static final int TRIGGER_DISTANCE = 23;
    private static final int TRIGGER_BASE_Y = 31;
    private static final int TRIGGER_WIDTH = 12;
    private static final int TRIGGER_HEIGHT = 9;

    // Face buttons are defined based on the Y button (button number 9)
    private static final int BUTTON_BASE_X = 106;
    private static final int BUTTON_BASE_Y = 1;
    private static final int BUTTON_SIZE = 10;

    private static final int DPAD_BASE_X = 4;
    private static final int DPAD_BASE_Y = 41;
    private static final int DPAD_SIZE = 30;

    private static final int ANALOG_L_BASE_X = 6;
    private static final int ANALOG_L_BASE_Y = 4;
    private static final int ANALOG_R_BASE_X = 98;
    private static final int ANALOG_R_BASE_Y = 42;
    private static final int ANALOG_SIZE = 26;

    private static final int L3_R3_BASE_Y = 60;

    private static final int START_X = 83;
    private static final int BACK_X = 34;
    private static final int START_BACK_Y = 64;
    private static final int START_BACK_WIDTH = 12;
    private static final int START_BACK_HEIGHT = 7;

    // Make the Guide Menu be in the center of START and BACK menu
    private static final int GUIDE_X = START_X-BACK_X;
    private static final int GUIDE_Y = START_BACK_Y;

    public static void createDefaultLayout(final VirtualController controller, final Context context) {

        DisplayMetrics screen = context.getResources().getDisplayMetrics();
        PreferenceConfiguration config = PreferenceConfiguration.readPreferences(context);

        // Displace controls on the right by this amount of pixels to account for different aspect ratios
        int rightDisplacement = screen.widthPixels - screen.heightPixels * 16 / 9;

        int height = screen.heightPixels;

        // NOTE: Some of these getPercent() expressions seem like they can be combined
        // into a single call. Due to floating point rounding, this isn't actually possible.

        if (!config.onlyL3R3)
        {
            controller.addElement(createDigitalPad(controller, context),
                    screenScale(DPAD_BASE_X, height),
                    screenScale(DPAD_BASE_Y, height),
                    screenScale(DPAD_SIZE, height),
                    screenScale(DPAD_SIZE, height)
            );

            controller.addElement(createDigitalButton(
                    VirtualControllerElement.EID_A,
                    !config.flipFaceButtons ? ControllerPacket.A_FLAG : ControllerPacket.B_FLAG, 0, 1,
                    !config.flipFaceButtons ? "A" : "B", R.drawable.facebutton_a,R.drawable.facebutton_a_press, controller, context),
                    screenScale(BUTTON_BASE_X, height) + rightDisplacement,
                    screenScale(BUTTON_BASE_Y + 2 * BUTTON_SIZE, height),
                    screenScale(BUTTON_SIZE, height),
                    screenScale(BUTTON_SIZE, height)
            );

            controller.addElement(createDigitalButton(
                    VirtualControllerElement.EID_B,
                    config.flipFaceButtons ? ControllerPacket.A_FLAG : ControllerPacket.B_FLAG, 0, 1,
                    config.flipFaceButtons ? "A" : "B", R.drawable.facebutton_b,R.drawable.facebutton_b_press, controller, context),
                    screenScale(BUTTON_BASE_X + BUTTON_SIZE, height) + rightDisplacement,
                    screenScale(BUTTON_BASE_Y + BUTTON_SIZE, height),
                    screenScale(BUTTON_SIZE, height),
                    screenScale(BUTTON_SIZE, height)
            );

            controller.addElement(createDigitalButton(
                    VirtualControllerElement.EID_X,
                    !config.flipFaceButtons ? ControllerPacket.X_FLAG : ControllerPacket.Y_FLAG, 0, 1,
                    !config.flipFaceButtons ? "X" : "Y", R.drawable.facebutton_x,R.drawable.facebutton_x_press, controller, context),
                    screenScale(BUTTON_BASE_X - BUTTON_SIZE, height) + rightDisplacement,
                    screenScale(BUTTON_BASE_Y + BUTTON_SIZE, height),
                    screenScale(BUTTON_SIZE, height),
                    screenScale(BUTTON_SIZE, height)
            );

            controller.addElement(createDigitalButton(
                    VirtualControllerElement.EID_Y,
                    config.flipFaceButtons ? ControllerPacket.X_FLAG : ControllerPacket.Y_FLAG, 0, 1,
                    config.flipFaceButtons ? "X" : "Y", R.drawable.facebutton_y,R.drawable.facebutton_y_press, controller, context),
                    screenScale(BUTTON_BASE_X, height) + rightDisplacement,
                    screenScale(BUTTON_BASE_Y, height),
                    screenScale(BUTTON_SIZE, height),
                    screenScale(BUTTON_SIZE, height)
            );

            controller.addElement(createLeftTrigger(
                    1, "LT", R.drawable.facebutton_zl,R.drawable.facebutton_zl_press, controller, context),
                    screenScale(TRIGGER_L_BASE_X, height),
                    screenScale(TRIGGER_BASE_Y, height),
                    screenScale(TRIGGER_WIDTH, height),
                    screenScale(TRIGGER_HEIGHT, height)
            );

            controller.addElement(createRightTrigger(
                    1, "RT", R.drawable.facebutton_zr,R.drawable.facebutton_zr_press, controller, context),
                    screenScale(TRIGGER_R_BASE_X + TRIGGER_DISTANCE, height) + rightDisplacement,
                    screenScale(TRIGGER_BASE_Y, height),
                    screenScale(TRIGGER_WIDTH, height),
                    screenScale(TRIGGER_HEIGHT, height)
            );

            controller.addElement(createDigitalButton(
                    VirtualControllerElement.EID_LB,
                    ControllerPacket.LB_FLAG, 0, 1, "LB", R.drawable.facebutton_l,R.drawable.facebutton_l_press, controller, context),
                    screenScale(TRIGGER_L_BASE_X + TRIGGER_DISTANCE, height),
                    screenScale(TRIGGER_BASE_Y, height),
                    screenScale(TRIGGER_WIDTH, height),
                    screenScale(TRIGGER_HEIGHT, height)
            );

            controller.addElement(createDigitalButton(
                    VirtualControllerElement.EID_RB,
                    ControllerPacket.RB_FLAG, 0, 1, "RB", R.drawable.facebutton_r,R.drawable.facebutton_r_press, controller, context),
                    screenScale(TRIGGER_R_BASE_X, height) + rightDisplacement,
                    screenScale(TRIGGER_BASE_Y, height),
                    screenScale(TRIGGER_WIDTH, height),
                    screenScale(TRIGGER_HEIGHT, height)
            );

            if(config.enableNewAnalogStick){
                controller.addElement(createLeftStick2(controller, context),
                        screenScale(ANALOG_L_BASE_X, height),
                        screenScale(ANALOG_L_BASE_Y, height),
                        screenScale(ANALOG_SIZE, height),
                        screenScale(ANALOG_SIZE, height)
                );

                controller.addElement(createRightStick2(controller, context),
                        screenScale(ANALOG_R_BASE_X, height) + rightDisplacement,
                        screenScale(ANALOG_R_BASE_Y, height),
                        screenScale(ANALOG_SIZE, height),
                        screenScale(ANALOG_SIZE, height)
                );
            }else{
                controller.addElement(createLeftStick(controller, context),
                        screenScale(ANALOG_L_BASE_X, height),
                        screenScale(ANALOG_L_BASE_Y, height),
                        screenScale(ANALOG_SIZE, height),
                        screenScale(ANALOG_SIZE, height)
                );

                controller.addElement(createRightStick(controller, context),
                        screenScale(ANALOG_R_BASE_X, height) + rightDisplacement,
                        screenScale(ANALOG_R_BASE_Y, height),
                        screenScale(ANALOG_SIZE, height),
                        screenScale(ANALOG_SIZE, height)
                );
            }
            controller.addElement(createDigitalButton(
                    VirtualControllerElement.EID_BACK,
                    ControllerPacket.BACK_FLAG, 0, 2, "BACK", R.drawable.facebutton_minus,R.drawable.facebutton_minus_press, controller, context),
                    screenScale(BACK_X, height),
                    screenScale(START_BACK_Y, height),
                    screenScale(START_BACK_WIDTH, height),
                    screenScale(START_BACK_HEIGHT, height)
            );

            controller.addElement(createDigitalButton(
                    VirtualControllerElement.EID_START,
                    ControllerPacket.PLAY_FLAG, 0, 3, "START", R.drawable.facebutton_plus,R.drawable.facebutton_plus_press, controller, context),
                    screenScale(START_X, height) + rightDisplacement,
                    screenScale(START_BACK_Y, height),
                    screenScale(START_BACK_WIDTH, height),
                    screenScale(START_BACK_HEIGHT, height)
            );

            controller.addElement(createDigitalButton(
                            VirtualControllerElement.EID_LSB,
                            ControllerPacket.LS_CLK_FLAG, 0, 1, "L3", R.drawable.facebutton_l3,R.drawable.facebutton_l3_press, controller, context),
                    screenScale(TRIGGER_L_BASE_X, height),
                    screenScale(L3_R3_BASE_Y, height),
                    screenScale(TRIGGER_WIDTH, height),
                    screenScale(TRIGGER_HEIGHT, height)
            );

            controller.addElement(createDigitalButton(
                            VirtualControllerElement.EID_RSB,
                            ControllerPacket.RS_CLK_FLAG, 0, 1, "R3", R.drawable.facebutton_r3,R.drawable.facebutton_r3_press, controller, context),
                    screenScale(TRIGGER_R_BASE_X + TRIGGER_DISTANCE, height) + rightDisplacement,
                    screenScale(L3_R3_BASE_Y, height),
                    screenScale(TRIGGER_WIDTH, height),
                    screenScale(TRIGGER_HEIGHT, height)
            );

            controller.addElement(createDigitalButton(
                            VirtualControllerElement.EID_TOUCHPAD,
                            ControllerPacket.TOUCHPAD_FLAG, 0, 1, "Trackpad", R.drawable.facebutton_touchpad_press,R.drawable.facebutton_touchpad, controller, context),
                    screenScale(50, height),
                    screenScale(50, height),
                    screenScale(20, height),
                    screenScale(12, height)
            );
        }
        else {
            controller.addElement(createDigitalButton(
                    VirtualControllerElement.EID_LSB,
                    ControllerPacket.LS_CLK_FLAG, 0, 1, "L3", -1, -1,controller, context),
                    screenScale(TRIGGER_L_BASE_X, height),
                    screenScale(L3_R3_BASE_Y, height),
                    screenScale(TRIGGER_WIDTH, height),
                    screenScale(TRIGGER_HEIGHT, height)
            );

            controller.addElement(createDigitalButton(
                    VirtualControllerElement.EID_RSB,
                    ControllerPacket.RS_CLK_FLAG, 0, 1, "R3", -1,-1, controller, context),
                    screenScale(TRIGGER_R_BASE_X + TRIGGER_DISTANCE, height) + rightDisplacement,
                    screenScale(L3_R3_BASE_Y, height),
                    screenScale(TRIGGER_WIDTH, height),
                    screenScale(TRIGGER_HEIGHT, height)
            );
        }


        if(config.showGuideButton){
            controller.addElement(createDigitalButton(VirtualControllerElement.EID_GDB,
                            ControllerPacket.SPECIAL_BUTTON_FLAG, 0, 1, "GUIDE", -1, -1, controller, context),
                    screenScale(GUIDE_X, height)+ rightDisplacement,
                    screenScale(GUIDE_Y, height),
                    screenScale(START_BACK_WIDTH, height),
                    screenScale(START_BACK_HEIGHT, height)
            );
        }

        controller.setOpacity(config.oscOpacity);
    }

    public static int[] scaleElement(int left, int top, int width, int height,
                                     int srcW, int srcH, int dstW, int dstH) {
        if (srcW <= 0 || srcH <= 0 || dstW <= 0 || dstH <= 0) {
            return new int[] { left, top, width, height };
        }
        float s = dstH / (float) srcH;
        int newWidth = Math.round(width * s);
        int newHeight = Math.round(height * s);
        int newTop = Math.round(top * s);
        float centerX = left + width / 2.0f;
        int newLeft;
        if (centerX < srcW / 2.0f) {
            newLeft = Math.round(left * s);
        } else {
            newLeft = Math.round(dstW - (srcW - (left + width)) * s - newWidth);
        }
        newLeft = Math.max(0, Math.min(Math.max(0, dstW - newWidth), newLeft));
        newTop = Math.max(0, Math.min(Math.max(0, dstH - newHeight), newTop));
        return new int[] { newLeft, newTop, newWidth, newHeight };
    }

    // getResources().getDisplayMetrics() leaves out the system bars, but the overlay covers the whole screen
    private static DisplayMetrics realScreen(Context context) {
        DisplayMetrics metrics = new DisplayMetrics();
        ((WindowManager) context.getSystemService(Context.WINDOW_SERVICE)).getDefaultDisplay().getRealMetrics(metrics);
        return metrics;
    }

    /** Throws unless the layout editor could have saved this value for this key of a layout file. */
    public static void checkLayoutEntry(String key, Object value) {
        if (!(value instanceof String)) {
            throw new IllegalArgumentException("Layout value is not text: " + key);
        }
        try {
            if (SCREEN_KEY.equals(key)) {
                String[] size = ((String) value).split(",");
                if (size.length != 2 || Integer.parseInt(size[0].trim()) <= 0 || Integer.parseInt(size[1].trim()) <= 0) {
                    throw new IllegalArgumentException("Invalid SCREEN value");
                }
                return;
            }
            Integer.parseInt(key);
            JSONObject el = new JSONObject((String) value);
            el.getInt("LEFT");
            el.getInt("TOP");
            el.getBoolean("ENABLED");
            if (el.has("Z")) {
                el.getInt("Z");
            }
            // Android reads -1 and -2 as MATCH_PARENT and WRAP_CONTENT, so a size must be positive
            if (el.getInt("WIDTH") <= 0 || el.getInt("HEIGHT") <= 0) {
                throw new IllegalArgumentException("Invalid size for " + key);
            }
        } catch (JSONException e) {
            throw new IllegalArgumentException("Invalid layout entry " + key, e);
        }
    }

    public static Map<String, String> buildProfileMap(final VirtualController controller,
                                                      final Context context) {
        Map<String, String> map = new LinkedHashMap<>();

        List<VirtualControllerElement> elements = controller.getElements();
        for (int z = 0; z < elements.size(); z++) {
            VirtualControllerElement element = elements.get(z);
            String prefKey = "" + element.elementId;
            try {
                // Z = stacking order, bottom first
                map.put(prefKey, element.getConfiguration().put("Z", z).toString());
            } catch (JSONException e) {
                e.printStackTrace();
            }
        }

        DisplayMetrics screen = realScreen(context);
        map.put(SCREEN_KEY, screen.widthPixels + "," + screen.heightPixels);

        return map;
    }

    public static void saveProfile(final VirtualController controller,
                                   final Context context) {
        SharedPreferences.Editor prefEditor = context.getSharedPreferences(GamepadLayouts.active(context), Activity.MODE_PRIVATE).edit();

        for (Map.Entry<String, String> entry : buildProfileMap(controller, context).entrySet()) {
            prefEditor.putString(entry.getKey(), entry.getValue());
        }

        prefEditor.apply();
    }

    public static void loadFromPreferences(final VirtualController controller, final Context context) {
        SharedPreferences pref = context.getSharedPreferences(GamepadLayouts.active(context), Activity.MODE_PRIVATE);

        DisplayMetrics screen = realScreen(context);
        int dstW = screen.widthPixels;
        int dstH = screen.heightPixels;
        int srcW = 0;
        int srcH = 0;
        boolean shouldScale = false;
        try {
            String screenStr = pref.getString(SCREEN_KEY, null);
            if (screenStr != null && dstW > 0 && dstH > 0) {
                String[] parts = screenStr.split(",");
                if (parts.length == 2) {
                    srcW = Integer.parseInt(parts[0].trim());
                    srcH = Integer.parseInt(parts[1].trim());
                    if (srcW > 0 && srcH > 0) {
                        shouldScale = Math.abs(srcW - dstW) > dstW * 0.02f
                                || Math.abs(srcH - dstH) > dstH * 0.02f;
                    }
                }
            }
        } catch (Exception ignored) {
            shouldScale = false;
        }

        Map<VirtualControllerElement, Integer> stack = new HashMap<>();
        for (VirtualControllerElement element : controller.getElements()) {
            String prefKey = ""+element.elementId;

            String jsonConfig = pref.getString(prefKey, null);
            if (jsonConfig != null) {
                try {
                    JSONObject config = new JSONObject(jsonConfig);
                    if (config.has("Z")) {
                        stack.put(element, config.getInt("Z"));
                    }
                    if (shouldScale) {
                        int[] scaled = scaleElement(
                                config.getInt("LEFT"),
                                config.getInt("TOP"),
                                config.getInt("WIDTH"),
                                config.getInt("HEIGHT"),
                                srcW, srcH, dstW, dstH);
                        JSONObject scaledConfig = new JSONObject();
                        scaledConfig.put("LEFT", scaled[0]);
                        scaledConfig.put("TOP", scaled[1]);
                        scaledConfig.put("WIDTH", scaled[2]);
                        scaledConfig.put("HEIGHT", scaled[3]);
                        scaledConfig.put("ENABLED", config.getBoolean("ENABLED"));
                        config = scaledConfig;
                    }
                    element.loadConfiguration(config);
                } catch (JSONException e) {
                    e.printStackTrace();

                    // Remove the corrupt element from the preferences
                    pref.edit().remove(prefKey).apply();
                }
            }
        }

        applyStack(controller, stack);
    }

    /** Restores a layout copy from buildProfileMap on the current screen, as used by undo/redo. */
    static void applyLayout(final VirtualController controller, final Map<String, String> layout) {
        Map<VirtualControllerElement, Integer> stack = new HashMap<>();
        for (VirtualControllerElement element : controller.getElements()) {
            String jsonConfig = layout.get("" + element.elementId);
            if (jsonConfig == null) {
                continue;
            }
            try {
                JSONObject config = new JSONObject(jsonConfig);
                element.loadConfiguration(config);
                if (config.has("Z")) {
                    stack.put(element, config.getInt("Z"));
                }
            } catch (JSONException e) {
                e.printStackTrace();
            }
        }
        applyStack(controller, stack);
    }

    private static void applyStack(final VirtualController controller,
                                   final Map<VirtualControllerElement, Integer> stack) {
        // Layouts saved without Z keep the default stacking order
        if (!stack.isEmpty()) {
            List<VirtualControllerElement> order = new ArrayList<>(controller.getElements());
            Collections.sort(order, (a, b) -> Integer.compare(
                    stack.containsKey(a) ? stack.get(a) : -1,
                    stack.containsKey(b) ? stack.get(b) : -1));
            controller.applyOrder(order);
        }
    }
}
