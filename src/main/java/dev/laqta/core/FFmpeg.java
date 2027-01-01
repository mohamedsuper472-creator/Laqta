package dev.laqta.core;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.URI;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.DoubleConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Locates and runs the FFmpeg program. All encoding happens in this separate low-priority process,
 * never inside the game. The Windows build ships inside the mod; other systems fetch the same build
 * from Maven Central the first time.
 */
public final class FFmpeg {
    public static final boolean WINDOWS = System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("win");
    public static final boolean MAC = System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("mac");
    private static final String VERSION = "8.0.1-1.5.13";
    /** Name of the voice cleaning network inside FFmpeg's folder, which is also the folder FFmpeg runs in. */
    public static final String VOICE_MODEL = "speech.rnnn";
    private static final String BUNDLE = "/laqta-ffmpeg/windows-x64/";

    private static final Set<Process> RUNNING = ConcurrentHashMap.newKeySet();
    private static Path home;
    private static volatile Path binary;

    static {
        Runtime.getRuntime().addShutdownHook(new Thread(() -> RUNNING.forEach(Process::destroyForcibly), "laqta-shutdown"));
    }

    private FFmpeg() {}

    public static void init(Path dataDir) {
        home = dataDir.resolve("ffmpeg-" + VERSION);
        // The installed computer app already has it unpacked beside itself.
        String ready = System.getProperty("laqta.ffmpeg");
        if (ready != null) {
            home = Path.of(ready).toAbsolutePath();
            binary = home.resolve(WINDOWS ? "ffmpeg.exe" : "ffmpeg");
        }
    }

    /** Makes sure FFmpeg is on disk. Slow the first time, so never call it on the render thread. */
    public static synchronized Path ensure() throws IOException {
        if (binary != null) return binary;
        Path exe = home.resolve(WINDOWS ? "ffmpeg.exe" : "ffmpeg");
        Path done = home.resolve(".complete");
        if (!Files.exists(done)) {
            Files.createDirectories(home);
            if (WINDOWS) extractBundle(); else download();
            if (!WINDOWS && !exe.toFile().setExecutable(true)) throw new IOException("Cannot make FFmpeg executable");
            Files.writeString(done, VERSION);
        }
        Path model = home.resolve(VOICE_MODEL);
        if (!Files.exists(model)) {
            try (InputStream in = FFmpeg.class.getResourceAsStream("/laqta-voice/speech.rnnn")) {
                Files.copy(in, model);
            }
        }
        binary = exe;
        return exe;
    }

    private static void extractBundle() throws IOException {
        String arch = System.getProperty("os.arch");
        if (!arch.equals("amd64") && !arch.equals("x86_64") && !arch.equals("aarch64")) {
            throw new IOException("Laqta needs 64-bit Windows");
        }
        String[] names;
        try (InputStream in = FFmpeg.class.getResourceAsStream(BUNDLE + "files.txt")) {
            if (in == null) throw new IOException("FFmpeg is missing from the mod file");
            names = new String(in.readAllBytes(), StandardCharsets.UTF_8).strip().split("\\R");
        }
        for (String name : names) {
            try (InputStream in = FFmpeg.class.getResourceAsStream(BUNDLE + name)) {
                if (in == null) throw new IOException("Missing " + name);
                Files.copy(in, home.resolve(name), StandardCopyOption.REPLACE_EXISTING);
            }
        }
    }

    private static void download() throws IOException {
        boolean arm = System.getProperty("os.arch").equals("aarch64");
        String platform, sha256;
        if (MAC && arm) {
            platform = "macosx-arm64-gpl";
            sha256 = "33c3facb233bd46b41fdf821660d4d246e234ff4c94f6c9b02bba93fc3aa696c";
        } else if (MAC) {
            platform = "macosx-x86_64-gpl";
            sha256 = "df2027827cdb1946cdf1c07a303a4405712272a262943c8fd98eb036d719abfb";
        } else if (!arm) {
            platform = "linux-x86_64-gpl";
            sha256 = "cf604f955fc62fc2e759beb29528e0cc6cbf9660c2e244fc79de3c40f8b078b0";
        } else {
            throw new IOException("Unsupported system");
        }
        URI uri = URI.create("https://repo1.maven.org/maven2/org/bytedeco/ffmpeg/" + VERSION + "/ffmpeg-" + VERSION + "-" + platform + ".jar");
        Path jar = home.resolve("download.jar");
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            URLConnection connection = uri.toURL().openConnection();
            connection.setConnectTimeout(15_000);
            connection.setReadTimeout(30_000);
            try (InputStream in = new DigestInputStream(connection.getInputStream(), digest)) {
                Files.copy(in, jar, StandardCopyOption.REPLACE_EXISTING);
            }
            if (!HexFormat.of().formatHex(digest.digest()).equals(sha256)) throw new IOException("FFmpeg download is corrupted");
            try (ZipInputStream zip = new ZipInputStream(Files.newInputStream(jar))) {
                for (ZipEntry entry; (entry = zip.getNextEntry()) != null; ) {
                    String name = entry.getName().substring(entry.getName().lastIndexOf('/') + 1);
                    boolean wanted = entry.getName().startsWith("org/bytedeco/ffmpeg/" + platform + "/")
                            && !name.isEmpty() && !name.startsWith("libjni") && !name.equals("ffprobe");
                    if (wanted) Files.copy(zip, home.resolve(name), StandardCopyOption.REPLACE_EXISTING);
                }
            }
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException(e);
        } finally {
            Files.deleteIfExists(jar);
        }
    }

    /** Starts FFmpeg with the given arguments at below-normal priority. */
    public static Process start(List<String> args, ProcessBuilder.Redirect stderr) throws IOException { return start(args, stderr, false); }

    /** Asks Windows to wake this program on time while something plays; its usual clock ticks only 64 times a second. */
    public static void punctual(boolean on) { if (WINDOWS) WindowsSystem.punctual(on); }

    /** Lets a program that shows pictures right now keep up with them. */
    public static void hurry(Process process) { if (WINDOWS) WindowsSystem.priority(process.pid(), 0); }

    /** {@code screen}: for reading the screen, which has to happen on time; uses the version made for that and does not step back. */
    public static Process start(List<String> args, ProcessBuilder.Redirect stderr, boolean screen) throws IOException {
        List<String> command = new ArrayList<>();
        // macOS drops the library path for programs started through "nice".
        if (!WINDOWS && !MAC && !screen) command.addAll(List.of("nice", "-n", "10"));
        Path program = ensure(), punctual = program.resolveSibling("laqta-screen.exe");
        command.add((screen && WINDOWS && Files.exists(punctual) ? punctual : program).toString());
        command.add("-hide_banner");
        command.addAll(args);
        // Windows limits how long a command may be, so long filter lists go through a file.
        Path script = null;
        int filters = command.indexOf("-filter_complex");
        if (filters >= 0 && command.get(filters + 1).length() > 3000) {
            script = tempFile(".txt");
            Files.writeString(script, command.get(filters + 1));
            command.set(filters, "-/filter_complex");
            command.set(filters + 1, script.toString());
        }
        Path unneeded = script;
        ProcessBuilder builder = new ProcessBuilder(command).redirectError(stderr).directory(home.toFile());
        if (!WINDOWS) {
            builder.environment().put(MAC ? "DYLD_LIBRARY_PATH" : "LD_LIBRARY_PATH", home.toString());
        }
        Process process = builder.start();
        RUNNING.add(process);
        process.onExit().thenRun(() -> {
            RUNNING.remove(process);
            if (unneeded != null) unneeded.toFile().delete();
        });
        // With the video chip doing the work, reading the screen costs next to nothing and may go first.
        if (WINDOWS) WindowsSystem.priority(process.pid(), !screen ? -1 : heavy(args) ? 0 : 1);
        return process;
    }

    /** Lets this program hand over its sound in time while a game keeps the CPU busy. */
    public static void soundOnTime() { if (WINDOWS) WindowsSystem.priority(ProcessHandle.current().pid(), 1); }

    /** Whether the CPU has to work on every picture. Only fetching small finished ones, as for h264_mf, is light. */
    private static boolean heavy(List<String> args) { return args.contains("libx264") || args.contains("gdigrab") || args.stream().anyMatch(arg -> arg.contains("hwdownload,format=bgra")); }

    /** Runs FFmpeg to the end and returns its log. Throws if it fails or takes too long. */
    public static String run(List<String> args, int timeoutSeconds) throws IOException { return run(args, timeoutSeconds, false); }

    public static String run(List<String> args, int timeoutSeconds, boolean screen) throws IOException {
        Result result = runRaw(args, timeoutSeconds, screen);
        if (result.exit != 0) throw new IOException("FFmpeg failed: " + tail(result.log));
        return result.log;
    }

    private record Result(int exit, String log) {}

    private static Result runRaw(List<String> args, int timeoutSeconds, boolean screen) throws IOException {
        Process process = start(args, ProcessBuilder.Redirect.PIPE, screen);
        process.getOutputStream().close();
        Thread watchdog = Thread.ofVirtual().start(() -> {
            try {
                if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) process.destroyForcibly();
            } catch (InterruptedException ignored) {
            }
        });
        // Read piece by piece: the shortcut readAllBytes() asks for a file position, which a Windows pipe may refuse.
        ByteArrayOutputStream collected = new ByteArrayOutputStream();
        byte[] piece = new byte[4096];
        try (InputStream in = process.getErrorStream()) {
            for (int read; (read = in.read(piece)) > 0; ) collected.write(piece, 0, read);
        }
        String log = collected.toString(StandardCharsets.UTF_8);
        try {
            return new Result(process.waitFor(), log);
        } catch (InterruptedException e) {
            process.destroyForcibly();
            throw new IOException("Interrupted");
        } finally {
            watchdog.interrupt();
        }
    }

    /** Runs a long job, reporting the output time in seconds as it advances. */
    public static void runWithProgress(List<String> args, DoubleConsumer onTime, java.util.function.Consumer<Process> onStart) throws IOException {
        Path log = tempFile(".log");
        try {
            List<String> full = new ArrayList<>(List.of("-nostdin", "-nostats", "-loglevel", "error", "-progress", "pipe:1"));
            full.addAll(args);
            Process process = start(full, ProcessBuilder.Redirect.to(log.toFile()));
            onStart.accept(process);
            process.getOutputStream().close();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                for (String line; (line = reader.readLine()) != null; ) {
                    if (line.startsWith("out_time_us=") && !line.endsWith("N/A")) {
                        onTime.accept(Long.parseLong(line.substring(12).trim()) / 1e6);
                    }
                }
            }
            if (process.waitFor() != 0) throw new IOException("FFmpeg failed: " + tail(Files.readString(log)));
        } catch (InterruptedException e) {
            throw new IOException("Interrupted");
        } finally {
            Files.deleteIfExists(log);
        }
    }

    private static final java.util.concurrent.atomic.AtomicInteger TEMP = new java.util.concurrent.atomic.AtomicInteger();

    /** Clears what an earlier run that was cut off left behind. */
    public static void cleanTemp() {
        try (java.util.stream.Stream<Path> files = Files.list(home.resolveSibling("temp"))) {
            for (Path file : files.toList()) {
                if (Files.getLastModifiedTime(file).toMillis() < System.currentTimeMillis() - 86_400_000L) Files.deleteIfExists(file);
            }
        } catch (IOException ignored) {
            // Nothing was left behind.
        }
    }

    /** A name for a short-lived file inside the mod's own folder. */
    public static Path tempFile(String extension) throws IOException {
        Path folder = Files.createDirectories(home.resolveSibling("temp"));
        return folder.resolve(ProcessHandle.current().pid() + "-" + TEMP.incrementAndGet() + extension);
    }

    private static String tail(String log) {
        String text = log.strip();
        // The first lines name the reason, the last ones what came of it.
        return text.length() > 800 ? text.substring(0, 500) + " … " + text.substring(text.length() - 250) : text;
    }

    /** Written into videos that hold game sound and voice as extra tracks beside the normal mix. */
    private static final String SPLIT_NOTE = "laqta-tracks";

    /** {@code split}: track 0 is everything, track 1 the computer's sound, track 2 the microphone. */
    public record MediaInfo(double duration, int width, int height, boolean audio, boolean split, double fps) {}

    private static final Pattern DURATION = Pattern.compile("Duration: (\\d+):(\\d+):(\\d+\\.\\d+)");
    private static final Pattern VIDEO = Pattern.compile("Video: .*?[ ,](\\d{2,5})x(\\d{2,5})");

    private static final Pattern RATE = Pattern.compile("Video: .*?, ([\\d.]+) fps");

    public static MediaInfo probe(Path file) throws IOException {
        String log = runRaw(List.of("-nostdin", "-i", file.toString()), 20, false).log;
        Matcher duration = DURATION.matcher(log);
        boolean timed = duration.find();
        if (!timed && !log.contains("Video: ")) throw new IOException("Not a media file: " + file.getFileName());
        double seconds = !timed ? 0 : Integer.parseInt(duration.group(1)) * 3600 + Integer.parseInt(duration.group(2)) * 60 + Double.parseDouble(duration.group(3));
        Matcher video = VIDEO.matcher(log);
        boolean hasVideo = video.find();
        Matcher rate = RATE.matcher(log);
        return new MediaInfo(seconds, hasVideo ? Integer.parseInt(video.group(1)) : 0, hasVideo ? Integer.parseInt(video.group(2)) : 0, log.contains("Audio: "),
                log.contains(SPLIT_NOTE) && log.split("Audio: ", -1).length == 4, rate.find() ? Double.parseDouble(rate.group(1)) : 30);
    }

    /** Tries the hardware encoders in order and returns the first that works, or libx264. */
    public static String detectEncoder() {
        for (String encoder : hardwareEncoders()) {
            List<String> args = new ArrayList<>(List.of("-nostdin", "-loglevel", "error",
                    "-f", "lavfi", "-i", "testsrc=size=1280x720:rate=30:duration=0.5",
                    "-vf", "format=" + Encoders.pixelFormat(encoder)));
            args.addAll(Encoders.realtime(encoder, 1280, 720, 30, 1, 0));
            args.addAll(List.of("-f", "null", "-"));
            try {
                run(args, 15);
                return encoder;
            } catch (IOException e) {
                Log.info("Encoder {} is not available on this computer", encoder);
            }
        }
        return "libx264";
    }

    public static List<String> hardwareEncoders() {
        if (WINDOWS) return List.of("h264_nvenc", "h264_qsv", "h264_mf");
        if (MAC) return List.of("h264_videotoolbox");
        return List.of("h264_nvenc");
    }

    /** Joins MPEG-TS pieces into one MP4 without re-encoding, so it takes almost no CPU.
     * When the recording was interrupted, {@code mend} is the bitrate for writing its sound again: what two pieces both have is
     * dropped and real holes become silence, because players that skip a hole play all later sound too early. */
    public static void joinSegments(List<Path> segments, Path output, Path log, boolean split, int mend) throws IOException {
        List<String> args = new ArrayList<>(List.of("-loglevel", "error", "-y"));
        // Otherwise FFmpeg "repairs" the clock where two pieces meet.
        if (mend > 0) args.addAll(List.of("-copyts", "-start_at_zero"));
        args.addAll(List.of("-f", "mpegts", "-i", "pipe:0", "-map", "0", "-c", "copy"));
        if (mend > 0) args.addAll(List.of("-c:a", "aac", "-b:a", mend + "k", "-filter:a", "aresample=async=1:min_hard_comp=0.03"));
        if (split) args.addAll(List.of("-metadata", "comment=" + SPLIT_NOTE, "-disposition:a:0", "default", "-disposition:a:1", "0", "-disposition:a:2", "0"));
        args.addAll(List.of("-movflags", "+faststart", "-f", "mp4", output.toString()));
        Process process = start(args, ProcessBuilder.Redirect.to(log.toFile()));
        try (OutputStream out = process.getOutputStream()) {
            for (Path segment : segments) Files.copy(segment, out);
        }
        try {
            if (process.waitFor() != 0) throw new IOException("Could not save the video: " + tail(Files.readString(log)));
        } catch (InterruptedException e) {
            throw new IOException("Interrupted");
        }
    }
}
