package dev.laqta.core;

import java.util.ArrayList;
import java.util.List;

public final class Encoders {
    private static final double[] BITS_PER_PIXEL = {0.12, 0.27, 0.40, 0.55};
    private static final double REFERENCE = 1280 * 720;

    /** Whether Intel's separate video part may be used; found out by trying. */
    public static volatile boolean intelLight;

    private Encoders() {}

    public static String pixelFormat(String encoder) {
        return encoder.equals("libx264") ? "yuv420p" : "nv12";
    }

    public static int bitrate(int width, int height, int fps, int quality) {
        // Big pictures and high frame rates need fewer bits per pixel for the same look.
        double pixels = (double) width * height, easier = Math.pow(REFERENCE / pixels, 0.25) * Math.pow(30.0 / Math.max(30, fps), 0.35);
        return (int) Math.max(600_000, pixels * fps * BITS_PER_PIXEL[quality] * easier);
    }

    /** Settings for encoding while playing: speed first. */
    public static List<String> realtime(String encoder, int width, int height, int fps, int quality, int megabits) {
        int bitrate = megabits > 0 ? megabits * 1_000_000 : bitrate(width, height, fps, quality);
        // The separate video part needs a little more room for the same look.
        if (megabits == 0 && encoder.equals("h264_qsv") && intelLight) bitrate += bitrate / 3;
        List<String> args = new ArrayList<>(List.of("-c:v", encoder));
        switch (encoder) {
            case "h264_nvenc" -> args.addAll(List.of("-preset", (long) width * height * fps > 2560L * 1440 * 60 ? "p2" : "p4", "-tune", "hq", "-rc", "vbr", "-spatial-aq", "1", "-forced-idr", "1"));
            case "h264_qsv" -> {
                args.addAll(List.of("-preset", intelLight ? "medium" : "faster", "-forced_idr", "1"));
                if (intelLight) args.addAll(List.of("-low_power", "1"));
            }
            case "h264_mf" -> args.addAll(List.of("-hw_encoding", "1", "-profile:v", "100", "-scenario", "camera_record"));
            case "h264_videotoolbox" -> args.addAll(List.of("-realtime", "1"));
            default -> {
                int threads = Math.clamp(Runtime.getRuntime().availableProcessors() / 2, 1, height > 1080 ? 8 : 4);
                String preset = quality >= 2 || quality == 1 && threads == 4 ? "superfast" : "ultrafast";
                String crf = quality == 0 ? "25" : quality == 1 ? "21" : quality == 2 ? "18" : "16";
                // Constant quality keeps still scenes tiny; the cap below stops busy scenes from growing.
                args.addAll(List.of("-preset", preset, "-threads", String.valueOf(threads)));
                if (megabits == 0) args.addAll(List.of("-crf", crf));
            }
        }
        if (!encoder.equals("libx264") || megabits > 0) args.addAll(List.of("-b:v", String.valueOf(bitrate)));
        args.addAll(List.of("-maxrate", String.valueOf(bitrate * 2L), "-bufsize", String.valueOf(bitrate * 3L),
                "-g", String.valueOf(fps * 2), "-bf", "0"));
        args.addAll(color());
        return args;
    }

    /** Settings for exporting from the editor: better looking, still gentle on the CPU. */
    public static List<String> export(String encoder, int width, int height, int fps, int quality) {
        int bitrate = bitrate(width, height, fps, quality);
        if (!encoder.equals("libx264")) return realtime(encoder, width, height, fps, quality, 0);
        int threads = Math.clamp(Runtime.getRuntime().availableProcessors() / 2, 1, 4);
        List<String> args = new ArrayList<>(List.of("-c:v", encoder, "-preset", "veryfast", "-crf", quality == 0 ? "27" : quality == 1 ? "23" : "19",
                "-maxrate", String.valueOf(bitrate), "-bufsize", String.valueOf(bitrate * 2L),
                "-threads", String.valueOf(threads)));
        args.addAll(color());
        return args;
    }

    private static List<String> color() {
        return List.of("-colorspace", "bt709", "-color_primaries", "bt709", "-color_trc", "bt709", "-color_range", "tv");
    }
}
