package app.zencii.essentials;

import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.WorldBorder;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

public final class Teleports {

    private final ZenciiPlugin plugin;
    private final Map<UUID, BukkitTask> pending = new HashMap<>();
    private final Map<UUID, Long> rtpUsed = new HashMap<>();
    private final Set<UUID> searching = new HashSet<>();
    final Map<UUID, Location> back = new HashMap<>();

    public Teleports(ZenciiPlugin plugin) {
        this.plugin = plugin;
    }

    /** Bekleme suresiyle isinlar; oyuncu hareket eder veya hasar alirsa iptal olur. */
    public void teleport(Player player, Location target) {
        cancel(player, false);
        int delay = plugin.getConfig().getInt("isinlanma.bekleme-saniye", 3);
        if (delay <= 0 || player.hasPermission("zencii.teleport.aninda")) {
            go(player, target);
            return;
        }
        UUID id = player.getUniqueId();
        plugin.send(player, "<yellow><sn> saniye icinde isinlanacaksin, kipirdama!", ZenciiPlugin.value("sn", delay));
        pending.put(id, plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            pending.remove(id);
            if (player.isOnline()) go(player, target);
        }, delay * 20L));
    }

    private void go(Player player, Location target) {
        player.teleportAsync(target).thenAccept(ok -> plugin.send(player,
                ok ? "<green>Isinlandin." : "<red>Isinlanma basarisiz."));
    }

    public void cancel(Player player, boolean notify) {
        BukkitTask task = pending.remove(player.getUniqueId());
        if (task != null) {
            task.cancel();
            if (notify) plugin.send(player, "<red>Isinlanma iptal edildi.");
        }
    }

    public boolean isPending(Player player) {
        return pending.containsKey(player.getUniqueId());
    }

    public void clearPending() {
        pending.values().forEach(BukkitTask::cancel);
        pending.clear();
    }

    public void forget(Player player) {
        cancel(player, false);
        searching.remove(player.getUniqueId());
        back.remove(player.getUniqueId());
    }

    public void randomTeleport(Player player) {
        World world = player.getWorld();
        if (world.getEnvironment() != World.Environment.NORMAL) {
            plugin.send(player, "<red>/rtp sadece ana dunyada calisir.");
            return;
        }
        UUID id = player.getUniqueId();
        long cooldown = plugin.getConfig().getLong("isinlanma.rtp-cooldown-saniye", 60) * 1000;
        long left = rtpUsed.getOrDefault(id, 0L) + cooldown - System.currentTimeMillis();
        if (left > 0 && !player.hasPermission("zencii.cooldown.bypass")) {
            plugin.send(player, "<red><sn> saniye beklemelisin.", ZenciiPlugin.value("sn", left / 1000 + 1));
            return;
        }
        if (!searching.add(id)) return;
        plugin.send(player, "<yellow>Guvenli bir yer araniyor...");
        search(player, world, 0);
    }

    private void search(Player player, World world, int attempt) {
        if (!player.isOnline() || attempt >= 10) {
            searching.remove(player.getUniqueId());
            if (player.isOnline()) plugin.send(player, "<red>Guvenli yer bulunamadi, tekrar dene.");
            return;
        }
        WorldBorder border = world.getWorldBorder();
        double range = Math.min(border.getSize() / 2 - 20, 10_000);
        int x = (int) (border.getCenter().getX() + ThreadLocalRandom.current().nextDouble(-range, range));
        int z = (int) (border.getCenter().getZ() + ThreadLocalRandom.current().nextDouble(-range, range));

        // Chunk arka planda yuklenir, sunucu takilmaz
        world.getChunkAtAsync(x >> 4, z >> 4).thenAccept(chunk -> {
            Block ground = world.getHighestBlockAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
            Material type = ground.getType();
            boolean safe = type.isSolid() && type != Material.MAGMA_BLOCK && type != Material.CACTUS
                    && type != Material.POWDER_SNOW && type != Material.CAMPFIRE
                    && ground.getRelative(0, 1, 0).isPassable() && !ground.getRelative(0, 1, 0).isLiquid()
                    && ground.getRelative(0, 2, 0).isPassable();
            if (!safe) {
                search(player, world, attempt + 1);
                return;
            }
            searching.remove(player.getUniqueId());
            if (!player.isOnline()) return;
            rtpUsed.put(player.getUniqueId(), System.currentTimeMillis());
            teleport(player, ground.getLocation().add(0.5, 1, 0.5));
        });
    }
}
