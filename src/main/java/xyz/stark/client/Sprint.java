package xyz.stark.client;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;

/** Holds the vanilla sprint key down while toggle sprint is on. */
public final class Sprint {
    public static KeyMapping key;
    private static boolean holding;

    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        HudItem.State s = HudItems.SPRINT.state;
        while (key.consumeClick()) {
            if (s.hidden) continue;
            s.sprintOn = !s.sprintOn;
            HudItems.save();
        }
        KeyMapping sprint = mc.options.keySprint;
        if (!s.hidden && s.sprintOn) {
            // Only press when it is up: in vanilla "toggle" mode a second press would switch it off.
            if (mc.player != null && mc.screen == null && !sprint.isDown()) sprint.setDown(true);
            holding = true;
        } else if (holding) {
            holding = false;
            if (mc.options.toggleSprint().get()) {
                if (sprint.isDown()) sprint.setDown(true);
            } else {
                sprint.setDown(false);
            }
        }
    }

    private Sprint() {}
}
