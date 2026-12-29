package dev.laqta.desktop;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.jna.Native;
import dev.laqta.capture.ScreenRecorder;
import dev.laqta.core.App;
import dev.laqta.core.FFmpeg;
import dev.laqta.core.Lang;
import dev.laqta.core.Log;
import dev.laqta.core.Updates;

import javax.imageio.ImageIO;
import java.awt.AWTException;
import java.awt.Color;
import java.awt.Desktop;
import java.awt.EventQueue;
import java.awt.Frame;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.MenuItem;
import java.awt.PopupMenu;
import java.awt.RenderingHints;
import java.awt.SystemTray;
import java.awt.Toolkit;
import java.awt.TrayIcon;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.stream.Stream;

/** The program around the studio: its window, the icon beside the clock, the keys and the recorder. */
final class DesktopApp extends App {
    private final Hotkeys hotkeys = new Hotkeys(this::onKey);
    private final RecordBar bar = new RecordBar(this);
    private final ScreenRecorder screen;
    private volatile StudioWindow window;
    private TrayIcon tray;
    private final javax.swing.Timer timer = new javax.swing.Timer(50, event -> tick());
    private boolean wasRecording, quitting;
    /** Ticks since there was last something to do. */
    private int quiet, looks;
    private int usedScreen;
    private int[] usedKeys = {};
    private final Updates updates;
    private final Object look = new Object();
    /** When the last look for a newer version ended; 0 before the first. */
    private volatile long looked;
    private String told = "";
    private String usedEncoder, usedLanguage = "";
    private JsonObject gameSounds;
    private Path gameObjects;

    DesktopApp(Path data) {
        super(data, data.resolve("settings.json"));
        recorder = screen = new ScreenRecorder(config, data);
        usedScreen = config.screen;
        usedEncoder = config.encoder;
        Properties about = new Properties();
        try (InputStream in = DesktopApp.class.getResourceAsStream("/laqta-app.properties")) {
            if (in != null) about.load(in);
        } catch (IOException e) {
            Log.warn("Version unknown", e);
        }
        updates = new Updates(about.getProperty("version", "0"), about.getProperty("base", ""), System.getProperty("laqta.updates", about.getProperty("updates", "")), data.resolve("update"));
    }

    void start(boolean hidden, List<Path> files) {
        follow();
        timer.start();
        Thread watch = new Thread(this::watchUpdates, "laqta-updates");
        watch.setDaemon(true);
        watch.setPriority(Thread.MIN_PRIORITY);
        watch.start();
        if (!hidden || tray == null) open(files);
    }

    /** The window was opened: a good moment to look again, unless that was just done. */
    private void lookSoon() {
        if (looked == 0 || System.nanoTime() - looked < 300_000_000_000L) return;
        synchronized (look) { look.notifyAll(); }
    }

    private void watchUpdates() {
        try {
            Thread.sleep(8000); // the start itself comes first
            updates.clean();
            while (true) {
                if (config.updates && updates.check() && !told.equals(updates.version())) {
                    told = updates.version();
                    App.notify("laqta.update.toast", Lang.tr("laqta.update.toast.hint", told));
                    EventQueue.invokeLater(() -> { if (window != null) window.wake(); });
                }
                // Right after the computer starts there may be no internet yet.
                boolean missed = config.updates && updates.state() == Updates.State.FAILED;
                looked = System.nanoTime();
                synchronized (look) { look.wait(missed ? 60_000 : 3_600_000); }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    Updates updates() { return updates; }

    /** Fetches the newer version and lets its installer replace this one. A running recording is saved first. */
    void update() {
        new Thread(() -> {
            Path installer = updates.fetch();
            if (installer == null) return;
            try {
                // The installer asks this program to end when it is ready to, and opens the new one.
                new ProcessBuilder(installer.toString(), "/S", "/restart").directory(installer.getParent().toFile()).start();
            } catch (IOException e) {
                Log.warn("Could not start the installer", e);
                updates.failed();
            }
        }, "laqta-update").start();
    }

    /** Whether recording leaves the CPU alone. */
    boolean light() { return screen.light(); }

    /** What is needed to find a problem, for the user to paste where they ask for help. No names, sounds or links. */
    String report() {
        java.awt.Rectangle area = dev.laqta.capture.ScreenRecorder.pixels(dev.laqta.capture.ScreenRecorder.screen(config));
        StringBuilder text = new StringBuilder("Laqta ").append(updates.now()).append(", ").append(System.getProperty("os.name")).append(' ').append(System.getProperty("os.version"))
                .append("\nCPU threads: ").append(Runtime.getRuntime().availableProcessors()).append("\nGraphics: ").append(FFmpeg.WINDOWS ? Windows.cards() : "")
                .append("\nScreen: ").append(area.width).append('x').append(area.height)
                .append("\nSettings: ").append(config.height).append("p ").append(config.fps).append(" fps, quality ").append(config.quality).append(", bitrate ").append(config.bitrate)
                .append("\nWay: ").append(config.screenMode).append(", ").append(config.activeEncoder()).append(config.intelLight ? " light" : "").append('\n');
        try {
            List<String> lines = Files.readAllLines(dataDir.resolve("laqta.log"));
            for (String line : lines.subList(Math.max(0, lines.size() - 120), lines.size())) text.append('\n').append(line);
        } catch (IOException e) {
            text.append("\nNo log: ").append(e);
        }
        return text.toString().replace(System.getProperty("user.home"), "~").replaceAll("https?://\\S+", "(link)");
    }

    /** Lets go of all keys while the user picks one, and takes them again after. */
    void holdKeys(boolean on) { hotkeys.use(on ? usedKeys : new int[Hotkeys.ACTIONS.size()]); }

    /** Shows the window, and the given files in it. */
    void open(List<Path> files) {
        if (window == null) window = new StudioWindow(this);
        window.front();
        if (!files.isEmpty()) window.drop(files);
        lookSoon();
    }

    private void tick() {
        recorder.tick();
        // Hardly awake at all while there is nothing to do.
        boolean waiting = recorder.isIdle() && window == null;
        int pace = waiting ? 1000 : recorder.isIdle() ? 200 : 50;
        if (timer.getDelay() != pace) timer.setDelay(pace);
        quiet = waiting ? quiet + 1 : 0;
        if (quiet == 3) Thread.ofPlatform().name("laqta-tidy").daemon().start(DesktopApp::tidy);
        boolean recording = recorder.isRecording();
        if (recording != wasRecording) {
            wasRecording = recording;
            // Laqta itself steps out of the picture.
            if (recording && window != null && window.isActive()) window.setExtendedState(Frame.ICONIFIED);
            if (tray != null) tray.setImage(icon(tray.getSize().width, recording));
            bar.show(recording && config.indicator);
            if (window != null) window.wake();
        }
        if (recording && ++looks % 20 == 0) bar.show(config.indicator && !(FFmpeg.WINDOWS && Windows.gameInFront()));
        if (recording) bar.tick();
    }

    /** Follows changed settings. */
    void follow() {
        int[] keys = Hotkeys.codes(config);
        if (!Arrays.equals(keys, usedKeys)) {
            usedKeys = keys;
            hotkeys.use(keys);
        }
        if (usedScreen != config.screen || !usedEncoder.equals(config.encoder)) {
            usedScreen = config.screen;
            usedEncoder = config.encoder;
            screen.retune();
        }
        bar.show(recorder.isRecording() && config.indicator);
        boolean wanted = config.tray && SystemTray.isSupported();
        String language = Lang.arabic() + "";
        if (tray != null && (!wanted || !language.equals(usedLanguage))) {
            SystemTray.getSystemTray().remove(tray);
            tray = null;
        }
        usedLanguage = language;
        if (wanted && tray == null) addTray();
    }

    private void addTray() {
        PopupMenu menu = new PopupMenu();
        item(menu, "laqta.settings.key.open", () -> open(List.of()));
        item(menu, "laqta.settings.key.record", recorder::toggleRecording);
        item(menu, "laqta.settings.key.clip", recorder::saveClip);
        item(menu, "laqta.settings.key.screenshot", () -> Screenshot.whole(this));
        menu.addSeparator();
        item(menu, "laqta.desktop.quit", this::quit);
        TrayIcon icon = new TrayIcon(icon(SystemTray.getSystemTray().getTrayIconSize().width, recorder.isRecording()), Lang.tr("laqta.title"), menu);
        icon.addActionListener(event -> open(List.of()));
        icon.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(java.awt.event.MouseEvent event) { if (event.getButton() == 1 && event.getClickCount() == 1) open(List.of()); }
        });
        try {
            SystemTray.getSystemTray().add(icon);
            tray = icon;
        } catch (AWTException e) {
            Log.warn("No place beside the clock", e);
        }
    }

    private static void item(PopupMenu menu, String key, Runnable action) {
        MenuItem item = new MenuItem(Lang.tr(key));
        item.addActionListener(event -> action.run());
        menu.add(item);
    }

    static BufferedImage icon(int size, boolean recording) {
        int from = size <= 16 ? 16 : size <= 24 ? 24 : size <= 32 ? 32 : size <= 48 ? 48 : size <= 64 ? 64 : 256;
        BufferedImage out = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        try (InputStream in = DesktopApp.class.getResourceAsStream("/laqta-icon/" + from + ".png")) {
            Image image = ImageIO.read(in);
            Graphics2D g = out.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.drawImage(image, 0, 0, size, size, null);
            if (recording) {
                int dot = Math.max(7, size / 2);
                g.setColor(Color.WHITE);
                g.fillOval(size - dot, size - dot, dot, dot);
                g.setColor(new Color(0xFF3B5C));
                g.fillOval(size - dot + 1, size - dot + 1, dot - 2, dot - 2);
            }
            g.dispose();
        } catch (IOException | IllegalArgumentException e) {
            Log.warn("No icon", e);
        }
        return out;
    }

    private void onKey(String action) {
        EventQueue.invokeLater(() -> {
            switch (action) {
                case "record" -> recorder.toggleRecording();
                case "clip" -> recorder.saveClip();
                case "screenshot" -> Screenshot.whole(this);
                default -> open(List.of());
            }
            timer.restart();
            tick();
        });
    }

    /** Hands memory back while only the keys and the recorder wait. */
    private static void tidy() {
        dev.laqta.studio.Stage.forget();
        System.gc();
        System.gc();
        if (FFmpeg.WINDOWS) Windows.giveMemoryBack();
    }

    /** The window was closed. */
    void closed() {
        window = null;
        if (tray == null) quit();
    }

    /** True when closing the window leaves nothing behind. */
    boolean stays() { return tray != null; }

    void quit() {
        if (quitting) return; // the window that closes on the way out asks again
        quitting = true;
        timer.stop();
        if (window != null) window.dispose();
        bar.show(false);
        if (tray != null) SystemTray.getSystemTray().remove(tray);
        hotkeys.close();
        config.save();
        new Thread(() -> {
            recorder.shutdown();
            System.exit(0);
        }, "laqta-quit").start();
    }

    StudioWindow studioWindow() { return window; }

    // ---- what the shared parts ask for ----

    @Override
    public boolean inGame() { return false; }

    @Override
    public String systemLanguage() { return Locale.getDefault().getLanguage(); }

    @Override
    public String keyName(String action) { return Hotkeys.name(Hotkeys.code(config, action)); }

    @Override
    public void toast(String title, String detail) { EventQueue.invokeLater(() -> Bubble.show(title, detail)); }

    @Override
    public void onWindowThread(Runnable task) { EventQueue.invokeLater(task); }

    @Override
    public long window() { return window == null || !FFmpeg.WINDOWS ? 0 : com.sun.jna.Pointer.nativeValue(Native.getComponentPointer(window)); }

    @Override
    public void openPath(Path path) {
        // Can take a moment on a sleepy disk.
        new Thread(() -> {
            try {
                Files.createDirectories(Files.isDirectory(path) ? path : path.getParent());
                Desktop.getDesktop().open(path.toFile());
            } catch (IOException | RuntimeException e) {
                Log.warn("Could not open " + path.getFileName(), e);
                Toolkit.getDefaultToolkit().beep();
            }
        }, "laqta-open").start();
    }

    /** Minecraft's sounds, read from the player's own copy of the game when there is one. */
    @Override
    public synchronized InputStream gameSound(String path) throws IOException {
        if (gameSounds == null) {
            gameSounds = new JsonObject();
            String roaming = System.getenv("APPDATA");
            Path assets = roaming != null ? Path.of(roaming, ".minecraft", "assets") : Path.of(System.getProperty("user.home"), ".minecraft", "assets");
            if (Files.isDirectory(assets.resolve("indexes"))) {
                try (Stream<Path> list = Files.list(assets.resolve("indexes"))) {
                    Path newest = list.filter(file -> file.toString().endsWith(".json")).max(Comparator.comparingLong(file -> file.toFile().lastModified())).orElse(null);
                    if (newest != null) gameSounds = JsonParser.parseString(Files.readString(newest)).getAsJsonObject().getAsJsonObject("objects");
                    gameObjects = assets.resolve("objects");
                } catch (RuntimeException e) {
                    Log.warn("Could not read Minecraft's list of sounds", e);
                }
            }
        }
        if (!(gameSounds.get("minecraft/sounds/" + path + ".ogg") instanceof JsonObject entry)) return null;
        String hash = entry.get("hash").getAsString();
        Path file = gameObjects.resolve(hash.substring(0, 2)).resolve(hash);
        return Files.isRegularFile(file) ? Files.newInputStream(file) : null;
    }
}
