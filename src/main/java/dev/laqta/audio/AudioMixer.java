package dev.laqta.audio;

import dev.laqta.core.Config;
import dev.laqta.core.FFmpeg;
import dev.laqta.core.Log;

import java.util.ArrayList;
import java.util.List;

/** Reads computer sound and the microphone as separate tracks locked to the recording clock. */
public final class AudioMixer implements AutoCloseable {
    /** How long to wait for a late device. The sound still lands at its own time, so this is never heard. */
    public static final int LATENCY_MILLIS = 200;
    /** 20 ms, a whole number of milliseconds so timestamps are exact. */
    public static final int CHUNK = AudioRing.RATE / 50;

    private record Input(AudioRing ring, AutoCloseable source, float gain, boolean voice, byte[] pcm) {}

    private final List<Input> inputs = new ArrayList<>();
    private final int[] mix = new int[CHUNK * 2];
    private long emitted;

    public AudioMixer(Config config) {
        if (config.gameSound) open(ring -> FFmpeg.WINDOWS ? new WasapiLoopback(ring) : new PulseMonitor(ring), config.gameVolume, false);
        if (config.microphone) open(ring -> new Microphone(ring, config.micDevice), config.micVolume, true);
    }

    private interface Opener { AutoCloseable open(AudioRing ring) throws Exception; }

    private void open(Opener opener, float gain, boolean voice) {
        AudioRing ring = new AudioRing();
        try {
            inputs.add(new Input(ring, opener.open(ring), gain, voice, new byte[CHUNK * 4]));
        } catch (Throwable t) {
            Log.warn("A sound source is not available; recording without it", t);
        }
    }

    public int tracks() { return inputs.size(); }
    public boolean isVoice(int track) { return inputs.get(track).voice; }
    public byte[] pcm(int track) { return inputs.get(track).pcm; }

    /** Marks time zero of the recording, on the clock of {@link System#nanoTime}. */
    public void begin(long zero) {
        emitted = 0;
        inputs.forEach(input -> input.ring.begin(zero));
    }

    /** Prepares the next chunk of every track if it is due at this point of the recording. */
    public boolean next(long elapsedNanos) {
        long due = (elapsedNanos - LATENCY_MILLIS * 1_000_000L) / 1000 * AudioRing.RATE / 1_000_000;
        if (emitted + CHUNK > due) return false;
        for (Input input : inputs) {
            java.util.Arrays.fill(mix, 0);
            input.ring.mixInto(mix, CHUNK, input.gain);
            for (int i = 0; i < mix.length; i++) {
                int sample = Math.clamp(mix[i], Short.MIN_VALUE, Short.MAX_VALUE);
                input.pcm[i * 2] = (byte) sample;
                input.pcm[i * 2 + 1] = (byte) (sample >> 8);
            }
        }
        emitted += CHUNK;
        return true;
    }

    /** Start time of the chunk last returned by {@link #next}. */
    public long lastChunkMillis() { return (emitted - CHUNK) * 1000 / AudioRing.RATE; }

    @Override
    public void close() {
        for (Input input : inputs) {
            try {
                input.source.close();
            } catch (Exception e) {
                Log.warn("Could not close a sound source", e);
            }
        }
    }
}
