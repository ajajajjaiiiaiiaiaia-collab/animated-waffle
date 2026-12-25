package xyz.stark.vault;

import org.bukkit.inventory.ItemStack;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.UUID;

/** Reads and writes one file per player. */
final class VaultStorage {

    private final Path folder;

    VaultStorage(Path folder) throws IOException {
        this.folder = Files.createDirectories(folder);
    }

    /** Returns null for a player who has no vault yet. Throws if the file cannot be read. */
    ItemStack[] load(UUID owner) throws IOException {
        Path file = file(owner);
        if (Files.notExists(file)) {
            return null;
        }
        ItemStack[] items = ItemStack.deserializeItemsFromBytes(Files.readAllBytes(file));
        if (items.length > VaultHolder.SIZE) {
            throw new IOException("Vault file has " + items.length + " slots: " + file);
        }
        return items;
    }

    /** Writes to a temporary file first, so a crash never leaves a half written vault. */
    void save(UUID owner, ItemStack[] items) throws IOException {
        Path target = file(owner);
        Path temp = folder.resolve(owner + ".tmp");
        ByteBuffer data = ByteBuffer.wrap(ItemStack.serializeItemsAsBytes(items));
        try (FileChannel channel = FileChannel.open(temp, StandardOpenOption.CREATE,
                StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)) {
            while (data.hasRemaining()) {
                channel.write(data);
            }
            channel.force(true);
        }
        Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }

    /** Removes the vault file of a player. Missing files are fine. */
    void delete(UUID owner) throws IOException {
        Files.deleteIfExists(file(owner));
        Files.deleteIfExists(folder.resolve(owner + ".tmp"));
    }

    private Path file(UUID owner) {
        return folder.resolve(owner + ".dat");
    }
}
