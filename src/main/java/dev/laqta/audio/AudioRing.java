package dev.laqta.audio;

import java.util.Arrays;

/**
 * Sound of one device, laid out along the recording's own clock. Stereo, 16 bit, 48 kHz.
 * Every sound goes to the moment it was heard, so a device or a computer that is late for a moment
 * leaves no hole and moves nothing that comes after it.
 */
public final class AudioRing {
    public static final int RATE = 48000;
    private static final int CAPACITY = RATE * 3;
    /** Missing sound: with the device's own clock a short gap is certain; without it the computer may just be late. */
    private static final int GAP = RATE / 25, UNSURE_GAP = RATE / 4;

    private final short[] data = new short[CAPACITY * 2];
    /** The recording's zero on Java's clock; 0 while nothing is wanted. */
    private long zero;
    /** Places in frames since zero. Everything from {@code taken} to {@code head} is filled. */
    private long taken, head;
    private boolean placed;
    /** How far the device's clock and the computer's went apart: the smallest distance seen lately. */
    private long drift = Long.MAX_VALUE, correct;
    private int watched;

    synchronized void begin(long nanos) {
        zero = nanos;
        taken = head = correct = 0;
        placed = false;
        drift = Long.MAX_VALUE;
        watched = 0;
    }

    public void write(byte[] pcm, int length, int channels) { write(pcm, length, channels, 0); }

    /** Adds little-endian PCM; mono input is copied to both channels. {@code nanos}: when its first sound was heard, or 0. */
    public synchronized void write(byte[] pcm, int length, int channels, long nanos) {
        int count = length / (2 * channels);
        if (zero == 0 || count == 0) return;
        boolean exact = nanos != 0;
        if (!exact) nanos = System.nanoTime() - count * 1_000_000_000L / RATE;
        long off = Math.floorDiv((nanos - zero) / 1000 * RATE, 1_000_000L) - head;
        if (!placed || off > (exact ? GAP : UNSURE_GAP) || exact && off < -RATE / 2) {
            jump(head + off);
        } else {
            // Sound can only seem late, never early, so the smallest distance is the true one.
            drift = Math.min(drift, off);
            watched += count;
            if (watched >= RATE) {
                correct = Math.abs(drift) > RATE / 500 ? drift : 0;
                drift = Long.MAX_VALUE;
                watched = 0;
            }
        }
        // Clocks drift apart by a few thousandths; stretching a little is not heard, cutting would be.
        int most = Math.max(1, count / 200), stretch = (int) Math.clamp(correct, -most, most), out = count + stretch;
        correct -= stretch;
        for (int i = 0; i < out; i++) {
            long place = head + i;
            if (place < taken || place >= taken + CAPACITY) continue;
            double from = stretch == 0 ? i : (double) i * (count - 1) / Math.max(1, out - 1);
            int at = (int) from;
            int slot = (int) (place % CAPACITY) * 2;
            data[slot] = sample(pcm, at, 0, channels, count, from - at);
            data[slot + 1] = sample(pcm, at, channels - 1, channels, count, from - at);
        }
        head = Math.min(head + out, taken + CAPACITY);
    }

    private static short sample(byte[] pcm, int frame, int channel, int channels, int count, double part) {
        int now = value(pcm, (frame * channels + channel) * 2);
        return part == 0 || frame + 1 >= count ? (short) now : (short) Math.round(now + (value(pcm, ((frame + 1) * channels + channel) * 2) - now) * part);
    }

    private static int value(byte[] pcm, int at) { return (pcm[at] & 0xFF) | pcm[at + 1] << 8; }

    /** Goes on at another place, with silence up to there. */
    private void jump(long to) {
        for (long place = Math.max(head, taken), end = Math.min(to, taken + CAPACITY); place < end; place++) {
            int slot = (int) (place % CAPACITY) * 2;
            Arrays.fill(data, slot, slot + 2, (short) 0);
        }
        head = to;
        placed = true;
        drift = Long.MAX_VALUE;
        correct = 0;
        watched = 0;
    }

    /** Adds the next {@code count} frames into the mix. Anything the device did not deliver stays silent. */
    synchronized void mixInto(int[] mix, int count, float gain) {
        int available = (int) Math.clamp(head - taken, 0, count);
        for (int i = 0; i < available; i++) {
            int slot = (int) ((taken + i) % CAPACITY) * 2;
            mix[i * 2] += (int) (data[slot] * gain);
            mix[i * 2 + 1] += (int) (data[slot + 1] * gain);
        }
        taken += count;
    }
}
