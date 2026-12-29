package dev.laqta.desktop;

import dev.laqta.core.FFmpeg;
import dev.laqta.core.Log;

import javax.imageio.ImageIO;
import java.awt.EventQueue;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;

/** Laqta as a program of its own: records the screen, takes screenshots and edits videos. */
public final class Main {
    /** Sent in place of a number of files by the installer, before it replaces the program. */
    private static final int QUIT = -1;

    /** Kept, because Java lets go of the lock when nothing remembers it. */
    private static FileChannel lock;

    private Main() {}

    public static void main(String[] args) throws IOException {
        Path data = dataFolder();
        Files.createDirectories(data);
        // Only one Laqta at a time: the second one asks the first to show itself.
        lock = FileChannel.open(data.resolve("running.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        Path door = data.resolve("running.port");
        if (lock.tryLock() == null) {
            callOther(door, args);
            // The installer has to know when the files are free; a running recording is saved first.
            if (List.of(args).contains("--quit")) for (int i = 0; i < 200 && lock.tryLock() == null; i++) sleep();
            System.exit(0);
        }
        if (List.of(args).contains("--quit")) System.exit(0);
        Log.to(data.resolve("laqta.log"));
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> Log.warn("Problem in " + thread.getName(), error));
        // Small pictures need no copy on the disk while they are read.
        ImageIO.setUseCache(false);
        if (FFmpeg.WINDOWS) Windows.nameProcess();
        ServerSocket server = new ServerSocket(0, 5, InetAddress.getLoopbackAddress());
        Files.writeString(door, String.valueOf(server.getLocalPort()));
        DesktopApp app = new DesktopApp(data);
        boolean hidden = List.of(args).contains("--hidden");
        EventQueue.invokeLater(() -> {
            app.start(hidden, files(args));
            if (List.of(args).contains("--updated")) dev.laqta.core.App.notify("laqta.update.done", dev.laqta.core.Lang.tr("laqta.update.done.hint", app.updates().now()));
        });
        Thread listener = new Thread(() -> listen(server, app), "laqta-door");
        listener.setDaemon(true);
        listener.start();
    }

    private static void sleep() {
        try {
            Thread.sleep(200);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    static Path dataFolder() {
        String chosen = System.getProperty("laqta.data");
        if (chosen != null) return Path.of(chosen).toAbsolutePath();
        if (FFmpeg.WINDOWS && System.getenv("LOCALAPPDATA") != null) return Path.of(System.getenv("LOCALAPPDATA"), "Laqta");
        return Path.of(System.getProperty("user.home"), FFmpeg.MAC ? "Library/Application Support/Laqta" : ".local/share/laqta");
    }

    private static List<Path> files(String[] args) {
        List<Path> files = new ArrayList<>();
        for (String arg : args) if (!arg.startsWith("--") && Files.isRegularFile(Path.of(arg))) files.add(Path.of(arg).toAbsolutePath());
        return files;
    }

    private static void callOther(Path door, String[] args) {
        try (Socket line = new Socket(InetAddress.getLoopbackAddress(), Integer.parseInt(Files.readString(door).strip())); DataOutputStream out = new DataOutputStream(line.getOutputStream())) {
            List<Path> files = files(args);
            out.writeInt(List.of(args).contains("--quit") ? QUIT : files.size());
            for (Path file : files) out.writeUTF(file.toString());
        } catch (IOException | NumberFormatException ignored) {
            // The other one is just closing.
        }
    }

    private static void listen(ServerSocket server, DesktopApp app) {
        while (true) {
            try (Socket line = server.accept()) {
                line.setSoTimeout(2000);
                DataInputStream in = new DataInputStream(line.getInputStream());
                int count = in.readInt();
                if (count == QUIT) {
                    EventQueue.invokeLater(app::quit);
                    continue;
                }
                count = Math.clamp(count, 0, 100);
                List<Path> files = new ArrayList<>();
                for (int i = 0; i < count; i++) files.add(Path.of(in.readUTF()));
                files.removeIf(file -> !Files.isRegularFile(file));
                EventQueue.invokeLater(() -> app.open(files));
            } catch (IOException | RuntimeException e) {
                Log.warn("Could not hear the other window", e);
            }
        }
    }
}
