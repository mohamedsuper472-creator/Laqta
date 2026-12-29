package dev.laqta.gui;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.platform.cursor.CursorType;
import com.mojang.blaze3d.platform.cursor.CursorTypes;
import com.mojang.blaze3d.systems.RenderSystem;
import dev.laqta.Laqta;
import dev.laqta.core.Lang;
import dev.laqta.studio.Stage;
import dev.laqta.studio.Studio;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.controls.KeyBindsScreen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.tinyfd.TinyFileDialogs;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

/** Shows the studio inside the game. The studio draws itself elsewhere; only the changed part is copied to the graphics card. */
public final class StudioScreen extends Screen implements Studio.Host {
    private static final Identifier PICTURE = Laqta.id("studio");
    private static final CursorType[] CURSORS = {CursorTypes.ARROW, CursorTypes.POINTING_HAND, CursorTypes.RESIZE_EW, CursorTypes.RESIZE_ALL, CursorTypes.IBEAM};

    private final Screen parent;
    private Stage stage;
    private DynamicTexture texture;
    private int textureWidth, textureHeight;

    public StudioScreen(Screen parent) {
        super(Component.literal(Lang.tr("laqta.title")));
        this.parent = parent;
    }

    /** Opens straight on the settings, for Mod Menu. */
    public static StudioScreen settings(Screen parent) {
        StudioScreen screen = new StudioScreen(parent);
        screen.wantsSettings = true;
        return screen;
    }

    private boolean wantsSettings;

    @Override
    protected void init() {
        Window window = minecraft.getWindow();
        if (stage != null) {
            stage.resize(window.getWidth(), window.getHeight());
            return;
        }
        stage = new Stage(this, window.getWidth(), window.getHeight(), () -> { });
        if (wantsSettings) stage.post(stage.studio()::openSettings);
        wantsSettings = false;
    }

    /** Also called when another screen covers this one; {@link #init} brings the studio back where it was. */
    @Override
    public void removed() {
        if (stage != null) stage.close();
        stage = null;
        if (texture != null) minecraft.getTextureManager().release(PICTURE);
        texture = null;
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float delta) { g.fill(0, 0, width, height, 0xFF0D0F16); }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        if (stage == null) return;
        stage.read((pixels, stride, rows, changed) -> {
            int x = changed.x, y = changed.y, w = changed.width, h = changed.height;
            if (texture == null || textureWidth != stride || textureHeight != rows) {
                texture = new DynamicTexture("Laqta", stride, rows, false);
                minecraft.getTextureManager().register(PICTURE, texture);
                textureWidth = stride;
                textureHeight = rows;
                x = y = 0;
                w = stride;
                h = rows;
            }
            NativeImage image = texture.getPixels();
            copy(pixels, stride, image.getPointer(), x, y, w, h);
            RenderSystem.getDevice().createCommandEncoder().writeToTexture(texture.getTexture(), image, 0, 0, x, y, w, h, x, y);
        });
        if (texture != null) g.blit(RenderPipelines.GUI_TEXTURED, PICTURE, 0, 0, 0, 0, width, height, textureWidth, textureHeight, textureWidth, textureHeight);
        g.requestCursor(CURSORS[Math.clamp(stage.pointer(), 0, 4)]);
    }

    /** Java keeps red first, the graphics card blue first. */
    private static void copy(int[] from, int stride, long to, int x, int y, int w, int h) {
        java.nio.IntBuffer rows = org.lwjgl.system.MemoryUtil.memIntBuffer(to, stride * (y + h));
        int[] line = new int[w];
        for (int row = y; row < y + h; row++) {
            int at = row * stride + x;
            for (int i = 0; i < w; i++) {
                int color = from[at + i];
                line[i] = 0xFF000000 | (color & 0xFF) << 16 | color & 0xFF00 | color >> 16 & 0xFF;
            }
            rows.put(at, line, 0, w);
        }
    }

    // ---- mouse and keys ----

    private double px(double x) { return x * minecraft.getWindow().getWidth() / minecraft.getWindow().getGuiScaledWidth(); }
    private double py(double y) { return y * minecraft.getWindow().getHeight() / minecraft.getWindow().getGuiScaledHeight(); }

    @Override
    public void mouseMoved(double x, double y) { if (stage != null) stage.mouseMoved(px(x), py(y)); }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean twice) {
        if (stage != null) stage.mousePressed(px(event.x()), py(event.y()), event.button());
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (stage != null) stage.mouseReleased(px(event.x()), py(event.y()), event.button());
        return true;
    }

    @Override
    public boolean mouseScrolled(double x, double y, double sideways, double amount) {
        if (stage != null) stage.wheel(px(x), py(y), amount, minecraft.hasControlDown(), minecraft.hasShiftDown());
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        String key = switch (event.key()) {
            case GLFW.GLFW_KEY_SPACE -> "SPACE";
            case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> "ENTER";
            case GLFW.GLFW_KEY_ESCAPE -> "ESCAPE";
            case GLFW.GLFW_KEY_BACKSPACE -> "BACK";
            case GLFW.GLFW_KEY_DELETE -> "DELETE";
            case GLFW.GLFW_KEY_LEFT -> "LEFT";
            case GLFW.GLFW_KEY_RIGHT -> "RIGHT";
            case GLFW.GLFW_KEY_UP -> "UP";
            case GLFW.GLFW_KEY_DOWN -> "DOWN";
            case GLFW.GLFW_KEY_HOME -> "HOME";
            case GLFW.GLFW_KEY_END -> "END";
            default -> event.key() >= '0' && event.key() <= '9' || event.key() >= 'A' && event.key() <= 'Z' ? String.valueOf((char) event.key()) : null;
        };
        if (key == null || stage == null) return false;
        stage.key(key, event.hasControlDown(), event.hasShiftDown());
        return true;
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        if (stage != null && event.codepoint() >= 32 && event.codepoint() != 127) stage.typed(event.codepointAsString());
        return true;
    }

    @Override
    public void onFilesDrop(List<Path> files) { if (stage != null) stage.post(() -> stage.studio().drop(files)); }

    @Override
    public boolean shouldCloseOnEsc() { return false; }

    // ---- what the studio asks for, from its own thread ----

    @Override
    public String clipboard() { return minecraft.submit(() -> minecraft.keyboardHandler.getClipboard()).join(); }

    @Override
    public void chooseFiles(String kind, Consumer<List<Path>> then) {
        String[] endings = switch (kind) {
            case "sound" -> new String[]{"mp3", "wav", "ogg", "m4a", "flac", "aac", "opus", "wma"};
            case "captions" -> new String[]{"srt"};
            default -> new String[]{"mp4", "mov", "mkv", "webm", "avi", "m4v", "wmv", "png", "jpg", "jpeg", "webp", "bmp", "gif", "mp3", "wav", "ogg", "m4a"};
        };
        fileWindow(() -> {
            String chosen;
            try (MemoryStack stack = MemoryStack.stackPush()) {
                var filters = stack.mallocPointer(endings.length);
                for (String ending : endings) filters.put(stack.UTF8("*." + ending));
                chosen = TinyFileDialogs.tinyfd_openFileDialog("Laqta", null, filters.flip(), null, true);
            }
            if (chosen != null) then.accept(Arrays.stream(chosen.split("\\|")).map(Path::of).toList());
        });
    }

    @Override
    public void chooseFolder(Path now, Consumer<Path> then) {
        fileWindow(() -> {
            String chosen = TinyFileDialogs.tinyfd_selectFolderDialog("Laqta", now.toString());
            if (chosen != null) then.accept(Path.of(chosen));
        });
    }

    /** The system's file window blocks its thread, so it gets its own. */
    private static void fileWindow(Runnable task) {
        Thread thread = new Thread(task, "laqta-file-window");
        thread.setDaemon(true);
        thread.start();
    }

    @Override
    public void close() {
        minecraft.execute(() -> {
            if (minecraft.screen == this) minecraft.setScreen(parent);
        });
    }

    @Override
    public void openKeys() { minecraft.execute(() -> minecraft.setScreen(new KeyBindsScreen(this, minecraft.options))); }
}
