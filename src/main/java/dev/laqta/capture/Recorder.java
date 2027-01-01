package dev.laqta.capture;

import dev.laqta.core.App;
import dev.laqta.core.Config;
import dev.laqta.core.FFmpeg;
import dev.laqta.core.Lang;
import dev.laqta.core.Log;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

/** Starts and stops recordings and saves them. Where the pictures come from is up to the game or the computer app. */
public abstract class Recorder {
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss");
    private static final long MIN_FREE_BYTES = 700L * 1024 * 1024;

    /** One running capture. Several recordings and clips can be cut out of it. */
    public static class Active {
        public final CaptureSession session;
        /** Start times of saves still in progress; pieces from there on must stay. */
        final List<Double> needed = new CopyOnWriteArrayList<>();
        boolean closed;

        public Active(CaptureSession session) { this.session = session; }

        /** Gives back what the source used. False if it is not ready for that yet. */
        protected boolean tryClose() { return true; }
    }

    protected final Config config;
    private final Path cache;
    private final ExecutorService saver = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "laqta-saver");
        thread.setDaemon(true);
        thread.setPriority(Thread.MIN_PRIORITY);
        return thread;
    });
    private final List<Active> ending = new ArrayList<>();
    protected Active active;
    private boolean recording, wasPlaying;
    private double recordingStart;
    private int ticks;
    private volatile boolean ready;
    private volatile String setupError;
    private final AtomicInteger libraryRevision = new AtomicInteger();
    private final AtomicInteger saving = new AtomicInteger();

    /** Opens a capture that writes into {@code directory}. */
    protected abstract Active open(Path directory) throws IOException;
    /** Whether something worth keeping clips of is going on. */
    protected abstract boolean isPlaying();
    /** Extra work on the first launch, in the background. */
    protected void tune() throws IOException {}
    /** Tries another way of capturing after the encoder died. False when there is none left. */
    protected boolean fallBack() { return false; }

    protected Recorder(Config config, Path dataDir) {
        this.config = config;
        this.cache = dataDir.resolve("cache");
        saver.execute(this::prepare);
    }

    /** Runs in the background once per launch. */
    private void prepare() {
        try {
            FFmpeg.ensure();
            // "The CPU" may only have been the answer because something went wrong once, so it is asked again.
            if (config.detectedEncoder.isEmpty() || config.detectedEncoder.equals("libx264")) config.detectedEncoder = FFmpeg.detectEncoder();
            if (!config.tuned) {
                config.tuned = true;
                // A video chip records Full HD without effort; a CPU alone should start lighter.
                if (config.height == 720 && !config.activeEncoder().equals("libx264")) config.height = 1080;
            }
            tune();
            config.save();
            FFmpeg.cleanTemp();
            Log.info("Ready, encoder: {}", config.activeEncoder());
            recoverCrashed();
            ready = true;
        } catch (IOException e) {
            Log.warn("Laqta could not start", e);
            setupError = e.getMessage();
        }
    }

    public boolean isRecording() { return recording; }
    /** Nothing is captured, wanted or being finished. */
    public boolean isIdle() { return ready && active == null && ending.isEmpty() && !recording && !config.clipMode; }
    public boolean isSaving() { return saving.get() > 0; }
    public int libraryRevision() { return libraryRevision.get(); }
    public double recordingSeconds() { return recording && active != null ? Math.max(0, active.session.elapsed() - recordingStart) : 0; }

    public void toggleRecording() {
        if (recording) stopRecording(); else startRecording();
    }

    private void startRecording() {
        if (!checkReady()) return;
        try {
            if (active == null) openSession();
            recordingStart = active.session.elapsed();
            Files.writeString(active.session.directory().resolve(CaptureSession.RECORDING_MARKER), String.valueOf(recordingStart));
            recording = true;
        } catch (IOException e) {
            fail(e);
        }
    }

    private void stopRecording() {
        recording = false;
        Active from = active;
        boolean keepRunning = wantsClips();
        if (!keepRunning) closeSession();
        double end = from.session.elapsed();
        if (end > recordingStart) save(from, recordingStart, end, "Recording", true);
    }

    /** Saves the last seconds of play, also while a full recording is running. */
    public void saveClip() {
        if (!checkReady()) return;
        if (active == null && !config.clipMode) {
            config.clipMode = true;
            config.save();
            App.notify("laqta.toast.clip_mode_on", Lang.tr("laqta.toast.clip_mode_hint", config.clipSeconds));
            return;
        }
        if (active == null || active.session.elapsed() < 1) {
            App.notify("laqta.toast.clip_wait", null);
            return;
        }
        double end = active.session.elapsed();
        save(active, Math.max(0, end - config.clipSeconds), end, "Clip", false);
    }

    private boolean checkReady() {
        if (setupError != null) {
            App.notify("laqta.toast.error", setupError);
            setupError = null;
            saver.execute(this::prepare); // perhaps only the internet was down; the next press may work
        }
        else if (!ready) App.notify("laqta.toast.preparing", null);
        else if (lowDisk()) App.notify("laqta.toast.disk_full", null);
        else return true;
        return false;
    }

    private boolean wantsClips() { return config.clipMode && isPlaying(); }

    private void openSession() throws IOException { active = open(cache.resolve("session-" + System.currentTimeMillis())); }

    private void closeSession() {
        active.session.stop();
        ending.add(active);
        active = null;
    }

    /** Applies changed settings. A running recording keeps the settings it started with. */
    public void settingsChanged() {
        if (active != null && !recording) closeSession();
    }

    public void tick() {
        ticks++;
        for (Iterator<Active> iterator = ending.iterator(); iterator.hasNext(); ) {
            Active old = iterator.next();
            if (!old.closed && old.session.isFinished()) old.closed = old.tryClose();
            if (old.closed && old.needed.isEmpty()) {
                iterator.remove();
                saver.execute(() -> CaptureSession.deleteDirectory(old.session.directory()));
            }
        }
        if (active != null && active.session.isFinished()) onSessionDied();
        if (!ready) return;
        boolean playing = isPlaying();
        if (playing != wasPlaying) {
            wasPlaying = playing;
            if (config.autoRecord && playing != recording) toggleRecording();
        }
        if (recording && config.maxMinutes > 0 && recordingSeconds() >= config.maxMinutes * 60) stopRecording();
        if (active == null && wantsClips() && ending.isEmpty() && !lowDiskCached()) {
            try {
                openSession();
            } catch (IOException e) {
                config.clipMode = false;
                fail(e);
            }
        } else if (active != null && !recording && !wantsClips()) {
            closeSession();
        }
        if (active != null && ticks % 100 == 0) {
            if (lowDisk()) {
                App.notify("laqta.toast.disk_full", null);
                if (recording) stopRecording();
                config.clipMode = false;
                return;
            }
            double keep = active.session.elapsed() - config.clipSeconds - 6;
            if (recording) keep = Math.min(keep, recordingStart);
            for (double time : active.needed) keep = Math.min(keep, time);
            CaptureSession session = active.session;
            double before = keep;
            if (before > 0) Thread.ofVirtual().start(() -> session.deleteBefore(before));
        }
    }

    private boolean lowDiskCached() { return ticks % 100 == 0 && lowDisk(); }

    private boolean lowDisk() {
        try {
            Files.createDirectories(cache);
            return Files.getFileStore(cache).getUsableSpace() < MIN_FREE_BYTES;
        } catch (IOException e) {
            return false;
        }
    }

    /** The encoder stopped by itself. Keeps what was recorded and switches to the safe encoder. */
    private int accidents;

    private void onSessionDied() {
        Active dead = active;
        boolean wasRecording = recording;
        recording = false;
        closeSession();
        // Something that worked until now is not given up for one accident; the heavier ways cost the game a lot.
        if (dead.session.worked() && ++accidents < 3) {
            Log.info("Keeping the same way of capturing");
        } else if (fallBack()) {
            Log.info("Trying another way of capturing");
        } else if (config.height > 1080) {
            config.height = 1080; // older video chips cannot do 2K or 4K
        } else if (config.encoder.equals("auto") && !config.detectedEncoder.equals("libx264")) {
            config.detectedEncoder = "libx264";
        } else {
            config.clipMode = false;
        }
        config.save();
        App.notify("laqta.toast.stopped", null);
        if (wasRecording) save(dead, recordingStart, Double.MAX_VALUE, "Recording", true);
    }

    private void save(Active from, double start, double end, String kind, boolean clearMarker) {
        Double pin = start;
        from.needed.add(pin);
        saving.incrementAndGet();
        String name = kind + "_" + LocalDateTime.now().format(STAMP);
        saver.execute(() -> {
            try {
                waitForPieces(from.session, end);
                List<Path> files = new ArrayList<>();
                for (CaptureSession.Segment segment : from.session.segments()) {
                    if (segment.end() > start && segment.start() < end) files.add(segment.file());
                }
                Path saved = writeVideo(files, name, from.session.directory());
                if (clearMarker) Files.deleteIfExists(from.session.directory().resolve(CaptureSession.RECORDING_MARKER));
                boolean choppy = from.session.isFinished() && from.session.kept() < 0.9;
                App.notify(choppy ? "laqta.toast.saved_choppy" : "laqta.toast.saved", choppy ? Lang.tr("laqta.toast.saved_choppy.hint") : saved.getFileName().toString());
            } catch (IOException e) {
                fail(e);
            } finally {
                from.needed.remove(pin);
                saving.decrementAndGet();
                libraryRevision.incrementAndGet();
            }
        });
    }

    private static void waitForPieces(CaptureSession session, double end) throws IOException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(90);
        while (!session.hasPicturesUntil(end)) {
            if (System.nanoTime() > deadline) throw new IOException("The encoder is too slow; choose a lighter quality");
            try {
                Thread.sleep(200);
            } catch (InterruptedException e) {
                throw new IOException("Interrupted");
            }
        }
    }

    private Path writeVideo(List<Path> pieces, String name, Path work) throws IOException {
        if (pieces.isEmpty()) throw new IOException("Nothing was recorded");
        Path folder = config.videoFolder();
        Files.createDirectories(folder);
        Path output = unique(folder, name, ".mp4");
        Path partial = folder.resolve(output.getFileName() + ".part");
        try {
            FFmpeg.joinSegments(pieces, partial, work.resolve("join.log"), Files.exists(work.resolve(CaptureSession.SPLIT_MARKER)),
                    CaptureSession.mended(pieces) ? config.audioBitrate : 0);
            Files.move(partial, output);
        } finally {
            Files.deleteIfExists(partial);
        }
        return output;
    }

    public static Path unique(Path folder, String name, String extension) {
        Path path = folder.resolve(name + extension);
        for (int i = 2; Files.exists(path); i++) path = folder.resolve(name + "_" + i + extension);
        return path;
    }

    /** Turns recordings interrupted by a crash or power cut into normal videos. */
    private void recoverCrashed() throws IOException {
        if (!Files.isDirectory(cache)) return;
        List<Path> directories;
        try (Stream<Path> list = Files.list(cache)) {
            directories = list.filter(path -> path.getFileName().toString().startsWith("session-")).toList();
        }
        for (Path directory : directories) {
            if (isOwnedByRunningGame(directory)) continue;
            Path marker = directory.resolve(CaptureSession.RECORDING_MARKER);
            if (Files.exists(marker)) {
                try {
                    double start = Double.parseDouble(Files.readString(marker).trim());
                    List<Path> pieces = new ArrayList<>();
                    List<CaptureSession.Segment> known = CaptureSession.readSegments(directory);
                    for (CaptureSession.Segment segment : known) if (segment.end() > start) pieces.add(segment.file());
                    // The piece being written when the game died is not in the list yet.
                    try (Stream<Path> files = Files.list(directory)) {
                        files.filter(path -> path.toString().endsWith(".ts"))
                                .filter(path -> known.stream().noneMatch(segment -> segment.file().equals(path))).sorted().forEach(pieces::add);
                    }
                    writeVideo(pieces, "Recovered_" + LocalDateTime.now().format(STAMP), directory);
                    App.notify("laqta.toast.recovered", null);
                } catch (IOException | NumberFormatException e) {
                    Log.warn("Could not recover a recording", e);
                }
            }
            CaptureSession.deleteDirectory(directory);
        }
    }

    private static boolean isOwnedByRunningGame(Path directory) {
        try {
            long pid = Long.parseLong(Files.readString(directory.resolve("owner")).trim());
            if (pid == ProcessHandle.current().pid()) return false;
            return ProcessHandle.of(pid).flatMap(handle -> handle.info().command()).map(command -> command.contains("java")).orElse(false);
        } catch (IOException | NumberFormatException e) {
            return false;
        }
    }

    /** Finishes and saves everything before the game closes. */
    public synchronized void shutdown() {
        if (recording) stopRecording();
        if (active != null) closeSession();
        saver.shutdown();
        try {
            if (!saver.awaitTermination(30, TimeUnit.SECONDS)) Log.warn("Still saving; the video will be recovered next time");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static void fail(IOException e) {
        Log.warn("Recording problem", e);
        App.notify("laqta.toast.error", String.valueOf(e.getMessage()));
    }
}
