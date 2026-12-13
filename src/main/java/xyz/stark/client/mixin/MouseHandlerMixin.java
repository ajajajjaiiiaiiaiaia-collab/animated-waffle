package xyz.stark.client.mixin;

import net.minecraft.client.MouseHandler;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import xyz.stark.client.Zoom;

@Mixin(MouseHandler.class)
public class MouseHandlerMixin {
    @Inject(method = "onScroll", at = @At("HEAD"), cancellable = true)
    private void starkclient$zoomScroll(long window, double x, double y, CallbackInfo ci) {
        if (Zoom.scroll(y)) ci.cancel();
    }

    @Redirect(method = "turnPlayer",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;turn(DD)V"))
    private void starkclient$zoomSensitivity(LocalPlayer player, double yaw, double pitch) {
        double factor = Zoom.sensitivity();
        player.turn(yaw * factor, pitch * factor);
    }
}
