package dev.laqta.studio;

import dev.laqta.core.Log;
import dev.laqta.edit.Tools;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Pictures on the screen. They load in the background, and those not seen for a while are let go to save memory. */
final class Pictures {
    private static final int MOST = 90;
    private final Map<String, Object> loaded = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Object> eldest) { return size() > MOST; }
    };
    private static final Object WAITING = new Object();
    private final Studio studio;
    final ExecutorService worker = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "laqta-pictures");
        thread.setDaemon(true);
        thread.setPriority(Thread.MIN_PRIORITY);
        return thread;
    });

    Pictures(Studio studio) { this.studio = studio; }

    interface Loading<T> { T load() throws Exception; }

    @SuppressWarnings("unchecked")
    <T> T get(String key, Loading<T> loading) {
        Object now = loaded.get(key);
        if (now == null) {
            loaded.put(key, WAITING);
            worker.execute(() -> {
                try {
                    T value = loading.load();
                    if (value != null) studio.stage.post(() -> loaded.put(key, value));
                } catch (Exception e) {
                    Log.warn("Could not load a picture: {}", e.getMessage());
                }
            });
            return null;
        }
        return now == WAITING ? null : (T) now;
    }

    private BufferedImage made(String key, java.util.function.Supplier<CompletableFuture<Path>> file) {
        return get(key, () -> {
            // Made by the library's own worker; this only waits for it.
            return ready(ImageIO.read(file.get().get().toFile()));
        });
    }

    /** A form that Java draws quickly. */
    private static BufferedImage ready(BufferedImage image) {
        if (image == null) return null;
        int type = image.getColorModel().hasAlpha() ? BufferedImage.TYPE_INT_ARGB_PRE : BufferedImage.TYPE_INT_RGB;
        if (image.getType() == type) return image;
        BufferedImage copy = new BufferedImage(image.getWidth(), image.getHeight(), type);
        var g = copy.createGraphics();
        g.drawImage(image, 0, 0, null);
        g.dispose();
        return copy;
    }

    BufferedImage thumb(Path path) { return made("t" + path, () -> studio.app.library.thumbnail(path)); }
    BufferedImage strip(Path path) { return made("s" + path, () -> studio.app.library.strip(path)); }

    BufferedImage own(String resource) {
        return get("r" + resource, () -> {
            try (InputStream in = Pictures.class.getResourceAsStream(resource)) {
                return ready(ImageIO.read(in));
            }
        });
    }

    float[] wave(Path path, double length) { return get("w" + path, () -> Tools.wave(path, length)); }

    void close() {
        worker.shutdownNow();
        loaded.clear();
    }
}
