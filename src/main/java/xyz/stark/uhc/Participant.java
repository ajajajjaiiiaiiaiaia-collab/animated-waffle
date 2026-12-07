package xyz.stark.uhc;

import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.Bukkit;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** A registered contestant of the current event. */
final class Participant {
    final UUID id;
    final String name;
    Team team;
    boolean alive = true;
    int kills;
    int diamonds;

    /** Set while the player is disconnected mid-game. */
    long offlineSince;
    Location logoutLocation;
    final List<ItemStack> logoutItems = new ArrayList<>();

    UUID lastAttacker;
    long lastAttackedAt;
    long protectedUntil;
    UUID lastTarget;
    long lastHitAt;

    Participant(UUID id, String name) {
        this.id = id;
        this.name = name;
    }

    Player player() {
        return Bukkit.getPlayer(id);
    }
}
