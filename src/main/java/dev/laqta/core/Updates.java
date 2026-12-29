package dev.laqta.core;

import com.google.gson.Gson;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.stream.Stream;

/**
 * Newer versions of the computer app. A small public file names the newest one; it is fetched only
 * when the user says so, compared with its fingerprint, and handed to the installer.
 */
public final class Updates {
    public enum State { NONE, CHECKING, NEWEST, AVAILABLE, LOADING, READY, FAILED }

    private static final class Part {
        String url, sha256;
        long size;
    }

    /** The public file. {@code small} leaves out Java and FFmpeg, for those who have the same {@code base} already. */
    private static final class Notice {
        String version, base, ar, en;
        Part full, small;
    }

    private final String now, base, address;
    private final Path folder;
    private final HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).connectTimeout(Duration.ofSeconds(15)).build();
    private volatile State state = State.NONE;
    private volatile Notice notice;
    private volatile double done;

    /** {@code now} and {@code base}: what is installed. {@code address}: where the public file is. */
    public Updates(String now, String base, String address, Path folder) {
        this.now = now;
        this.base = base;
        this.address = address;
        this.folder = folder;
    }

    public State state() { return state; }
    public String now() { return now; }
    public double done() { return done; }
    public String version() { return notice == null ? now : notice.version; }
    public boolean waiting() { return state == State.AVAILABLE || state == State.LOADING || state == State.READY || state == State.FAILED && notice != null; }
    public String news() { return notice == null ? "" : java.util.Objects.requireNonNullElse(Lang.arabic() ? notice.ar : notice.en, ""); }
    public int megabytes() { return notice == null ? 0 : (int) Math.max(1, Math.round(part().size / 1e6)); }

    private Part part() {
        Notice about = notice;
        return about.small != null && base.equals(about.base) ? about.small : about.full;
    }

    /** Looks for a newer version. Blocks; not for a window's thread. True when there is one. */
    public boolean check() {
        if (address.isEmpty() || state == State.CHECKING || state == State.LOADING || state == State.READY) return waiting();
        state = State.CHECKING;
        try {
            // Laqta tells nothing about the user or the computer here.
            HttpResponse<String> answer = client.send(request(address).build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (answer.statusCode() != 200) throw new IOException("Answer " + answer.statusCode());
            Notice found = new Gson().fromJson(answer.body(), Notice.class);
            if (found == null || found.version == null || found.full == null || found.full.url == null || found.full.sha256 == null) throw new IOException("Not understood");
            boolean newer = newer(found.version, now);
            notice = newer ? found : null;
            state = newer ? State.AVAILABLE : State.NEWEST;
            if (newer) Log.info("Version {} is there", found.version);
            return newer;
        } catch (IOException | RuntimeException e) {
            Log.info("Could not look for updates: {}", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        state = notice == null ? State.FAILED : State.AVAILABLE;
        return notice != null;
    }

    /** Fetches the installer. Blocks. Null when it did not work. */
    public Path fetch() {
        if (notice == null || state == State.LOADING) return null;
        state = State.LOADING;
        done = 0;
        Part part = part();
        try {
            clean();
            Path file = Files.createDirectories(folder).resolve("LaqtaSetup-" + notice.version.replaceAll("[^0-9.]", "") + ".exe");
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            HttpResponse<InputStream> answer = client.send(request(part.url).timeout(Duration.ofMinutes(60)).build(), HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream in = answer.body(); OutputStream out = Files.newOutputStream(file)) {
                if (answer.statusCode() != 200) throw new IOException("Answer " + answer.statusCode());
                byte[] piece = new byte[65536];
                long loaded = 0;
                for (int read; (read = in.read(piece)) > 0; ) {
                    out.write(piece, 0, read);
                    digest.update(piece, 0, read);
                    loaded += read;
                    if (loaded > 500_000_000L) throw new IOException("Too large");
                    done = part.size <= 0 ? 0 : Math.min(1, (double) loaded / part.size);
                }
            }
            if (!HexFormat.of().formatHex(digest.digest()).equalsIgnoreCase(part.sha256)) {
                Files.deleteIfExists(file);
                throw new IOException("The file did not arrive whole");
            }
            state = State.READY;
            return file;
        } catch (IOException | RuntimeException | NoSuchAlgorithmException e) {
            Log.warn("Could not fetch the update", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        state = State.FAILED;
        return null;
    }

    /** The installer could not be started; the button is there again. */
    public void failed() { state = State.FAILED; }

    /** Removes installers that did their work. */
    public void clean() {
        if (!Files.isDirectory(folder)) return;
        try (Stream<Path> files = Files.list(folder)) {
            for (Path file : files.toList()) if (file.getFileName().toString().startsWith("LaqtaSetup-")) Files.deleteIfExists(file);
        } catch (IOException e) {
            Log.info("An old installer is still in use");
        }
    }

    private static HttpRequest.Builder request(String address) throws IOException {
        URI uri = URI.create(address);
        boolean own = "127.0.0.1".equals(uri.getHost());
        if (!"https".equals(uri.getScheme()) && !own) throw new IOException("Not a safe address");
        return HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(20)).header("User-Agent", "Laqta").header("Cache-Control", "no-cache");
    }

    static boolean newer(String found, String now) {
        String[] a = found.split("\\."), b = now.split("\\.");
        for (int i = 0; i < Math.max(a.length, b.length); i++) {
            int x = i < a.length ? Integer.parseInt(a[i]) : 0, y = i < b.length ? Integer.parseInt(b[i]) : 0;
            if (x != y) return x > y;
        }
        return false;
    }
}
