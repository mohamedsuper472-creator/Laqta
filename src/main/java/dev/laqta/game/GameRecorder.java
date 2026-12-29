package dev.laqta.game;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import dev.laqta.capture.CaptureSession;
import dev.laqta.capture.Recorder;
import dev.laqta.core.Config;
import net.minecraft.client.Minecraft;

import java.io.IOException;
import java.nio.file.Path;

/** Records Minecraft's own picture. Everything here runs on the game thread. */
public final class GameRecorder extends Recorder {
    private static final int MAX_WIDTH = 4096;

    private static final class Grabbing extends Active {
        final FrameGrabber grabber;

        Grabbing(CaptureSession session, boolean cursor) {
            super(session);
            grabber = new FrameGrabber(session, cursor);
        }

        @Override
        protected boolean tryClose() { return grabber.tryClose(); }
    }

    public GameRecorder(Config config, Path dataDir) { super(config, dataDir); }

    @Override
    protected boolean isPlaying() { return Minecraft.getInstance().level != null; }

    @Override
    protected Active open(Path directory) throws IOException {
        RenderTarget target = Minecraft.getInstance().getMainRenderTarget();
        // Windows a pixel or two away from 16:9 count as 16:9, so 1080p is exactly 1920 wide.
        double shape = (double) target.width / target.height;
        if (Math.abs(shape - 16 / 9.0) < 0.005) shape = 16 / 9.0;
        // The game only ever hands over its own pixels. Enlarging happens later, outside the game.
        int height = config.height == 0 ? target.height : Math.min(config.height, target.height);
        int width = Math.max(16, (int) Math.round(shape * height) & ~1);
        height = Math.max(16, height & ~1);
        int videoHeight = config.height == 0 ? height : config.height;
        // H.264 on graphics cards stops at 4096 pixels.
        if (shape * videoHeight > MAX_WIDTH) videoHeight = (int) (MAX_WIDTH / shape);
        int videoWidth = videoHeight == height ? width : Math.max(16, (int) Math.round(shape * videoHeight) & ~1);
        return new Grabbing(new CaptureSession(config, directory, width, height, videoWidth, videoHeight & ~1), config.cursor);
    }

    /** Called right after the game finished drawing a frame, menus included. */
    public void onFrame(RenderTarget target) {
        if (active == null) return;
        ((Grabbing) active).grabber.onFrame(target);
        // Painted after the copy was taken, so the player sees the dot but the video does not.
        if (isRecording() && config.indicator && (System.nanoTime() / 700_000_000L & 1) == 0) drawDot(target);
    }

    private static void drawDot(RenderTarget target) {
        int unit = Math.max(1, target.height / 240);
        int right = target.width - unit * 4, top = target.height - unit * 4;
        int[][] rects = {{1, 0, 4, 6}, {0, 1, 6, 4}};
        for (int[] r : rects) {
            RenderSystem.getDevice().createCommandEncoder().clearColorAndDepthTextures(target.getColorTexture(), 0xFFFF3B3B,
                    target.getDepthTexture(), 1.0, right - 6 * unit + r[0] * unit, top - 6 * unit + r[1] * unit, r[2] * unit, r[3] * unit);
        }
    }
}
