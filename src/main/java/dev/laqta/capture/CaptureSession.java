package dev.laqta.capture;

import dev.laqta.audio.AudioMixer;
import dev.laqta.core.Config;
import dev.laqta.core.Encoders;
import dev.laqta.core.FFmpeg;
import dev.laqta.core.Log;
import dev.laqta.edit.Voice;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/**
 * One running encoder. Pictures go in as they are captured; two-second MPEG-TS pieces come out on
 * disk. Full recordings and instant clips are both cut from those pieces, so running them together
 * costs the same as running one.
 */
public class CaptureSession {
    public static final String RECORDING_MARKER = "recording";
    /** Present when the pieces hold game sound and voice as extra tracks. */
    public static final String SPLIT_MARKER = "split";
    private static final int PIECE_SECONDS = 2;
    private static final long REPEAT_AFTER_NANOS = 500_000_000L;

    /** A captured picture. {@code release} hands the memory back to the graphics code. */
    public record Frame(ByteBuffer pixels, long nanos, int cursorX, int cursorY, Runnable release) {}

    public record Segment(Path file, double start, double end) {}

    /** Size of the captured pictures. The encoder enlarges them when a bigger video was asked for. */
    public final int width, height, fps;
    protected final int videoWidth, videoHeight;
    protected final Config config;
    private final Path directory;
    private final ArrayBlockingQueue<Frame> frames = new ArrayBlockingQueue<>(8);
    private final Thread worker;
    private volatile boolean stopping, finished;
    protected volatile long startNanos;
    private volatile long stopNanos;
    private volatile Exception failure;
    /** How often the encoder had to be started again. Every start writes its own list and its own pieces. */
    protected int part;

    public CaptureSession(Config config, Path directory, int width, int height, int videoWidth, int videoHeight) throws IOException {
        this.config = config;
        this.directory = directory;
        this.width = width;
        this.height = height;
        this.videoWidth = videoWidth;
        this.videoHeight = videoHeight;
        this.fps = config.fps;
        Files.createDirectories(directory);
        Files.writeString(directory.resolve("owner"), String.valueOf(ProcessHandle.current().pid()));
        worker = new Thread(this::run, "laqta-recorder");
        worker.setDaemon(true);
        // Only passes data on; the encoder is a program of its own.
        worker.setPriority(Thread.NORM_PRIORITY + 1);
        if (getClass() == CaptureSession.class) begin();
    }

    /** Starts working. A subclass calls this once its own fields are set. */
    protected final void begin() { worker.start(); }

    /** Never blocks. Returns false if the encoder is behind and this picture should be dropped. */
    public boolean submit(Frame frame) {
        if (stopping || finished) return false;
        if (startNanos == 0) startNanos = frame.nanos;
        return frames.offer(frame);
    }

    /** Seconds since the first captured picture. */
    public double elapsed() { return startNanos == 0 ? 0 : (System.nanoTime() - startNanos) / 1e9; }

    public void stop() {
        if (stopping) return;
        stopNanos = System.nanoTime();
        stopping = true;
    }

    /** Sound arrives a little after its picture; true until the last of it is there. */
    protected final boolean soundMissing(AudioMixer mixer) {
        return mixer.tracks() > 0 && System.nanoTime() - stopNanos < (AudioMixer.LATENCY_MILLIS + 40) * 1_000_000L;
    }

    public boolean isStopping() { return stopping; }
    public boolean isFinished() { return finished; }
    public Exception failure() { return failure; }
    public Path directory() { return directory; }

    private void run() {
        Process process = null;
        try (AudioMixer mixer = new AudioMixer(config)) {
            if (mixer.tracks() == 2) Files.writeString(directory.resolve(SPLIT_MARKER), "");
            while (true) {
                long since = System.nanoTime();
                IOException problem = null;
                try {
                    process = FFmpeg.start(arguments(mixer), ProcessBuilder.Redirect.to(directory.resolve("encoder.log").toFile()), readsScreen());
                    feed(process, mixer);
                    if (!process.waitFor(60, TimeUnit.SECONDS)) throw new IOException("The encoder did not finish");
                    if (process.exitValue() != 0) throw new IOException("The encoder stopped with code " + process.exitValue());
                } catch (IOException e) {
                    problem = e;
                }
                if (process != null) process.destroyForcibly();
                boolean again = !stopping && resume(mixer, (System.nanoTime() - since) / 1e9);
                if (!again && problem != null) throw problem;
                if (!again) return;
                keepUnfinished();
                part++;
                if (System.nanoTime() - since > 2_000_000_000L) Log.info("The screen went away for a moment; recording goes on. {}", lastLine());
            }
        } catch (Exception e) {
            failure = e;
            String log = "";
            try {
                log = Files.readString(directory.resolve("encoder.log"));
            } catch (IOException ignored) {
                // The log is only extra detail.
            }
            Log.warn("Recording stopped: " + e.getMessage() + "\n" + log, e);
        } finally {
            if (process != null) process.destroyForcibly();
            finished = true;
            for (Frame frame; (frame = frames.poll()) != null; ) frame.release.run();
        }
    }

    /** An encoder that was cut off did not list its last piece, but nearly all of it is on disk. */
    private void keepUnfinished() throws IOException {
        List<Segment> done = segments();
        String prefix = part == 0 ? "seg0" : "seg" + part + "-";
        double now = (System.nanoTime() - startNanos) / 1e9, start = done.isEmpty() ? Math.max(0, now - PIECE_SECONDS) : done.getLast().end;
        try (Stream<Path> files = Files.list(directory)) {
            for (Path file : files.filter(path -> path.getFileName().toString().startsWith(prefix) && path.toString().endsWith(".ts")
                    && done.stream().noneMatch(segment -> segment.file.equals(path))).sorted().toList()) {
                // Less than this is only a start that failed.
                if (Files.size(file) > 50_000) Files.writeString(directory.resolve(list(part)), file.getFileName() + "," + start + "," + Math.max(start, now) + "\n",
                        StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            }
        }
    }

    /** Whether these pieces come from an encoder that had to be started again. */
    public static boolean mended(List<Path> pieces) { return pieces.stream().anyMatch(piece -> piece.getFileName().toString().indexOf('-') > 0); }

    /** What the encoder said last. */
    private String lastLine() {
        try {
            return Files.readString(directory.resolve("encoder.log")).strip().lines().reduce((first, second) -> second).orElse("");
        } catch (IOException e) {
            return "";
        }
    }

    /** The encoder ended without being asked to, after {@code seconds}. True to start it again and go on with the same recording. */
    protected boolean resume(AudioMixer mixer, double seconds) throws InterruptedException { return false; }

    /** Whether anything was recorded at all. */
    public final boolean worked() { return !segments().isEmpty(); }

    /** Whether FFmpeg reads the screen by itself. */
    protected boolean readsScreen() { return false; }

    /** The part of the wanted pictures that was really recorded, 0 to 1, once finished. */
    public double kept() { return 1; }

    /** Hands everything to the encoder until {@link #stop} is called. */
    protected void feed(Process process, AudioMixer mixer) throws IOException, InterruptedException {
        try (OutputStream out = process.getOutputStream()) {
            pump(new MkvWriter(out, width, height, mixer.tracks()), mixer);
        }
    }

    private void pump(MkvWriter mkv, AudioMixer mixer) throws IOException, InterruptedException {
        byte[] picture = new byte[width * height * 4];
        long lastMillis = -1, lastNanos = 0;
        while (true) {
            Frame frame = frames.poll(8, TimeUnit.MILLISECONDS);
            long now = System.nanoTime();
            if (frame != null) {
                if (lastMillis < 0) mixer.begin(startNanos);
                frame.pixels.get(0, picture);
                now = frame.nanos;
                int x = frame.cursorX, y = frame.cursorY;
                frame.release.run();
                if (x >= 0) Cursor.draw(picture, width, height, x, y);
            } else if (stopping && (lastMillis < 0 || !soundMissing(mixer))) {
                return;
            } else if (stopping || lastMillis < 0 || now - lastNanos < REPEAT_AFTER_NANOS) {
                now = 0;
            }
            // While the game shows nothing new (loading, minimized) the last picture is repeated.
            if (now != 0) {
                lastNanos = now;
                lastMillis = Math.max(lastMillis + 1, (now - startNanos) / 1_000_000);
                mkv.video(lastMillis, picture, picture.length);
            }
            if (lastMillis >= 0 && mixer.tracks() > 0) {
                long elapsed = System.nanoTime() - startNanos;
                while (mixer.next(elapsed)) {
                    for (int i = 0; i < mixer.tracks(); i++) mkv.audio(i, mixer.lastChunkMillis(), mixer.pcm(i), mixer.pcm(i).length);
                }
            }
        }
    }

    protected List<String> arguments(AudioMixer mixer) throws IOException {
        String encoder = config.activeEncoder();
        List<String> args = new ArrayList<>(List.of("-loglevel", "warning", "-y",
                "-f", "matroska", "-probesize", "32", "-analyzeduration", "0", "-i", "pipe:0",
                "-filter_complex", filters(mixer, encoder), "-map", "[v]"));
        finish(args, mixer, encoder);
        return args;
    }

    /**
     * How many pictures early the video is labelled on its way through FFmpeg; put right again when it is written.
     * FFmpeg stops reading the screen while its sound, which always needs a moment longer, is over a tenth of a second behind.
     */
    protected int lead() { return 0; }

    /** Everything after the picture filters: sound tracks, the encoder and the pieces on disk. */
    protected final void finish(List<String> args, AudioMixer mixer, String encoder) {
        for (int i = 0; i < (mixer.tracks() == 2 ? 3 : mixer.tracks()); i++) args.addAll(List.of("-map", "[a" + i + "]"));
        // Only for the picture: sound needs its own, much finer clock.
        // A video chip repeats a picture for nothing, and an even rhythm keeps sound and picture together in every player.
        // The CPU never repeats: a slow computer then gets fewer frames per second instead of falling further and further behind.
        args.addAll(List.of("-fps_mode", readsScreen() && part == 0 && !encoder.equals("libx264") ? "cfr" : "vfr", "-enc_time_base:v", "1/" + fps, "-force_key_frames",
                part == 0 ? "expr:gte(t,n_forced*" + PIECE_SECONDS + ")" : "expr:if(isnan(prev_forced_t),1,gte(t,prev_forced_t+" + PIECE_SECONDS + "))"));
        args.addAll(Encoders.realtime(encoder, videoWidth, videoHeight, fps, config.quality, config.bitrate));
        if (lead() > 0) args.addAll(List.of("-bsf:v", "setts=ts=round(TS+" + lead() + "/(" + fps + "*TB))"));
        if (mixer.tracks() > 0) args.addAll(List.of("-c:a", "aac", "-b:a", config.audioBitrate + "k"));
        args.addAll(List.of("-f", "segment", "-segment_time", String.valueOf(PIECE_SECONDS), "-segment_format", "mpegts",
                "-segment_list_type", "csv", "-segment_list", directory.resolve(list(part)).toString(),
                directory.resolve(part == 0 ? "seg%06d.ts" : "seg" + part + "-%06d.ts").toString()));
    }

    private String filters(AudioMixer mixer, String encoder) {
        boolean enlarge = videoWidth != width || videoHeight != height;
        StringBuilder chain = new StringBuilder("[0:v]scale=" + videoWidth + ":" + videoHeight + ":out_color_matrix=bt709:out_range=tv:flags="
                + (enlarge ? "bicubic" : "fast_bilinear") + ",setsar=1,format=" + Encoders.pixelFormat(encoder) + ",settb=1/" + fps + "[v]");
        return chain + sound(mixer, 0);
    }

    /** Filters for the sound tracks of input number {@code input}. */
    protected final String sound(AudioMixer mixer, int input) {
        StringBuilder chain = new StringBuilder();
        boolean split = mixer.tracks() == 2;
        for (int i = 0; i < mixer.tracks(); i++) {
            chain.append(";[").append(input).append(":a:").append(i).append("]aresample=async=1");
            if (mixer.isVoice(i) && config.micClean) chain.append(",aformat=channel_layouts=mono," + Voice.CLEAN + ",aformat=channel_layouts=stereo");
            // With both sounds present the file gets a normal mix first, then each one alone for the editor.
            chain.append(split ? ",asplit[m" + i + "][a" + (i + 1) + "]" : "[a" + i + "]");
        }
        if (split) chain.append(";[m0][m1]amix=inputs=2:normalize=0,alimiter=limit=0.97:level=0[a0]");
        return chain.toString();
    }

    /** Whether everything up to {@code end} is on disk. Sound runs ahead of the picture, so a piece's own end time cannot tell. */
    public boolean hasPicturesUntil(double end) {
        if (stopping) return finished;
        List<Segment> segments = segments();
        return finished || !segments.isEmpty() && segments.getLast().start + PIECE_SECONDS >= end;
    }

    private static String list(int part) { return part == 0 ? "segments.csv" : "segments" + part + ".csv"; }

    /** Finished pieces, oldest first. */
    public List<Segment> segments() { return readSegments(directory); }

    public static List<Segment> readSegments(Path directory) {
        List<Segment> segments = new ArrayList<>();
        double end = 0;
        try {
            // A start that wrote nothing leaves no list, but a later one may.
            for (int part = 0, missing = 0; missing < 60; part++) {
                Path list = directory.resolve(list(part));
                if (!Files.exists(list)) {
                    missing++;
                    continue;
                }
                missing = 0;
                for (String line : Files.readAllLines(list)) {
                    String[] parts = line.split(",");
                    if (parts.length != 3) continue;
                    Path file = directory.resolve(parts[0]);
                    double start = Double.parseDouble(parts[1]);
                    // FFmpeg writes 0 for the first piece of every start.
                    if (part > 0 && start == 0) start = end;
                    end = Double.parseDouble(parts[2]);
                    if (Files.exists(file)) segments.add(new Segment(file, start, end));
                }
            }
        } catch (IOException | NumberFormatException e) {
            Log.warn("Could not read the piece list", e);
        }
        return segments;
    }

    /** Deletes pieces that ended before {@code time}. */
    public void deleteBefore(double time) {
        for (Segment segment : segments()) {
            if (segment.end >= time) break;
            try {
                Files.deleteIfExists(segment.file);
            } catch (IOException ignored) {
                // Tried again next time.
            }
        }
    }

    public static void deleteDirectory(Path directory) {
        try (Stream<Path> files = Files.list(directory)) {
            for (Path file : files.toList()) Files.deleteIfExists(file);
            Files.deleteIfExists(directory);
        } catch (IOException e) {
            Log.warn("Could not clean up {}", directory);
        }
    }
}
