package dev.laqta.edit;

import dev.laqta.core.App;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;

/** Laqta's own stickers and songs, copied out of the program when they are first used. */
public final class Content {
    /** Every song repeats without a gap. */
    public record Song(String id, int bpm) {}

    public static final List<Song> SONGS = List.of(new Song("sunny_ride", 112), new Song("night_drive", 98), new Song("big_moment", 140), new Song("easy_evening", 78),
            new Song("small_steps", 124), new Song("deep_shadow", 80), new Song("street_bounce", 92), new Song("full_power", 128));
    public static final List<String> STICKERS = list();

    private Content() {}

    private static List<String> list() {
        try (InputStream in = Content.class.getResourceAsStream("/laqta-stickers/list.txt")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).strip().lines().toList();
        } catch (IOException e) {
            return List.of();
        }
    }

    public static InputStream sticker(String id) { return Content.class.getResourceAsStream("/laqta-stickers/" + id + ".png"); }

    public static Path stickerFile(String id) throws IOException { return copy("laqta-stickers", id + ".png"); }
    public static Path songFile(String id) throws IOException { return copy("laqta-music", id + ".ogg"); }

    private static Path copy(String folder, String name) throws IOException {
        Path file = App.get().dataDir.resolve(folder).resolve(name);
        try (InputStream in = Content.class.getResourceAsStream("/" + folder + "/" + name)) {
            if (in == null) throw new IOException("Missing " + name);
            byte[] data = in.readAllBytes();
            if (Files.exists(file) && Files.size(file) == data.length) return file;
            Files.createDirectories(file.getParent());
            Path partial = file.resolveSibling(name + ".part");
            Files.write(partial, data);
            Files.move(partial, file, StandardCopyOption.REPLACE_EXISTING);
        }
        return file;
    }
}
