package dev.laqta.desktop;

import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef.LPARAM;
import com.sun.jna.platform.win32.WinDef.WPARAM;
import com.sun.jna.platform.win32.WinUser;
import dev.laqta.core.App;
import dev.laqta.core.Config;
import dev.laqta.core.FFmpeg;
import dev.laqta.core.Log;

import java.awt.event.KeyEvent;
import java.util.List;
import java.util.function.Consumer;

/** Keys that work in every program. Windows tells us about them; nothing else that is typed is seen. */
final class Hotkeys {
    static final List<String> ACTIONS = List.of("screenshot", "clip", "record", "open");
    private static final int F1 = 0x70, F7 = 0x76, F24 = 0x87, WM_CHANGE = 0x8001, NO_REPEAT = 0x4000;
    private static final int ALT = WinUser.MOD_ALT, CTRL = WinUser.MOD_CONTROL, SHIFT = WinUser.MOD_SHIFT;
    /** What the choice of older versions stood for. The first one is now a single press. */
    private static final int[] HELD = {0, ALT, CTRL | SHIFT};

    private final Consumer<String> onKey;
    private volatile int thread;
    private volatile int[] codes = new int[ACTIONS.size()];

    Hotkeys(Consumer<String> onKey) { this.onKey = onKey; }

    // ---- which key does what: the held keys times 65536 plus Windows' number of the key; 0 is none ----

    static int code(Config config, String action) {
        Integer chosen = config.keys.get(action);
        return chosen != null ? chosen : HELD[config.hotkeys] << 16 | F7 + ACTIONS.indexOf(action);
    }

    static int[] codes(Config config) { return ACTIONS.stream().mapToInt(action -> code(config, action)).toArray(); }

    /** Gives a key to an action. An action that had it gets the old one in return. */
    static void choose(Config config, String action, int code) {
        int before = code(config, action);
        for (String other : ACTIONS) if (code != 0 && !other.equals(action) && code(config, other) == code) config.keys.put(other, before);
        config.keys.put(action, code);
    }

    /** The key of an event, 0 for one that only makes sense held together with another. */
    static int code(KeyEvent event) {
        int key = FFmpeg.WINDOWS ? Windows.keyNumber(event) : event.getKeyCode() == KeyEvent.VK_INSERT ? 0x2D : event.getKeyCode();
        if (key < 8 || key > 0xFE || key >= 0x10 && key <= 0x12 || key >= 0xA0 && key <= 0xA5 || key == 0x5B || key == 0x5C) return 0;
        return ((event.isAltDown() ? ALT : 0) | (event.isControlDown() ? CTRL : 0) | (event.isShiftDown() ? SHIFT : 0)) << 16 | key;
    }

    /** Taking such a key alone would make it impossible to write with it. */
    static boolean neededForTyping(int code) {
        int held = code >> 16, key = code & 0xFFFF;
        if ((held & (ALT | CTRL)) != 0) return false;
        // Keys that never write anything: Pause, PageUp to Home, Insert, PrintScreen, the number pad, F1 to F24, ScrollLock and media keys.
        boolean free = key == 0x13 || key >= 0x21 && key <= 0x24 || key == 0x2C || key == 0x2D || key >= 0x60 && key <= 0x6F || key >= F1 && key <= F24 || key == 0x91 || key >= 0xA6 && key <= 0xB7;
        return !free;
    }

    static String name(int code) {
        if (code == 0) return "—";
        int held = code >> 16, key = code & 0xFFFF;
        return ((held & CTRL) != 0 ? "Ctrl+" : "") + ((held & ALT) != 0 ? "Alt+" : "") + ((held & SHIFT) != 0 ? "Shift+" : "") + switch (key) {
            case 0x08 -> "Backspace";
            case 0x09 -> "Tab";
            case 0x0D -> "Enter";
            case 0x13 -> "Pause";
            case 0x14 -> "CapsLock";
            case 0x1B -> "Esc";
            case 0x20 -> "Space";
            case 0x21 -> "PageUp";
            case 0x22 -> "PageDown";
            case 0x23 -> "End";
            case 0x24 -> "Home";
            case 0x25 -> "Left";
            case 0x26 -> "Up";
            case 0x27 -> "Right";
            case 0x28 -> "Down";
            case 0x2C -> "PrintScreen";
            case 0x2D -> "Insert";
            case 0x2E -> "Delete";
            case 0x6A -> "Num *";
            case 0x6B -> "Num +";
            case 0x6D -> "Num -";
            case 0x6E -> "Num .";
            case 0x6F -> "Num /";
            case 0x90 -> "NumLock";
            case 0x91 -> "ScrollLock";
            case 0xBA -> ";";
            case 0xBB -> "=";
            case 0xBC -> ",";
            case 0xBD -> "-";
            case 0xBE -> ".";
            case 0xBF -> "/";
            case 0xC0 -> "`";
            case 0xDB -> "[";
            case 0xDC -> "\\";
            case 0xDD -> "]";
            case 0xDE -> "'";
            default -> key >= F1 && key <= F24 ? "F" + (key - F1 + 1) : key >= 0x60 && key <= 0x69 ? "Num " + (key - 0x60)
                    : key >= '0' && key <= '9' || key >= 'A' && key <= 'Z' ? String.valueOf((char) key) : "Key " + key;
        };
    }

    // ---- listening ----

    /** Switches to these keys; the first call starts listening. All 0 lets go of every key. */
    void use(int[] codes) {
        this.codes = codes;
        if (!FFmpeg.WINDOWS) return;
        if (thread != 0) {
            User32.INSTANCE.PostThreadMessage(thread, WM_CHANGE, new WPARAM(0), new LPARAM(0));
            return;
        }
        Thread listener = new Thread(this::listen, "laqta-keys");
        listener.setDaemon(true);
        listener.start();
    }

    private void listen() {
        thread = Kernel32.INSTANCE.GetCurrentThreadId();
        register();
        WinUser.MSG message = new WinUser.MSG();
        while (User32.INSTANCE.GetMessage(message, null, 0, 0) > 0) {
            if (message.message == WinUser.WM_HOTKEY) onKey.accept(ACTIONS.get(message.wParam.intValue() - 1));
            else if (message.message == WM_CHANGE) {
                release();
                register();
            }
        }
        release();
    }

    private static void release() { for (int i = 0; i < ACTIONS.size(); i++) User32.INSTANCE.UnregisterHotKey(null, i + 1); }

    private void register() {
        int[] now = codes;
        StringBuilder taken = new StringBuilder();
        for (int i = 0; i < now.length; i++) {
            if (now[i] != 0 && !User32.INSTANCE.RegisterHotKey(null, i + 1, now[i] >> 16 | NO_REPEAT, now[i] & 0xFFFF)) taken.append(taken.isEmpty() ? "" : ", ").append(name(now[i]));
        }
        if (!taken.isEmpty()) {
            Log.info("Taken by another program: {}", taken);
            App.notify("laqta.desktop.keys_taken", taken.toString());
        }
    }

    void close() { if (thread != 0) User32.INSTANCE.PostThreadMessage(thread, WinUser.WM_QUIT, new WPARAM(0), new LPARAM(0)); }
}
