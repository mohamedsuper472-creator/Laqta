package dev.laqta.share;

import dev.laqta.core.App;
import dev.laqta.capture.Recorder;
import dev.laqta.core.FileClipboard;
import dev.laqta.core.Lang;
import dev.laqta.core.Log;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.stream.Stream;

/** The one share that may be running. It keeps going after its screen is closed. */
public final class Sharer {
    public enum State { IDLE, SHRINKING, SENDING, SENT, COPIED, FAILED }

    private static volatile State state = State.IDLE;
    private static volatile double progress;
    private static volatile String error = "";
    private static volatile Process process;
    private static volatile boolean cancelled;

    private Sharer() {}

    public static State state() { return state; }
    public static double progress() { return progress; }
    public static String error() { return error; }
    public static boolean isBusy() { return state == State.SHRINKING || state == State.SENDING; }
    public static void reset() { if (!isBusy()) state = State.IDLE; }

    /** Sends to the channel behind {@code link}, or with null puts the file on the clipboard. */
    public static void start(Path video, int megabytes, String link) {
        if (isBusy()) return;
        state = State.SHRINKING;
        progress = 0;
        cancelled = false;
        Thread thread = new Thread(() -> run(video, megabytes, link), "laqta-share");
        thread.setDaemon(true);
        thread.setPriority(Thread.MIN_PRIORITY);
        thread.start();
    }

    private static void run(Path video, int megabytes, String link) {
        try {
            Path folder = Files.createDirectories(App.get().dataDir.resolve("share"));
            deleteOld(folder);
            String name = video.getFileName().toString();
            Path small = Recorder.unique(folder, name.contains(".") ? name.substring(0, name.lastIndexOf('.')) : name, ".mp4");
            Path ready = Shrinker.fit(video, small, megabytes, value -> progress = value, running -> {
                process = running;
                if (cancelled) running.destroyForcibly();
            });
            if (cancelled) throw new IOException("Cancelled");
            if (link != null) {
                state = State.SENDING;
                Discord.send(link, ready);
                state = State.SENT;
                App.notify("laqta.share.sent", name);
            } else {
                App.get().onWindowThread(() -> copy(ready));
            }
        } catch (Exception e) {
            if (cancelled) {
                state = State.IDLE;
                return;
            }
            fail(e instanceof Discord.ShareException known ? known.key : "laqta.share.error.video", e);
        }
    }

    /** Runs on the game's own thread, which owns the window that Windows wants to know about. */
    private static void copy(Path file) {
        try {
            FileClipboard.copy(file, App.get().window());
            state = State.COPIED;
            App.notify("laqta.share.copied", Lang.tr("laqta.share.copied.hint"));
        } catch (IOException | RuntimeException | LinkageError e) {
            fail("laqta.share.error.copy", e);
            App.get().openPath(file.getParent());
        }
    }

    private static void fail(String key, Throwable cause) {
        Log.warn("Sharing failed", cause);
        error = key;
        state = State.FAILED;
        App.notify("laqta.share.failed", null);
    }

    /** Copies stay for a day, because a paste may come long after the copy. */
    private static void deleteOld(Path folder) throws IOException {
        List<Path> files;
        try (Stream<Path> list = Files.list(folder)) {
            files = list.toList();
        }
        for (Path file : files) {
            if (Files.getLastModifiedTime(file).toInstant().isBefore(Instant.now().minus(1, ChronoUnit.DAYS))) Files.deleteIfExists(file);
        }
    }

    public static void cancel() {
        if (state != State.SHRINKING) return;
        cancelled = true;
        if (process != null) process.destroyForcibly();
    }
}
