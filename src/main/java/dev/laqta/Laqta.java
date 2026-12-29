package dev.laqta;

import com.mojang.blaze3d.platform.InputConstants;
import dev.laqta.core.App;
import dev.laqta.game.GameApp;
import dev.laqta.game.GameRecorder;
import dev.laqta.gui.MenuButton;
import dev.laqta.gui.StudioScreen;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.options.controls.KeyBindsScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.resources.Identifier;
import org.lwjgl.glfw.GLFW;

import java.nio.file.Path;

/** Laqta inside Minecraft. */
public final class Laqta implements ClientModInitializer {
    public static final String ID = "laqta";
    private static App app;

    private KeyMapping recordKey, clipKey, openKey;

    /** Null until the mod is ready; the game may draw before that. */
    public static GameRecorder recorder() { return app == null ? null : (GameRecorder) app.recorder(); }
    public static Identifier id(String path) { return Identifier.fromNamespaceAndPath(ID, path); }

    @Override
    public void onInitializeClient() {
        KeyMapping.Category category = KeyMapping.Category.register(id("main"));
        recordKey = key("record", GLFW.GLFW_KEY_F9, category);
        clipKey = key("clip", GLFW.GLFW_KEY_F8, category);
        openKey = key("library", GLFW.GLFW_KEY_F10, category);
        Path dataDir = FabricLoader.getInstance().getGameDir().toAbsolutePath().normalize().resolve(ID);
        app = new GameApp(dataDir, FabricLoader.getInstance().getConfigDir().resolve("laqta.json"), action -> switch (action) {
            case "record" -> recordKey;
            case "clip" -> clipKey;
            case "open" -> openKey;
            default -> null;
        });

        ClientTickEvents.END_CLIENT_TICK.register(minecraft -> {
            app.recorder().tick();
            while (recordKey.consumeClick()) app.recorder().toggleRecording();
            while (clipKey.consumeClick()) app.recorder().saveClip();
            while (openKey.consumeClick()) minecraft.setScreen(new StudioScreen(minecraft.screen));
        });
        ClientLifecycleEvents.CLIENT_STOPPING.register(minecraft -> app.recorder().shutdown());
        ScreenEvents.AFTER_INIT.register((minecraft, screen, width, height) -> {
            ScreenKeyboardEvents.afterKeyPress(screen).register((current, event) -> onScreenKey(minecraft, current, event));
            if (app.config.menuButtons && (screen instanceof TitleScreen || screen instanceof PauseScreen)) {
                Screens.getButtons(screen).add(new MenuButton(() -> minecraft.setScreen(new StudioScreen(screen))));
            }
        });
    }

    private static KeyMapping key(String name, int code, KeyMapping.Category category) {
        return KeyBindingHelper.registerKeyBinding(new KeyMapping("key.laqta." + name, InputConstants.Type.KEYSYM, code, category));
    }

    /** The game ignores key bindings while a menu is open, but chests and inventories should be recordable too. */
    private void onScreenKey(Minecraft minecraft, Screen screen, KeyEvent event) {
        if (screen instanceof KeyBindsScreen || screen.getFocused() instanceof EditBox box && box.canConsumeInput()) return;
        // Letters belong to the studio, where they are typed or are shortcuts.
        if (screen instanceof StudioScreen && event.key() < GLFW.GLFW_KEY_F1) return;
        if (recordKey.matches(event)) app.recorder().toggleRecording();
        else if (clipKey.matches(event)) app.recorder().saveClip();
        else if (openKey.matches(event) && (minecraft.level != null || screen instanceof TitleScreen) && !(screen instanceof StudioScreen)) minecraft.setScreen(new StudioScreen(screen));
    }
}
