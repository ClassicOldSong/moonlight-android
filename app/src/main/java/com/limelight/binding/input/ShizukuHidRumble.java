package com.limelight.binding.input;

import android.Manifest;
import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.view.InputDevice;

import com.limelight.BuildConfig;
import com.limelight.LimeLog;

import java.lang.reflect.Method;
import java.util.Locale;
import java.util.Set;
import java.util.zip.CRC32;

import rikka.shizuku.Shizuku;

/**
 * Bridges controller rumble and RGB LED output reports to Bluetooth Classic HID
 * controllers (DS4 / Nintendo Switch Pro) via Shizuku's BluetoothHidHost access
 * when the Android kernel lacks force-feedback / LED drivers.
 */
public class ShizukuHidRumble {
    public static final int SONY_VENDOR_ID = 0x054c;
    public static final int NINTENDO_VENDOR_ID = 0x057e;

    private static final int MODE_NONE = 0;
    private static final int MODE_DS4 = 1;
    private static final int MODE_SWITCH = 2;
    public static final String PREF_ENABLE_SHIZUKU_HID = "enable_shizuku_hid";

    public static boolean isShizukuEnabled(Context context) {
        if (context == null) {
            return true;
        }
        return android.preference.PreferenceManager.getDefaultSharedPreferences(context)
                .getBoolean(PREF_ENABLE_SHIZUKU_HID, true);
    }

    public static void setShizukuEnabled(Context context, boolean enabled) {
        if (context != null) {
            android.preference.PreferenceManager.getDefaultSharedPreferences(context)
                    .edit()
                    .putBoolean(PREF_ENABLE_SHIZUKU_HID, enabled)
                    .apply();
        }
    }

    private static final byte HID_REPORT_TYPE_OUTPUT = 2;
    private static final long KEEPALIVE_INTERVAL_MS = 200L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private Context appContext;
    private String targetMac;
    private int controllerMode = MODE_NONE;
    private IShizukuHidService hidService;
    private boolean binding = false;

    private int lastLeft = 0;
    private int lastRight = 0;
    private byte ledR = 0;
    private byte ledG = 64;
    private byte ledB = (byte) 255;
    private byte switchPacketCounter = 0;

    private final Shizuku.UserServiceArgs serviceArgs = new Shizuku.UserServiceArgs(
            new ComponentName(BuildConfig.APPLICATION_ID, ShizukuHidService.class.getName()))
            .daemon(false)
            .processNameSuffix("hid")
            .debuggable(BuildConfig.DEBUG)
            .version(BuildConfig.VERSION_CODE);

    private final ServiceConnection serviceConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder binder) {
            synchronized (ShizukuHidRumble.this) {
                binding = false;
                hidService = IShizukuHidService.Stub.asInterface(binder);
                LimeLog.info("ShizukuHidRumble: UserService connected for " + targetMac);
                if (controllerMode == MODE_DS4) {
                    sendDs4PacketLocked(lastLeft, lastRight, ledR, ledG, ledB);
                } else if (controllerMode == MODE_SWITCH && (lastLeft > 0 || lastRight > 0)) {
                    sendSwitchRumbleLocked(lastLeft, lastRight);
                }
            }
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            synchronized (ShizukuHidRumble.this) {
                binding = false;
                hidService = null;
                LimeLog.info("ShizukuHidRumble: UserService disconnected");
            }
        }
    };

    private final Runnable keepaliveRunnable = new Runnable() {
        @Override
        public void run() {
            synchronized (ShizukuHidRumble.this) {
                if (hidService == null || (lastLeft == 0 && lastRight == 0)) {
                    return;
                }
                if (controllerMode == MODE_DS4) {
                    sendDs4PacketLocked(lastLeft, lastRight, ledR, ledG, ledB);
                } else if (controllerMode == MODE_SWITCH) {
                    sendSwitchRumbleLocked(lastLeft, lastRight);
                }
                handler.postDelayed(this, KEEPALIVE_INTERVAL_MS);
            }
        }
    };

    public static boolean isDs4Controller(InputDevice dev) {
        if (dev == null) {
            return false;
        }
        if (dev.getVendorId() == SONY_VENDOR_ID) {
            return true;
        }
        String name = dev.getName();
        return name != null && name.toLowerCase(Locale.US).contains("wireless controller");
    }

    public static boolean isSwitchController(InputDevice dev) {
        if (dev == null) {
            return false;
        }
        if (dev.getVendorId() == NINTENDO_VENDOR_ID) {
            return true;
        }
        String name = dev.getName();
        return name != null && name.toLowerCase(Locale.US).contains("pro controller");
    }

    public static boolean isSupportedHidController(InputDevice dev) {
        return isDs4Controller(dev) || isSwitchController(dev);
    }

    private static boolean isBluetoothDeviceConnected(BluetoothDevice device) {
        if (device == null) {
            return false;
        }
        try {
            Method m = device.getClass().getMethod("isConnected");
            Object res = m.invoke(device);
            return res instanceof Boolean && (Boolean) res;
        } catch (Exception e) {
            return false;
        }
    }

    @SuppressLint("MissingPermission")
    private static String findTargetMac(Context context, int mode) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                        != PackageManager.PERMISSION_GRANTED) {
            LimeLog.warning("ShizukuHidRumble: missing BLUETOOTH_CONNECT permission");
            return null;
        }

        BluetoothManager bm = (BluetoothManager) context.getSystemService(Context.BLUETOOTH_SERVICE);
        if (bm == null) {
            return null;
        }
        BluetoothAdapter adapter = bm.getAdapter();
        if (adapter == null) {
            return null;
        }

        Set<BluetoothDevice> bonded = adapter.getBondedDevices();
        if (bonded == null) {
            return null;
        }

        String fallback = null;
        for (BluetoothDevice d : bonded) {
            String name = d.getName();
            if (name == null) {
                continue;
            }
            String lower = name.toLowerCase(Locale.US);
            boolean matches = (mode == MODE_DS4 && lower.contains("wireless controller"))
                    || (mode == MODE_SWITCH && (lower.contains("pro controller") || lower.contains("joy-con")));
            if (matches) {
                if (isBluetoothDeviceConnected(d)) {
                    return d.getAddress();
                }
                if (fallback == null) {
                    fallback = d.getAddress();
                }
            }
        }
        return fallback;
    }

    public synchronized boolean connect(Context context, InputDevice dev) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
            return false;
        }
        if (context == null || dev == null) {
            return false;
        }
        this.appContext = context.getApplicationContext();
        this.controllerMode = isDs4Controller(dev) ? MODE_DS4
                : (isSwitchController(dev) ? MODE_SWITCH : MODE_NONE);
        if (controllerMode == MODE_NONE) {
            return false;
        }

        String mac = findTargetMac(appContext, controllerMode);
        if (mac == null) {
            LimeLog.warning("ShizukuHidRumble: could not find bonded BT MAC for " + dev.getName());
            return false;
        }
        this.targetMac = mac;

        if (!Shizuku.pingBinder()) {
            LimeLog.warning("ShizukuHidRumble: Shizuku is not running");
            return false;
        }
        if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            LimeLog.warning("ShizukuHidRumble: requesting Shizuku permission");
            try {
                Shizuku.requestPermission(0);
            } catch (Throwable ignored) {
            }
            return false;
        }

        if (hidService != null) {
            return true;
        }
        if (!binding) {
            binding = true;
            LimeLog.info("ShizukuHidRumble: binding UserService for " + targetMac + " mode=" + controllerMode);
            try {
                Shizuku.bindUserService(serviceArgs, serviceConnection);
            } catch (Throwable t) {
                binding = false;
                LimeLog.warning("ShizukuHidRumble: bindUserService failed: " + t.getMessage());
                return false;
            }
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

        if (hidService == null) {
            return;
        }

        if (controllerMode == MODE_DS4) {
            sendDs4PacketLocked(left, right, ledR, ledG, ledB);
        } else if (controllerMode == MODE_SWITCH) {
            sendSwitchRumbleLocked(left, right);
        }

        if (left > 0 || right > 0) {
            handler.postDelayed(keepaliveRunnable, KEEPALIVE_INTERVAL_MS);
        }
    }

    public synchronized void setLed(byte r, byte g, byte b) {
        this.ledR = r;
        this.ledG = g;
        this.ledB = b;
        if (hidService != null && controllerMode == MODE_DS4) {
            sendDs4PacketLocked(lastLeft, lastRight, ledR, ledG, ledB);
        }
    }

    private void sendDs4PacketLocked(int left, int right, byte r, byte g, byte b) {
        if (hidService == null || targetMac == null) {
            return;
        }
        byte[] report = new byte[78];
        report[0] = 0x11;
        report[1] = (byte) 0xC0;
        report[2] = 0x20;
        report[3] = (byte) 0xF3;
        report[4] = 0x04;
        report[6] = (byte) right;
        report[7] = (byte) left;
        report[8] = r;
        report[9] = g;
        report[10] = b;

        CRC32 crc = new CRC32();
        crc.update((byte) 0xA2);
        crc.update(report, 0, 74);
        long crcVal = crc.getValue();
        report[74] = (byte) (crcVal & 0xFF);
        report[75] = (byte) ((crcVal >> 8) & 0xFF);
        report[76] = (byte) ((crcVal >> 16) & 0xFF);
        report[77] = (byte) ((crcVal >> 24) & 0xFF);

        String hex = bytesToHex(report);
        try {
            hidService.sendData(targetMac, hex);
        } catch (Throwable t) {
            LimeLog.warning("ShizukuHidRumble: sendData failed: " + t.getMessage());
        }
    }

    private void sendSwitchRumbleLocked(int left, int right) {
        if (hidService == null || targetMac == null) {
            return;
        }
        byte[] data = new byte[10];
        data[0] = 0x10;
        data[1] = switchPacketCounter++;
        if (switchPacketCounter > 0x0F) {
            switchPacketCounter = 0;
        }

        if (left != 0) {
            data[4] = data[8] = (byte) (0x50 - (left >> 4));
            data[5] = data[9] = (byte) ((left / 5) + 0x40);
        }
        if (right != 0) {
            data[6] = (byte) ((0x70 - (right >> 2)) & -0x04);
            data[7] = (byte) (right * 0xC8 / 0xFF);
        }

        data[2] |= 0x00;
        data[3] |= 0x01;
        data[5] |= 0x40;
        data[6] |= 0x00;
        data[7] |= 0x01;
        data[9] |= 0x40;

        String hex = bytesToHex(data);
        try {
            hidService.sendData(targetMac, hex);
        } catch (Throwable t) {
            LimeLog.warning("ShizukuHidRumble: Switch sendData failed: " + t.getMessage());
        }
    }

    private static String bytesToHex(byte[] bytes) {
        char[] hexArray = "0123456789ABCDEF".toCharArray();
        char[] hexChars = new char[bytes.length * 2];
        for (int j = 0; j < bytes.length; j++) {
            int v = bytes[j] & 0xFF;
            hexChars[j * 2] = hexArray[v >>> 4];
            hexChars[j * 2 + 1] = hexArray[v & 0x0F];
        }
        return new String(hexChars);
    }

    public synchronized void close() {
        lastLeft = 0;
        lastRight = 0;
        handler.removeCallbacks(keepaliveRunnable);
        if (hidService != null) {
            try {
                if (controllerMode == MODE_DS4) {
                    sendDs4PacketLocked(0, 0, ledR, ledG, ledB);
                } else if (controllerMode == MODE_SWITCH) {
                    sendSwitchRumbleLocked(0, 0);
                }
            } catch (Throwable ignored) {
            }
            try {
                Shizuku.unbindUserService(serviceArgs, serviceConnection, true);
            } catch (Throwable ignored) {
            }
            hidService = null;
        }
        binding = false;
    }
}
