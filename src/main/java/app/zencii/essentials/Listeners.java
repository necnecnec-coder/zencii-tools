package app.zencii.essentials;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.*;
import org.bukkit.event.world.WorldLoadEvent;

import java.util.UUID;

import static app.zencii.essentials.ZenciiPlugin.player;

public final class Listeners implements Listener {

    private final ZenciiPlugin plugin;

    public Listeners(ZenciiPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        plugin.commands().activity.put(p.getUniqueId(), System.currentTimeMillis());
        plugin.data().createAccount(p.getUniqueId());

        event.joinMessage(ZenciiPlugin.MM.deserialize(
                plugin.getConfig().getString("giris-cikis.giris", ""), player(p)));

        if (!p.hasPlayedBefore()) {
            plugin.broadcast(plugin.getConfig().getString("giris-cikis.ilk-giris", ""), player(p));
            Location spawn = plugin.data().getLocation("spawn");
            if (spawn != null) {
                plugin.getServer().getScheduler().runTask(plugin, () -> {
                    if (p.isOnline()) p.teleportAsync(spawn);
                });
            }
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Player p = event.getPlayer();
        event.quitMessage(ZenciiPlugin.MM.deserialize(
                plugin.getConfig().getString("giris-cikis.cikis", ""), player(p)));
        // Envanterine bakan yetkililerin ekrani kapatilir (esya kopyalanmasin)
        new java.util.ArrayList<>(p.getInventory().getViewers()).forEach(v -> {
            if (!v.equals(p)) v.closeInventory();
        });
        new java.util.ArrayList<>(p.getEnderChest().getViewers()).forEach(v -> {
            if (!v.equals(p)) v.closeInventory();
        });
        plugin.teleports().forget(p);
        plugin.commands().forget(p.getUniqueId());
    }

    // Yatagi veya capasi olmayan herkes spawn'da dogar
    @EventHandler(priority = EventPriority.HIGH)
    public void onRespawn(PlayerRespawnEvent event) {
        if (event.isBedSpawn() || event.isAnchorSpawn()) return;
        Location spawn = plugin.data().getLocation("spawn");
        if (spawn != null) event.setRespawnLocation(spawn);
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        Player p = event.getEntity();
        plugin.teleports().cancel(p, false);
        plugin.teleports().back.put(p.getUniqueId(), p.getLocation());
        plugin.send(p, "<yellow>Oldugun yere donmek icin <white><click:run_command:'/back'>/back</click>");
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        var cause = event.getCause();
        if (cause == PlayerTeleportEvent.TeleportCause.COMMAND || cause == PlayerTeleportEvent.TeleportCause.PLUGIN) {
            plugin.teleports().back.put(event.getPlayer().getUniqueId(), event.getFrom());
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPortal(PlayerPortalEvent event) {
        if (!plugin.getConfig().getBoolean("sinir.aktif", true)
                || !plugin.getConfig().getBoolean("sinir.nether-portal-koruma", true)) return;
        Location from = event.getFrom();
        if (from.getWorld().getEnvironment() != World.Environment.NETHER
                || event.getCause() != PlayerTeleportEvent.TeleportCause.NETHER_PORTAL) return;
        int limit = plugin.netherSafeLimit();
        double x = from.getX() - plugin.getConfig().getDouble("sinir.merkez-x") / 8;
        double z = from.getZ() - plugin.getConfig().getDouble("sinir.merkez-z") / 8;
        if (Math.abs(x) > limit || Math.abs(z) > limit) {
            event.setCancelled(true);
            plugin.send(event.getPlayer(), "<red>Bu portal dunya sinirinin disina cikiyor! "
                    + "Portali -<limit> ile +<limit> arasinda ac.", ZenciiPlugin.value("limit", limit));
        }
    }

    @EventHandler
    public void onWorldLoad(WorldLoadEvent event) {
        plugin.applyBorder(event.getWorld());
    }

    @EventHandler(ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        if (!event.hasChangedBlock()) return;
        Player p = event.getPlayer();
        if (plugin.teleports().isPending(p)) plugin.teleports().cancel(p, true);
        plugin.commands().activity.put(p.getUniqueId(), System.currentTimeMillis());
        if (plugin.commands().afk.contains(p.getUniqueId())) plugin.commands().setAfk(p, false);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player p)) return;
        if (plugin.commands().god.contains(p.getUniqueId())) {
            event.setCancelled(true);
            return;
        }
        if (plugin.teleports().isPending(p) && event.getFinalDamage() > 0) plugin.teleports().cancel(p, true);
    }

    @EventHandler
    public void onCommandUse(PlayerCommandPreprocessEvent event) {
        Player p = event.getPlayer();
        plugin.commands().activity.put(p.getUniqueId(), System.currentTimeMillis());
        if (!event.getMessage().toLowerCase(java.util.Locale.ROOT).startsWith("/afk")) {
            plugin.commands().setAfk(p, false);
        }
    }

    // Sohbet arka plan thread'inde calisir
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onChat(AsyncChatEvent event) {
        Player p = event.getPlayer();
        UUID id = p.getUniqueId();
        plugin.commands().activity.put(id, System.currentTimeMillis());
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (p.isOnline()) plugin.commands().setAfk(p, false);
        });
        if (!plugin.getConfig().getBoolean("sohbet.aktif", true)) return;

        String format = plugin.getConfig().getString("sohbet.format", "<oyuncu>: <mesaj>");
        LuckPermsHook hook = plugin.luckPerms();
        Component prefix = hook == null ? Component.empty() : hook.prefix(p);
        Component suffix = hook == null ? Component.empty() : hook.suffix(p);
        TagResolver fixed = TagResolver.resolver(
                Placeholder.component("prefix", prefix),
                Placeholder.component("suffix", suffix),
                player(p));
        event.renderer((source, name, message, viewer) -> ZenciiPlugin.MM.deserialize(
                format, fixed, Placeholder.component("mesaj", message)));
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onChatFilter(AsyncChatEvent event) {
        Player p = event.getPlayer();
        if (plugin.data().isMuted(p.getUniqueId())) {
            event.setCancelled(true);
            plugin.send(p, "<red>Susturuldun.");
            return;
        }
        event.viewers().removeIf(v -> v instanceof Player o
                && plugin.data().isIgnoring(o.getUniqueId(), p.getUniqueId()));
    }
}
