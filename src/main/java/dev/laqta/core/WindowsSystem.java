package dev.laqta.core;

import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.KnownFolders;
import com.sun.jna.platform.win32.Shell32Util;
import com.sun.jna.platform.win32.WinDef.DWORD;
import com.sun.jna.platform.win32.WinNT.HANDLE;

import java.nio.file.Path;

final class WindowsSystem {
    private static final int PROCESS_SET_INFORMATION = 0x0200;
    private static final int BELOW_NORMAL = 0x4000, NORMAL = 0x20, ABOVE_NORMAL = 0x8000;

    private WindowsSystem() {}

    /** Who goes first when a game and FFmpeg both want the CPU: the game for -1, FFmpeg for 1. */
    static void priority(long pid, int step) {
        try {
            HANDLE handle = Kernel32.INSTANCE.OpenProcess(PROCESS_SET_INFORMATION, false, (int) pid);
            if (handle == null) return;
            Kernel32.INSTANCE.SetPriorityClass(handle, new DWORD(step < 0 ? BELOW_NORMAL : step == 0 ? NORMAL : ABOVE_NORMAL));
            Kernel32.INSTANCE.CloseHandle(handle);
        } catch (Throwable t) {
            Log.warn("Could not set the priority of FFmpeg", t);
        }
    }

    /** Calls come in pairs. */
    static void punctual(boolean on) {
        try {
            com.sun.jna.Function.getFunction("winmm", on ? "timeBeginPeriod" : "timeEndPeriod", com.sun.jna.Function.ALT_CONVENTION).invokeInt(new Object[]{1});
        } catch (Throwable t) {
            Log.warn("Could not change the clock", t);
        }
    }

    /** Where Windows keeps Downloads or Videos, also when the user or OneDrive moved it. Null if unknown. */
    static Path folder(String name) {
        try {
            return Path.of(Shell32Util.getKnownFolderPath(name.equals("Downloads") ? KnownFolders.FOLDERID_Downloads : name.equals("Pictures") ? KnownFolders.FOLDERID_Pictures : KnownFolders.FOLDERID_Videos));
        } catch (Throwable t) {
            Log.warn("Could not find the {} folder: {}", name, t.toString());
            return null;
        }
    }
}
