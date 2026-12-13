package xyz.stark.client;

import java.util.function.Function;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

/** One movable element: where vanilla draws it, plus the user's changes. */
public class HudItem {
    public record Box(float x, float y, float w, float h) {
        public boolean contains(double mx, double my) {
            return mx >= x && mx <= x + w && my >= y && my <= y + h;
        }
    }

    public static final class State {
        public float dx, dy;
        public float scale = 1f;
        public boolean hidden;
        public boolean noBackground;
        public int textColor = 0xFFFFFF;
        public int bgColor = 0x000000;
        public int bgAlpha = 40;
        public boolean rainbow;
        public boolean noShadow;
        public boolean noLabel;
        public boolean border;
        // Zoom only. zoomLevel is in tenths: 40 = 4.0x.
        public int zoomLevel = 40;
        public int zoomSpeed = 5;
        public boolean zoomToggle;
        public boolean zoomNoSmooth;
        public boolean zoomNoScroll;
        public boolean zoomKeepSensitivity;
        public boolean zoomCinematic;
        public boolean noIndicator;
        // Toggle sprint only.
        public boolean sprintOn = true;
        public boolean sprintShowOff;
        // Coordinates only.
        public boolean coordsLines = true;
        public boolean coordsDecimals;
        public boolean coordsNoDirection;
        public boolean coordsBiome;
        public boolean coordsNether;
    }

    public final String key;
    public final String name;
    public final Identifier vanillaId;
    private final Function<Minecraft, Box> base;
    public State state = new State();
    public ItemStack icon = ItemStack.EMPTY;

    public HudItem(String key, String name, Identifier vanillaId, Function<Minecraft, Box> base) {
        this.key = key;
        this.name = name;
        this.vanillaId = vanillaId;
        this.base = base;
    }

    public Box base(Minecraft mc) {
        return base.apply(mc);
    }

    /** The box after moving and scaling (scaled around its own center). */
    public Box current(Minecraft mc) {
        Box b = base(mc);
        float w = b.w() * state.scale;
        float h = b.h() * state.scale;
        return new Box(b.x() + b.w() / 2 + state.dx - w / 2, b.y() + b.h() / 2 + state.dy - h / 2, w, h);
    }
}
