package dev.laqta.audio;

import com.sun.jna.Function;
import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.Guid.GUID;
import com.sun.jna.platform.win32.Ole32;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.ptr.LongByReference;
import com.sun.jna.ptr.PointerByReference;
import dev.laqta.core.Log;

/** Records what the computer is playing on Windows, using the system's own loopback capture. */
public final class WasapiLoopback implements AutoCloseable {
    private static final GUID CLSID_ENUMERATOR = new GUID("{BCDE0395-E52F-467C-8E3D-C4579291692E}");
    private static final GUID IID_ENUMERATOR = new GUID("{A95664D2-9614-4F35-A746-DE8DB63617E6}");
    private static final GUID IID_AUDIO_CLIENT = new GUID("{1CB9AD4C-DBFA-4C32-B178-C2F568A703B2}");
    private static final GUID IID_CAPTURE_CLIENT = new GUID("{C8ADBD64-E71E-48A0-A4DE-185C395CD317}");
    private static final int CLSCTX_ALL = 23;
    private static final int LOOPBACK = 0x00020000, AUTO_CONVERT = 0x80000000, GOOD_RESAMPLER = 0x08000000;
    private static final int BUFFER_SILENT = 2, TIME_UNKNOWN = 4;
    private static final long BUFFER_LENGTH = 5_000_000; // half a second, in 100 ns

    private final AudioRing ring;
    private final Thread thread;
    private volatile boolean running = true;

    public WasapiLoopback(AudioRing ring) {
        this.ring = ring;
        thread = new Thread(this::run, "laqta-sound");
        thread.setDaemon(true);
        thread.setPriority(Thread.MAX_PRIORITY); // hardly any work, but it must not wait for a game
        thread.start();
    }

    private void run() {
        Ole32.INSTANCE.CoInitializeEx(null, Ole32.COINIT_MULTITHREADED);
        boolean reported = false;
        try {
            // Reopens when the user plugs in headphones or the device disappears.
            while (running) {
                try {
                    captureDefaultDevice();
                } catch (RuntimeException e) {
                    if (!reported) Log.warn("Computer sound is not available right now", e);
                    reported = true;
                    sleep(1000);
                }
            }
        } finally {
            Ole32.INSTANCE.CoUninitialize();
        }
    }

    private void captureDefaultDevice() {
        Pointer enumerator = null, device = null, client = null, capture = null;
        try {
            PointerByReference out = new PointerByReference();
            check(Ole32.INSTANCE.CoCreateInstance(CLSID_ENUMERATOR, null, CLSCTX_ALL, IID_ENUMERATOR, out).intValue(), "enumerator");
            enumerator = out.getValue();
            device = defaultDevice(enumerator);
            String id = deviceId(device);

            check(call(device, 3, IID_AUDIO_CLIENT, CLSCTX_ALL, Pointer.NULL, out), "activate");
            client = out.getValue();
            Memory format = new Memory(18); // WAVEFORMATEX: PCM, stereo, 48 kHz, 16 bit
            format.setShort(0, (short) 1);
            format.setShort(2, (short) 2);
            format.setInt(4, AudioRing.RATE);
            format.setInt(8, AudioRing.RATE * 4);
            format.setShort(12, (short) 4);
            format.setShort(14, (short) 16);
            format.setShort(16, (short) 0);
            check(call(client, 3, 0, LOOPBACK | AUTO_CONVERT | GOOD_RESAMPLER, BUFFER_LENGTH, 0L, format, Pointer.NULL), "initialize");
            check(call(client, 14, IID_CAPTURE_CLIENT, out), "capture service");
            capture = out.getValue();
            check(call(client, 10), "start");

            byte[] buffer = new byte[0];
            PointerByReference data = new PointerByReference();
            IntByReference frames = new IntByReference(), flags = new IntByReference();
            LongByReference heard = new LongByReference();
            long nextDeviceCheck = System.nanoTime() + 2_000_000_000L;
            while (running) {
                while (true) {
                    check(call(capture, 5, frames), "packet size");
                    if (frames.getValue() == 0) break;
                    check(call(capture, 3, data, frames, flags, Pointer.NULL, heard), "read");
                    int bytes = frames.getValue() * 4;
                    if (buffer.length < bytes) buffer = new byte[bytes];
                    if ((flags.getValue() & BUFFER_SILENT) != 0) java.util.Arrays.fill(buffer, 0, bytes, (byte) 0);
                    else data.getValue().read(0, buffer, 0, bytes);
                    // Windows counts on the same clock as Java. A driver that makes times up is not believed.
                    long nanos = heard.getValue() * 100, age = System.nanoTime() - nanos;
                    boolean known = (flags.getValue() & TIME_UNKNOWN) == 0 && age > -50_000_000L && age < 1_000_000_000L;
                    ring.write(buffer, bytes, 2, known ? nanos : 0);
                    check(call(capture, 4, frames.getValue()), "release");
                }
                if (System.nanoTime() > nextDeviceCheck) {
                    nextDeviceCheck += 2_000_000_000L;
                    Pointer current = defaultDevice(enumerator);
                    String currentId;
                    try {
                        currentId = deviceId(current);
                    } finally {
                        release(current);
                    }
                    if (!currentId.equals(id)) return;
                }
                sleep(10);
            }
        } finally {
            if (client != null) call(client, 11);
            release(capture);
            release(client);
            release(device);
            release(enumerator);
        }
    }

    private static Pointer defaultDevice(Pointer enumerator) {
        PointerByReference out = new PointerByReference();
        check(call(enumerator, 4, 0, 0, out), "default device");
        return out.getValue();
    }

    private static String deviceId(Pointer device) {
        PointerByReference out = new PointerByReference();
        check(call(device, 5, out), "device id");
        try {
            return out.getValue().getWideString(0);
        } finally {
            Ole32.INSTANCE.CoTaskMemFree(out.getValue());
        }
    }

    /** Calls method number {@code index} of a COM object. */
    private static int call(Pointer object, int index, Object... args) {
        Object[] all = new Object[args.length + 1];
        all[0] = object;
        System.arraycopy(args, 0, all, 1, args.length);
        Pointer method = object.getPointer(0).getPointer((long) index * Native.POINTER_SIZE);
        return Function.getFunction(method, Function.ALT_CONVENTION).invokeInt(all);
    }

    private static void release(Pointer object) {
        if (object != null) call(object, 2);
    }

    private static void check(int result, String step) {
        if (result < 0) throw new IllegalStateException("Windows audio error 0x" + Integer.toHexString(result) + " (" + step + ")");
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException ignored) {
            // Only used to wake up early on close.
        }
    }

    @Override
    public void close() {
        running = false;
        thread.interrupt();
    }
}
