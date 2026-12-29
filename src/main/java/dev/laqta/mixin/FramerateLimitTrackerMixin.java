package dev.laqta.mixin;

import com.mojang.blaze3d.platform.FramerateLimitTracker;
import dev.laqta.gui.StudioScreen;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(FramerateLimitTracker.class)
abstract class FramerateLimitTrackerMixin {
    /** Editing needs no hundreds of frames per second. */
    @Inject(method = "getFramerateLimit", at = @At("RETURN"), cancellable = true)
    private void laqta$calmWhileEditing(CallbackInfoReturnable<Integer> info) {
        if (info.getReturnValue() > 60 && Minecraft.getInstance().screen instanceof StudioScreen) info.setReturnValue(60);
    }
}
