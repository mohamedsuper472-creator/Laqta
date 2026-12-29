package dev.laqta.edit;

import dev.laqta.core.App;
import dev.laqta.capture.Recorder;
import dev.laqta.core.Log;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/** The one export that may be running. It keeps going after its screen is closed. */
public final class Exporter {
    public enum State { IDLE, RUNNING, DONE, FAILED }

    private static volatile State state = State.IDLE;
    private static volatile double progress;
    private static volatile Path result;
    private static volatile Process process;
    private static volatile boolean cancelled;

    private Exporter() {}

    public static State state() { return state; }
    public static double progress() { return progress; }
    public static Path result() { return result; }
    public static void reset() { if (state != State.RUNNING) state = State.IDLE; }

    public static void start(Project project, int shortSide, int fps, int quality, String encoder, Path folder, boolean quiet) {
        if (state == State.RUNNING) return;
        state = State.RUNNING;
        progress = 0;
        cancelled = false;
        Path output = Recorder.unique(folder, "Laqta_" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss")), ".mp4");
        Thread thread = new Thread(() -> run(project, output, shortSide, fps, quality, encoder, quiet), "laqta-export");
        thread.setDaemon(true);
        thread.setPriority(Thread.MIN_PRIORITY);
        thread.start();
    }

    private static void run(Project project, Path output, int shortSide, int fps, int quality, String encoder, boolean quiet) {
        try {
            Files.createDirectories(output.getParent());
            try {
                Render.export(project, output, shortSide, fps, quality, encoder, value -> progress = value, Exporter::started);
            } catch (IOException e) {
                if (cancelled || encoder.equals("libx264")) throw e;
                Log.warn("Export with {} failed, trying the safe encoder: {}", encoder, e.getMessage());
                Render.export(project, output, shortSide, fps, quality, "libx264", value -> progress = value, Exporter::started);
            }
            result = output;
            state = State.DONE;
            if (!quiet) App.notify("laqta.toast.downloaded", output.getFileName().toString());
        } catch (Exception e) {
            if (cancelled) {
                state = State.IDLE;
                return;
            }
            Log.warn("Export failed", e);
            state = State.FAILED;
            App.notify("laqta.toast.export_failed", null);
        }
    }

    private static void started(Process running) {
        process = running;
        if (cancelled) running.destroyForcibly();
    }

    public static void cancel() {
        cancelled = true;
        if (process != null) process.destroyForcibly();
    }
}
