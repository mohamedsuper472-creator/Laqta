package dev.laqta.capture;

import dev.laqta.audio.AudioMixer;
import dev.laqta.core.Config;
import dev.laqta.core.Encoders;
import dev.laqta.core.FFmpeg;
import dev.laqta.core.Log;

import java.awt.Dimension;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.geom.AffineTransform;
import java.io.IOException;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Records a screen. FFmpeg reads it by itself, so no picture ever passes through this program. On
 * most computers the pictures stay on the graphics card from the screen to the finished video.
 */
public final class ScreenRecorder extends Recorder {
    /** Ways of reading the screen, best first. */
    private enum Mode { GPU, COPY, GDI, X11 }

    /** Raised when the search for the best way changes, so it runs again after an update. */
    private static final int TUNING = 3;

    public ScreenRecorder(Config config, Path dataDir) { super(config, dataDir); }

    @Override
    protected boolean isPlaying() { return true; }

    public static GraphicsDevice screen(Config config) {
        GraphicsDevice[] screens = GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices();
        return screens[Math.min(config.screen, screens.length - 1)];
    }

    /** The screen's place and size in real pixels, whatever zoom Windows uses. */
    public static Rectangle pixels(GraphicsDevice screen) {
        Rectangle area = screen.getDefaultConfiguration().getBounds();
        AffineTransform scale = screen.getDefaultConfiguration().getDefaultTransform();
        return new Rectangle(area.x, area.y, (int) Math.round(area.width * scale.getScaleX()), (int) Math.round(area.height * scale.getScaleY()));
    }

    private static List<Mode> modes() { return FFmpeg.WINDOWS ? List.of(Mode.GPU, Mode.COPY, Mode.GDI) : List.of(Mode.X11); }

    private Mode mode() {
        for (Mode mode : modes()) if (mode.name().equals(config.screenMode)) return mode;
        return modes().getLast();
    }

    /** Tries every way for a moment, once, and keeps the best one that works. */
    @Override
    protected void tune() throws IOException {
        if (config.tuning < TUNING) config.screenMode = "";
        config.tuning = TUNING;
        // The best way is kept. Anything else is looked at again at every start: perhaps it was only a bad moment.
        if (modes().getFirst().name().equals(config.screenMode)) return;
        for (Mode mode : modes()) {
            if (works(mode, config.activeEncoder())) {
                use(mode);
                return;
            }
            // A laptop with two graphics cards: the one that shows the picture also records it best.
            if (mode == Mode.GPU && config.encoder.equals("auto")) for (String other : FFmpeg.hardwareEncoders()) {
                if (!other.equals(config.detectedEncoder) && works(mode, other)) {
                    config.detectedEncoder = other;
                    use(mode);
                    return;
                }
            }
        }
        throw new IOException("The screen cannot be recorded on this computer");
    }

    private void use(Mode mode) {
        config.screenMode = mode.name();
        Log.info("Reading the screen through {}, encoder {}", mode, config.activeEncoder());
    }

    private boolean works(Mode mode, String encoder) {
        if (!encoder.equals("h264_qsv")) return tries(mode, encoder);
        // Intel has a part made only for video beside the one that draws games. Older chips do not.
        for (boolean light : new boolean[]{true, false}) {
            Encoders.intelLight = config.intelLight = light;
            if (tries(mode, encoder)) return true;
        }
        return false;
    }

    private boolean tries(Mode mode, String encoder) {
        if (mode == Mode.GPU && encoder.equals("libx264")) return false;
        Rectangle area = pixels(screen(config));
        Dimension size = size(config, area);
        List<String> args = new ArrayList<>(List.of("-nostdin", "-loglevel", "error"));
        args.addAll(source(mode, config, area));
        args.addAll(List.of("-filter_complex", picture(mode, config, encoder, area, size.width, size.height, 0, 0, false), "-map", "[v]", "-t", "0.6"));
        args.addAll(Encoders.realtime(encoder, size.width, size.height, config.fps, config.quality, config.bitrate));
        args.addAll(List.of("-f", "null", "-"));
        try {
            FFmpeg.run(args, 15, true);
            return true;
        } catch (IOException e) {
            Log.info("{} with {} does not work here: {}", mode, encoder, e.getMessage());
            return false;
        }
    }

    @Override
    protected boolean fallBack() {
        int next = modes().indexOf(mode()) + 1;
        if (next >= modes().size()) return false;
        config.screenMode = modes().get(next).name();
        Log.info("From now on, until Laqta starts again: {}", config.screenMode);
        return true;
    }

    /** Forgets the chosen way, after another screen or encoder was picked. */
    public void retune() {
        config.screenMode = "";
        Thread.ofVirtual().start(() -> {
            try {
                tune();
                config.save();
            } catch (IOException e) {
                Log.warn("Could not choose how to read the screen", e);
            }
        });
    }

    /** The size of the video. Never larger than the screen: that would only cost more and look softer. */
    private static Dimension size(Config config, Rectangle area) {
        int height = config.height == 0 ? area.height : Math.min(config.height, area.height);
        int width = (int) Math.round((double) area.width / area.height * height);
        if (width > 4096) {
            width = 4096;
            height = (int) Math.round((double) area.height / area.width * width);
        }
        return new Dimension(width & ~1, height & ~1);
    }

    private static List<String> source(Mode mode, Config config, Rectangle area) {
        String cursor = config.cursor ? "1" : "0", size = area.width / 2 * 2 + "x" + area.height / 2 * 2;
        return switch (mode) {
            case GDI -> List.of("-thread_queue_size", "12", "-f", "gdigrab", "-framerate", String.valueOf(config.fps), "-draw_mouse", cursor, "-offset_x", String.valueOf(area.x),
                    "-offset_y", String.valueOf(area.y), "-video_size", size, "-i", "desktop");
            case X11 -> List.of("-thread_queue_size", "12", "-f", "x11grab", "-framerate", String.valueOf(config.fps), "-draw_mouse", cursor, "-video_size", size,
                    "-i", System.getenv("DISPLAY") + "+" + area.x + "," + area.y);
            default -> List.of();
        };
    }

    /** Half a second at most: longer than sound waits in {@link AudioMixer}, plus the tenth of a second FFmpeg allows. */
    private static int lead(int fps) { return Math.ceilDiv(fps * 9, 20); }

    /** {@code epoch} is the recording's zero on the computer's clock in microseconds; 0 while testing. */
    private static String picture(Mode mode, Config config, String encoder, Rectangle from, int width, int height, int input, long epoch, boolean resize) {
        String grab = "ddagrab=output_idx=" + config.screen + ":framerate=" + config.fps + ":draw_mouse=" + (config.cursor ? 1 : 0);
        String early = "-" + lead(config.fps) + "/" + config.fps + "/TB";
        String clock = epoch == 0 ? "" : switch (mode) {
            // The first picture is placed by the clock the sound uses; the rest keep the grabber's even rhythm.
            case GPU, COPY -> ",setpts='if(eq(N,0),st(0,(RTCTIME-" + epoch + ")/(TB*1000000)),0)*0+PTS-STARTPTS+ld(0)" + early + "'";
            // These two already write that clock on every picture.
            default -> ",setpts=PTS-" + epoch + "/(TB*1000000)" + early;
        };
        String card = ",scale_d3d11=" + width + ":" + height + ":format=nv12:extra_hw_frames=8";
        String rhythm = ",settb=1/" + config.fps + "[v]";
        boolean same = !resize && from.width == width && from.height == height;
        return switch (mode) {
            case GPU -> grab + clock + switch (encoder) {
                case "h264_nvenc" -> same ? "" : card;
                // Intel does the shrinking itself: what scale_d3d11 gives cannot be handed over to it.
                case "h264_qsv" -> ",hwmap=derive_device=qsv,format=qsv,vpp_qsv=w=" + width + ":h=" + height + ":format=nv12:out_color_matrix=bt709:out_range=tv";
                // Windows' own encoder does not say when it is done with a picture on the card, and FFmpeg would paint the next one over it.
                case "h264_mf" -> card + ",hwdownload,format=nv12";
                default -> card;
            } + (resize && !encoder.equals("libx264") ? ",fps=" + config.fps : "") + rhythm;
            case COPY -> grab + clock + ",hwdownload,format=bgra," + shrink(same, width, height, encoder) + rhythm;
            default -> "[" + input + ":v]" + (clock.isEmpty() ? "null," : clock.substring(1) + ",") + shrink(same, width, height, encoder) + rhythm;
        };
    }

    private static String shrink(boolean same, int width, int height, String encoder) {
        return "scale=" + width + ":" + height + ":out_color_matrix=bt709:out_range=tv:flags=" + (same ? "fast_bilinear" : "bicubic") + ",setsar=1,format=" + Encoders.pixelFormat(encoder);
    }

    @Override
    protected Active open(Path directory) throws IOException {
        Rectangle area = pixels(screen(config));
        Dimension size = size(config, area);
        return new Active(new Session(config, directory, area, size.width, size.height, mode()));
    }

    private static final class Session extends CaptureSession {
        private Rectangle area;
        private final Mode mode;
        private static final String PROGRESS = "progress.txt";
        private ServerSocket door;
        private volatile double kept = 1;
        private double recorded, expected;
        /** The latest sound. A new encoder gets it again from where the last piece on disk began, so that sound never has a hole. */
        private record Sound(int track, long millis, byte[] pcm) {}
        private final ArrayDeque<Sound> recent = new ArrayDeque<>();
        private static final int KEPT_MILLIS = 20_000;
        private long epoch;
        private int tries;
        private long watched, moved, seen;

        Session(Config config, Path directory, Rectangle area, int width, int height, Mode mode) throws IOException {
            super(config, directory, 0, 0, width, height);
            this.area = area;
            this.mode = mode;
            // Late sound makes FFmpeg wait with the pictures. The app does next to nothing, so a busy game does not feel this.
            FFmpeg.soundOnTime();
            begin();
        }

        @Override
        protected int lead() { return ScreenRecorder.lead(fps); }

        @Override
        protected List<String> arguments(AudioMixer mixer) throws IOException {
            String encoder = config.activeEncoder();
            if (part > 0) area = pixels(screen(config)); // a game may have changed the screen's size
            Files.deleteIfExists(directory().resolve(PROGRESS));
            watched = moved = seen = 0;
            List<String> args = new ArrayList<>(List.of("-loglevel", "warning", "-y", "-copyts", "-stats_period", "1", "-progress", directory().resolve(PROGRESS).toString()));
            args.addAll(source(mode, config, area));
            int sound = args.contains("-i") ? 1 : 0;
            if (mixer.tracks() > 0) {
                // The keyboard line of FFmpeg stays free for the stop command, so sound travels through a door inside this computer.
                if (door != null) door.close();
                door = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
                door.setSoTimeout(250);
                args.addAll(List.of("-thread_queue_size", "512", "-f", "matroska", "-probesize", "32", "-analyzeduration", "0", "-i", "tcp://127.0.0.1:" + door.getLocalPort()));
            }
            if (epoch == 0) {
                startNanos = System.nanoTime();
                mixer.begin(startNanos);
                epoch = System.currentTimeMillis() * 1000;
            }
            args.addAll(List.of("-filter_complex", picture(mode, config, encoder, area, videoWidth, videoHeight, 0, epoch, part > 0) + sound(mixer, sound), "-map", "[v]"));
            finish(args, mixer, encoder);
            return args;
        }

        @Override
        protected void feed(Process process, AudioMixer mixer) throws IOException, InterruptedException {
            Leash.add(process);
            try (OutputStream keyboard = process.getOutputStream()) {
                if (mixer.tracks() == 0) {
                    while (!isStopping() && process.isAlive()) {
                        Thread.sleep(30);
                        watch();
                    }
                    quit(keyboard);
                } else {
                    try (ServerSocket open = door; Socket line = knock(open, process); OutputStream out = line.getOutputStream()) {
                        MkvWriter mkv = new MkvWriter(out, 0, 0, mixer.tracks());
                        List<Segment> done = part == 0 ? List.of() : segments();
                        double from = done.isEmpty() ? 0 : done.getLast().start() * 1000 - 1000;
                        for (Sound sound : recent) if (sound.millis >= from) mkv.audio(sound.track, sound.millis, sound.pcm, sound.pcm.length);
                        while ((!isStopping() || soundMissing(mixer)) && process.isAlive()) {
                            while (mixer.next(System.nanoTime() - startNanos)) {
                                hear(mixer);
                                while (recent.getFirst().millis < mixer.lastChunkMillis() - KEPT_MILLIS) recent.removeFirst();
                                for (int i = 0; i < mixer.tracks(); i++) mkv.audio(i, mixer.lastChunkMillis(), mixer.pcm(i), mixer.pcm(i).length);
                            }
                            Thread.sleep(8);
                            watch();
                        }
                        quit(keyboard);
                    }
                }
                if (!process.waitFor(20, TimeUnit.SECONDS)) throw new IOException("The recorder did not stop");
            } finally {
                count();
            }
        }

        /** A graphics driver can hang without an error. The encoder is then started again like after any other interruption. */
        private void watch() throws IOException {
            long now = System.nanoTime();
            if (now - watched < 1_000_000_000L) return;
            watched = now;
            long pictures = pictures();
            if (pictures != seen || pictures == 0) {
                if (pictures != seen || moved == 0) moved = now;
                seen = pictures;
            }
            if (now - moved > (pictures == 0 ? 15 : 4) * 1_000_000_000L) throw new IOException("The encoder hangs");
        }

        /** How many pictures are done, from the end of FFmpeg's notes. */
        private long pictures() {
            try (RandomAccessFile notes = new RandomAccessFile(directory().resolve(PROGRESS).toFile(), "r")) {
                byte[] end = new byte[(int) Math.min(900, notes.length())];
                notes.seek(notes.length() - end.length);
                notes.readFully(end);
                String text = new String(end, StandardCharsets.US_ASCII);
                int at = text.lastIndexOf("frame="), stop = text.indexOf('\n', at);
                return at < 0 || stop < 0 ? seen : Long.parseLong(text.substring(at + 6, stop).trim());
            } catch (IOException | NumberFormatException e) {
                return seen;
            }
        }

        private static Socket knock(ServerSocket door, Process process) throws IOException {
            for (int i = 0; i < 80 && process.isAlive(); i++) {
                try {
                    return door.accept();
                } catch (SocketTimeoutException e) {
                    // Not there yet.
                }
            }
            throw new IOException("The encoder did not start");
        }

        /**
         * Windows takes the screen away from every recorder when a game goes full screen, and while it asks for a password.
         * It is there again a moment later, so the same recording goes on, with sound that never stopped.
         */
        @Override
        protected boolean resume(AudioMixer mixer, double seconds) throws InterruptedException {
            boolean before = worked();
            tries = seconds > 5 ? 1 : tries + 1;
            if (tries > (before ? 40 : 3)) return false;
            long until = System.nanoTime() + Math.min(1500, 100L * tries) * 1_000_000;
            while (System.nanoTime() < until && !isStopping()) {
                while (mixer.tracks() > 0 && mixer.next(System.nanoTime() - startNanos)) hear(mixer);
                Thread.sleep(20);
            }
            return !isStopping();
        }

        private void hear(AudioMixer mixer) {
            for (int i = 0; i < mixer.tracks(); i++) recent.add(new Sound(i, mixer.lastChunkMillis(), mixer.pcm(i).clone()));
        }

        @Override
        protected boolean readsScreen() { return true; }

        @Override
        public double kept() { return kept; }

        /** Compares the pictures in the video with the time that passed, from FFmpeg's own notes. */
        private void count() {
            long pictures = 0, repeated = 0, first = -1, start = 0, time = 0;
            try {
                for (String line : Files.readAllLines(directory().resolve(PROGRESS))) {
                    if (line.startsWith("frame=")) pictures = Long.parseLong(line.substring(6).trim());
                    // Pictures that only fill the place of a missed one do not count.
                    if (line.startsWith("dup_frames=")) repeated = Long.parseLong(line.substring(11).trim());
                    if (!line.startsWith("out_time_us=") || line.endsWith("N/A") || pictures == 0) continue;
                    time = Long.parseLong(line.substring(12).trim());
                    if (first < 0) {
                        first = pictures - repeated;
                        start = time;
                    }
                }
            } catch (IOException | NumberFormatException e) {
                Log.info("No count of pictures: {}", e);
            }
            double wanted = (time - start) / 1e6 * fps;
            if (wanted < fps * 4) return;
            recorded += Math.clamp(pictures - repeated - first, 0, wanted);
            expected += wanted;
            kept = recorded / expected;
            Log.info("Recorded {}% of {} pictures a second at {}x{}, {} with {}", Math.round(kept * 100), fps, videoWidth, videoHeight, mode, config.activeEncoder());
        }

        private static void quit(OutputStream keyboard) throws IOException {
            keyboard.write('q');
            keyboard.flush();
        }
    }

    /** False when the CPU has to help with every picture, which games feel. */
    public boolean light() { return !FFmpeg.WINDOWS || mode() == Mode.GPU; }
}
