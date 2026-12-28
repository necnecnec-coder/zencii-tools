package app.zencii.essentials;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.WorldBorder;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.List;

public final class ZenciiPlugin extends JavaPlugin {

    public static final MiniMessage MM = MiniMessage.miniMessage();

    private Data data;
    private Teleports teleports;
    private Commands commands;
    private LuckPermsHook luckPerms;
    private int announceIndex;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        addNewSettings();
        data = new Data(this);
        teleports = new Teleports(this);
        commands = new Commands(this);

        if (getServer().getPluginManager().isPluginEnabled("LuckPerms")) {
            luckPerms = new LuckPermsHook();
        }
        if (getServer().getPluginManager().isPluginEnabled("Vault")
                && getConfig().getBoolean("ekonomi.aktif", true)) {
            VaultEconomy.register(this);
        }

        for (String name : getDescription().getCommands().keySet()) {
            PluginCommand command = getCommand(name);
            if (command != null) {
                command.setExecutor((TabExecutor) commands);
                command.setTabCompleter(commands);
            }
        }
        getServer().getPluginManager().registerEvents(new Listeners(this), this);

        applyBorders();
        startTasks();
    }

    /** Eski config.yml'e sadece yeni rtp ayarlarini ekler, mevcut ayarlara dokunmaz. */
    private void addNewSettings() {
        var defaults = getConfig().getDefaults();
        if (defaults == null || getConfig().isSet("rtp")) return;
        var rtp = defaults.getConfigurationSection("rtp");
        if (rtp == null) return;
        rtp.getValues(true).forEach((key, value) -> {
            if (!(value instanceof org.bukkit.configuration.ConfigurationSection)) {
                getConfig().set("rtp." + key, value);
            }
        });
        saveConfig();
    }

    @Override
    public void onDisable() {
        if (data != null) data.saveNow();
    }

    public void reload() {
        data.saveNow();
        reloadConfig();
        getServer().getScheduler().cancelTasks(this);
        teleports.clearPending();
        applyBorders();
        startTasks();
    }

    private void startTasks() {
        var scheduler = getServer().getScheduler();
        long info = Math.max(1, getConfig().getLong("duyurular.aralik-dakika", 5)) * 1200L;
        long nether = Math.max(1, getConfig().getLong("nether-uyari.aralik-dakika", 10)) * 1200L;

        scheduler.runTaskTimer(this, () -> {
            List<String> list = getConfig().getStringList("duyurular.mesajlar");
            if (list.isEmpty() || Bukkit.getOnlinePlayers().isEmpty()) return;
            broadcast(list.get(announceIndex++ % list.size()));
        }, info, info);

        // Bilgi mesajiyla ayni anda cikmasin diye 30 saniye kaydirildi
        scheduler.runTaskTimer(this, () -> {
            if (Bukkit.getOnlinePlayers().isEmpty()) return;
            broadcast(getConfig().getString("nether-uyari.mesaj", ""),
                    Placeholder.unparsed("limit", String.valueOf(netherSafeLimit())));
        }, nether + 600L, nether);

        scheduler.runTaskTimer(this, commands::checkAfk, 100L, 100L);
        scheduler.runTaskTimer(this, data::saveAsync, 1200L, 1200L);
    }

    public void applyBorders() {
        for (World world : Bukkit.getWorlds()) applyBorder(world);
    }

    public void applyBorder(World world) {
        if (!getConfig().getBoolean("sinir.aktif", true)) return;
        String key = switch (world.getEnvironment()) {
            case NETHER -> "nether";
            case THE_END -> "end";
            default -> "overworld";
        };
        WorldBorder border = world.getWorldBorder();
        border.setCenter(getConfig().getDouble("sinir.merkez-x"), getConfig().getDouble("sinir.merkez-z"));
        border.setSize(Math.max(100, getConfig().getDouble("sinir." + key, 3000)));
    }

    /** Nether koordinati x8 oldugunda overworld sinirinin icinde kalan en uzak deger. */
    public int netherSafeLimit() {
        return (int) (getConfig().getDouble("sinir.overworld", 3000) / 2 / 8);
    }

    public void broadcast(String mini, TagResolver... resolvers) {
        Component message = prefixed(mini, resolvers);
        Bukkit.getOnlinePlayers().forEach(p -> p.sendMessage(message));
        Bukkit.getConsoleSender().sendMessage(message);
    }

    public Component prefixed(String mini, TagResolver... resolvers) {
        return MM.deserialize(getConfig().getString("prefix", "")).append(MM.deserialize(mini, resolvers));
    }

    public void send(CommandSender to, String mini, TagResolver... resolvers) {
        to.sendMessage(prefixed(mini, resolvers));
    }

    public static TagResolver player(Player player) {
        return Placeholder.unparsed("oyuncu", player.getName());
    }

    public static TagResolver value(String name, Object value) {
        return Placeholder.unparsed(name, String.valueOf(value));
    }

    public Data data() { return data; }
    public Teleports teleports() { return teleports; }
    public Commands commands() { return commands; }
    public LuckPermsHook luckPerms() { return luckPerms; }
}
