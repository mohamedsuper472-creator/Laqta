package dev.laqta.edit;

import dev.laqta.audio.AudioRing;
import dev.laqta.core.FFmpeg;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.DoubleConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Slower jobs that make a new file or study an old one. Never call these on a thread that draws. */
public final class Tools {
    private Tools() {}

    private static String n(double value) { return Place.n(value); }

    /** Writes the part from {@code in} to {@code out} backwards. Works on one second at a time, so long clips need no more memory than short ones. */
    public static void reverse(Path source, double in, double out, boolean audio, Path output, DoubleConsumer progress) throws IOException {
        List<Path> temporary = new ArrayList<>();
        try {
            Path list = FFmpeg.tempFile(".txt");
            temporary.add(list);
            StringBuilder names = new StringBuilder("ffconcat version 1.0\n");
            int pieces = (int) Math.max(1, Math.ceil((out - in) - 0.02));
            for (int i = pieces - 1; i >= 0; i--) {
                Path piece = FFmpeg.tempFile(".mp4");
                temporary.add(piece);
                FFmpeg.run(List.of("-nostdin", "-loglevel", "error", "-y", "-ss", n(in + i), "-t", n(Math.min(1, out - in - i)), "-i", source.toString(), "-an",
                        "-vf", "reverse,fps=30,format=yuv420p,setpts=N/30/TB", "-c:v", "libx264", "-preset", "ultrafast", "-crf", "17", "-threads", "2", piece.toString()), 120);
                names.append("file ").append(piece.getFileName()).append('\n');
                progress.accept((double) (pieces - i) / pieces);
            }
            Files.writeString(list, names);
            List<String> args = new ArrayList<>(List.of("-nostdin", "-loglevel", "error", "-y", "-f", "concat", "-i", list.toString()));
            if (audio) args.addAll(List.of("-ss", n(in), "-t", n(out - in), "-i", source.toString(), "-map", "0:v", "-map", "1:a:0", "-af", "areverse", "-c:a", "aac", "-b:a", "192k"));
            args.addAll(List.of("-c:v", "copy", "-movflags", "+faststart", output.toString()));
            FFmpeg.run(args, 300);
        } finally {
            for (Path path : temporary) Files.deleteIfExists(path);
        }
    }

    /** Saves the picture a video shows at {@code time}. */
    public static void freeze(Path source, double time, Path output) throws IOException {
        FFmpeg.run(List.of("-nostdin", "-loglevel", "error", "-y", "-ss", n(Math.max(0, time - 0.02)), "-i", source.toString(), "-frames:v", "1", output.toString()), 60);
        if (!Files.exists(output)) throw new IOException("No picture there");
    }

    private static final Pattern SILENCE = Pattern.compile("silence_(start|end): (-?[\\d.]+)");

    /** Parts of the video with something to hear, as pairs of seconds inside {@code in} to {@code out}. */
    public static List<double[]> loudParts(Path source, int track, double in, double out) throws IOException {
        String log = FFmpeg.run(List.of("-nostdin", "-nostats", "-ss", n(in), "-t", n(out - in), "-i", source.toString(), "-map", "0:a:" + track,
                "-af", "silencedetect=noise=-36dB:d=0.6", "-f", "null", "-"), 300);
        List<double[]> loud = new ArrayList<>();
        double from = 0;
        Matcher matcher = SILENCE.matcher(log);
        while (matcher.find()) {
            double at = Math.max(0, Double.parseDouble(matcher.group(2)));
            if (matcher.group(1).equals("start")) {
                // A little air around the words sounds natural.
                if (at + 0.12 - from > 0.25) loud.add(new double[]{in + from, in + Math.min(out - in, at + 0.12)});
                from = out - in;
            } else {
                from = Math.max(0, at - 0.12);
            }
        }
        if (out - in - from > 0.25) loud.add(new double[]{in + from, out});
        return loud;
    }

    private static float[] samples(Path source, double from, double length, int rate) throws IOException {
        Process process = FFmpeg.start(List.of("-nostdin", "-loglevel", "error", "-ss", n(from), "-t", n(length), "-i", source.toString(), "-vn", "-ac", "1", "-ar", String.valueOf(rate),
                "-f", "s16le", "pipe:1"), ProcessBuilder.Redirect.DISCARD);
        process.getOutputStream().close();
        ByteArrayOutputStream collected = new ByteArrayOutputStream();
        try (InputStream in = process.getInputStream()) {
            byte[] piece = new byte[16384];
            for (int read; (read = in.read(piece)) > 0; ) collected.write(piece, 0, read);
        }
        byte[] raw = collected.toByteArray();
        float[] samples = new float[raw.length / 2];
        for (int i = 0; i < samples.length; i++) samples[i] = (short) (raw[i * 2] & 255 | raw[i * 2 + 1] << 8) / 32768f;
        return samples;
    }

    /** Moments, in seconds after {@code from}, where the rhythm hits: finds the steady tempo first, then where it starts. */
    public static List<Double> beats(Path source, double from, double length) throws IOException {
        int rate = 11025, hop = 128;
        float[] samples = samples(source, from, length, rate);
        int count = samples.length / hop;
        double[] rise = new double[count];
        double before = 0, low = 0;
        for (int i = 0; i < count; i++) {
            double energy = 0;
            for (int j = 0; j < hop; j++) {
                // Mostly the drums' low part.
                low += (samples[i * hop + j] - low) * 0.12;
                energy += low * low + 0.05 * samples[i * hop + j] * samples[i * hop + j];
            }
            double loud = Math.log1p(energy * 50);
            rise[i] = Math.max(0, loud - before);
            before = loud * 0.6 + before * 0.4;
        }
        List<Double> beats = new ArrayList<>();
        double perSecond = (double) rate / hop;
        if (count < perSecond * 2) return beats;
        double best = 0, step = 0;
        for (double lag = perSecond * 60 / 180; lag <= perSecond * 60 / 70; lag += 0.25) {
            double sum = 0;
            for (int i = 0; i + lag * 2 + 1 < count; i++) sum += rise[i] * (rise[(int) Math.round(i + lag)] + 0.5 * rise[(int) Math.round(i + lag * 2)]);
            // Everyday tempos win ties against half and double speed.
            double bpm = 60 * perSecond / lag;
            sum *= Math.exp(-0.5 * Math.pow(Math.log(bpm / 118) / Math.log(2) / 0.8, 2));
            if (sum > best) { best = sum; step = lag; }
        }
        if (best == 0) return beats;
        double phase = 0, strongest = -1;
        for (double start = 0; start < step; start += 0.5) {
            double sum = 0;
            for (double at = start; at < count; at += step) sum += rise[(int) at] + 0.5 * rise[Math.min(count - 1, (int) at + 1)];
            if (sum > strongest) { strongest = sum; phase = start; }
        }
        for (double at = phase; at < count; at += step) {
            // Follow small drifts by looking for the strongest hit nearby.
            int middle = (int) Math.round(at), top = middle;
            for (int i = Math.max(0, middle - 3); i <= Math.min(count - 1, middle + 3); i++) if (rise[i] > rise[Math.min(top, count - 1)]) top = i;
            if (top < count && rise[top] > 0.05) at = at * 0.7 + top * 0.3;
            beats.add(at / perSecond);
        }
        return beats;
    }

    /** Loudness along a sound file for drawing it, 0 to 1. */
    public static float[] wave(Path source, double length) throws IOException {
        int per = Math.clamp((int) (4000 / Math.max(1, length)), 4, 50);
        float[] samples = samples(source, 0, length, 4000);
        int size = 4000 / per;
        float[] wave = new float[samples.length / size + 1];
        for (int i = 0; i < samples.length; i++) wave[i / size] = Math.max(wave[i / size], Math.abs(samples[i]));
        return wave;
    }

    /** Reads captions in the common .srt form. */
    public static List<Project.Text> captions(Path file) throws IOException {
        List<Project.Text> texts = new ArrayList<>();
        Pattern time = Pattern.compile("(\\d+):(\\d+):(\\d+)[,.](\\d+)\\s*-->\\s*(\\d+):(\\d+):(\\d+)[,.](\\d+)");
        String all = new String(Files.readAllBytes(file), java.nio.charset.StandardCharsets.UTF_8).replace("\uFEFF", "").replace("\r", "");
        for (String block : all.split("\n\\s*\n")) {
            Matcher matcher = time.matcher(block);
            if (!matcher.find()) continue;
            Project.Text text = new Project.Text();
            text.start = seconds(matcher, 1);
            text.end = Math.max(text.start + 0.2, seconds(matcher, 5));
            text.value = block.substring(matcher.end()).replaceAll("<[^>]+>", "").strip();
            text.size = 0.065f;
            text.y = 0.86f;
            if (!text.value.isEmpty()) texts.add(text);
        }
        return texts;
    }

    private static double seconds(Matcher m, int group) {
        return Integer.parseInt(m.group(group)) * 3600 + Integer.parseInt(m.group(group + 1)) * 60 + Integer.parseInt(m.group(group + 2)) + Double.parseDouble("0." + m.group(group + 3));
    }

    /** Takes 48 kHz stereo sound and writes a normal WAV file. */
    public static void wav(byte[] pcm, Path output) throws IOException {
        java.nio.ByteBuffer head = java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        head.put("RIFF".getBytes()).putInt(36 + pcm.length).put("WAVEfmt ".getBytes()).putInt(16).putShort((short) 1).putShort((short) 2)
                .putInt(AudioRing.RATE).putInt(AudioRing.RATE * 4).putShort((short) 4).putShort((short) 16).put("data".getBytes()).putInt(pcm.length);
        try (var out = Files.newOutputStream(output)) {
            out.write(head.array());
            out.write(pcm);
        }
    }
}
