package dev.laqta.core;

import dev.laqta.capture.Recorder;
import dev.laqta.edit.Library;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;

/** What the shared parts need from the place they run in: the game or the computer app. */
public abstract class App {
    private static App current;

    public final Config config;
    public final Path dataDir;
    public final Library library;
    protected Recorder recorder;

    protected App(Path dataDir, Path configFile) {
        this.dataDir = dataDir;
        config = Config.load(configFile);
        FFmpeg.init(dataDir);
        library = new Library(config, dataDir);
        current = this;
    }

    public static App get() { return current; }
    public final Recorder recorder() { return recorder; }

    /** True inside Minecraft, false in the computer app. */
    public abstract boolean inGame();
    /** Two letters, such as "ar". */
    public abstract String systemLanguage();
    /** The key for {@code record}, {@code clip}, {@code screenshot} or {@code open}, as people write it. */
    public abstract String keyName(String action);
    /** Shows a small message. Safe to call from any thread. */
    public abstract void toast(String title, String detail);
    /** Runs on the thread that owns the window. */
    public abstract void onWindowThread(Runnable task);
    /** Windows' number for the window, or 0. */
    public abstract long window();
    /** Opens a file or folder with the computer's own program. */
    public abstract void openPath(Path path);
    /** One of Minecraft's own sounds, or null when they cannot be read. */
    public abstract InputStream gameSound(String path) throws IOException;

    /** Text key for the title; the detail is shown as it is. */
    public static void notify(String key, String detail) { current.toast(Lang.tr(key), detail); }
}
