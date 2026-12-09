package xyz.stark.uhc;

import org.bukkit.Bukkit;
import org.bukkit.GameRules;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;
import java.util.stream.Stream;

/** Creates the disposable event world, pre-generates it, finds scatter spots and deletes old worlds. */
final class WorldManager {
    private static final String NAME_PATTERN = "uhc_\\d+";

    private final StarkUHC plugin;
    private final Database db;
    private World world;

    private int pregenTotal;
    private int pregenDone;
    private int pregenNext;
    private int pregenRun;

    WorldManager(StarkUHC plugin, Database db) {
        this.plugin = plugin;
        this.db = db;
    }

    World world() {
        return world;
    }

    boolean isEventWorld(World w) {
        return w != null && w.getName().matches(NAME_PATTERN);
    }

    boolean pregenerating() {
        return pregenTotal > 0 && pregenDone < pregenTotal;
    }

    int pregenPercent() {
        return pregenTotal == 0 ? 0 : (int) (100L * pregenDone / pregenTotal);
    }

    World create() {
        discard();
        World created = null;
        for (int attempt = 0; attempt < 3; attempt++) {
            String name = "uhc_" + System.currentTimeMillis();
            created = new WorldCreator(name)
                    .environment(World.Environment.NORMAL)
                    .seed(ThreadLocalRandom.current().nextLong())
                    .createWorld();
            if (created == null) {
                return null;
            }
            remember(created);
            String biome = created.getBiome(0, 70, 0).getKey().getKey();
            if (!biome.contains("ocean") || attempt == 2) {
                break;
            }
            delete(created); // avoid an event centred on open sea
        }
        world = created;
        configure(world);
        return world;
    }

    private void configure(World w) {
        w.setDifficulty(plugin.settings().difficulty());
        w.setPVP(true);
        w.setGameRule(GameRules.NATURAL_HEALTH_REGENERATION, false);
        w.setGameRule(GameRules.KEEP_INVENTORY, false);
        w.setGameRule(GameRules.SHOW_ADVANCEMENT_MESSAGES, false);
        w.setGameRule(GameRules.SPAWN_PHANTOMS, false);
        w.setGameRule(GameRules.SPAWN_PATROLS, false);
        w.setGameRule(GameRules.SPAWN_WANDERING_TRADERS, false);
        w.setGameRule(GameRules.IMMEDIATE_RESPAWN, true);
        w.setGameRule(GameRules.LOCATOR_BAR, false);
        w.setGameRule(GameRules.ADVANCE_WEATHER, false);
        w.setGameRule(GameRules.ADVANCE_TIME, !plugin.settings().flag("eternal-day"));
        w.setStorm(false);
        w.setTime(1000);
        w.getWorldBorder().setCenter(0.5, 0.5);
        w.getWorldBorder().setSize(plugin.settings().get(Settings.Num.BORDER_SIZE));
        w.getWorldBorder().setDamageBuffer(plugin.settings().borderDamageBuffer());
        w.getWorldBorder().setDamageAmount(plugin.settings().borderDamagePerBlock());
    }

    /** Loads every chunk inside the border a few at a time so the game itself does not lag. */
    void pregenerate(Runnable whenDone) {
        if (world == null || pregenerating()) {
            return;
        }
        int radius = (plugin.settings().get(Settings.Num.BORDER_SIZE) / 2) / 16 + 1;
        List<int[]> chunks = new ArrayList<>();
        for (int x = -radius; x <= radius; x++) {
            for (int z = -radius; z <= radius; z++) {
                chunks.add(new int[]{x, z});
            }
        }
        chunks.sort(Comparator.comparingInt(c -> Math.max(Math.abs(c[0]), Math.abs(c[1]))));
        pregenTotal = chunks.size();
        pregenDone = 0;
        pregenNext = 0;
        int run = ++pregenRun;
        World target = world;
        for (int i = 0; i < 6; i++) {
            pregenStep(target, chunks, run, whenDone);
        }
    }

    private void pregenStep(World target, List<int[]> chunks, int run, Runnable whenDone) {
        if (run != pregenRun || target != world || pregenNext >= chunks.size() || !plugin.isEnabled()) {
            return;
        }
        int[] c = chunks.get(pregenNext++);
        target.getChunkAtAsync(c[0], c[1], true).whenComplete((chunk, error) ->
                // next tick, so already-generated chunks cannot recurse on one stack
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (run != pregenRun) {
                        return;
                    }
                    if (++pregenDone == pregenTotal) {
                        whenDone.run();
                    } else {
                        pregenStep(target, chunks, run, whenDone);
                    }
                }));
    }

    /** Finds a dry, safe surface spot, keeping teams apart. Completes on the main thread. */
    CompletableFuture<Location> findSpot(List<Location> taken, int attempt) {
        World w = world;
        double radius = w.getWorldBorder().getSize() / 2 * 0.9;
        ThreadLocalRandom r = ThreadLocalRandom.current();
        int x = (int) r.nextDouble(-radius, radius);
        int z = (int) r.nextDouble(-radius, radius);
        double minDistance = radius / (Math.sqrt(taken.size() + 4) * (1 + attempt / 10.0));
        if (attempt < 30 && taken.stream().anyMatch(l -> Math.hypot(l.getX() - x, l.getZ() - z) < minDistance)) {
            return findSpot(taken, attempt + 1);
        }
        CompletableFuture<Location> result = new CompletableFuture<>();
        w.getChunkAtAsync(x >> 4, z >> 4, true).whenComplete((chunk, error) -> Bukkit.getScheduler().runTask(plugin, () -> {
            if (w != world) {
                result.cancel(false);
                return;
            }
            Block ground = w.getHighestBlockAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
            Material m = ground.getType();
            boolean safe = error == null && m.isSolid() && m != Material.MAGMA_BLOCK && m != Material.CACTUS
                    && m != Material.POWDER_SNOW;
            if (!safe && attempt < 40) {
                findSpot(taken, attempt + 1).whenComplete((l, e) -> {
                    if (e != null) {
                        result.completeExceptionally(e);
                    } else {
                        result.complete(l);
                    }
                });
                return;
            }
            if (!safe) {
                ground.setType(Material.GLASS);
            }
            Location spot = ground.getLocation().add(0.5, 1, 0.5);
            taken.add(spot);
            result.complete(spot);
        }));
        return result;
    }

    Location center() {
        return new Location(world, 0.5, world.getHighestBlockYAt(0, 0) + 12, 0.5);
    }

    /** Moves anyone left inside out, then unloads and deletes the current event world. */
    void discard() {
        pregenRun++;
        pregenTotal = 0;
        pregenDone = 0;
        if (world != null) {
            World old = world;
            world = null;
            delete(old);
        }
    }

    private void delete(World w) {
        Location safe = Bukkit.getWorlds().get(0).getSpawnLocation();
        for (Player p : new ArrayList<>(w.getPlayers())) {
            p.teleport(safe);
        }
        Path folder = w.getWorldFolder().toPath();
        if (!Bukkit.unloadWorld(w, false)) {
            plugin.getLogger().warning("Could not unload " + w.getName() + "; it will be deleted on next start.");
            return;
        }
        deleteFolder(folder, w.getName());
    }

    private void remember(World w) {
        List<String> list = remembered();
        list.add(w.getWorldFolder().getAbsolutePath());
        db.setValue("worlds", String.join("\n", list));
    }

    private List<String> remembered() {
        String saved = db.value("worlds");
        return saved == null || saved.isEmpty() ? new ArrayList<>() : new ArrayList<>(List.of(saved.split("\n")));
    }

    /** Removes event worlds left behind by a crash or restart. */
    void cleanupLeftovers() {
        for (String path : remembered()) {
            Path folder = Path.of(path);
            Path name = folder.getFileName();
            if (name != null && Bukkit.getWorld(name.toString()) == null) {
                deleteFolder(folder, name.toString());
            }
        }
    }

    /** Only ever deletes a directory whose own name is a generated event world name. */
    private void deleteFolder(Path folder, String worldName) {
        Path last = folder.getFileName();
        if (last == null || !worldName.matches(NAME_PATTERN) || !last.toString().equals(worldName)) {
            plugin.getLogger().warning("Not deleting unexpected world folder: " + folder);
            return;
        }
        try {
            if (Files.isDirectory(folder)) {
                try (Stream<Path> walk = Files.walk(folder)) {
                    for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) {
                        Files.delete(p);
                    }
                }
            }
            List<String> list = remembered();
            list.removeIf(s -> s.endsWith(worldName));
            db.setValue("worlds", list.isEmpty() ? null : String.join("\n", list));
        } catch (IOException e) {
            plugin.getLogger().log(Level.WARNING, "Could not delete " + folder, e);
        }
    }
}
