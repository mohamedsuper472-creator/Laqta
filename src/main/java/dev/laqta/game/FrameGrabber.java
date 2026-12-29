package dev.laqta.game;

import dev.laqta.capture.CaptureSession;

import com.mojang.blaze3d.opengl.GlStateManager;
import com.mojang.blaze3d.opengl.GlTexture;
import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraft.client.Minecraft;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL21;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL32;

import java.nio.ByteBuffer;

/**
 * Copies finished frames off the graphics card without ever waiting for it.
 *
 * <p>The card shrinks the picture and copies it into a buffer on its own time. A later frame checks
 * whether the copy is done and hands it to the recorder thread. If every buffer is still busy, the
 * video skips a picture; the game does not slow down.
 */
public final class FrameGrabber {
    private static final int BUFFERS = 5;

    private enum State { FREE, COPYING, WITH_RECORDER, RETURNED }

    private static final class Slot {
        int buffer;
        long fence, nanos;
        int cursorX, cursorY;
        volatile State state = State.FREE;
    }

    private final CaptureSession session;
    private final boolean showCursor;
    private final int width, height;
    private final Slot[] slots = new Slot[BUFFERS];
    private final long interval;
    private int sourceFramebuffer, smallFramebuffer, smallRenderbuffer;
    private long nextCapture;

    public FrameGrabber(CaptureSession session, boolean showCursor) {
        this.session = session;
        this.showCursor = showCursor;
        width = session.width;
        height = session.height;
        interval = 1_000_000_000L / session.fps;

        int read = GlStateManager.getFrameBuffer(GL30.GL_READ_FRAMEBUFFER);
        int draw = GlStateManager.getFrameBuffer(GL30.GL_DRAW_FRAMEBUFFER);
        sourceFramebuffer = GlStateManager.glGenFramebuffers();
        smallFramebuffer = GlStateManager.glGenFramebuffers();
        smallRenderbuffer = GL30.glGenRenderbuffers();
        GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, smallRenderbuffer);
        GL30.glRenderbufferStorage(GL30.GL_RENDERBUFFER, GL11.GL_RGBA8, width, height);
        GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, 0);
        GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, smallFramebuffer);
        GL30.glFramebufferRenderbuffer(GL30.GL_DRAW_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL30.GL_RENDERBUFFER, smallRenderbuffer);
        restore(read, draw);
        for (int i = 0; i < BUFFERS; i++) {
            Slot slot = slots[i] = new Slot();
            slot.buffer = GL15.glGenBuffers();
            GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, slot.buffer);
            GL15.glBufferData(GL21.GL_PIXEL_PACK_BUFFER, (long) width * height * 4, GL15.GL_STREAM_READ);
        }
        GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, 0);
    }

    public CaptureSession session() { return session; }

    /** Called once per game frame, after everything including menus has been drawn. */
    public void onFrame(RenderTarget target) {
        collect();
        long now = System.nanoTime();
        if (now < nextCapture || !(target.getColorTexture() instanceof GlTexture texture)) return;
        // Half an interval of tolerance keeps the rhythm even when frames arrive slightly early.
        nextCapture = nextCapture < now - interval ? now + interval - interval / 8 : nextCapture + interval;
        Slot slot = freeSlot();
        if (slot != null) copy(texture, slot, now);
    }

    private Slot freeSlot() {
        for (Slot slot : slots) {
            if (slot.state == State.FREE) return slot;
            if (slot.state == State.RETURNED) {
                unmap(slot);
                return slot;
            }
        }
        return null;
    }

    private void copy(GlTexture texture, Slot slot, long now) {
        int sourceWidth = texture.getWidth(0), sourceHeight = texture.getHeight(0);
        double scale = Math.min((double) width / sourceWidth, (double) height / sourceHeight);
        int w = Math.min(width, (int) Math.round(sourceWidth * scale)), h = Math.min(height, (int) Math.round(sourceHeight * scale));
        if (width - w <= 2) w = width;
        if (height - h <= 2) h = height;
        int x = (width - w) / 2, y = (height - h) / 2;

        int read = GlStateManager.getFrameBuffer(GL30.GL_READ_FRAMEBUFFER);
        int draw = GlStateManager.getFrameBuffer(GL30.GL_DRAW_FRAMEBUFFER);
        GlStateManager._disableScissorTest();
        GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, sourceFramebuffer);
        GL30.glFramebufferTexture2D(GL30.GL_READ_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, texture.glId(), 0);
        GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, smallFramebuffer);
        if (w != width || h != height) {
            GlStateManager._colorMask(true, true, true, true);
            GL11.glClearColor(0, 0, 0, 1);
            GL11.glClear(GL11.GL_COLOR_BUFFER_BIT);
        }
        // Drawn upside down on purpose: OpenGL stores the bottom row first, video wants the top row.
        GL30.glBlitFramebuffer(0, 0, sourceWidth, sourceHeight, x, height - y, x + w, height - y - h,
                GL11.GL_COLOR_BUFFER_BIT, w == sourceWidth && h == sourceHeight ? GL11.GL_NEAREST : GL11.GL_LINEAR);

        GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, smallFramebuffer);
        GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, slot.buffer);
        GL11.glPixelStorei(GL11.GL_PACK_ROW_LENGTH, 0);
        GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 4);
        GL11.glReadPixels(0, 0, width, height, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, 0L);
        GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, 0);
        slot.fence = GL32.glFenceSync(GL32.GL_SYNC_GPU_COMMANDS_COMPLETE, 0);
        restore(read, draw);

        slot.nanos = now;
        slot.cursorX = slot.cursorY = -1;
        Minecraft minecraft = Minecraft.getInstance();
        if (showCursor && !minecraft.mouseHandler.isMouseGrabbed() && minecraft.isWindowActive()) {
            slot.cursorX = Math.max(0, x + (int) (minecraft.mouseHandler.xpos() / minecraft.getWindow().getScreenWidth() * w));
            slot.cursorY = y + (int) (minecraft.mouseHandler.ypos() / minecraft.getWindow().getScreenHeight() * h);
        }
        slot.state = State.COPYING;
    }

    /** Hands over copies the card has finished, oldest first. */
    private void collect() {
        for (Slot slot : slots) if (slot.state == State.RETURNED) unmap(slot);
        while (true) {
            Slot next = null;
            for (Slot slot : slots) {
                if (slot.state == State.COPYING && (next == null || slot.nanos < next.nanos)) next = slot;
            }
            if (next == null) return;
            int status = GL32.glClientWaitSync(next.fence, 0, 0);
            if (status != GL32.GL_ALREADY_SIGNALED && status != GL32.GL_CONDITION_SATISFIED) return;
            GL32.glDeleteSync(next.fence);
            next.fence = 0;
            GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, next.buffer);
            ByteBuffer pixels = GL30.glMapBufferRange(GL21.GL_PIXEL_PACK_BUFFER, 0, (long) width * height * 4, GL30.GL_MAP_READ_BIT);
            GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, 0);
            if (pixels == null) {
                next.state = State.FREE;
                continue;
            }
            Slot slot = next;
            slot.state = State.WITH_RECORDER;
            if (!session.submit(new CaptureSession.Frame(pixels, slot.nanos, slot.cursorX, slot.cursorY, () -> slot.state = State.RETURNED))) {
                unmap(slot);
            }
        }
    }

    private void unmap(Slot slot) {
        GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, slot.buffer);
        GL15.glUnmapBuffer(GL21.GL_PIXEL_PACK_BUFFER);
        GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, 0);
        slot.state = State.FREE;
    }

    /** Frees graphics memory. Returns false while the recorder thread still reads from it. */
    public boolean tryClose() {
        for (Slot slot : slots) if (slot.state == State.WITH_RECORDER) return false;
        for (Slot slot : slots) {
            if (slot.state == State.RETURNED) unmap(slot);
            if (slot.fence != 0) GL32.glDeleteSync(slot.fence);
            GL15.glDeleteBuffers(slot.buffer);
        }
        GlStateManager._glDeleteFramebuffers(sourceFramebuffer);
        GlStateManager._glDeleteFramebuffers(smallFramebuffer);
        GL30.glDeleteRenderbuffers(smallRenderbuffer);
        return true;
    }

    private static void restore(int read, int draw) {
        GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, read);
        GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, draw);
    }
}
