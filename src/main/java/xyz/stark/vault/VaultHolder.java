package xyz.stark.vault;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

import java.util.UUID;

/** One live vault. There is never more than one of these per player. */
final class VaultHolder implements InventoryHolder {

    static final int SIZE = 27;

    final UUID owner;
    private final Inventory inventory;

    /** True while memory holds changes that are not on disk yet. */
    boolean dirty;
    /** True while a flush is already queued for the next tick. */
    boolean flushQueued;

    VaultHolder(UUID owner, Component title) {
        this.owner = owner;
        this.inventory = Bukkit.createInventory(this, SIZE, title);
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }
}
