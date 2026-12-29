package dev.laqta.core;

import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

/** The app's own small log file. It takes the place of the game's log, which the mod uses. */
public final class Log {
    private static PrintStream out = System.out;

    private Log() {}

    /** Starts a new file each time, and keeps the one before. */
    public static synchronized void to(Path file) {
        try {
            Files.createDirectories(file.getParent());
            if (Files.exists(file)) Files.move(file, file.resolveSibling("laqta-before.log"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            out = new PrintStream(Files.newOutputStream(file), true, "UTF-8");
        } catch (java.io.IOException ignored) {
            // Works without a file too.
        }
    }

    public static void info(String message, Object... args) { write("INFO", fill(message, args), null); }
    public static void warn(String message, Throwable error) { write("WARN", message, error); }
    public static void warn(String message, Object... args) { write("WARN", fill(message, args), null); }

    private static String fill(String message, Object[] args) {
        for (Object arg : args) message = message.replaceFirst("\\{}", java.util.regex.Matcher.quoteReplacement(String.valueOf(arg)));
        return message;
    }

    private static synchronized void write(String level, String message, Throwable error) {
        out.println(LocalDateTime.now().truncatedTo(ChronoUnit.MILLIS) + " " + level + " " + message);
        if (error != null) error.printStackTrace(out);
    }
}
