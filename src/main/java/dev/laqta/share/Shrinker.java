package dev.laqta.share;

import dev.laqta.core.FFmpeg;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;

/** Makes a video fit under Discord's size limit, giving up as little of the picture as it can. */
public final class Shrinker {
    private static final int[] HEIGHTS = {1080, 720, 480, 360, 240};
    private static final double BITS_PER_PIXEL = 0.045, LOWEST_VIDEO = 90_000;

    private Shrinker() {}

    /** Returns {@code source} itself when it can be sent as it is, or else {@code output}. */
    public static Path fit(Path source, Path output, int megabytes, DoubleConsumer progress, Consumer<Process> onStart) throws IOException {
        long limit = (long) (megabytes * 1_000_000L * 0.97);
        FFmpeg.MediaInfo info = FFmpeg.probe(source);
        boolean mp4 = source.toString().toLowerCase(java.util.Locale.ROOT).endsWith(".mp4");
        if (mp4 && !info.split() && Files.size(source) <= limit) return source;
        if (mp4 && info.split()) {
            // The extra sound tracks are only for the editor; often leaving them out is enough.
            FFmpeg.runWithProgress(List.of("-y", "-i", source.toString(), "-map", "0:v:0", "-map", "0:a:0", "-c", "copy", "-movflags", "+faststart", "-f", "mp4", output.toString()),
                    seconds -> {}, onStart);
            if (Files.size(output) <= limit) return output;
        }
        double seconds = Math.max(0.5, info.duration());
        double total = limit * 8 / seconds * 0.95;
        for (int attempt = 0; attempt < 3; attempt++) {
            encode(source, output, info, total, progress, onStart);
            long size = Files.size(output);
            if (size <= limit) return output;
            total *= 0.93 * limit / size;
        }
        throw new Discord.ShareException("laqta.share.error.long");
    }

    private static void encode(Path source, Path output, FFmpeg.MediaInfo info, double total, DoubleConsumer progress, Consumer<Process> onStart) throws IOException {
        int audio = !info.audio() ? 0 : total > 1_200_000 ? 128_000 : total > 400_000 ? 80_000 : 48_000;
        double video = Math.min(total - audio, 12_000_000);
        if (video < LOWEST_VIDEO) throw new Discord.ShareException("laqta.share.error.long");
        int height = HEIGHTS[HEIGHTS.length - 1];
        for (int candidate : HEIGHTS) {
            if (candidate * candidate * 16 / 9.0 * 30 * BITS_PER_PIXEL <= video) {
                height = candidate;
                break;
            }
        }
        boolean tall = info.height() > info.width();
        int side = Math.min(height, Math.min(info.width(), info.height())) & ~1;
        String scale = tall ? "scale=" + side + ":-2" : "scale=-2:" + side;
        int threads = Math.clamp(Runtime.getRuntime().availableProcessors() / 2, 1, 4);
        List<String> args = new ArrayList<>(List.of("-y", "-i", source.toString(), "-map", "0:v:0"));
        if (audio > 0) args.addAll(List.of("-map", "0:a:0", "-c:a", "aac", "-b:a", String.valueOf(audio)));
        args.addAll(List.of("-vf", "fps=30," + scale + ",setsar=1,format=yuv420p", "-c:v", "libx264", "-preset", "veryfast", "-threads", String.valueOf(threads),
                // Quality is held steady, so calm videos come out small; busy ones stop at the size that fits.
                "-crf", "21", "-maxrate", String.valueOf((long) video), "-bufsize", String.valueOf((long) (video * 2)),
                "-movflags", "+faststart", "-f", "mp4", output.toString()));
        FFmpeg.runWithProgress(args, seconds -> progress.accept(Math.clamp(seconds / info.duration(), 0, 1)), onStart);
    }
}
