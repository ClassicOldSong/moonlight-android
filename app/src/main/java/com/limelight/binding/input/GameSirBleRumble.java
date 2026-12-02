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
 * Sends immediate vibration commands to GameSir G8+ over BLE GATT
 * (service 00008650, write characteristic 0000865f) when the host
 * kernel lacks Linux force-feedback support.
 */
public class GameSirBleRumble {
    public static final int GAMESIR_VENDOR_ID = 0x3537;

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

    public synchronized void rumble(short lowFreqMotor, short highFreqMotor) {
        int left = (lowFreqMotor & 0xFFFF) >>> 8;
        if (lowFreqMotor != 0 && left == 0) {
            left = 1;
        }
        int right = (highFreqMotor & 0xFFFF) >>> 8;
        if (highFreqMotor != 0 && right == 0) {
            right = 1;
        }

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
