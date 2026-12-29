package dev.laqta.mixin;

import dev.laqta.gui.StudioScreen;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
abstract class GameRendererMixin {
    /** The studio covers the whole world, so the graphics card does not have to draw it. */
    @Inject(method = "renderLevel", at = @At("HEAD"), cancellable = true)
    private void laqta$skipHiddenWorld(DeltaTracker delta, CallbackInfo info) {
        if (Minecraft.getInstance().screen instanceof StudioScreen) info.cancel();
    }
}
