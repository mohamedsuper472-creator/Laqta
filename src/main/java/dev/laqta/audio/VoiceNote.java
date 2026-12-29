package dev.laqta.audio;

import javax.sound.sampled.LineUnavailableException;
import java.io.ByteArrayOutputStream;

/** Records only the microphone, for talking over a video in the editor. */
public final class VoiceNote {
    private final AudioRing ring = new AudioRing();
    private final Microphone microphone;
    private final ByteArrayOutputStream pcm = new ByteArrayOutputStream();
    private final Thread thread;
    private final long begin = System.nanoTime();
    private volatile long end;
    private volatile boolean stopped;
    private volatile float level;

    public VoiceNote(String device, float gain) throws LineUnavailableException {
        ring.begin(begin);
        microphone = new Microphone(ring, device);
        thread = new Thread(() -> {
            int chunk = AudioRing.RATE / 50;
            long done = 0;
            int[] mix = new int[chunk * 2];
            byte[] bytes = new byte[chunk * 4];
            // Goes on a moment after the end for sound that is still on its way.
            while (!stopped || done * 20_000_000L < end - begin) {
                while (done * 20_000_000L + 20_000_000L + AudioMixer.LATENCY_MILLIS * 1_000_000L <= System.nanoTime() - begin && (!stopped || done * 20_000_000L < end - begin)) {
                    java.util.Arrays.fill(mix, 0);
                    ring.mixInto(mix, chunk, gain);
                    int top = 0;
                    for (int i = 0; i < mix.length; i++) {
                        int value = Math.clamp(mix[i], -32768, 32767);
                        top = Math.max(top, Math.abs(value));
                        bytes[i * 2] = (byte) value;
                        bytes[i * 2 + 1] = (byte) (value >> 8);
                    }
                    level = Math.max(top / 32768f, level * 0.85f);
                    pcm.write(bytes, 0, bytes.length);
                    done++;
                }
                try {
                    Thread.sleep(10);
                } catch (InterruptedException e) {
                    return;
                }
            }
        }, "laqta-voice-note");
        thread.setDaemon(true);
        thread.start();
    }

    public float level() { return level; }

    /** Ends the recording and returns 48 kHz stereo sound. */
    public byte[] stop() {
        end = System.nanoTime();
        stopped = true;
        try {
            thread.join(1000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        microphone.close();
        return pcm.toByteArray();
    }
}
