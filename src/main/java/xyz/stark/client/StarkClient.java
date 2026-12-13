package xyz.stark.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

public final class StarkClient implements ClientModInitializer {
    public static KeyMapping editorKey;

    @Override
    public void onInitializeClient() {
        HudItems.load();

        KeyMapping.Category category =
                KeyMapping.Category.register(Identifier.fromNamespaceAndPath("starkclient", "main"));
        editorKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
                "key.starkclient.editor", InputConstants.Type.KEYSYM, InputConstants.KEY_RSHIFT, category));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (editorKey.consumeClick()) {
                if (client.screen == null) client.setScreen(new HudEditorScreen());
            }
        });

        // Wrap every vanilla element with its move / scale / hide transform.
        for (HudItem item : HudItems.ALL) {
            if (item.vanillaId == null) continue;
            HudElementRegistry.replaceElement(item.vanillaId, original -> (graphics, delta) ->
                    transformed(graphics, item, () -> original.render(graphics, delta)));
        }

        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("starkclient", "inventory"),
                (graphics, delta) -> transformed(graphics, HudItems.INVENTORY, () -> drawInventory(graphics)));
    }

    private static void transformed(GuiGraphics graphics, HudItem item, Runnable draw) {
        HudItem.State s = item.state;
        if (s.hidden) return;
        if (s.dx == 0 && s.dy == 0 && s.scale == 1f) {
            draw.run();
            return;
        }
        HudItem.Box b = item.base(Minecraft.getInstance());
        float cx = b.x() + b.w() / 2;
        float cy = b.y() + b.h() / 2;
        graphics.pose().pushMatrix();
        graphics.pose().translate(cx + s.dx, cy + s.dy);
        graphics.pose().scale(s.scale, s.scale);
        graphics.pose().translate(-cx, -cy);
        draw.run();
        graphics.pose().popMatrix();
    }

    private static void drawInventory(GuiGraphics graphics) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        HudItem.Box b = HudItems.INVENTORY.base(mc);
        int left = (int) b.x();
        int top = (int) b.y();
        if (!HudItems.INVENTORY.state.noBackground) {
            graphics.fill(left, top, left + (int) b.w(), top + (int) b.h(), 0x66000000);
        }
        for (int i = 0; i < 27; i++) {
            ItemStack stack = mc.player.getInventory().getItem(i + 9);
            if (stack.isEmpty()) continue;
            int x = left + 2 + (i % 9) * 18;
            int y = top + 2 + (i / 9) * 18;
            graphics.renderItem(stack, x, y);
            graphics.renderItemDecorations(mc.font, stack, x, y);
        }
    }
}
