// SPDX-FileCopyrightText: 2026 TommasoAiello13
// SPDX-FileCopyrightText: The CAPod authors
// SPDX-FileCopyrightText: 2021-2025 LSPosed
// SPDX-License-Identifier: GPL-3.0-only AND Apache-2.0
// Additional terms under GPL-3.0 section 7(b), 7(c) and 7(e): see NOTICE.
//
// The hidden API access is a Java translation of HiddenApiBypass.kt, ArtMirror.kt and
// NeverCall.java from CAPod (https://github.com/d4rken-org/capod, commit 1c2bb949, GPL-3.0),
// which are based on LSPosed/AndroidHiddenApiBypass (Apache-2.0).
// Translated and modified for Budlio, 2026-12-25.
package app.budlio;

import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.bluetooth.BluetoothSocketSettings;
import java.io.IOException;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Executable;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/** Creates the Bluetooth Classic L2CAP socket the earbuds listen on. */
final class L2cap {
    private static boolean unlocked;

    private L2cap() {}

    /**
     * The public API is tried first, in case a phone or a future version accepts it. The source code of
     * Android 16 and 17 refuses its L2CAP type and this port with IllegalArgumentException, so the
     * system's own hidden factory method is used there.
     */
    static BluetoothSocket create(BluetoothDevice device, int psm, boolean secure) throws IOException {
        try {
            return device.createUsingSocketSettings(new BluetoothSocketSettings.Builder()
                    .setSocketType(BluetoothSocket.TYPE_L2CAP)
                    .setL2capPsm(psm)
                    .setAuthenticationRequired(secure)
                    .setEncryptionRequired(secure)
                    .build());
        } catch (IllegalArgumentException e) {
            String name = secure ? "createL2capSocket" : "createInsecureL2capSocket";
            PodsService.log("public API refused, using " + name);
            try {
                unlock();
                return (BluetoothSocket) BluetoothDevice.class.getDeclaredMethod(name, int.class).invoke(device, psm);
            } catch (InvocationTargetException x) {
                throw new IOException(name + ": " + x.getCause(), x);
            } catch (ReflectiveOperationException x) {
                throw new IOException(name + ": " + x, x);
            }
        }
    }

    /** Allows this process, and only for BluetoothDevice, to call methods missing from the public SDK. */
    private static synchronized void unlock() throws ReflectiveOperationException {
        if (unlocked) return;
        Class<?> type = Class.forName("sun.misc.Unsafe");
        Object unsafe = type.getDeclaredMethod("getUnsafe").invoke(null);
        Method offset = type.getMethod("objectFieldOffset", Field.class);
        Method getLong = type.getMethod("getLong", Object.class, long.class);
        Method putLong = type.getMethod("putLong", Object.class, long.class, long.class);
        Method getInt = type.getMethod("getInt", long.class);

        long artMethodOff = (long) offset.invoke(unsafe, MirrorExecutable.class.getDeclaredField("artMethod"));
        long handleOff = (long) offset.invoke(unsafe, MirrorHandle.class.getDeclaredField("artFieldOrMethod"));
        long methodsOff = (long) offset.invoke(unsafe, MirrorClass.class.getDeclaredField("methods"));
        long realOff = (long) offset.invoke(unsafe, Executable.class.getDeclaredField("artMethod"));
        check(artMethodOff == realOff, "artMethod offset");

        Method a = NeverCall.class.getDeclaredMethod("a");
        Method b = NeverCall.class.getDeclaredMethod("b");
        a.setAccessible(true);
        b.setAccessible(true);
        long aAddr = (long) getLong.invoke(unsafe, MethodHandles.lookup().unreflect(a), handleOff);
        long bAddr = (long) getLong.invoke(unsafe, MethodHandles.lookup().unreflect(b), handleOff);
        long size = bAddr - aAddr;
        check(size >= 16 && size <= 256, "method size " + size);
        long bias = aAddr - (long) getLong.invoke(unsafe, NeverCall.class, methodsOff) - size;
        // The first record comes 4 bytes after the start on 32 bit and 8 on 64 bit. Any other distance means
        // that methodsOff is wrong, and reading through it would end the app in a way no catch can stop.
        check(bias == 4 || bias == 8, "method array start " + bias);

        long methods = (long) getLong.invoke(unsafe, Class.forName("dalvik.system.VMRuntime"), methodsOff);
        int count = (int) getInt.invoke(unsafe, methods);
        check(count >= 1 && count <= 10_000, "method count " + count);

        Method stub = Stub.class.getDeclaredMethod("invoke", Object[].class);
        stub.setAccessible(true);
        long original = (long) getLong.invoke(unsafe, stub, artMethodOff);
        Object runtime = null;
        try {
            // Point the stub at each method of VMRuntime in turn, until the two needed are found and called.
            for (int i = 0; i < count && !unlocked; i++) {
                putLong.invoke(unsafe, stub, artMethodOff, methods + i * size + bias);
                Class<?>[] params = stub.getParameterTypes();
                String name = stub.getName();
                if (runtime == null && name.equals("getRuntime") && params.length == 0) {
                    runtime = stub.invoke(null);
                } else if (runtime != null && name.equals("setHiddenApiExemptions")
                        && params.length == 1 && params[0] == String[].class) {
                    stub.invoke(runtime, (Object) new String[] {"Landroid/bluetooth/BluetoothDevice;"});
                    unlocked = true;
                }
            }
        } finally {
            putLong.invoke(unsafe, stub, artMethodOff, original);
        }
        check(unlocked, "exemption method not found");
    }

    private static void check(boolean ok, String what) throws ReflectiveOperationException {
        if (!ok) throw new ReflectiveOperationException("unexpected Android internals: " + what);
    }

    private static final class Stub {
        static Object invoke(Object... args) {
            throw new IllegalStateException("stub");
        }
    }

    /** a() and b() must stay adjacent: their distance is the size of one runtime method record. */
    private static final class NeverCall {
        private static void a() {
            throw new IllegalStateException();
        }

        private static void b() {
            throw new IllegalStateException();
        }
    }

    // Same field names, types and order as the runtime's own classes, only used to read offsets.

    @SuppressWarnings("unused")
    private static class MirrorAccessible {
        private boolean override;
    }

    @SuppressWarnings("unused")
    private static final class MirrorExecutable extends MirrorAccessible {
        private Object declaringClass;
        private Object declaringClassOfOverriddenMethod;
        private Object[] parameters;
        private long artMethod;
        private int accessFlags;
    }

    @SuppressWarnings("unused")
    private static final class MirrorHandle {
        private MethodType type;
        private MethodType nominalType;
        private MirrorHandle cachedSpreadInvoker;
        private int handleKind;
        private long artFieldOrMethod;
    }

    @SuppressWarnings("unused")
    private static final class MirrorClass {
        private ClassLoader classLoader;
        private Object componentType;
        private Object dexCache;
        private Object extData;
        private Object[] ifTable;
        private String name;
        private Object superClass;
        private Object vtable;
        private long iFields;
        private long methods;
        private long sFields;
        private int accessFlags;
        private int classFlags;
        private int classSize;
        private int clinitThreadId;
        private int dexClassDefIndex;
        private volatile int dexTypeIndex;
        private int numReferenceInstanceFields;
        private int numReferenceStaticFields;
        private int objectSize;
        private int objectSizeAllocFastPath;
        private int primitiveType;
        private int referenceInstanceOffsets;
        private int status;
        private short copiedMethodsOffset;
        private short virtualMethodsOffset;
    }
}
