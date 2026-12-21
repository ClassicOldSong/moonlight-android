package com.limelight.binding.input;

import android.Manifest;
import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.InputDevice;

import com.limelight.LimeLog;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Sends immediate rumble and hardware configuration commands to a GameSir G8+
 * controller over standard Android BLE GATT without root or Shizuku.
 *
 * <h3>Why this exists</h3>
 * Some Android devices (e.g. Samsung Galaxy Tab S6 Lite, SM-P613, Android 14)
 * ship kernels without {@code CONFIG_INPUT_FF_MEMLESS} / {@code CONFIG_SONY_FF},
 * so {@code InputDevice.getVibrator().hasVibrator()} is always {@code false}.
 *
 * <h3>Dual-BT companion behavior (PS4 / Switch mode without Shizuku)</h3>
 * When paired over BLE ({@code GameSir-G8+}) and also connected in PS4 mode
 * ({@code Wireless Controller} over Classic BT HID), Android exposes only
 * {@code Wireless Controller} as the gamepad {@code InputDevice} (providing
 * gyro + analog triggers) while {@code GameSir-G8+} remains reachable over BLE
 * GATT for rumble and hardware settings.
 *
 * <h3>BLE GATT Protocol (verified on GameSir G8+ Bluetooth firmware v2.12)</h3>
 * <ul>
 *   <li>Service UUID: {@code 00008650-0000-1000-8000-00805f9b34fb}</li>
 *   <li>Write char (no-response): {@code 0000865f-0000-1000-8000-00805f9b34fb}</li>
 *   <li>Notify char (fallback write): {@code 00008655-0000-1000-8000-00805f9b34fb}</li>
 *   <li><b>Immediate rumble ({@code 0x04}, 9 bytes, no checksum):</b>
 *       {@code [0x04, lgStr, lgDur, rgStr, rgDur, ltStr, ltDur, rtStr, rtDur]}
 *       re-sent every 180 ms while active; send zeros to stop. Non-zero values
 *       use a non-linear ERM curve {@code round(42 + norm^0.65 * 213)} to
 *       overcome motor stiction on subtle effects.</li>
 *   <li><b>Hardware config commands (checksum = 8-bit sum of bytes {@code 0..N-2}):</b>
 *     <ul>
 *       <li>Vibration ceiling ({@code 0x25 0x01 0x0D}, 13 bytes):
 *           {@code [37, 1, 13, 1, lg, lt, 0, 0, rg, rt, 0, 0, sum]} where values
 *           are {@code 0..100}% ({@code level * 25} for {@code 0/4..4/4}); stored
 *           in flash across modes (keep at {@code 4/4} = 100% for full range).</li>
 *       <li>Deadzones ({@code 0x07}, 6 bytes): {@code [7, type, 6, 1, val, sum]}
 *           ({@code type 1..8}: LJS/RJS inner/outer, LT/RT front/back).</li>
 *       <li>Trigger Quick / Hair-Trigger ({@code 0x21}, 5 bytes):
 *           {@code [33, 1, lt(1=on,2=off), rt(1=on,2=off), sum]}.</li>
 *       <li>Button layout ({@code 0x1E}, 3 bytes):
 *           {@code [30, 16=Xbox / 4=Switch, sum]}.</li>
 *       <li>Back buttons L4/R4 ({@code 0x1F}, 6 bytes):
 *           {@code [31, 1, keyId(1=L4,2=R4), to1, to2, sum]}
 *           (unmapped: {@code 0, 0xFF}; 1 key: {@code code, 0}; 2-key combo:
 *           {@code code1, code2}).</li>
 *     </ul>
 *   </li>
 * </ul>
 */
public class GameSirBleRumble {
    public static final int GAMESIR_VENDOR_ID = 0x3537;

    public static final int DEADZONE_LJS_INNER = 1;
    public static final int DEADZONE_RJS_INNER = 2;
    public static final int DEADZONE_LJS_OUTER = 3;
    public static final int DEADZONE_RJS_OUTER = 4;
    public static final int DEADZONE_LT_FRONT = 5;
    public static final int DEADZONE_RT_FRONT = 6;
    public static final int DEADZONE_LT_BACK = 7;
    public static final int DEADZONE_RT_BACK = 8;

    public static final byte BACK_BTN_L4 = 1;
    public static final byte BACK_BTN_R4 = 2;
    public static final int HID_UNMAPPED = 255;

    private static final UUID SERVICE_UUID =
            UUID.fromString("00008650-0000-1000-8000-00805f9b34fb");
    private static final UUID CHAR_WRITE_UUID =
            UUID.fromString("0000865f-0000-1000-8000-00805f9b34fb");
    private static final UUID CHAR_NOTIFY_UUID =
            UUID.fromString("00008655-0000-1000-8000-00805f9b34fb");
    private static final UUID CCCD_UUID =
            UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");

    private static final long KEEPALIVE_INTERVAL_MS = 180L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private Context appContext;
    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic writeChar;
    private boolean connecting = false;
    private boolean ready = false;
    private int lastLeft = 0;
    private int lastRight = 0;

    private final Runnable keepaliveRunnable = new Runnable() {
        @Override
        public void run() {
            synchronized (GameSirBleRumble.this) {
                if (!ready || (lastLeft == 0 && lastRight == 0)) {
                    return;
                }
                sendPacketLocked(lastLeft, 1, lastRight, 1);
                handler.postDelayed(this, KEEPALIVE_INTERVAL_MS);
            }
        }
    };

    private final BluetoothGattCallback gattCallback = new BluetoothGattCallback() {
        @Override
        @SuppressLint("MissingPermission")
        public void onConnectionStateChange(BluetoothGatt g, int status, int newState) {
            synchronized (GameSirBleRumble.this) {
                if (g != gatt) {
                    return;
                }
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    LimeLog.info("GameSirBleRumble: GATT connected, discovering services");
                    if (!g.discoverServices()) {
                        LimeLog.warning("GameSirBleRumble: discoverServices returned false");
                        disconnectLocked();
                    }
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    LimeLog.info("GameSirBleRumble: GATT disconnected (status=" + status + ")");
                    disconnectLocked();
                }
            }
        }

        @Override
        @SuppressLint("MissingPermission")
        public void onServicesDiscovered(BluetoothGatt g, int status) {
            synchronized (GameSirBleRumble.this) {
                if (g != gatt) {
                    return;
                }
                connecting = false;
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    LimeLog.warning("GameSirBleRumble: service discovery failed: " + status);
                    disconnectLocked();
                    return;
                }

                BluetoothGattService service = g.getService(SERVICE_UUID);
                if (service == null) {
                    LimeLog.warning("GameSirBleRumble: service 00008650 not found");
                    disconnectLocked();
                    return;
                }

                BluetoothGattCharacteristic ch = service.getCharacteristic(CHAR_WRITE_UUID);
                if (ch == null) {
                    ch = service.getCharacteristic(CHAR_NOTIFY_UUID);
                }
                if (ch == null) {
                    LimeLog.warning("GameSirBleRumble: write characteristic 0000865f/00008655 not found");
                    disconnectLocked();
                    return;
                }

                writeChar = ch;
                ready = true;
                LimeLog.info("GameSirBleRumble: ready on " + g.getDevice().getAddress()
                        + " char=" + ch.getUuid());

                if (lastLeft > 0 || lastRight > 0) {
                    sendPacketLocked(lastLeft, 1, lastRight, 1);
                    handler.postDelayed(keepaliveRunnable, KEEPALIVE_INTERVAL_MS);
                }

                BluetoothGattCharacteristic notifyCh = service.getCharacteristic(CHAR_NOTIFY_UUID);
                if (notifyCh != null) {
                    g.setCharacteristicNotification(notifyCh, true);
                    BluetoothGattDescriptor cccd = notifyCh.getDescriptor(CCCD_UUID);
                    if (cccd != null) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            g.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                        } else {
                            cccd.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                            g.writeDescriptor(cccd);
                        }
                    }
                }
            }
        }
    };

    public static boolean isGameSirController(InputDevice dev) {
        if (dev == null) {
            return false;
        }
        if (dev.getVendorId() == GAMESIR_VENDOR_ID) {
            return true;
        }
        String name = dev.getName();
        return name != null && name.toLowerCase(Locale.US).contains("gamesir");
    }

    private static boolean isGameSirBtDevice(BluetoothDevice device) {
        if (device == null) {
            return false;
        }
        try {
            @SuppressLint("MissingPermission")
            String name = device.getName();
            if (name == null) {
                return false;
            }
            String lower = name.toLowerCase(Locale.US);
            return lower.contains("gamesir") || lower.contains("g8");
        } catch (SecurityException e) {
            return false;
        }
    }

    private static boolean isBluetoothDeviceConnected(BluetoothDevice device) {
        if (device == null) {
            return false;
        }
        try {
            java.lang.reflect.Method m = device.getClass().getMethod("isConnected");
            Object res = m.invoke(device);
            return res instanceof Boolean && (Boolean) res;
        } catch (Exception e) {
            return false;
        }
    }

    private static boolean hasConnectPermission(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                    == PackageManager.PERMISSION_GRANTED;
        }
        return true;
    }

    @SuppressLint("MissingPermission")
    public static boolean hasPairedGameSirBleDevice(Context context) {
        if (context == null || !hasConnectPermission(context)) {
            return false;
        }
        BluetoothManager bm = (BluetoothManager) context.getSystemService(Context.BLUETOOTH_SERVICE);
        if (bm == null) {
            return false;
        }
        List<BluetoothDevice> connected = bm.getConnectedDevices(BluetoothProfile.GATT);
        if (connected != null) {
            for (BluetoothDevice d : connected) {
                if (isGameSirBtDevice(d)) {
                    return true;
                }
            }
        }
        BluetoothAdapter adapter = bm.getAdapter();
        if (adapter != null) {
            Set<BluetoothDevice> bonded = adapter.getBondedDevices();
            if (bonded != null) {
                for (BluetoothDevice d : bonded) {
                    if (isGameSirBtDevice(d)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    public synchronized boolean isReady() {
        return ready && gatt != null && writeChar != null;
    }

    @SuppressLint("MissingPermission")
    public synchronized boolean connect(Context context) {
        if (context == null) {
            return false;
        }
        this.appContext = context.getApplicationContext();

        if (ready || connecting) {
            return true;
        }
        if (!hasConnectPermission(appContext)) {
            LimeLog.warning("GameSirBleRumble: missing BLUETOOTH_CONNECT permission");
            return false;
        }

        BluetoothManager bm = (BluetoothManager) appContext.getSystemService(Context.BLUETOOTH_SERVICE);
        if (bm == null) {
            LimeLog.warning("GameSirBleRumble: BluetoothManager unavailable");
            return false;
        }

        BluetoothDevice target = null;
        List<BluetoothDevice> connected = bm.getConnectedDevices(BluetoothProfile.GATT);
        if (connected != null) {
            for (BluetoothDevice d : connected) {
                if (isGameSirBtDevice(d)) {
                    target = d;
                    break;
                }
            }
        }
        if (target == null) {
            BluetoothAdapter adapter = bm.getAdapter();
            if (adapter != null) {
                Set<BluetoothDevice> bonded = adapter.getBondedDevices();
                if (bonded != null) {
                    BluetoothDevice fallback = null;
                    for (BluetoothDevice d : bonded) {
                        if (isGameSirBtDevice(d)) {
                            if (isBluetoothDeviceConnected(d)) {
                                target = d;
                                break;
                            }
                            if (fallback == null) {
                                fallback = d;
                            }
                        }
                    }
                    if (target == null) {
                        target = fallback;
                    }
                }
            }
        }

        if (target == null) {
            LimeLog.warning("GameSirBleRumble: no GameSir BluetoothDevice found");
            return false;
        }

        connecting = true;
        LimeLog.info("GameSirBleRumble: connecting GATT LE to " + target.getAddress());
        gatt = target.connectGatt(appContext, false, gattCallback, BluetoothDevice.TRANSPORT_LE);
        if (gatt == null) {
            connecting = false;
            LimeLog.warning("GameSirBleRumble: connectGatt returned null");
            return false;
        }
        return true;
    }

    private static int mapRumbleIntensity(short motor) {
        int raw = motor & 0xFFFF;
        if (raw == 0) {
            return 0;
        }
        double norm = raw / 65535.0;
        double curved = Math.pow(norm, 0.65);
        int out = (int) Math.round(42.0 + curved * (255.0 - 42.0));
        return Math.min(255, Math.max(0, out));
    }

    public synchronized void rumble(short lowFreqMotor, short highFreqMotor) {
        int left = mapRumbleIntensity(lowFreqMotor);
        int right = mapRumbleIntensity(highFreqMotor);

        lastLeft = left;
        lastRight = right;
        handler.removeCallbacks(keepaliveRunnable);

        if (!ready) {
            if (!connecting && appContext != null) {
                connect(appContext);
            }
            return;
        }

        if (left == 0 && right == 0) {
            sendPacketLocked(0, 0, 0, 0);
        } else {
            sendPacketLocked(left, 1, right, 1);
            handler.postDelayed(keepaliveRunnable, KEEPALIVE_INTERVAL_MS);
        }
    }

    @SuppressLint("MissingPermission")
    private void sendPacketLocked(int leftStrength, int leftDuration, int rightStrength, int rightDuration) {
        if (!ready || gatt == null || writeChar == null) {
            return;
        }
        byte[] payload = new byte[]{
                4,
                (byte) leftStrength,
                (byte) leftDuration,
                (byte) rightStrength,
                (byte) rightDuration,
                0, 0, 0, 0
        };
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            int res = gatt.writeCharacteristic(writeChar, payload, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE);
            if (leftStrength > 0 || rightStrength > 0) {
                LimeLog.info("GameSirBleRumble: sent rumble L=" + leftStrength + " R=" + rightStrength + " res=" + res);
            } else if (res != 0) {
                LimeLog.warning("GameSirBleRumble: writeCharacteristic returned " + res);
            }
        } else {
            writeChar.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE);
            writeChar.setValue(payload);
            boolean ok = gatt.writeCharacteristic(writeChar);
            if (leftStrength > 0 || rightStrength > 0) {
                LimeLog.info("GameSirBleRumble: sent rumble L=" + leftStrength + " R=" + rightStrength + " res=" + ok);
            } else if (!ok) {
                LimeLog.warning("GameSirBleRumble: writeCharacteristic returned false");
            }
        }
    }

    @SuppressLint("MissingPermission")
    private boolean writeGcmCommandLocked(byte[] payload, String tag) {
        if (!ready || gatt == null || writeChar == null) {
            if (!connecting && appContext != null) {
                connect(appContext);
            }
            LimeLog.warning("GameSirBleRumble: cannot send " + tag + ", GATT not ready");
            return false;
        }
        byte sum = 0;
        for (int i = 0; i < payload.length - 1; i++) {
            sum = (byte) (sum + payload[i]);
        }
        payload[payload.length - 1] = sum;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            int res = gatt.writeCharacteristic(writeChar, payload, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE);
            LimeLog.info("GameSirBleRumble: " + tag + " res=" + res);
            return res == 0;
        } else {
            writeChar.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE);
            writeChar.setValue(payload);
            boolean ok = gatt.writeCharacteristic(writeChar);
            LimeLog.info("GameSirBleRumble: " + tag + " ok=" + ok);
            return ok;
        }
    }

    public synchronized boolean setHardwareVibrationIntensity(int leftGripLevel, int rightGripLevel) {
        int lg = Math.min(4, Math.max(0, leftGripLevel)) * 25;
        int rg = Math.min(4, Math.max(0, rightGripLevel)) * 25;
        byte[] payload = new byte[]{
                37, 1, 13, 1,
                (byte) lg, (byte) lg, 0, 0,
                (byte) rg, (byte) rg, 0, 0,
                0
        };
        return writeGcmCommandLocked(payload, "setHardwareVibrationIntensity lg=" + lg + "% rg=" + rg + "%");
    }

    public synchronized boolean setDeadzone(int type, int value) {
        int clamped = Math.min(100, Math.max(0, value));
        byte[] payload = new byte[]{
                7, (byte) type, 6, 1, (byte) clamped, 0
        };
        return writeGcmCommandLocked(payload, "setDeadzone type=" + type + " val=" + clamped);
    }

    public synchronized boolean setTriggerQuickMode(boolean ltQuick, boolean rtQuick) {
        byte[] payload = new byte[]{
                33, 1, ltQuick ? (byte) 1 : (byte) 2, rtQuick ? (byte) 1 : (byte) 2, 0
        };
        return writeGcmCommandLocked(payload, "setTriggerQuickMode lt=" + ltQuick + " rt=" + rtQuick);
    }

    public synchronized boolean setKeyLayout(boolean switchLayout) {
        byte[] payload = new byte[]{
                30, switchLayout ? (byte) 4 : (byte) 16, 0
        };
        return writeGcmCommandLocked(payload, "setKeyLayout switch=" + switchLayout);
    }

    public synchronized boolean setBackButtonMapping(byte fromKeyId, int targetHidCode) {
        if (targetHidCode == HID_UNMAPPED) {
            return setBackButtonCombo(fromKeyId, new int[0]);
        }
        return setBackButtonCombo(fromKeyId, new int[]{targetHidCode});
    }

    public synchronized boolean setBackButtonCombo(byte fromKeyId, int[] targetHidCodes) {
        byte to1 = 0;
        byte to2 = (byte) 0xFF;
        if (targetHidCodes != null && targetHidCodes.length == 1) {
            to1 = (byte) (targetHidCodes[0] & 0xFF);
            to2 = 0;
        } else if (targetHidCodes != null && targetHidCodes.length >= 2) {
            to1 = (byte) (targetHidCodes[0] & 0xFF);
            to2 = (byte) (targetHidCodes[1] & 0xFF);
        }
        byte[] payload = new byte[]{
                31, 1, fromKeyId, to1, to2, 0
        };
        return writeGcmCommandLocked(payload, "setBackButtonCombo from=" + fromKeyId
                + " to1=0x" + Integer.toHexString(to1 & 0xFF)
                + " to2=0x" + Integer.toHexString(to2 & 0xFF));
    }

    @SuppressLint("MissingPermission")
    private void disconnectLocked() {
        handler.removeCallbacks(keepaliveRunnable);
        connecting = false;
        ready = false;
        writeChar = null;
        if (gatt != null) {
            try {
                gatt.disconnect();
                gatt.close();
            } catch (Exception ignored) {
            }
            gatt = null;
        }
    }

    public synchronized void close() {
        lastLeft = 0;
        lastRight = 0;
        handler.removeCallbacks(keepaliveRunnable);
        if (ready) {
            sendPacketLocked(0, 0, 0, 0);
        }
        disconnectLocked();
    }
}
