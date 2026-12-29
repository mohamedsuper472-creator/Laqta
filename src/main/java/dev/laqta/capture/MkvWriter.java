package dev.laqta.capture;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

/**
 * Minimal Matroska stream of raw video and PCM audio. It carries real timestamps, so sound and
 * picture stay in sync even when the game's frame rate jumps around.
 */
final class MkvWriter {
    private static final int VIDEO = 1, AUDIO = 2;
    private final OutputStream out;

    MkvWriter(OutputStream out, int width, int height, int audioTracks) throws IOException {
        this.out = out;
        element(out, 0x1A45DFA3, join(text(0x4282, "matroska"), uint(0x4287, 4), uint(0x4285, 2)));
        id(out, 0x18538067);
        out.write(new byte[]{0x01, -1, -1, -1, -1, -1, -1, -1}); // unknown size: live stream
        element(out, 0x1549A966, join(uint(0x2AD7B1, 1_000_000), text(0x4D80, "laqta"), text(0x5741, "laqta")));

        byte[] video = bytes(0xAE, join(uint(0xD7, VIDEO), uint(0x73C5, VIDEO), uint(0x83, 1), uint(0x9C, 0),
                text(0x86, "V_UNCOMPRESSED"),
                bytes(0xE0, join(uint(0xB0, width), uint(0xBA, height), text(0x2EB524, "RGBA")))));
        // Without a size there is no picture, only sound.
        byte[] tracks = width > 0 ? video : new byte[0];
        for (int i = 0; i < audioTracks; i++) {
            byte[] rate = bytes(0xB5, ByteBuffer.allocate(4).putFloat(48000f).array());
            tracks = join(tracks, bytes(0xAE, join(uint(0xD7, AUDIO + i), uint(0x73C5, AUDIO + i), uint(0x83, 2), uint(0x9C, 0),
                    text(0x86, "A_PCM/INT/LIT"), bytes(0xE1, join(rate, uint(0x9F, 2), uint(0x6264, 16))))));
        }
        element(out, 0x1654AE6B, tracks);
        out.flush();
    }

    void video(long millis, byte[] data, int length) throws IOException { block(VIDEO, millis, data, length); }

    void audio(int track, long millis, byte[] data, int length) throws IOException { block(AUDIO + track, millis, data, length); }

    /** One block per cluster: a few bytes of overhead, and timestamps never overflow. */
    private void block(int track, long millis, byte[] data, int length) throws IOException {
        ByteArrayOutputStream head = new ByteArrayOutputStream(40);
        byte[] time = bytes(0xE7, ByteBuffer.allocate(8).putLong(millis).array());
        int payload = 4 + length;
        id(head, 0x1F43B675);
        size(head, time.length + 1 + 8 + (long) payload);
        head.write(time);
        id(head, 0xA3);
        size(head, payload);
        head.write(new byte[]{(byte) (0x80 | track), 0, 0, (byte) 0x80});
        out.write(head.toByteArray());
        out.write(data, 0, length);
        out.flush();
    }

    private static void element(OutputStream out, int id, byte[] data) throws IOException {
        id(out, id);
        size(out, data.length);
        out.write(data);
    }

    private static byte[] bytes(int id, byte[] data) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        element(buffer, id, data);
        return buffer.toByteArray();
    }

    private static byte[] uint(int id, long value) throws IOException {
        return bytes(id, ByteBuffer.allocate(8).putLong(value).array());
    }

    private static byte[] text(int id, String value) throws IOException {
        return bytes(id, value.getBytes(StandardCharsets.US_ASCII));
    }

    private static byte[] join(byte[]... parts) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        for (byte[] part : parts) buffer.write(part);
        return buffer.toByteArray();
    }

    private static void id(OutputStream out, int id) throws IOException {
        for (int shift = 24; shift >= 0; shift -= 8) {
            if (id >>> shift != 0) out.write(id >>> shift);
        }
    }

    private static void size(OutputStream out, long size) throws IOException {
        out.write(0x01);
        for (int shift = 48; shift >= 0; shift -= 8) out.write((int) (size >>> shift));
    }
}
