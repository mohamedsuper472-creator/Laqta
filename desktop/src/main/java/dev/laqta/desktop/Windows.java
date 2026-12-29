package dev.laqta.desktop;

import com.sun.jna.Function;
import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.WString;
import com.sun.jna.platform.win32.Advapi32Util;
import com.sun.jna.platform.win32.Guid.GUID;
import com.sun.jna.platform.win32.WinReg;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.ptr.PointerByReference;
import dev.laqta.core.Log;

import java.awt.Component;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.nio.file.Path;
import java.util.List;

/** Small things only Windows offers. None of them is needed to work, so failures are only noted. */
final class Windows {
    private Windows() {}

    private static int call(String library, String name, Object... args) { return Function.getFunction(library, name, Function.ALT_CONVENTION).invokeInt(args); }

    /** One button on the taskbar with Laqta's own name and picture. */
    static void nameProcess() { quietly(() -> call("shell32", "SetCurrentProcessExplicitAppUserModelID", new WString("Laqta.App"))); }

    static void darkTitle(Window window) { quietly(() -> call("dwmapi", "DwmSetWindowAttribute", handle(window), 20, new IntByReference(1), 4)); }

    static void front(Window window) { quietly(() -> call("user32", "SetForegroundWindow", handle(window))); }

    /** Memory that is not in use right now goes back to other programs; what is needed again comes back by itself. */
    static void giveMemoryBack() {
        quietly(() -> Function.getFunction("kernel32", "SetProcessWorkingSetSize", Function.ALT_CONVENTION)
                .invokeInt(new Object[]{Function.getFunction("kernel32", "GetCurrentProcess", Function.ALT_CONVENTION).invokePointer(new Object[0]), new Pointer(-1), new Pointer(-1)}));
    }

    /** Shown on the screen but left out of videos and screenshots. False before Windows 10 from 2020. */
    static boolean hideFromRecordings(Window window) {
        try {
            return call("user32", "SetWindowDisplayAffinity", handle(window), 0x11) != 0;
        } catch (Throwable error) {
            return false;
        }
    }

    /** Whether the window in use fills its whole screen, as games do. Something small on top of it would make Windows work harder. */
    static boolean gameInFront() {
        try {
            Pointer window = Function.getFunction("user32", "GetForegroundWindow", Function.ALT_CONVENTION).invokePointer(new Object[0]);
            if (window == null) return false;
            char[] name = new char[64];
            call("user32", "GetClassNameW", window, name, name.length);
            if (List.of("Progman", "WorkerW", "Shell_TrayWnd").contains(Native.toString(name))) return false;
            Memory place = new Memory(16), about = new Memory(40);
            about.setInt(0, 40);
            Pointer screen = Function.getFunction("user32", "MonitorFromWindow", Function.ALT_CONVENTION).invokePointer(new Object[]{window, 2});
            if (call("user32", "GetWindowRect", window, place) == 0 || call("user32", "GetMonitorInfoW", screen, about) == 0) return false;
            return place.getInt(0) <= about.getInt(4) && place.getInt(4) <= about.getInt(8) && place.getInt(8) >= about.getInt(12) && place.getInt(12) >= about.getInt(16);
        } catch (Throwable error) {
            return false;
        }
    }

    /** Names of the graphics cards. */
    static List<String> cards() {
        List<String> found = new java.util.ArrayList<>();
        String place = "SYSTEM\\CurrentControlSet\\Control\\Class\\{4d36e968-e325-11ce-bfc1-08002be10318}\\000";
        for (int i = 0; i < 6; i++) {
            try {
                found.add(Advapi32Util.registryGetStringValue(WinReg.HKEY_LOCAL_MACHINE, place + i, "DriverDesc"));
            } catch (Throwable error) {
                // No card with this number.
            }
        }
        return found;
    }

    private static Pointer handle(Component window) { return Native.getComponentPointer(window); }

    private static void quietly(Runnable task) {
        try {
            task.run();
        } catch (Throwable error) {
            Log.info("Windows could not do it: {}", error);
        }
    }

    /** Java keeps the place of the key on the keyboard to itself, except in this text. */
    static int scanCode(KeyEvent event) { return hidden(event, "scancode="); }

    /** Windows' own number for the key. */
    static int keyNumber(KeyEvent event) { return hidden(event, "rawCode="); }

    private static int hidden(KeyEvent event, String name) {
        String text = event.paramString();
        int at = text.lastIndexOf(name);
        try {
            return at < 0 ? 0 : Integer.parseInt(text.substring(at + name.length()).replaceAll("\\D.*", ""));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** Windows' own window for choosing a folder, or null when it was cancelled. Blocks; not for the window's thread. */
    static Path chooseFolder(Pointer owner, String title) {
        call("ole32", "CoInitializeEx", Pointer.NULL, 2);
        Pointer dialog = null, item = null;
        try {
            PointerByReference made = new PointerByReference();
            check(call("ole32", "CoCreateInstance", id("{DC1C5A9C-E88A-4DDE-A5A1-60F82A20AEF7}"), Pointer.NULL, 1, id("{D57C7288-D4AD-4768-BE02-9D969532D960}"), made));
            dialog = made.getValue();
            IntByReference options = new IntByReference();
            check(method(dialog, 10, options));
            // Folders only, and only real ones.
            check(method(dialog, 9, options.getValue() | 0x20 | 0x40));
            method(dialog, 17, new WString(title));
            if (method(dialog, 3, owner) != 0) return null;
            check(method(dialog, 20, made));
            item = made.getValue();
            check(method(item, 5, 0x80058000, made));
            Path chosen = Path.of(made.getValue().getWideString(0));
            Function.getFunction("ole32", "CoTaskMemFree", Function.ALT_CONVENTION).invokeVoid(new Object[]{made.getValue()});
            return chosen;
        } catch (RuntimeException error) {
            Log.warn("Could not choose a folder", error);
            return null;
        } finally {
            if (item != null) method(item, 2);
            if (dialog != null) method(dialog, 2);
            Function.getFunction("ole32", "CoUninitialize", Function.ALT_CONVENTION).invokeVoid(new Object[0]);
        }
    }

    static Pointer owner(Window window) { return handle(window); }

    private static Memory id(String text) {
        byte[] bytes = new GUID(text).toByteArray();
        // Windows stores the first three parts the other way round.
        Memory memory = new Memory(16);
        int[] order = {3, 2, 1, 0, 5, 4, 7, 6, 8, 9, 10, 11, 12, 13, 14, 15};
        for (int i = 0; i < 16; i++) memory.setByte(i, bytes[order[i]]);
        return memory;
    }

    private static int method(Pointer object, int index, Object... args) {
        Object[] all = new Object[args.length + 1];
        all[0] = object;
        System.arraycopy(args, 0, all, 1, args.length);
        return Function.getFunction(object.getPointer(0).getPointer((long) index * Native.POINTER_SIZE), Function.ALT_CONVENTION).invokeInt(all);
    }

    private static void check(int result) { if (result < 0) throw new IllegalStateException("Windows answered 0x" + Integer.toHexString(result)); }
}
