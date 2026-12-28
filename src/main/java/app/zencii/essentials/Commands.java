package app.zencii.essentials;

import net.kyori.adventure.text.Component;
import org.bukkit.*;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.Attribute;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.permissions.PermissionAttachmentInfo;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

import static app.zencii.essentials.ZenciiPlugin.player;
import static app.zencii.essentials.ZenciiPlugin.value;

public final class Commands implements TabExecutor {

    private static final Pattern NAME = Pattern.compile("[a-zA-Z0-9_-]{1,16}");

    private record Request(UUID from, boolean here, long expires) {}

    private final ZenciiPlugin plugin;
    private final Map<UUID, Request> requests = new HashMap<>();
    private final Map<UUID, UUID> lastMessage = new HashMap<>();
    private final Set<UUID> spies = new HashSet<>();
    final Set<UUID> god = new HashSet<>();
    final Set<UUID> afk = new HashSet<>();
    final Map<UUID, Long> activity = new ConcurrentHashMap<>();

    public Commands(ZenciiPlugin plugin) {
        this.plugin = plugin;
    }

    private void msg(CommandSender to, String mini, net.kyori.adventure.text.minimessage.tag.resolver.TagResolver... r) {
        plugin.send(to, mini, r);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String name = command.getName().toLowerCase(Locale.ROOT);
        // Konsoldan da calisabilen komutlar
        switch (name) {
            case "zencii" -> {
                plugin.reload();
                msg(sender, "<green>Ayarlar yeniden yuklendi.");
                return true;
            }
            case "duyuru" -> {
                if (args.length == 0) msg(sender, "<red>/duyuru <mesaj>");
                else plugin.broadcast("<gold><bold>DUYURU</bold></gold> <white><m>", value("m", String.join(" ", args)));
                return true;
            }
            case "eco" -> { eco(sender, args); return true; }
            case "mute" -> { mute(sender, args); return true; }
            case "unmute" -> {
                OfflinePlayer target = offline(sender, args);
                if (target != null) {
                    plugin.data().setMute(target.getUniqueId(), 0);
                    msg(sender, "<green>Susturma kaldirildi.");
                }
                return true;
            }
            case "seen" -> { seen(sender, args); return true; }
            case "baltop" -> { baltop(sender); return true; }
            case "istatistik" -> { stats(sender); return true; }
            case "online" -> {
                msg(sender, "<green>Online (<n>): <white><liste>", value("n", Bukkit.getOnlinePlayers().size()),
                        value("liste", String.join(", ", Bukkit.getOnlinePlayers().stream().map(Player::getName).toList())));
                return true;
            }
            case "kurallar" -> {
                msg(sender, "<gold><bold>Sunucu Kurallari");
                plugin.getConfig().getStringList("kurallar").forEach(line -> sender.sendMessage(ZenciiPlugin.MM.deserialize(line)));
                return true;
            }
            case "site" -> {
                String site = plugin.getConfig().getString("site", "zencii.vercel.app");
                sender.sendMessage(plugin.prefixed("<aqua>Sitemiz: <white><s>", value("s", site))
                        .clickEvent(net.kyori.adventure.text.event.ClickEvent.openUrl("https://" + site)));
                return true;
            }
            case "yardim" -> { help(sender); return true; }
            default -> { }
        }

        if (!(sender instanceof Player p)) {
            msg(sender, "<red>Bu komutu sadece oyuncular kullanabilir.");
            return true;
        }
        UUID id = p.getUniqueId();
        switch (name) {
            case "spawn" -> goTo(p, "spawn", "<red>Spawn henuz ayarlanmamis. (/setspawn)");
            case "setspawn" -> {
                Location loc = p.getLocation();
                if (loc.getWorld().getEnvironment() != World.Environment.NORMAL) {
                    msg(p, "<red>Spawn sadece ana dunyada ayarlanabilir.");
                } else if (!loc.getWorld().getWorldBorder().isInside(loc)) {
                    msg(p, "<red>Dunya sinirinin disindasin.");
                } else {
                    plugin.data().setLocation("spawn", loc);
                    loc.getWorld().setSpawnLocation(loc);
                    msg(p, "<green>Spawn ayarlandi. Oyuncular artik burada dogacak.");
                }
            }
            case "sethome" -> setHome(p, args);
            case "home" -> {
                List<String> homes = plugin.data().keys("home." + id);
                String home = args.length > 0 ? args[0].toLowerCase(Locale.ROOT)
                        : homes.size() == 1 ? homes.get(0) : "ev";
                goTo(p, "home." + id + "." + safe(home), "<red>Boyle bir evin yok. /homes");
            }
            case "delhome" -> {
                String path = "home." + id + "." + safe(args.length > 0 ? args[0] : "ev");
                if (plugin.data().getLocation(path) == null) msg(p, "<red>Boyle bir evin yok.");
                else {
                    plugin.data().setLocation(path, null);
                    msg(p, "<green>Ev silindi.");
                }
            }
            case "homes" -> msg(p, "<green>Evlerin: <white><l>",
                    value("l", String.join(", ", plugin.data().keys("home." + id))));
            case "setwarp", "delwarp" -> {
                if (args.length != 1 || !NAME.matcher(args[0]).matches()) {
                    msg(p, "<red>/<k> <isim>", value("k", name));
                } else {
                    boolean set = name.equals("setwarp");
                    plugin.data().setLocation("warp." + args[0].toLowerCase(Locale.ROOT), set ? p.getLocation() : null);
                    msg(p, set ? "<green>Warp kaydedildi." : "<green>Warp silindi.");
                }
            }
            case "warp" -> {
                if (args.length == 0) listWarps(p);
                else goTo(p, "warp." + safe(args[0]), "<red>Boyle bir warp yok.");
            }
            case "warps" -> listWarps(p);
            case "tpa", "tpahere" -> request(p, args, name.equals("tpahere"));
            case "tpaccept" -> answer(p, true);
            case "tpdeny" -> answer(p, false);
            case "tpacancel" -> {
                boolean removed = requests.values().removeIf(r -> r.from().equals(id));
                msg(p, removed ? "<green>Istek iptal edildi." : "<red>Bekleyen istegin yok.");
            }
            case "tptoggle" -> toggle(p, "tpkapali." + id, "<red>TPA istekleri kapatildi.", "<green>TPA istekleri acildi.");
            case "tphere" -> {
                Player t = online(p, args);
                if (t != null) t.teleportAsync(p.getLocation());
            }
            case "back" -> {
                Location loc = plugin.teleports().back.get(id);
                if (loc == null) msg(p, "<red>Donulecek bir yer yok.");
                else plugin.teleports().teleport(p, loc);
            }
            case "rtp" -> {
                String type = args.length == 0 ? "dunya" : switch (args[0].toLowerCase(Locale.ROOT)) {
                    case "dunya", "overworld" -> "dunya";
                    case "nether" -> "nether";
                    case "end" -> "end";
                    default -> null;
                };
                if (type == null) msg(p, "<red>/rtp [dunya|nether|end]");
                else plugin.teleports().randomTeleport(p, type);
            }
            case "ecsee" -> {
                Player t = online(p, args);
                if (t != null) p.openInventory(t.getEnderChest());
            }
            case "balance" -> {
                if (!economy(p)) return true;
                OfflinePlayer t = args.length > 0 ? offline(p, args) : p;
                if (t != null) msg(p, "<green><o> bakiyesi: <gold><m>",
                        value("o", t.getName()), value("m", money(plugin.data().balance(t.getUniqueId()))));
            }
            case "pay" -> pay(p, args);
            case "msg" -> {
                if (args.length < 2) msg(p, "<red>/msg <oyuncu> <mesaj>");
                else {
                    Player t = online(p, args);
                    if (t != null) direct(p, t, String.join(" ", Arrays.copyOfRange(args, 1, args.length)));
                }
            }
            case "reply" -> {
                UUID last = lastMessage.get(id);
                Player t = last == null ? null : Bukkit.getPlayer(last);
                if (t == null || !p.canSee(t)) msg(p, "<red>Cevap verilecek kimse yok.");
                else if (args.length == 0) msg(p, "<red>/r <mesaj>");
                else direct(p, t, String.join(" ", args));
            }
            case "ignore" -> {
                Player t = online(p, args);
                if (t == null || t.equals(p)) return true;
                boolean added = plugin.data().toggleIgnore(id, t.getUniqueId());
                msg(p, added ? "<yellow>Oyuncu engellendi." : "<green>Engel kaldirildi.");
            }
            case "socialspy" -> {
                boolean on = !spies.remove(id);
                if (on) spies.add(id);
                msg(p, on ? "<green>SocialSpy acik." : "<red>SocialSpy kapali.");
            }
            case "heal" -> {
                Player t = args.length > 0 ? online(p, args) : p;
                if (t == null) return true;
                AttributeInstance max = t.getAttribute(Attribute.MAX_HEALTH);
                if (max != null && !t.isDead()) t.setHealth(max.getValue());
                t.setFoodLevel(20);
                t.setFireTicks(0);
                msg(t, "<green>Iyilestirildin.");
            }
            case "feed" -> {
                Player t = args.length > 0 ? online(p, args) : p;
                if (t == null) return true;
                t.setFoodLevel(20);
                t.setSaturation(10);
                msg(t, "<green>Doyuruldun.");
            }
            case "fly" -> {
                Player t = args.length > 0 ? online(p, args) : p;
                if (t == null) return true;
                boolean on = !t.getAllowFlight();
                t.setAllowFlight(on);
                if (!on) t.setFlying(false);
                msg(t, on ? "<green>Ucus acildi." : "<red>Ucus kapatildi.");
            }
            case "god" -> {
                boolean on = !god.remove(id);
                if (on) god.add(id);
                msg(p, on ? "<green>Olumsuzluk acik." : "<red>Olumsuzluk kapali.");
            }
            case "speed" -> speed(p, args);
            case "gm" -> {
                GameMode mode = args.length == 0 ? null : switch (args[0].toLowerCase(Locale.ROOT)) {
                    case "0", "s", "survival" -> GameMode.SURVIVAL;
                    case "1", "c", "creative" -> GameMode.CREATIVE;
                    case "2", "a", "adventure" -> GameMode.ADVENTURE;
                    case "3", "sp", "spectator" -> GameMode.SPECTATOR;
                    default -> null;
                };
                if (mode == null) msg(p, "<red>/gm <0|1|2|3>");
                else {
                    p.setGameMode(mode);
                    msg(p, "<green>Oyun modu degisti.");
                }
            }
            case "gunduz" -> { p.getWorld().setTime(1000); msg(p, "<green>Gunduz oldu."); }
            case "gece" -> { p.getWorld().setTime(14000); msg(p, "<green>Gece oldu."); }
            case "gunes" -> {
                p.getWorld().setStorm(false);
                p.getWorld().setThundering(false);
                msg(p, "<green>Hava acildi.");
            }
            case "invsee" -> {
                Player t = online(p, args);
                if (t != null) p.openInventory(t.getInventory());
            }
            case "enderchest" -> p.openInventory(p.getEnderChest());
            case "craft" -> p.openWorkbench(null, true);
            case "cop" -> p.openInventory(Bukkit.createInventory(null, 36, Component.text("Cop Kutusu")));
            case "hat" -> {
                ItemStack hand = p.getInventory().getItemInMainHand();
                ItemStack helmet = p.getInventory().getHelmet();
                if (hand.getType().isAir()) msg(p, "<red>Elinde esya yok.");
                else if (helmet != null && helmet.containsEnchantment(org.bukkit.enchantments.Enchantment.BINDING_CURSE)) {
                    msg(p, "<red>Lanetli baslik cikarilamaz.");
                } else {
                    p.getInventory().setHelmet(hand);
                    p.getInventory().setItemInMainHand(helmet);
                    msg(p, "<green>Sapkani taktin.");
                }
            }
            case "repair" -> {
                ItemStack hand = p.getInventory().getItemInMainHand();
                ItemMeta meta = hand.getItemMeta();
                if (meta instanceof Damageable damageable && damageable.hasDamage()) {
                    damageable.setDamage(0);
                    hand.setItemMeta(meta);
                    msg(p, "<green>Tamir edildi.");
                } else msg(p, "<red>Tamir edilecek bir sey yok.");
            }
            case "temizle" -> {
                if (args.length == 1 && args[0].equalsIgnoreCase("onayla")) {
                    p.getInventory().clear();
                    msg(p, "<green>Envanterin temizlendi.");
                } else msg(p, "<red>Envanterin SILINECEK. Onaylamak icin: /temizle onayla");
            }
            case "kit" -> kit(p, args);
            case "afk" -> setAfk(p, !afk.contains(id));
            case "ping" -> msg(p, "<green>Ping: <white><n> ms", value("n", p.getPing()));
            case "playtime" -> {
                long minutes = p.getStatistic(Statistic.PLAY_ONE_MINUTE) / 1200;
                msg(p, "<green>Oynama suren: <white><s> saat <d> dakika", value("s", minutes / 60), value("d", minutes % 60));
            }
            default -> { }
        }
        return true;
    }

    // ---- Yardimcilar ----
    private Player online(CommandSender sender, String[] args) {
        Player target = args.length == 0 ? null : Bukkit.getPlayerExact(args[0]);
        if (target == null || (sender instanceof Player p && !p.canSee(target))) {
            msg(sender, "<red>Oyuncu bulunamadi.");
            return null;
        }
        return target;
    }

    private OfflinePlayer offline(CommandSender sender, String[] args) {
        OfflinePlayer target = null;
        if (args.length > 0) {
            target = Bukkit.getPlayerExact(args[0]);
            if (target == null) target = Bukkit.getOfflinePlayerIfCached(args[0]);
        }
        if (target == null) msg(sender, "<red>Oyuncu bulunamadi.");
        return target;
    }

    private static String safe(String input) {
        return NAME.matcher(input).matches() ? input.toLowerCase(Locale.ROOT) : "_gecersiz_";
    }

    private void goTo(Player p, String path, String missing) {
        Location loc = plugin.data().getLocation(path);
        if (loc == null) msg(p, missing);
        else plugin.teleports().teleport(p, loc);
    }

    private void listWarps(Player p) {
        msg(p, "<green>Warplar: <white><l>", value("l", String.join(", ", plugin.data().keys("warp"))));
    }

    private void toggle(Player p, String path, String onText, String offText) {
        boolean now = !plugin.data().getBoolean(path);
        plugin.data().set(path, now ? true : null);
        msg(p, now ? onText : offText);
    }

    private void setHome(Player p, String[] args) {
        String home = args.length > 0 ? args[0].toLowerCase(Locale.ROOT) : "ev";
        if (!NAME.matcher(home).matches()) {
            msg(p, "<red>Ev adi sadece harf, rakam, _ ve - icerebilir (en fazla 16).");
            return;
        }
        int limit = plugin.getConfig().getInt("ev.varsayilan-limit", 3);
        for (PermissionAttachmentInfo info : p.getEffectivePermissions()) {
            String perm = info.getPermission();
            if (info.getValue() && perm.startsWith("zencii.home.limit.")) {
                try {
                    limit = Math.max(limit, Integer.parseInt(perm.substring("zencii.home.limit.".length())));
                } catch (NumberFormatException ignored) {
                    // sayi olmayan izin yok sayilir
                }
            }
        }
        List<String> homes = plugin.data().keys("home." + p.getUniqueId());
        if (!homes.contains(home) && homes.size() >= limit) {
            msg(p, "<red>Ev limitin dolu (<n>).", value("n", limit));
            return;
        }
        plugin.data().setLocation("home." + p.getUniqueId() + "." + home, p.getLocation());
        msg(p, "<green>Ev kaydedildi: <white><e>", value("e", home));
    }

    private boolean ignores(Player receiver, UUID sender) {
        return plugin.data().isIgnoring(receiver.getUniqueId(), sender);
    }

    private void request(Player p, String[] args, boolean here) {
        Player t = online(p, args);
        if (t == null) return;
        if (t.equals(p)) { msg(p, "<red>Kendine istek atamazsin."); return; }
        if (plugin.data().getBoolean("tpkapali." + t.getUniqueId()) || ignores(t, p.getUniqueId())) {
            msg(p, "<red>Bu oyuncu istek kabul etmiyor.");
            return;
        }
        long seconds = plugin.getConfig().getLong("isinlanma.tpa-sure-saniye", 60);
        requests.put(t.getUniqueId(), new Request(p.getUniqueId(), here, System.currentTimeMillis() + seconds * 1000));
        msg(p, "<green>Istek gonderildi.");
        msg(t, "<yellow><oyuncu> " + (here ? "seni yanina cagiriyor." : "yanina isinlanmak istiyor.")
                + " <green><click:run_command:'/tpaccept'>[KABUL]</click></green>"
                + " <red><click:run_command:'/tpdeny'>[RED]</click></red>", player(p));
    }

    private void answer(Player p, boolean accept) {
        Request r = requests.remove(p.getUniqueId());
        Player from = r == null ? null : Bukkit.getPlayer(r.from());
        if (from == null || System.currentTimeMillis() > r.expires()) {
            msg(p, "<red>Bekleyen istek yok.");
            return;
        }
        if (!accept) {
            msg(p, "<yellow>Istek reddedildi.");
            msg(from, "<red>Istegin reddedildi.");
            return;
        }
        msg(p, "<green>Istek kabul edildi.");
        msg(from, "<green>Istegin kabul edildi.");
        if (r.here()) plugin.teleports().teleport(p, from.getLocation());
        else plugin.teleports().teleport(from, p.getLocation());
    }

    private void mute(CommandSender sender, String[] args) {
        OfflinePlayer target = offline(sender, args);
        if (target == null) return;
        long until = -1;
        if (args.length > 1) {
            try {
                until = System.currentTimeMillis() + Math.max(1, Long.parseLong(args[1])) * 60_000;
            } catch (NumberFormatException e) {
                msg(sender, "<red>/mute <oyuncu> [dakika]");
                return;
            }
        }
        plugin.data().setMute(target.getUniqueId(), until);
        msg(sender, "<green>Oyuncu susturuldu.");
    }

    private void direct(Player from, Player to, String text) {
        if (plugin.data().isMuted(from.getUniqueId())) { msg(from, "<red>Susturuldun."); return; }
        if (ignores(to, from.getUniqueId())) { msg(from, "<red>Mesaj gonderilemedi."); return; }
        var m = value("m", text);
        msg(from, "<gray>[Sen -> <o>] <white><m>", value("o", to.getName()), m);
        msg(to, "<gray>[<o> -> Sen] <white><m>", value("o", from.getName()), m);
        lastMessage.put(from.getUniqueId(), to.getUniqueId());
        lastMessage.put(to.getUniqueId(), from.getUniqueId());
        for (UUID id : spies) {
            Player spy = Bukkit.getPlayer(id);
            if (spy != null && !spy.equals(from) && !spy.equals(to)) {
                msg(spy, "<dark_gray>[Spy] <kim> -> <kime>: <m>", value("kim", from.getName()), value("kime", to.getName()), m);
            }
        }
    }

    // ---- Ekonomi ----
    private boolean economy(CommandSender sender) {
        if (plugin.getConfig().getBoolean("ekonomi.aktif", true)) return true;
        msg(sender, "<red>Ekonomi kapali.");
        return false;
    }

    public String money(double amount) {
        return String.format(Locale.US, "%,.2f", amount) + plugin.getConfig().getString("ekonomi.birim", "₺");
    }

    private Double amount(CommandSender sender, String text, boolean allowZero) {
        try {
            double v = Math.floor(Double.parseDouble(text) * 100) / 100;
            if (Data.valid(v) && (allowZero || v > 0)) return v;
        } catch (NumberFormatException ignored) {
            // asagida hata mesaji verilir
        }
        msg(sender, "<red>Gecersiz miktar.");
        return null;
    }

    private void pay(Player p, String[] args) {
        if (!economy(p)) return;
        if (args.length != 2) { msg(p, "<red>/pay <oyuncu> <miktar>"); return; }
        OfflinePlayer t = offline(p, args);
        if (t == null) return;
        if (t.getUniqueId().equals(p.getUniqueId())) { msg(p, "<red>Kendine para gonderemezsin."); return; }
        Double v = amount(p, args[1], false);
        if (v == null) return;
        if (!plugin.data().withdraw(p.getUniqueId(), v)) { msg(p, "<red>Yetersiz bakiye."); return; }
        plugin.data().deposit(t.getUniqueId(), v);
        msg(p, "<green><o> oyuncusuna <gold><m></gold> gonderdin.", value("o", t.getName()), value("m", money(v)));
        if (t.getPlayer() != null) {
            msg(t.getPlayer(), "<green><o> sana <gold><m></gold> gonderdi.", value("o", p.getName()), value("m", money(v)));
        }
    }

    private void eco(CommandSender sender, String[] args) {
        if (!economy(sender)) return;
        if (args.length != 3) { msg(sender, "<red>/eco <give|take|set> <oyuncu> <miktar>"); return; }
        OfflinePlayer t = offline(sender, new String[]{args[1]});
        if (t == null) return;
        String action = args[0].toLowerCase(Locale.ROOT);
        Double v = amount(sender, args[2], action.equals("set"));
        if (v == null) return;
        UUID id = t.getUniqueId();
        switch (action) {
            case "give" -> plugin.data().deposit(id, v);
            case "take" -> plugin.data().setBalance(id, plugin.data().balance(id) - v);
            case "set" -> plugin.data().setBalance(id, v);
            default -> { msg(sender, "<red>give, take veya set yaz."); return; }
        }
        msg(sender, "<green>Yeni bakiye: <gold><m>", value("m", money(plugin.data().balance(id))));
    }

    private void baltop(CommandSender sender) {
        if (!economy(sender)) return;
        msg(sender, "<gold><bold>En Zenginler");
        int rank = 1;
        for (var entry : plugin.data().top(10)) {
            String n = Bukkit.getOfflinePlayer(entry.getKey()).getName();
            msg(sender, "<yellow><s>. <white><o> <gray>- <gold><m>", value("s", rank++),
                    value("o", n == null ? "?" : n), value("m", money(entry.getValue())));
        }
    }

    private void stats(CommandSender sender) {
        Runtime runtime = Runtime.getRuntime();
        long up = java.lang.management.ManagementFactory.getRuntimeMXBean().getUptime() / 60_000;
        msg(sender, "<gold><bold>Sunucu Istatistikleri");
        msg(sender, "<yellow>TPS: <white><t> <yellow>MSPT: <white><m>",
                value("t", String.format(Locale.US, "%.1f", Math.min(20, Bukkit.getTPS()[0]))),
                value("m", String.format(Locale.US, "%.1f", Bukkit.getAverageTickTime())));
        msg(sender, "<yellow>RAM: <white><k> / <t> MB",
                value("k", (runtime.totalMemory() - runtime.freeMemory()) / 1_048_576),
                value("t", runtime.maxMemory() / 1_048_576));
        msg(sender, "<yellow>Acik kalma: <white><s> saat <d> dakika", value("s", up / 60), value("d", up % 60));
        msg(sender, "<yellow>Online: <white><o>/<max>  <yellow>Kayitli: <white><k>",
                value("o", Bukkit.getOnlinePlayers().size()), value("max", Bukkit.getMaxPlayers()),
                value("k", plugin.data().top(Integer.MAX_VALUE).size()));
        for (World w : Bukkit.getWorlds()) {
            msg(sender, "<aqua><w>: <white><o> oyuncu, <c> chunk, <e> varlik", value("w", w.getName()),
                    value("o", w.getPlayers().size()), value("c", w.getChunkCount()),
                    value("e", w.getEntityCount()));
        }
    }

    // ---- Diger ----
    private void seen(CommandSender sender, String[] args) {
        OfflinePlayer t = offline(sender, args);
        if (t == null) return;
        if (t.getPlayer() != null && (!(sender instanceof Player p) || p.canSee(t.getPlayer()))) {
            msg(sender, "<green><o> su an online.", value("o", t.getName()));
            return;
        }
        long minutes = Math.max(0, (System.currentTimeMillis() - t.getLastSeen()) / 60_000);
        msg(sender, "<green><o> en son <g> gun <s> saat <d> dakika once goruldu.", value("o", t.getName()),
                value("g", minutes / 1440), value("s", minutes / 60 % 24), value("d", minutes % 60));
    }

    private void speed(Player p, String[] args) {
        try {
            int level = Integer.parseInt(args[0]);
            if (level < 1 || level > 10) throw new NumberFormatException();
            if (p.isFlying()) p.setFlySpeed(level / 10f);
            else p.setWalkSpeed(Math.min(1f, 0.2f + (level - 1) * 0.089f));
            msg(p, "<green>Hiz: <n>", value("n", level));
        } catch (ArrayIndexOutOfBoundsException | NumberFormatException e) {
            msg(p, "<red>/speed <1-10> (1 = normal yurume)");
        }
    }

    private void kit(Player p, String[] args) {
        var kits = plugin.getConfig().getConfigurationSection("kitler");
        if (kits == null) { msg(p, "<red>Hic kit yok."); return; }
        if (args.length == 0 || !kits.getKeys(false).contains(args[0])) {
            msg(p, "<green>Kitler: <white><l> <gray>(/kit <isim>)", value("l", String.join(", ", kits.getKeys(false))));
            return;
        }
        String kit = args[0];
        String path = "kit." + p.getUniqueId() + "." + kit;
        long left = plugin.data().getLong(path) - System.currentTimeMillis();
        if (left > 0 && !p.hasPermission("zencii.cooldown.bypass")) {
            msg(p, "<red>Bu kit icin <s> saat <d> dakika beklemelisin.",
                    value("s", left / 3_600_000), value("d", left / 60_000 % 60 + 1));
            return;
        }
        for (String line : kits.getStringList(kit + ".esyalar")) {
            String[] parts = line.split(":");
            Material material = Material.matchMaterial(parts[0]);
            int count = 1;
            try {
                if (parts.length > 1) count = Math.max(1, Integer.parseInt(parts[1]));
            } catch (NumberFormatException e) {
                plugin.getLogger().warning("Kit miktari hatali: " + line);
            }
            if (material == null || !material.isItem()) {
                plugin.getLogger().warning("Kit esyasi hatali: " + line);
                continue;
            }
            p.getInventory().addItem(new ItemStack(material, count)).values()
                    .forEach(rest -> p.getWorld().dropItemNaturally(p.getLocation(), rest));
        }
        plugin.data().set(path, System.currentTimeMillis() + kits.getLong(kit + ".cooldown-saniye") * 1000);
        msg(p, "<green>Kit alindi.");
    }

    public void setAfk(Player p, boolean on) {
        boolean changed = on ? afk.add(p.getUniqueId()) : afk.remove(p.getUniqueId());
        if (!on) activity.put(p.getUniqueId(), System.currentTimeMillis());
        if (changed) plugin.broadcast(on ? "<gray><oyuncu> artik AFK." : "<gray><oyuncu> geri dondu.", player(p));
    }

    public void checkAfk() {
        long limit = plugin.getConfig().getLong("afk.otomatik-dakika", 5) * 60_000;
        if (limit <= 0) return;
        long now = System.currentTimeMillis();
        for (Player p : Bukkit.getOnlinePlayers()) {
            boolean idle = now - activity.getOrDefault(p.getUniqueId(), now) > limit;
            if (idle && !afk.contains(p.getUniqueId())) setAfk(p, true);
        }
    }

    public void forget(UUID id) {
        requests.remove(id);
        requests.values().removeIf(r -> r.from().equals(id));
        lastMessage.remove(id);
        spies.remove(id);
        god.remove(id);
        afk.remove(id);
        activity.remove(id);
    }

    private void help(CommandSender sender) {
        msg(sender, "<gold><bold>Komutlar");
        for (String line : List.of(
                "<yellow>Isinlanma: <gray>/spawn /home /sethome /delhome /homes /warp /tpa /tpahere /tpaccept /tpdeny /back /rtp",
                "<yellow>Ekonomi: <gray>/para /pay /baltop",
                "<yellow>Sohbet: <gray>/msg /r /ignore /afk",
                "<yellow>Araclar: <gray>/kit /craft /ec /cop /hat /temizle",
                "<yellow>Bilgi: <gray>/ping /online /seen /sure /kurallar /site")) {
            sender.sendMessage(ZenciiPlugin.MM.deserialize(line));
        }
    }

    // ---- Tab tamamlama ----
    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        String name = command.getName().toLowerCase(Locale.ROOT);
        List<String> options = null;
        if (sender instanceof Player p && args.length == 1) {
            options = switch (name) {
                case "home", "delhome" -> plugin.data().keys("home." + p.getUniqueId());
                case "warp", "delwarp" -> plugin.data().keys("warp");
                case "kit" -> {
                    var kits = plugin.getConfig().getConfigurationSection("kitler");
                    yield kits == null ? List.of() : new ArrayList<>(kits.getKeys(false));
                }
                default -> null;
            };
        }
        if (name.equals("rtp") && args.length == 1) options = List.of("dunya", "nether", "end");
        if (name.equals("eco") && args.length == 1) options = List.of("give", "take", "set");
        if (options == null) return null; // Bukkit oyuncu isimlerini onerir
        String typed = args[args.length - 1].toLowerCase(Locale.ROOT);
        return options.stream().filter(s -> s.startsWith(typed)).toList();
    }
}
