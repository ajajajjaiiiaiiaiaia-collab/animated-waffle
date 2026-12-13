package xyz.stark.client.mixin;

import net.minecraft.client.Camera;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import xyz.stark.client.Zoom;

@Mixin(GameRenderer.class)
public class GameRendererMixin {
    @Inject(method = "getFov", at = @At("RETURN"), cancellable = true)
    private void starkclient$zoom(Camera camera, float partialTick, boolean useSetting,
            CallbackInfoReturnable<Float> cir) {
        // useSetting is false for the hand, which should not be zoomed.
        if (useSetting) cir.setReturnValue(Zoom.apply(cir.getReturnValueF()));
    }
}
