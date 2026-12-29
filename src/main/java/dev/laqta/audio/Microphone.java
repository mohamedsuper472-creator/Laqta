package dev.laqta.audio;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.Mixer;
import javax.sound.sampled.TargetDataLine;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class Microphone implements AutoCloseable {
    private final TargetDataLine line;

    Microphone(AudioRing ring, String device) throws LineUnavailableException {
        TargetDataLine opened;
        int channels = 1;
        try {
            opened = open(device, 1);
        } catch (LineUnavailableException | IllegalArgumentException e) {
            opened = open(device, 2);
            channels = 2;
        }
        line = opened;
        int finalChannels = channels;
        Thread thread = new Thread(() -> {
            byte[] buffer = new byte[AudioRing.RATE / 100 * 2 * finalChannels];
            for (int read; (read = line.read(buffer, 0, buffer.length)) > 0; ) ring.write(buffer, read, finalChannels);
        }, "laqta-microphone");
        thread.setDaemon(true);
        thread.setPriority(Thread.MAX_PRIORITY);
        thread.start();
    }

    /** Names of the microphones this computer has. */
    public static List<String> devices() {
        List<String> names = new ArrayList<>();
        for (Mixer.Info info : AudioSystem.getMixerInfo()) {
            boolean records = Arrays.stream(AudioSystem.getMixer(info).getTargetLineInfo()).anyMatch(line -> line.getLineClass() == TargetDataLine.class);
            if (records && !names.contains(info.getName())) names.add(info.getName());
        }
        return names;
    }

    private static Mixer.Info find(String device) {
        for (Mixer.Info info : AudioSystem.getMixerInfo()) if (info.getName().equals(device)) return info;
        return null; // unplugged or never chosen: the system's default is used
    }

    private static TargetDataLine open(String device, int channels) throws LineUnavailableException {
        AudioFormat format = new AudioFormat(AudioRing.RATE, 16, channels, true, false);
        TargetDataLine line = AudioSystem.getTargetDataLine(format, find(device));
        line.open(format, AudioRing.RATE / 5 * 2 * channels);
        line.start();
        return line;
    }

    @Override
    public void close() {
        line.stop();
        line.close();
    }
}
