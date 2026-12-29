package dev.laqta.edit;

import dev.laqta.core.Config;
import dev.laqta.core.FFmpeg;
import dev.laqta.core.Log;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.Stream;

/** The saved videos, with their details and small pictures made in the background one at a time. */
public final class Library {
    public static final int THUMB_WIDTH = 256, THUMB_HEIGHT = 144;
    /** Number of small pictures drawn along a clip on the timeline. */
    public static final int STRIP_COUNT = 24;
    public static final int STRIP_WIDTH = 64, STRIP_HEIGHT = 36;

    public record Video(Path path, long modified, long bytes) {
        public String name() {
            String name = path.getFileName().toString();
            return name.substring(0, name.lastIndexOf('.'));
        }
    }

    private final Config config;
    private final Path thumbs;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "laqta-library");
        thread.setDaemon(true);
        thread.setPriority(Thread.MIN_PRIORITY);
        return thread;
    });
    private final Map<String, CompletableFuture<FFmpeg.MediaInfo>> infos = new ConcurrentHashMap<>();
    private final Map<String, CompletableFuture<Path>> pictures = new ConcurrentHashMap<>();

    public Library(Config config, Path dataDir) {
        this.config = config;
        this.thumbs = dataDir.resolve("thumbs");
    }

    public static boolean isVideo(Path path) { return hasExtension(path, "mp4", "mkv", "mov", "webm", "avi"); }
    public static boolean isPhoto(Path path) { return hasExtension(path, "png", "jpg", "jpeg", "webp", "bmp", "gif"); }
    public static boolean isAudio(Path path) { return hasExtension(path, "mp3", "wav", "ogg", "m4a", "aac", "flac", "opus"); }

    private static boolean hasExtension(Path path, String... extensions) {
        String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
        return Stream.of(extensions).anyMatch(extension -> name.endsWith("." + extension));
    }

    /** Newest first. */
    public List<Video> videos() { return list(config.videoFolder(), Library::isVideo); }

    /** Screenshots, newest first. */
    public List<Video> photos() { return list(Config.pictureFolder(), Library::isPhoto); }

    private static List<Video> list(Path folder, java.util.function.Predicate<Path> wanted) {
        List<Video> videos = new ArrayList<>();
        if (!Files.isDirectory(folder)) return videos;
        try (Stream<Path> files = Files.list(folder)) {
            for (Path path : files.filter(Files::isRegularFile).filter(wanted).toList()) {
                videos.add(new Video(path, Files.getLastModifiedTime(path).toMillis(), Files.size(path)));
            }
        } catch (IOException e) {
            Log.warn("Could not list the videos", e);
        }
        videos.sort(Comparator.comparingLong(Video::modified).reversed());
        return videos;
    }

    public CompletableFuture<FFmpeg.MediaInfo> info(Path path) {
        return infos.computeIfAbsent(key(path), key -> supply(() -> FFmpeg.probe(path)));
    }

    public CompletableFuture<Path> thumbnail(Path path) {
        return picture(path, "thumb", info -> List.of("-nostdin", "-loglevel", "error", "-y", "-ss", isPhoto(path) ? "0" : String.valueOf(info.duration() / 3), "-i", path.toString(),
                "-frames:v", "1", "-vf", "scale=" + THUMB_WIDTH + ":" + THUMB_HEIGHT + ":force_original_aspect_ratio=increase,crop=" + THUMB_WIDTH + ":" + THUMB_HEIGHT));
    }

    /** One wide picture holding {@link #STRIP_COUNT} moments of the video side by side. */
    public CompletableFuture<Path> strip(Path path) {
        return picture(path, "strip", info -> List.of("-nostdin", "-loglevel", "error", "-y", "-skip_frame", "nokey", "-i", path.toString(),
                "-frames:v", "1", "-vf", String.format(Locale.ROOT, "fps=%.6f:start_time=0,scale=%d:%d:force_original_aspect_ratio=increase,crop=%2$d:%3$d,tpad=stop_mode=clone:stop=%d,tile=%4$dx1",
                        STRIP_COUNT / Math.max(0.1, info.duration()), STRIP_WIDTH, STRIP_HEIGHT, STRIP_COUNT)));
    }

    private interface Command { List<String> build(FFmpeg.MediaInfo info); }

    private CompletableFuture<Path> picture(Path path, String kind, Command command) {
        return pictures.computeIfAbsent(kind + key(path), key -> supply(() -> {
            Path output = thumbs.resolve(Integer.toHexString(key(path).hashCode()) + "-" + kind + ".png");
            if (!Files.exists(output)) {
                Files.createDirectories(thumbs);
                Path partial = thumbs.resolve("partial.png");
                List<String> args = new ArrayList<>(command.build(FFmpeg.probe(path)));
                args.add(partial.toString());
                FFmpeg.run(args, 60);
                if (!Files.exists(partial)) {
                    // Very short videos may hold a single key picture, which is too few; then every picture is read.
                    int skip = args.indexOf("-skip_frame");
                    if (skip >= 0) args.subList(skip, skip + 2).clear();
                    FFmpeg.run(args, 60);
                }
                Files.move(partial, output, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            return output;
        }));
    }

    /** Changes when the file changes, so old pictures are not reused for a new video. */
    private static String key(Path path) {
        try {
            return path + "|" + Files.size(path) + "|" + Files.getLastModifiedTime(path).toMillis();
        } catch (IOException e) {
            return path.toString();
        }
    }

    /** Runs slow file work in the background, in order. */
    public CompletableFuture<Path> prepare(Work<Path> work) { return supply(work); }

    public interface Work<T> { T get() throws IOException; }

    private <T> CompletableFuture<T> supply(Work<T> work) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return work.get();
            } catch (IOException e) {
                Log.warn("Could not read a video: {}", e.getMessage());
                throw new java.util.concurrent.CompletionException(e);
            }
        }, worker);
    }

    /** Copies a video to the Downloads folder in the background. */
    public CompletableFuture<Path> download(Path path) {
        return CompletableFuture.supplyAsync(() -> {
            String file = path.getFileName().toString();
            int dot = file.lastIndexOf('.');
            Path target = dev.laqta.capture.Recorder.unique(Config.downloadsFolder(), file.substring(0, dot), file.substring(dot));
            try {
                return Files.copy(path, target);
            } catch (IOException e) {
                throw new java.util.concurrent.CompletionException(e);
            }
        }, worker);
    }
}
