package dev.laqta.edit;

import dev.laqta.core.Log;

import java.awt.Font;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** The fonts that come with Laqta. All are free to use and share (SIL Open Font License). */
public final class Fonts {
    private static final Map<String, String> FILES = new LinkedHashMap<>();
    private static final Map<String, Font> LOADED = new ConcurrentHashMap<>();

    static {
        FILES.put("Tajawal Black", "Tajawal-Black");
        FILES.put("Tajawal", "Tajawal-Bold");
        FILES.put("Lalezar", "Lalezar-Regular");
        FILES.put("Rakkas", "Rakkas-Regular");
        FILES.put("Aref Ruqaa", "ArefRuqaa-Bold");
        FILES.put("Bangers", "Bangers-Regular");
        FILES.put("Bebas Neue", "BebasNeue-Regular");
        FILES.put("Pacifico", "Pacifico-Regular");
        FILES.put("Press Start", "PressStart2P-Regular");
    }

    private Fonts() {}

    /** They load again when needed. */
    public static void forget() { LOADED.clear(); }

    public static List<String> names() { return List.copyOf(FILES.keySet()); }

    public static Font file(String name) {
        return LOADED.computeIfAbsent(name, file -> {
            try (InputStream in = Fonts.class.getResourceAsStream("/laqta-fonts/" + file + ".ttf")) {
                return Font.createFont(Font.TRUETYPE_FONT, in);
            } catch (Exception e) {
                Log.warn("Could not load the font " + file, e);
                return new Font(Font.SANS_SERIF, Font.BOLD, 1);
            }
        });
    }

    /** The font for {@code text}; one without Arabic letters gives way to one that has them. */
    public static Font get(String name, String text) {
        Font font = file(FILES.getOrDefault(name, "Tajawal-Black"));
        if (font.canDisplayUpTo(text) < 0) return font;
        for (String other : List.of("Tajawal-Black", "Lalezar-Regular")) if (file(other).canDisplayUpTo(text) < 0) return file(other);
        // Emoji and other scripts come from the computer's own fonts.
        return new Font(Font.SANS_SERIF, Font.BOLD, 1);
    }
}
