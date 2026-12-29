package dev.laqta.core;

import com.sun.jna.Function;
import com.sun.jna.Pointer;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

/** Copies a file the way the file manager does, so it can be pasted into Discord or any chat. */
public final class FileClipboard {
    private static final int CF_HDROP = 15, GMEM_MOVEABLE = 2, HEADER = 20;

    private FileClipboard() {}

    public static void copy(Path file, long window) throws IOException {
        if (!FFmpeg.WINDOWS) {
            copyElsewhere(file);
            return;
        }
        byte[] name = file.toAbsolutePath().toString().getBytes(StandardCharsets.UTF_16LE);
        // DROPFILES header, then the path, then one empty character to end it and one more to end the list.
        Pointer memory = call("kernel32", "GlobalAlloc", GMEM_MOVEABLE, new com.sun.jna.platform.win32.BaseTSD.SIZE_T(HEADER + name.length + 4));
        if (memory == null) throw new IOException("No memory for the clipboard");
        Pointer data = call("kernel32", "GlobalLock", memory);
        data.clear(HEADER + name.length + 4);
        data.setInt(0, HEADER);
        data.setInt(16, 1);
        data.write(HEADER, name, 0, name.length);
        number("kernel32", "GlobalUnlock", memory);
        boolean given = false;
        try {
            for (int attempt = 0; number("user32", "OpenClipboard", window == 0 ? null : new Pointer(window)) == 0; attempt++) {
                if (attempt == 10) throw new IOException("Another program is using the clipboard");
                try {
                    Thread.sleep(20);
                } catch (InterruptedException e) {
                    throw new IOException("Interrupted");
                }
            }
            try {
                number("user32", "EmptyClipboard");
                given = call("user32", "SetClipboardData", CF_HDROP, memory) != null;
            } finally {
                number("user32", "CloseClipboard");
            }
            if (!given) throw new IOException("Windows refused the copy");
        } finally {
            // Once the clipboard has it, the memory belongs to Windows.
            if (!given) call("kernel32", "GlobalFree", memory);
        }
    }

    private static void copyElsewhere(Path file) throws IOException {
        if (!FFmpeg.MAC) throw new IOException("Copying files is only available on Windows and macOS");
        Process process = new ProcessBuilder("osascript", "-e", "on run argv", "-e", "set the clipboard to POSIX file (item 1 of argv)", "-e", "end run", file.toAbsolutePath().toString())
                .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        try {
            if (process.waitFor() != 0) throw new IOException("The copy did not work");
        } catch (InterruptedException e) {
            throw new IOException("Interrupted");
        }
    }

    private static Pointer call(String library, String name, Object... args) {
        return Function.getFunction(library, name, Function.ALT_CONVENTION).invokePointer(args);
    }

    private static int number(String library, String name, Object... args) {
        return Function.getFunction(library, name, Function.ALT_CONVENTION).invokeInt(args);
    }
}
