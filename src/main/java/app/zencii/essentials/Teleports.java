package app.zencii.essentials;

import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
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

    /** type: dunya | nether | end. Hedef dunya ve yaricap config.yml'den okunur. */
    public void randomTeleport(Player player, String type) {
        String path = "rtp.dunyalar." + type + ".";
        World world = rtpWorld(type);
        if (world == null || !plugin.getConfig().getBoolean(path + "aktif", true)) {
            plugin.send(player, "<red>Bu dunya icin rtp kapali.");
            return;
        }
        UUID id = player.getUniqueId();
        long cooldown = plugin.getConfig().getLong("isinlanma.rtp-cooldown-saniye", 60) * 1000;
        long left = rtpUsed.getOrDefault(id, 0L) + cooldown - System.currentTimeMillis();
        if (left > 0 && !player.hasPermission("zencii.cooldown.bypass")) {
            plugin.send(player, "<red><sn> saniye beklemelisin.", ZenciiPlugin.value("sn", left / 1000 + 1));
            return;
        }
        // Yaricap her zaman dunya sinirinin icinde tutulur
        double limit = world.getWorldBorder().getSize() / 2 - 10;
        double max = Math.max(1, Math.min(plugin.getConfig().getDouble(path + "max", 1000), limit));
        double min = Math.max(0, Math.min(plugin.getConfig().getDouble(path + "min", 0), max - 1));
        if (!searching.add(id)) return;
        plugin.send(player, "<yellow>Guvenli bir yer araniyor...");
        search(player, world, min, max, 0);
    }

    private World rtpWorld(String type) {
        String name = plugin.getConfig().getString("rtp.dunyalar." + type + ".dunya", "");
        World world = plugin.getServer().getWorld(name);
        if (world != null) return world;
        World.Environment environment = switch (type) {
            case "nether" -> World.Environment.NETHER;
            case "end" -> World.Environment.THE_END;
            default -> World.Environment.NORMAL;
        };
        return plugin.getServer().getWorlds().stream()
                .filter(w -> w.getEnvironment() == environment).findFirst().orElse(null);
    }

    private void search(Player player, World world, double min, double max, int attempt) {
        if (!player.isOnline() || attempt >= plugin.getConfig().getInt("rtp.deneme", 30)) {
            searching.remove(player.getUniqueId());
            if (player.isOnline()) plugin.send(player, "<red>Guvenli yer bulunamadi, tekrar dene.");
            return;
        }
        // Merkeze uzakligi min ile max arasinda kalan kare halka
        var random = ThreadLocalRandom.current();
        double dx;
        double dz;
        int tries = 0;
        do {
            dx = random.nextDouble(-max, max);
            dz = random.nextDouble(-max, max);
        } while (Math.max(Math.abs(dx), Math.abs(dz)) < min && ++tries < 100);
        Location center = world.getWorldBorder().getCenter();
        int x = (int) Math.floor(center.getX() + dx);
        int z = (int) Math.floor(center.getZ() + dz);

        // Chunk arka planda yuklenir, sunucu takilmaz
        world.getChunkAtAsync(x >> 4, z >> 4).thenAccept(chunk -> {
            Block ground = findGround(world, x, z);
            if (ground == null) {
                search(player, world, min, max, attempt + 1);
                return;
            }
            searching.remove(player.getUniqueId());
            if (!player.isOnline()) return;
            rtpUsed.put(player.getUniqueId(), System.currentTimeMillis());
            teleport(player, ground.getLocation().add(0.5, 1, 0.5));
        });
    }

    private Block findGround(World world, int x, int z) {
        if (world.getEnvironment() != World.Environment.NETHER) {
            Block top = world.getHighestBlockAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
            return isSafe(top) ? top : null;
        }
        // Nether'da tavanin altinda bosluk aranir
        for (int y = 110; y >= 32; y--) {
            Block block = world.getBlockAt(x, y, z);
            if (isSafe(block)) return block;
        }
        return null;
    }

    private static boolean isSafe(Block ground) {
        Material type = ground.getType();
        return type.isSolid() && type != Material.MAGMA_BLOCK && type != Material.CACTUS
                && type != Material.POWDER_SNOW && type != Material.CAMPFIRE
                && type != Material.SOUL_CAMPFIRE && type != Material.BEDROCK
                && isFree(ground.getRelative(0, 1, 0)) && isFree(ground.getRelative(0, 2, 0));
    }

    private static boolean isFree(Block block) {
        return block.isPassable() && !block.isLiquid() && block.getType() != Material.FIRE
                && block.getType() != Material.SOUL_FIRE;
    }
}
