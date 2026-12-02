package com.limelight.binding.input;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothProfile;
import android.content.AttributionSource;
import android.content.Context;
import android.os.Build;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.Keep;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/**
 * Runs inside Shizuku's privileged shell process (uid 2000) to call
 * BluetoothHidHost.setReport / sendData for DS4 and Switch Pro controllers
 * when the device kernel lacks force-feedback support.
 */
@Keep
public class ShizukuHidService extends IShizukuHidService.Stub {
    private static final String TAG = "ShizukuHidService";
    private static final int PROFILE_HID_HOST = 4;

    private BluetoothAdapter adapter;
    private volatile BluetoothProfile hidHostProxy;
    private Method setReportMethod;
    private Method sendDataMethod;

    @Keep
    public ShizukuHidService() {
        init();
    }

    @Keep
    public ShizukuHidService(Context context) {
        init();
    }

    @SuppressLint("PrivateApi")
    private void init() {
        try {
            if (Looper.getMainLooper() == null) {
                Looper.prepareMainLooper();
            }
            Class<?> atClass = Class.forName("android.app.ActivityThread");
            Object at = atClass.getMethod("systemMain").invoke(null);
            Context sysCtx = (Context) atClass.getMethod("getSystemContext").invoke(at);
            Context shellCtx = sysCtx.createPackageContext("com.android.shell", Context.CONTEXT_IGNORE_SECURITY);

            Class<?> sm = Class.forName("android.os.ServiceManager");
            IBinder b = (IBinder) sm.getMethod("getService", String.class).invoke(null, "bluetooth_manager");
            Object ibm = Class.forName("android.bluetooth.IBluetoothManager$Stub")
                    .getMethod("asInterface", IBinder.class)
                    .invoke(null, b);

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                AttributionSource attr = new AttributionSource.Builder(2000)
                        .setPackageName("com.android.shell")
                        .build();
                Constructor<?> ctor = BluetoothAdapter.class.getDeclaredConstructor(
                        Class.forName("android.bluetooth.IBluetoothManager"),
                        AttributionSource.class);
                ctor.setAccessible(true);
                adapter = (BluetoothAdapter) ctor.newInstance(ibm, attr);
            } else {
                adapter = BluetoothAdapter.getDefaultAdapter();
            }

            if (adapter != null) {
                for (Field f : BluetoothAdapter.class.getDeclaredFields()) {
                    if (f.getType() == BluetoothAdapter.class && Modifier.isStatic(f.getModifiers())) {
                        f.setAccessible(true);
                        f.set(null, adapter);
                    }
                }

                adapter.getProfileProxy(shellCtx, new BluetoothProfile.ServiceListener() {
                    @Override
                    public void onServiceConnected(int profile, BluetoothProfile proxy) {
                        hidHostProxy = proxy;
                        try {
                            setReportMethod = proxy.getClass().getMethod(
                                    "setReport", BluetoothDevice.class, byte.class, String.class);
                            sendDataMethod = proxy.getClass().getMethod(
                                    "sendData", BluetoothDevice.class, String.class);
                            Log.i(TAG, "BluetoothHidHost proxy connected");
                        } catch (Throwable t) {
                            Log.e(TAG, "Failed to reflect HID Host methods", t);
                        }
                    }

                    @Override
                    public void onServiceDisconnected(int profile) {
                        hidHostProxy = null;
                    }
                }, PROFILE_HID_HOST);
            }
        } catch (Throwable t) {
            Log.e(TAG, "Failed to init ShizukuHidService", t);
        }
    }

    @Override
    public boolean sendReport(String macAddress, byte reportType, String hexReport) {
        BluetoothProfile proxy = hidHostProxy;
        if (proxy == null || adapter == null || setReportMethod == null || macAddress == null) {
            return false;
        }
        try {
            BluetoothDevice dev = adapter.getRemoteDevice(macAddress);
            Object res = setReportMethod.invoke(proxy, dev, reportType, hexReport);
            return res instanceof Boolean && (Boolean) res;
        } catch (Throwable t) {
            Log.w(TAG, "sendReport failed", t);
            return false;
        }
    }

    @Override
    public boolean sendData(String macAddress, String hexData) {
        BluetoothProfile proxy = hidHostProxy;
        if (proxy == null || adapter == null || sendDataMethod == null || macAddress == null) {
            return false;
        }
        try {
            BluetoothDevice dev = adapter.getRemoteDevice(macAddress);
            Object res = sendDataMethod.invoke(proxy, dev, hexData);
            return res instanceof Boolean && (Boolean) res;
        } catch (Throwable t) {
            Log.w(TAG, "sendData failed", t);
            return false;
        }
    }

    @Override
    public void destroy() {
        try {
            if (adapter != null && hidHostProxy != null) {
                adapter.closeProfileProxy(PROFILE_HID_HOST, hidHostProxy);
            }
        } catch (Throwable ignored) {
        }
        System.exit(0);
    }
}
