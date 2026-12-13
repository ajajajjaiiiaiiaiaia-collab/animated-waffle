package xyz.stark.client;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;

/** Zoom state shared by the key binding and the mixins. */
public final class Zoom {
    public static KeyMapping key;
    private static boolean toggled;
    private static boolean wasActive;
    private static boolean previousCinematic;
    private static float level = 4f;   // target magnification
    private static float current = 1f; // magnification drawn this frame
    private static long lastFrame;

    public static float level() {
        return level;
    }

    public static boolean active() {
        Minecraft mc = Minecraft.getInstance();
        HudItem.State s = HudItems.ZOOM.state;
        if (s.hidden || mc.screen != null) return false;
        return s.zoomToggle ? toggled : key.isDown();
    }

    public static void tick() {
        while (key.consumeClick()) toggled = !toggled;
        update();
    }

    private static void update() {
        Minecraft mc = Minecraft.getInstance();
        HudItem.State s = HudItems.ZOOM.state;
        boolean active = active();
        if (active && !wasActive) {
            level = s.zoomLevel / 10f;
            previousCinematic = mc.options.smoothCamera;
            if (s.zoomCinematic) mc.options.smoothCamera = true;
        } else if (!active && wasActive) {
            mc.options.smoothCamera = previousCinematic;
        }
        if (!active) level = s.zoomLevel / 10f;
        wasActive = active;
    }

    /** Called for every frame's world field of view. */
    public static float apply(float fov) {
        update();
        HudItem.State s = HudItems.ZOOM.state;
        float target = wasActive ? level : 1f;
        long now = System.nanoTime();
        float seconds = Math.min(0.1f, (now - lastFrame) / 1_000_000_000f);
        lastFrame = now;
        if (s.zoomNoSmooth) current = target;
        else current += (target - current) * (1f - (float) Math.exp(-seconds * s.zoomSpeed * 3f));
        return fov / current;
    }

    /** Returns true when the wheel was used for zooming, so the hotbar stays put. */
    public static boolean scroll(double amount) {
        if (!wasActive || HudItems.ZOOM.state.zoomNoScroll || amount == 0) return false;
        level = Math.max(1.5f, Math.min(50f, level * (amount > 0 ? 1.2f : 1f / 1.2f)));
        return true;
    }

    public static double sensitivity() {
        return wasActive && !HudItems.ZOOM.state.zoomKeepSensitivity ? 1.0 / current : 1.0;
    }

    private Zoom() {}
}
