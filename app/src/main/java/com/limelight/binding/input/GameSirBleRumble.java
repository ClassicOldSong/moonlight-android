package com.limelight.binding.input;

import android.Manifest;
import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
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
 * <h3>Dual-BT companion behavior &amp; Bluetooth latency (verified on firmware v2.12)</h3>
 * <ul>
 *   <li><b>PS4 mode ({@code Wireless Controller}, Classic BT BR/EDR HID — recommended):</b>
 *       Polls at ~150–155 Hz (avg 7–8 ms, min 4 ms) over Classic BT HID while
 *       {@code GameSir-G8+} remains reachable over BLE GATT as a companion channel
 *       for zero-Shizuku rumble and hardware settings. Companion mode intentionally
 *       avoids {@code CONNECTION_PRIORITY_HIGH} on BLE so Classic BT HID keeps radio priority.</li>
 *   <li><b>Android mode ({@code GameSir-G8+}, BLE HOGP):</b>
 *       Requests {@code CONNECTION_PRIORITY_HIGH} to reduce Android's default 45–48.75 ms
 *       BLE interval, though GameSir G8+ firmware v2.12 overrides the LE connection interval
 *       back to 18.75 ms ({@code interval=15}, ~27 Hz / 37 ms HOGP reporting) even when
 *       7.5 ms is requested via {@code BLUETOOTH_PRIVILEGED}. PS4 mode is ~5.5x faster.</li>
 * </ul>
 *
 * <h3>BLE GATT Protocol (verified on GameSir G8+ Bluetooth firmware v2.12)</h3>
 * <ul>
 *   <li>Service UUID: {@code 00008650-0000-1000-8000-00805f9b34fb}</li>
 *   <li>Write char (no-response): {@code 0000865f-0000-1000-8000-00805f9b34fb}</li>
 *   <li>Notify char (fallback write): {@code 00008655-0000-1000-8000-00805f9b34fb}
 *       (CCCD notifications are intentionally not enabled to avoid unused BLE traffic)</li>
 *   <li><b>Immediate rumble ({@code 0x04}, 9 bytes, no checksum):</b>
 *       {@code [0x04, lgStr, lgDur, rgStr, rgDur, ltStr, ltDur, rtStr, rtDur]}
 *       dispatched asynchronously on a background {@code HandlerThread} with
 *       deduplication, ~30 Hz coalescing (to avoid saturating the BLE L2CAP window),
 *       immediate zero-stop, and 180 ms keepalive while active. Non-zero values use a
 *       non-linear ERM curve {@code round(42 + norm^0.65 * 213)} to overcome stiction.</li>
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
    private static final UUID BATTERY_SERVICE_UUID =
            UUID.fromString("0000180f-0000-1000-8000-00805f9b34fb");
    private static final UUID BATTERY_LEVEL_CHAR_UUID =
            UUID.fromString("00002a19-0000-1000-8000-00805f9b34fb");

    private static final long KEEPALIVE_INTERVAL_MS = 180L;
    private static final long MIN_RUMBLE_WRITE_INTERVAL_MS = 33L;
    private static final long BATTERY_POLL_INTERVAL_MS = 60_000L;

    private HandlerThread workerThread;
    private Handler workerHandler;
    private Context appContext;
    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic writeChar;
    private BluetoothGattCharacteristic notifyChar;
    private BluetoothGattCharacteristic batteryChar;
    private boolean connecting = false;
    private boolean ready = false;
    private boolean lowLatencyInput = false;
    private boolean gcmNotifyEnabled = false;

    private int targetLeft = 0;
    private int targetRight = 0;
    private int lastSentLeft = 0;
    private int lastSentRight = 0;
    private boolean rumbleActive = false;
    private boolean pendingFlush = false;
    private long lastWriteUptimeMs = 0L;

    private volatile int negotiatedIntervalUnits = -1;
    private volatile int negotiatedLatency = -1;
    private volatile int txPhy = -1;
    private volatile int rxPhy = -1;
    private volatile int batteryLevelPercent = -1;
    private volatile boolean batteryCharging = false;

    private final Runnable readBatteryRunnable = new Runnable() {
        @Override
        @SuppressLint("MissingPermission")
        public void run() {
            synchronized (GameSirBleRumble.this) {
                if (gatt != null && ready) {
                    if (batteryChar != null) {
                        try {
                            gatt.readCharacteristic(batteryChar);
                        } catch (Throwable t) {
                            LimeLog.warning("GameSirBleRumble: readCharacteristic(battery) failed: " + t.getMessage());
                        }
                    } else if (gcmNotifyEnabled && writeChar != null) {
                        sendBatteryQueryLocked();
                    }
                    if (workerHandler != null) {
                        workerHandler.removeCallbacks(this);
                        workerHandler.postDelayed(this, BATTERY_POLL_INTERVAL_MS);
                    }
                }
            }
        }
    };

    private final Runnable flushRumbleRunnable = new Runnable() {
        @Override
        public void run() {
            synchronized (GameSirBleRumble.this) {
                pendingFlush = false;
                if (!ready) {
                    return;
                }
                if (targetLeft == 0 && targetRight == 0) {
                    sendPacketLocked(0, 0, 0, 0);
                    lastSentLeft = 0;
                    lastSentRight = 0;
                    rumbleActive = false;
                    removeCallbackLocked(keepaliveRunnable);
                } else {
                    sendPacketLocked(targetLeft, 1, targetRight, 1);
                    lastSentLeft = targetLeft;
                    lastSentRight = targetRight;
                    rumbleActive = true;
                    scheduleKeepaliveLocked();
                }
            }
        }
    };

    private final Runnable keepaliveRunnable = new Runnable() {
        @Override
        public void run() {
            synchronized (GameSirBleRumble.this) {
                if (!ready || (targetLeft == 0 && targetRight == 0)) {
                    return;
                }
                sendPacketLocked(targetLeft, 1, targetRight, 1);
                lastSentLeft = targetLeft;
                lastSentRight = targetRight;
                scheduleKeepaliveLocked();
            }
        }
    };

    private final Runnable boostLinkRunnable = new Runnable() {
        @Override
        public void run() {
            synchronized (GameSirBleRumble.this) {
                if (gatt != null && ready) {
                    applyLinkParamsLocked(gatt);
                }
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
                    LimeLog.info("GameSirBleRumble: GATT connected (lowLatency=" + lowLatencyInput + "), discovering services");
                    applyLinkParamsLocked(g);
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
                notifyChar = ch;
                BluetoothGattService batterySvc = g.getService(BATTERY_SERVICE_UUID);
                batteryChar = (batterySvc != null)
                        ? batterySvc.getCharacteristic(BATTERY_LEVEL_CHAR_UUID)
                        : null;
                gcmNotifyEnabled = false;
                ready = true;
                LimeLog.info("GameSirBleRumble: ready on " + g.getDevice().getAddress()
                        + " char=" + writeChar.getUuid()
                        + " stdBattery=" + (batteryChar != null)
                        + " gcmNotify=" + ((writeChar.getProperties() & BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0)
                        + " lowLatency=" + lowLatencyInput);

                applyLinkParamsLocked(g);
                if (workerHandler != null) {
                    workerHandler.removeCallbacks(boostLinkRunnable);
                    workerHandler.postDelayed(boostLinkRunnable, 200L);
                    if (batteryChar != null) {
                        workerHandler.removeCallbacks(readBatteryRunnable);
                        workerHandler.postDelayed(readBatteryRunnable, 600L);
                    } else if (notifyChar != null
                            && (notifyChar.getProperties() & BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0) {
                        workerHandler.postDelayed(() -> {
                            synchronized (GameSirBleRumble.this) {
                                if (gatt != null && ready && notifyChar != null && !gcmNotifyEnabled) {
                                    enableGcmNotifyLocked(gatt, notifyChar);
                                }
                            }
                        }, 600L);
                    }
                }

                if (targetLeft > 0 || targetRight > 0) {
                    postFlushNowLocked();
                }
            }
        }

        @Override
        @SuppressWarnings("deprecation")
        public void onCharacteristicRead(BluetoothGatt g, BluetoothGattCharacteristic characteristic, int status) {
            if (g != gatt || status != BluetoothGatt.GATT_SUCCESS || characteristic == null) {
                return;
            }
            if (BATTERY_LEVEL_CHAR_UUID.equals(characteristic.getUuid())) {
                byte[] val = characteristic.getValue();
                if (val != null && val.length >= 1) {
                    int pct = val[0] & 0xFF;
                    if (pct <= 100) {
                        batteryLevelPercent = pct;
                        LimeLog.info("GameSirBleRumble: BLE battery=" + pct + "%");
                    }
                }
            }
        }

        @Override
        public void onCharacteristicRead(BluetoothGatt g, BluetoothGattCharacteristic characteristic, byte[] value, int status) {
            if (g != gatt || status != BluetoothGatt.GATT_SUCCESS || characteristic == null) {
                return;
            }
            if (BATTERY_LEVEL_CHAR_UUID.equals(characteristic.getUuid()) && value != null && value.length >= 1) {
                int pct = value[0] & 0xFF;
                if (pct <= 100) {
                    batteryLevelPercent = pct;
                    LimeLog.info("GameSirBleRumble: BLE battery=" + pct + "%");
                }
            }
        }

        @Override
        public void onDescriptorWrite(BluetoothGatt g, android.bluetooth.BluetoothGattDescriptor descriptor, int status) {
            synchronized (GameSirBleRumble.this) {
                if (g != gatt || descriptor == null) {
                    return;
                }
                if (CCCD_UUID.equals(descriptor.getUuid())) {
                    LimeLog.info("GameSirBleRumble: CCCD write status=" + status);
                    if (status == BluetoothGatt.GATT_SUCCESS) {
                        gcmNotifyEnabled = true;
                        if (workerHandler != null) {
                            workerHandler.removeCallbacks(readBatteryRunnable);
                            workerHandler.postDelayed(readBatteryRunnable, 250L);
                        }
                    }
                }
            }
        }

        @Override
        @SuppressWarnings("deprecation")
        public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic characteristic) {
            if (g != gatt || characteristic == null) {
                return;
            }
            UUID uuid = characteristic.getUuid();
            if (CHAR_WRITE_UUID.equals(uuid) || CHAR_NOTIFY_UUID.equals(uuid)) {
                parseGcmStatusNotification(g, characteristic.getValue());
            }
        }

        @Override
        public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic characteristic, byte[] value) {
            if (g != gatt || characteristic == null) {
                return;
            }
            UUID uuid = characteristic.getUuid();
            if (CHAR_WRITE_UUID.equals(uuid) || CHAR_NOTIFY_UUID.equals(uuid)) {
                parseGcmStatusNotification(g, value);
            }
        }

        @Override
        public void onPhyUpdate(BluetoothGatt g, int tx, int rx, int status) {
            if (g != gatt) {
                return;
            }
            if (status == BluetoothGatt.GATT_SUCCESS) {
                txPhy = tx;
                rxPhy = rx;
            }
        }

        @Override
        public void onPhyRead(BluetoothGatt g, int tx, int rx, int status) {
            if (g != gatt) {
                return;
            }
            if (status == BluetoothGatt.GATT_SUCCESS) {
                txPhy = tx;
                rxPhy = rx;
            }
        }

        // Hidden Android BluetoothGattCallback method invoked at runtime on Android 8+
        @SuppressWarnings("unused")
        public void onConnectionUpdated(BluetoothGatt g, int interval, int latency, int timeout, int status) {
            if (g != gatt) {
                return;
            }
            if (status == BluetoothGatt.GATT_SUCCESS) {
                negotiatedIntervalUnits = interval;
                negotiatedLatency = latency;
            }
            LimeLog.info(String.format(Locale.US,
                    "GameSirBleRumble: onConnectionUpdated interval=%.2fms latency=%d timeout=%dms status=%d",
                    interval * 1.25f, latency, timeout * 10, status));
        }
    };

    private static String phyName(int phy) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (phy == BluetoothDevice.PHY_LE_2M) return "2M";
            if (phy == BluetoothDevice.PHY_LE_1M) return "1M";
            if (phy == BluetoothDevice.PHY_LE_CODED) return "Coded";
        }
        return String.valueOf(phy);
    }

    private void ensureWorkerLocked() {
        if (workerThread == null) {
            workerThread = new HandlerThread("GameSirBleRumble");
            workerThread.start();
            workerHandler = new Handler(workerThread.getLooper());
        }
    }

    private void removeCallbackLocked(Runnable r) {
        if (workerHandler != null) {
            workerHandler.removeCallbacks(r);
        }
    }

    private void scheduleKeepaliveLocked() {
        if (workerHandler != null) {
            workerHandler.removeCallbacks(keepaliveRunnable);
            workerHandler.postDelayed(keepaliveRunnable, KEEPALIVE_INTERVAL_MS);
        }
    }

    private void postFlushNowLocked() {
        ensureWorkerLocked();
        workerHandler.removeCallbacks(flushRumbleRunnable);
        pendingFlush = true;
        workerHandler.post(flushRumbleRunnable);
    }

    @SuppressLint("MissingPermission")
    private void applyLinkParamsLocked(BluetoothGatt g) {
        if (g == null) {
            return;
        }
        if (lowLatencyInput) {
            try {
                boolean prioOk = g.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH);
                LimeLog.info("GameSirBleRumble: requestConnectionPriority(HIGH)=" + prioOk);
            } catch (Throwable t) {
                LimeLog.warning("GameSirBleRumble: requestConnectionPriority failed: " + t.getMessage());
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                g.setPreferredPhy(
                        BluetoothDevice.PHY_LE_2M_MASK,
                        BluetoothDevice.PHY_LE_2M_MASK,
                        BluetoothDevice.PHY_OPTION_NO_PREFERRED);
                g.readPhy();
            } catch (Throwable t) {
                LimeLog.warning("GameSirBleRumble: setPreferredPhy(2M) failed: " + t.getMessage());
            }
        }
    }

    public String getLinkSummary() {
        if (!isReady()) {
            return "Not connected";
        }
        StringBuilder sb = new StringBuilder("Connected");
        sb.append(lowLatencyInput ? " [High-Priority]" : " [Companion]");
        if (negotiatedIntervalUnits > 0) {
            float ms = negotiatedIntervalUnits * 1.25f;
            float hz = 1000f / ms;
            sb.append(String.format(Locale.US, " | Interval: %.2f ms (%.0f Hz, lat=%d)", ms, hz, Math.max(0, negotiatedLatency)));
        }
        if (txPhy > 0 || rxPhy > 0) {
            sb.append(" | PHY: ").append(phyName(txPhy)).append("/").append(phyName(rxPhy));
        }
        if (batteryLevelPercent >= 0) {
            sb.append(" | Battery: ").append(batteryLevelPercent).append("%");
            if (batteryCharging) {
                sb.append(" (Charging)");
            }
        }
        return sb.toString();
    }

    public int getBatteryLevelPercent() {
        return batteryLevelPercent;
    }

    public boolean isBatteryCharging() {
        return batteryCharging;
    }

    @SuppressLint("MissingPermission")
    private void enableGcmNotifyLocked(BluetoothGatt g, BluetoothGattCharacteristic ch) {
        try {
            g.setCharacteristicNotification(ch, true);
            android.bluetooth.BluetoothGattDescriptor cccd = ch.getDescriptor(CCCD_UUID);
            if (cccd != null) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    g.writeDescriptor(cccd, android.bluetooth.BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                } else {
                    cccd.setValue(android.bluetooth.BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                    g.writeDescriptor(cccd);
                }
            }
        } catch (Throwable t) {
            LimeLog.warning("GameSirBleRumble: enableGcmNotify failed: " + t.getMessage());
        }
    }

    @SuppressLint("MissingPermission")
    private void sendBatteryQueryLocked() {
        if (gatt == null || writeChar == null) {
            return;
        }
        byte[] query = new byte[]{0x01, 0x01};
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                gatt.writeCharacteristic(writeChar, query, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE);
            } else {
                writeChar.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE);
                writeChar.setValue(query);
                gatt.writeCharacteristic(writeChar);
            }
        } catch (Throwable t) {
            LimeLog.warning("GameSirBleRumble: sendBatteryQuery failed: " + t.getMessage());
        }
    }

    private void parseGcmStatusNotification(BluetoothGatt g, byte[] data) {
        if (data == null || data.length == 0) {
            return;
        }
        int raw = -1;
        if (data.length >= 20 && (data[0] & 0xFF) == 0xC9) {
            raw = data[19] & 0xFF;
        } else if (data.length == 19 && g != null && g.getDevice() != null) {
            String devMac = g.getDevice().getAddress();
            String pktMac = String.format(Locale.US, "%02X:%02X:%02X:%02X:%02X:%02X",
                    data[0] & 0xFF, data[1] & 0xFF, data[2] & 0xFF,
                    data[3] & 0xFF, data[4] & 0xFF, data[5] & 0xFF);
            if (devMac != null && devMac.equalsIgnoreCase(pktMac)) {
                raw = data[18] & 0xFF;
            }
        }
        if (raw < 0) {
            return;
        }
        if (raw <= 100) {
            batteryLevelPercent = raw;
            batteryCharging = false;
            LimeLog.info("GameSirBleRumble: GCM battery=" + raw + "% (discharging)");
        } else if (raw <= 200) {
            batteryLevelPercent = raw - 100;
            batteryCharging = true;
            LimeLog.info("GameSirBleRumble: GCM battery=" + (raw - 100) + "% (charging)");
        } else if (raw == 201) {
            batteryLevelPercent = 100;
            batteryCharging = true;
            LimeLog.info("GameSirBleRumble: GCM battery=100% (full)");
        } else if (raw == 255) {
            batteryCharging = true;
            LimeLog.info("GameSirBleRumble: GCM battery=charging (pct unknown)");
        }
    }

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

    public synchronized boolean connect(Context context) {
        return connect(context, true);
    }

    @SuppressLint("MissingPermission")
    public synchronized boolean connect(Context context, boolean lowLatencyInput) {
        if (context == null) {
            return false;
        }
        this.appContext = context.getApplicationContext();
        boolean upgradedPriority = lowLatencyInput && !this.lowLatencyInput;
        if (lowLatencyInput) {
            this.lowLatencyInput = true;
        }

        if (ready) {
            if (upgradedPriority && gatt != null) {
                applyLinkParamsLocked(gatt);
            }
            return true;
        }
        if (connecting) {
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

        ensureWorkerLocked();
        connecting = true;
        LimeLog.info("GameSirBleRumble: connecting GATT LE to " + target.getAddress()
                + " (lowLatency=" + this.lowLatencyInput + ")");
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            gatt = target.connectGatt(
                    appContext,
                    false,
                    gattCallback,
                    BluetoothDevice.TRANSPORT_LE,
                    BluetoothDevice.PHY_LE_2M_MASK | BluetoothDevice.PHY_LE_1M_MASK,
                    workerHandler);
        } else {
            gatt = target.connectGatt(appContext, false, gattCallback, BluetoothDevice.TRANSPORT_LE);
        }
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

        boolean wantActive = (left > 0 || right > 0);
        if (left == targetLeft && right == targetRight && wantActive == rumbleActive) {
            return;
        }

        targetLeft = left;
        targetRight = right;

        if (!ready) {
            if (!connecting && appContext != null) {
                connect(appContext, lowLatencyInput);
            }
            return;
        }

        ensureWorkerLocked();

        if (!wantActive) {
            workerHandler.removeCallbacks(keepaliveRunnable);
            postFlushNowLocked();
            return;
        }

        if (left == lastSentLeft && right == lastSentRight && rumbleActive) {
            return;
        }
        long elapsed = SystemClock.uptimeMillis() - lastWriteUptimeMs;
        if (elapsed >= MIN_RUMBLE_WRITE_INTERVAL_MS) {
            postFlushNowLocked();
        } else if (!pendingFlush) {
            pendingFlush = true;
            workerHandler.postDelayed(flushRumbleRunnable, MIN_RUMBLE_WRITE_INTERVAL_MS - elapsed);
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
        lastWriteUptimeMs = SystemClock.uptimeMillis();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            int res = gatt.writeCharacteristic(writeChar, payload, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE);
            if (res != 0) {
                LimeLog.warning("GameSirBleRumble: writeCharacteristic returned " + res);
            }
        } else {
            writeChar.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE);
            writeChar.setValue(payload);
            boolean ok = gatt.writeCharacteristic(writeChar);
            if (!ok) {
                LimeLog.warning("GameSirBleRumble: writeCharacteristic returned false");
            }
        }
    }

    @SuppressLint("MissingPermission")
    private boolean writeGcmCommandLocked(byte[] payload, String tag) {
        if (!ready || gatt == null || writeChar == null) {
            if (!connecting && appContext != null) {
                connect(appContext, lowLatencyInput);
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
        removeCallbackLocked(keepaliveRunnable);
        removeCallbackLocked(flushRumbleRunnable);
        removeCallbackLocked(boostLinkRunnable);
        removeCallbackLocked(readBatteryRunnable);
        connecting = false;
        ready = false;
        rumbleActive = false;
        pendingFlush = false;
        writeChar = null;
        notifyChar = null;
        batteryChar = null;
        gcmNotifyEnabled = false;
        batteryLevelPercent = -1;
        batteryCharging = false;
        negotiatedIntervalUnits = -1;
        negotiatedLatency = -1;
        txPhy = -1;
        rxPhy = -1;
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
        targetLeft = 0;
        targetRight = 0;
        lastSentLeft = 0;
        lastSentRight = 0;
        removeCallbackLocked(keepaliveRunnable);
        removeCallbackLocked(flushRumbleRunnable);
        removeCallbackLocked(boostLinkRunnable);
        removeCallbackLocked(readBatteryRunnable);
        if (ready) {
            sendPacketLocked(0, 0, 0, 0);
        }
        disconnectLocked();
        lowLatencyInput = false;
        if (workerThread != null) {
            workerThread.quitSafely();
            workerThread = null;
            workerHandler = null;
        }
    }
}
