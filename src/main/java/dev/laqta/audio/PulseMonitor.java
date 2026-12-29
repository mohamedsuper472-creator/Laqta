package dev.laqta.audio;

import java.io.IOException;
import java.io.InputStream;

/** Computer sound on Linux, through PulseAudio or PipeWire. */
final class PulseMonitor implements AutoCloseable {
    private final Process process;

    PulseMonitor(AudioRing ring) throws IOException {
        process = new ProcessBuilder("parec", "--format=s16le", "--rate=48000", "--channels=2",
                "--latency-msec=20", "-d", "@DEFAULT_MONITOR@").redirectError(ProcessBuilder.Redirect.DISCARD).start();
        Thread thread = new Thread(() -> {
            byte[] buffer = new byte[AudioRing.RATE / 100 * 4];
            try (InputStream in = process.getInputStream()) {
                for (int read; (read = in.readNBytes(buffer, 0, buffer.length)) > 0; ) ring.write(buffer, read, 2);
            } catch (IOException ignored) {
                // The stream closes when recording stops.
            }
        }, "laqta-sound");
        thread.setDaemon(true);
        thread.setPriority(Thread.MAX_PRIORITY);
        thread.start();
    }

    @Override
    public void close() { process.destroy(); }
}
