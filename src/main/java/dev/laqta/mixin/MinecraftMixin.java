package dev.laqta.mixin;

import com.mojang.blaze3d.pipeline.RenderTarget;
import dev.laqta.Laqta;
import dev.laqta.game.GameRecorder;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
abstract class MinecraftMixin {
    @Shadow
    public abstract RenderTarget getMainRenderTarget();

    /** The world, the HUD and any open menu are all in the picture here, just before it is shown. */
    @Inject(method = "runTick", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/pipeline/RenderTarget;blitToScreen()V"))
    private void laqta$captureFrame(boolean advance, CallbackInfo info) {
        GameRecorder recorder = Laqta.recorder();
        if (recorder != null) recorder.onFrame(this.getMainRenderTarget());
    }
}
