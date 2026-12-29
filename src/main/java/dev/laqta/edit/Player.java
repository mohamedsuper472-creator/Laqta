package dev.laqta.edit;

import dev.laqta.audio.AudioRing;
import dev.laqta.core.FFmpeg;
import dev.laqta.core.Log;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.SourceDataLine;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** Plays the project inside the editor. All decoding happens in FFmpeg; this only passes finished pictures along. */
public final class Player implements AutoCloseable {
    /** How much a computer that cannot keep up is spared, from 0. It stays that way until the program ends. */
    private static volatile int spared;

    /** The most detail worth playing on this computer, as the short side of the picture. */
    public static int detail() { return spared == 0 ? 1080 : spared == 1 ? 720 : 480; }

    /** The pictures a second to play, for a video made with {@code wanted}. */
    public static int rate(double wanted) { return wanted > 45 && spared < 2 ? 60 : 30; }

    private record Picture(int[] pixels, long index) {}

    private static final class Playback {
        final Project project;
        final double from;
        final ArrayBlockingQueue<Picture> pictures;
        /** Finished pictures whose memory can be used again. */
        final ArrayBlockingQueue<int[]> spare = new ArrayBlockingQueue<>(12);
        final CountDownLatch prepared = new CountDownLatch(2);
        volatile boolean stopped, videoDone;
        volatile Process video, audio;
        long clock, shown;

        Playback(Project project, double from, int waiting) {
            pictures = new ArrayBlockingQueue<>(waiting);
            this.project = project;
            this.from = from;
        }

        void stop() {
            stopped = true;
            if (video != null) video.destroyForcibly();
            if (audio != null) audio.destroyForcibly();
        }
    }

    private record StillRequest(Project project, double time) {}

    public final int width, height, fps;
    private Playback playback;
    private double position;
    private final AtomicReference<StillRequest> stillRequest = new AtomicReference<>();
    private final AtomicReference<int[]> stillResult = new AtomicReference<>();
    private final Runnable onStill;
    private volatile boolean closed;

    /** {@code onStill} is told from another thread when a new still picture is ready. */
    public Player(int width, int height, int fps, Runnable onStill) {
        this.fps = fps;
        this.width = width;
        this.height = height;
        this.onStill = onStill;
        daemon(this::stillLoop, "laqta-still");
    }

    public boolean isPlaying() { return playback != null; }
    /** False while the first picture and sound are still being prepared. */
    public boolean isMoving() { return playback != null && playback.clock != 0; }
    public double position() { return position; }

    public void play(Project project, double from) {
        pause();
        stillRequest.set(null);
        if (project.clips.isEmpty()) return;
        Playback next = new Playback(project.from(from), from, width * height > 1_000_000 ? 6 : 10);
        position = from;
        playback = next;
        daemon(() -> videoLoop(next), "laqta-preview");
        daemon(() -> audioLoop(next), "laqta-preview-sound");
    }

    public void pause() {
        if (playback == null) return;
        playback.stop();
        playback = null;
    }

    /** Shows the picture at {@code time}. While dragging, only the newest request is worked on. */
    public void showStill(Project project, double time) {
        pause();
        position = time;
        if (project.clips.isEmpty()) return;
        Project rest = project.from(time);
        rest.clips.subList(1, rest.clips.size()).clear();
        rest.layers.removeIf(layer -> layer.start > 0.02);
        stillRequest.set(new StillRequest(rest, time));
        synchronized (stillRequest) {
            stillRequest.notifyAll();
        }
    }

    /** Copies the newest picture into {@code target} and returns true, or returns false if nothing changed. */
    public boolean update(int[] target) {
        int[] still = stillResult.getAndSet(null);
        Playback now = playback;
        if (now == null) {
            if (still != null) System.arraycopy(still, 0, target, 0, target.length);
            return still != null;
        }
        if (now.prepared.getCount() > 0) return false;
        if (now.clock == 0) now.clock = System.nanoTime();
        double elapsed = (System.nanoTime() - now.clock) / 1e9;
        position = now.from + elapsed;
        int[] latest = null;
        for (Picture next; (next = now.pictures.peek()) != null && next.index <= elapsed * fps; ) {
            if (latest != null) now.spare.offer(latest);
            latest = next.pixels;
            now.shown = next.index;
            now.pictures.poll();
        }
        if (latest != null) {
            System.arraycopy(latest, 0, target, 0, target.length);
            now.spare.offer(latest);
        }
        // Pictures come one after another, so once they are this late they only get later.
        if (!now.videoDone && elapsed - (double) now.shown / fps > 0.3 && spared < 3) {
            spared++;
            Log.info("Playing {}x{} at {} pictures a second is too much here", width, height, fps);
        }
        if (now.videoDone && now.pictures.isEmpty() && elapsed >= now.project.duration()) {
            position = now.from + now.project.duration();
            pause();
        }
        return latest != null;
    }

    /** Milliseconds until there is something new to show. */
    public long next() {
        Playback now = playback;
        if (now == null || now.clock == 0) return 15;
        double left = (now.shown + 1.0) / fps - (System.nanoTime() - now.clock) / 1e9;
        return now.pictures.isEmpty() ? Math.max(4, Math.round(left * 1000)) : Math.max(1, (long) Math.ceil(left * 1000));
    }

    private boolean read(InputStream in, byte[] raw, int[] pixels) throws IOException {
        if (in.readNBytes(raw, 0, raw.length) < raw.length) return false;
        ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer().get(pixels);
        return true;
    }

    private void videoLoop(Playback run) {
        List<Path> temporary = new ArrayList<>();
        FFmpeg.punctual(true);
        try {
            run.video = FFmpeg.start(Render.previewVideo(run.project, width, height, fps, false, temporary), ProcessBuilder.Redirect.DISCARD);
            FFmpeg.hurry(run.video);
            if (run.stopped) run.video.destroyForcibly();
            byte[] raw = new byte[width * height * 4];
            try (InputStream in = run.video.getInputStream()) {
                for (long index = 0; !run.stopped; index++) {
                    int[] pixels = run.spare.poll();
                    if (pixels == null) pixels = new int[width * height];
                    if (!read(in, raw, pixels)) break;
                    Picture picture = new Picture(pixels, index);
                    while (!run.stopped && !run.pictures.offer(picture, 100, TimeUnit.MILLISECONDS)) Thread.onSpinWait();
                    if (index == 0) run.prepared.countDown();
                }
            }
        } catch (IOException | InterruptedException e) {
            if (!run.stopped) Log.warn("Preview stopped", e);
        } finally {
            FFmpeg.punctual(false);
            run.videoDone = true;
            run.prepared.countDown();
            delete(temporary);
        }
    }

    private static void delete(List<Path> files) {
        for (Path file : files) {
            try {
                Files.deleteIfExists(file);
            } catch (IOException e) {
                // Still in use; it is cleared on a later start.
            }
        }
    }

    private static void audioLoop(Playback run) {
        AudioFormat format = new AudioFormat(AudioRing.RATE, 16, 2, true, false);
        try (SourceDataLine line = AudioSystem.getSourceDataLine(format)) {
            line.open(format, AudioRing.RATE / 8 * 4);
            run.audio = FFmpeg.start(Render.previewAudio(run.project), ProcessBuilder.Redirect.DISCARD);
            FFmpeg.hurry(run.audio);
            if (run.stopped) run.audio.destroyForcibly();
            try (InputStream in = run.audio.getInputStream()) {
                byte[] buffer = new byte[AudioRing.RATE / 50 * 4];
                int read = in.readNBytes(buffer, 0, buffer.length);
                run.prepared.countDown();
                if (!run.prepared.await(20, TimeUnit.SECONDS)) return;
                line.start();
                for (; read > 0 && !run.stopped; read = in.readNBytes(buffer, 0, buffer.length)) line.write(buffer, 0, read & ~3);
                if (run.stopped) line.flush(); else line.drain();
            }
        } catch (Exception e) {
            // A computer without a sound output can still preview the picture.
            if (!run.stopped) Log.warn("Preview has no sound", e);
        } finally {
            if (run.audio != null) run.audio.destroyForcibly();
            run.prepared.countDown();
        }
    }

    private void stillLoop() {
        while (!closed) {
            StillRequest request = stillRequest.getAndSet(null);
            if (request == null) {
                synchronized (stillRequest) {
                    try {
                        if (stillRequest.get() == null && !closed) stillRequest.wait(2000);
                    } catch (InterruptedException e) {
                        return;
                    }
                }
                continue;
            }
            List<Path> temporary = new ArrayList<>();
            try {
                Process process = FFmpeg.start(Render.previewVideo(request.project, width, height, fps, true, temporary), ProcessBuilder.Redirect.DISCARD);
                process.getOutputStream().close();
                int[] pixels = new int[width * height];
                boolean done = read(process.getInputStream(), new byte[pixels.length * 4], pixels);
                process.destroyForcibly();
                if (done && !closed) {
                    stillResult.set(pixels);
                    onStill.run();
                }
            } catch (IOException e) {
                Log.warn("Could not show the picture", e);
            } finally {
                delete(temporary);
            }
        }
    }

    // ---- single sounds, so they can be heard before they are added ----

    private static volatile Object soundPlaying;

    public static void stopSound() { soundPlaying = null; }

    /** Plays a file, optionally through filters. */
    public static void playSound(Path file, String filters, double seconds) {
        Object token = new Object();
        soundPlaying = token;
        daemon(() -> {
            AudioFormat format = new AudioFormat(AudioRing.RATE, 16, 2, true, false);
            Process process = null;
            try (SourceDataLine line = AudioSystem.getSourceDataLine(format)) {
                List<String> args = new ArrayList<>(List.of("-nostdin", "-loglevel", "error", "-i", file.toString(), "-vn", "-t", String.valueOf(seconds)));
                if (filters != null) args.addAll(List.of("-af", filters));
                args.addAll(List.of("-f", "s16le", "-ar", "48000", "-ac", "2", "pipe:1"));
                process = FFmpeg.start(args, ProcessBuilder.Redirect.DISCARD);
                line.open(format, AudioRing.RATE / 8 * 4);
                line.start();
                byte[] buffer = new byte[AudioRing.RATE / 50 * 4];
                try (InputStream in = process.getInputStream()) {
                    for (int read; soundPlaying == token && (read = in.readNBytes(buffer, 0, buffer.length)) > 0; ) line.write(buffer, 0, read & ~3);
                }
                if (soundPlaying == token) line.drain(); else line.flush();
            } catch (Exception e) {
                Log.warn("Could not play the sound", e);
            } finally {
                if (process != null) process.destroyForcibly();
            }
        }, "laqta-sound");
    }

    private static void daemon(Runnable task, String name) {
        Thread thread = new Thread(task, name);
        thread.setDaemon(true);
        thread.start();
    }

    @Override
    public void close() {
        closed = true;
        pause();
        synchronized (stillRequest) {
            stillRequest.notifyAll();
        }
    }
}
