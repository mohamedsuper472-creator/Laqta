package dev.laqta.core;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/** Laqta's texts. The language can be chosen separately from the game's or the computer's. */
public final class Lang {
    private static final Map<String, String> ENGLISH = load("en_us"), ARABIC = load("ar_sa");

    private Lang() {}

    private static Map<String, String> load(String name) {
        try (InputStream in = Lang.class.getResourceAsStream("/assets/laqta/lang/" + name + ".json")) {
            return new Gson().fromJson(new InputStreamReader(in, StandardCharsets.UTF_8), new TypeToken<Map<String, String>>() {}.getType());
        } catch (IOException | RuntimeException e) {
            Log.warn("Could not load the language " + name, e);
            return Map.of();
        }
    }

    public static boolean arabic() {
        String chosen = App.get().config.language;
        return (chosen.equals("auto") ? App.get().systemLanguage() : chosen).startsWith("ar");
    }

    public static String tr(String key, Object... args) {
        String text = arabic() ? ARABIC.get(key) : null;
        if (text == null) text = ENGLISH.getOrDefault(key, key);
        return args.length == 0 ? text : String.format(text, args);
    }
}
