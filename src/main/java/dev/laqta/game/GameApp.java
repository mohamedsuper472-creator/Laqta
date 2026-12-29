package dev.laqta.game;

import dev.laqta.core.App;
import dev.laqta.core.FFmpeg;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;
import org.lwjgl.glfw.GLFWNativeWin32;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.function.Function;

/** Connects the shared parts to Minecraft. */
public final class GameApp extends App {
    private static final SystemToast.SystemToastId TOAST = new SystemToast.SystemToastId(4000L);

    private final Function<String, KeyMapping> keys;
    private final Minecraft minecraft = Minecraft.getInstance();

    public GameApp(Path dataDir, Path configFile, Function<String, KeyMapping> keys) {
        super(dataDir, configFile);
        this.keys = keys;
        recorder = new GameRecorder(config, dataDir);
    }

    @Override
    public boolean inGame() { return true; }

    @Override
    public String systemLanguage() { return minecraft.options.languageCode.substring(0, 2); }

    @Override
    public String keyName(String action) {
        KeyMapping key = keys.apply(action);
        return key == null ? "" : key.getTranslatedKeyMessage().getString();
    }

    @Override
    public void toast(String title, String detail) {
        minecraft.execute(() -> SystemToast.addOrUpdate(minecraft.getToastManager(), TOAST, Component.literal(title), detail == null ? null : Component.literal(detail)));
    }

    @Override
    public void onWindowThread(Runnable task) { minecraft.execute(task); }

    @Override
    public long window() { return FFmpeg.WINDOWS ? GLFWNativeWin32.glfwGetWin32Window(minecraft.getWindow().handle()) : 0; }

    @Override
    public void openPath(Path path) { Util.getPlatform().openPath(path); }

    @Override
    public InputStream gameSound(String path) throws IOException {
        try {
            return minecraft.getResourceManager().open(Identifier.withDefaultNamespace("sounds/" + path + ".ogg"));
        } catch (FileNotFoundException e) {
            return null;
        }
    }
}
