package dev.laqta.edit;


import dev.laqta.core.App;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The ready sound effects: the mod's own, and sounds read from the player's copy of Minecraft. */
public final class Sounds {
    /** {@code minecraft} is the game's file path, or null for one of the mod's sounds. */
    public record Item(String id, String minecraft) {}

    private static final Map<String, List<Item>> CATEGORIES = new LinkedHashMap<>();

    static {
        own("whoosh", "whoosh", "whoosh_fast", "whoosh_deep", "whoosh_back", "swipe", "spin", "riser");
        own("impact", "boom", "bass_drop", "cinematic_hit", "braam", "punch", "slap", "metal_clang", "explosion", "glass_break", "gunshot");
        own("comedy", "air_horn", "sad_trombone", "rimshot", "boing", "slide_up", "slide_down", "squeak", "pop", "record_scratch", "clown_horn", "dun_dun_dun", "crickets");
        own("alert", "ding", "correct", "wrong", "buzzer", "notification", "message", "alarm", "siren", "countdown", "censor_beep");
        own("game", "coin", "power_up", "jump", "laser", "victory", "game_over", "hit_marker", "magic");
        own("tech", "camera", "click", "typing", "glitch", "static", "tape_stop", "rewind", "robot_beeps");
        own("suspense", "heartbeat", "clock_tick", "drum_roll", "suspense", "ghost");
        own("nature", "applause", "clap", "rain", "wind", "thunder", "water_drop", "bubbles", "fire");
        minecraft("mc_items", "mc_level_up", "random/levelup", "mc_xp", "random/orb", "mc_totem", "item/totem/use_totem", "mc_explosion", "random/explode1",
                "mc_tnt_fuse", "random/fuse", "mc_chest", "random/chestopen", "mc_ender_chest", "block/enderchest/open", "mc_anvil", "random/anvil_land",
                "mc_bell", "block/bell/bell_use01", "mc_eat", "random/eat1", "mc_burp", "random/burp", "mc_drink", "random/drink", "mc_break", "random/break",
                "mc_bow", "random/bow", "mc_arrow_hit", "random/successful_hit", "mc_hurt", "damage/hit1", "mc_fall", "damage/fallbig", "mc_splash", "random/splash",
                "mc_flint", "fire/ignite", "mc_beacon", "block/beacon/activate", "mc_goat_horn", "item/goat_horn/call0", "mc_raid_horn", "event/raid/raidhorn_01",
                "mc_portal", "portal/trigger", "mc_cave", "ambient/cave/cave1", "mc_thunder", "ambient/weather/thunder1", "mc_pling", "note/pling");
        minecraft("mc_mobs", "mc_villager", "mob/villager/idle1", "mc_villager_yes", "mob/villager/yes1", "mc_villager_no", "mob/villager/no1",
                "mc_creeper", "mob/creeper/say1", "mc_zombie", "mob/zombie/say1", "mc_skeleton", "mob/skeleton/say1", "mc_enderman", "mob/endermen/scream1",
                "mc_teleport", "mob/endermen/portal", "mc_stare", "mob/endermen/stare", "mc_ghast", "mob/ghast/scream1", "mc_dragon", "mob/enderdragon/growl1",
                "mc_dragon_death", "mob/enderdragon/end", "mc_wither", "mob/wither/spawn", "mc_warden", "mob/warden/roar_1", "mc_sonic_boom", "mob/warden/sonic_boom1",
                "mc_guardian", "mob/guardian/curse", "mc_cat", "mob/cat/meow1", "mc_cow", "mob/cow/say1", "mc_pig", "mob/pig/say1", "mc_sheep", "mob/sheep/say1",
                "mc_chicken", "mob/chicken/say1", "mc_axolotl", "mob/axolotl/idle1");
    }

    private Sounds() {}

    private static void own(String category, String... ids) {
        List<Item> items = new ArrayList<>();
        for (String id : ids) items.add(new Item(id, null));
        CATEGORIES.put(category, items);
    }

    private static void minecraft(String category, String... pairs) {
        List<Item> items = new ArrayList<>();
        for (int i = 0; i < pairs.length; i += 2) items.add(new Item(pairs[i], pairs[i + 1]));
        CATEGORIES.put(category, items);
    }

    public static Map<String, List<Item>> categories() { return CATEGORIES; }

    /** Puts the sound on disk, where FFmpeg can read it. */
    public static Path file(Item item, Path dataDir) throws IOException {
        Path file = dataDir.resolve("sounds").resolve(item.id + ".ogg");
        if (Files.exists(file)) return file;
        Files.createDirectories(file.getParent());
        try (InputStream in = open(item)) {
            if (in == null) throw new IOException("Missing sound " + item.id);
            Files.copy(in, file, StandardCopyOption.REPLACE_EXISTING);
        }
        return file;
    }

    private static InputStream open(Item item) throws IOException {
        if (item.minecraft == null) return Sounds.class.getResourceAsStream("/laqta-sounds/" + item.id + ".ogg");
        return App.get().gameSound(item.minecraft);
    }
}
