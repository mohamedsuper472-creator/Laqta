package dev.laqta.core;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** User settings, stored in config/laqta.json. */
public final class Config {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    /** Output height in pixels; 0 records at the window's own size. */
    public int height = 720;
    /** False until the first launch has picked a resolution that suits this computer. */
    public boolean tuned = false;
    public int fps = 30;
    /** 0 = light, 1 = balanced, 2 = high, 3 = best. */
    public int quality = 1;
    /** Megabits per second; 0 follows {@link #quality}. */
    public int bitrate = 0;
    /** "auto" or an FFmpeg encoder name. */
    public String encoder = "auto";
    /** Encoder found by the hardware probe, used when {@link #encoder} is "auto". */
    public String detectedEncoder = "";
    public boolean clipMode = false;
    public int clipSeconds = 30;
    /** Start recording by itself when a world opens. */
    public boolean autoRecord = false;
    /** Stop by itself after this many minutes; 0 never stops. */
    public int maxMinutes = 0;
    public boolean gameSound = true;
    public float gameVolume = 1f;
    public boolean microphone = false;
    public float micVolume = 1f;
    /** Empty means the system's default microphone. */
    public String micDevice = "";
    /** Removes hiss and fan noise from the microphone. */
    public boolean micClean = true;
    /** Noise cancellation was switched on for everyone once, in version 2.2; turning it off after that stays. */
    public boolean cleanGiven = false;
    /** Sound quality in kilobits per second. */
    public int audioBitrate = 192;
    /** "auto" follows the game, or "en" / "ar". */
    public String language = "auto";
    public boolean indicator = true;
    public boolean cursor = true;
    public boolean menuButtons = true;
    /** The largest file Discord accepts from this player, in megabytes. */
    public int shareLimit = 10;
    /** The webhook of the player's Discord channel. Whoever has it can post there, so it is never logged. */
    public String discordLink = "";
    /** Computer app: which screen to record, counted from 0. */
    public int screen = 0;
    /** Computer app: the way of reading the screen that worked best on this computer; empty until tried. */
    public String screenMode = "";
    /** Computer app: the search for that way that last ran; a newer version of Laqta may know better ones. */
    public int tuning = 0;
    /** Intel: the part of the chip made only for video works here, so games keep the rest. */
    public boolean intelLight = false;
    /** Computer app, before version 2.1: keys held together with F7 to F10. Still used where {@link #keys} has nothing. */
    public int hotkeys = 0;
    /** Computer app: the key of each action, as the app's Hotkeys count them. */
    public java.util.Map<String, Integer> keys = new java.util.TreeMap<>();
    /** Computer app: looks for newer versions by itself. */
    public boolean updates = true;
    /** Computer app: closing the window leaves the recorder waiting beside the clock. */
    public boolean tray = true;
    /** Empty means the default folder (Videos/Laqta). */
    public String folder = "";

    private transient Path file;

    public static Config load(Path file) {
        Config config = null;
        if (Files.exists(file)) {
            try {
                config = GSON.fromJson(Files.readString(file), Config.class);
            } catch (IOException | RuntimeException e) {
                Log.warn("Could not read settings, using defaults", e);
            }
        }
        if (config == null) config = new Config();
        config.file = file;
        if (!config.cleanGiven) config.micClean = config.cleanGiven = true;
        // Before version 2.4 one interruption could leave the heavy ways on for good, and Intel was given the wrong one.
        if (config.tuning < 3 && config.screenMode != null && !config.screenMode.isEmpty()) config.screenMode = config.detectedEncoder = "";
        config.sanitize();
        Encoders.intelLight = config.intelLight;
        return config;
    }

    private void sanitize() {
        if (height != 0) height = Math.clamp(height, 240, 2160);
        fps = Math.clamp(fps, 10, 120);
        quality = Math.clamp(quality, 0, 3);
        bitrate = Math.clamp(bitrate, 0, 200);
        maxMinutes = Math.clamp(maxMinutes, 0, 600);
        gameVolume = Math.clamp(gameVolume, 0f, 2f);
        audioBitrate = Math.clamp(audioBitrate, 64, 320);
        if (micDevice == null) micDevice = "";
        if (language == null) language = "auto";
        clipSeconds = Math.clamp(clipSeconds, 5, 600);
        micVolume = Math.clamp(micVolume, 0f, 2f);
        if (encoder == null || encoder.isBlank()) encoder = "auto";
        if (detectedEncoder == null) detectedEncoder = "";
        if (folder == null) folder = "";
        if (screenMode == null) screenMode = "";
        screen = Math.max(0, screen);
        hotkeys = Math.clamp(hotkeys, 0, 2);
        if (keys == null) keys = new java.util.TreeMap<>();
        keys.values().removeIf(java.util.Objects::isNull);
        shareLimit = Math.clamp(shareLimit, 5, 500);
        if (discordLink == null) discordLink = "";
    }

    public void save() {
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, GSON.toJson(this));
        } catch (IOException e) {
            Log.warn("Could not save settings", e);
        }
    }

    public String activeEncoder() {
        if (!encoder.equals("auto")) return encoder;
        return detectedEncoder.isEmpty() ? "libx264" : detectedEncoder;
    }

    public Path videoFolder() {
        if (!folder.isBlank()) return Path.of(folder);
        return systemFolder(FFmpeg.MAC ? "Movies" : "Videos").resolve("Laqta");
    }

    public static Path pictureFolder() { return systemFolder("Pictures").resolve("Laqta"); }

    public static Path downloadsFolder() { return systemFolder("Downloads"); }

    private static Path systemFolder(String name) {
        if (FFmpeg.WINDOWS) {
            Path moved = WindowsSystem.folder(name);
            if (moved != null && Files.isDirectory(moved)) return moved;
        }
        Path home = Path.of(System.getProperty("user.home"));
        Path folder = home.resolve(name);
        return Files.isDirectory(folder) ? folder : home;
    }
}
