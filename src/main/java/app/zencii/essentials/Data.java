package app.zencii.essentials;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/** Tum veriler bellekte tutulur, diske dakikada bir arka planda yazilir. */
public final class Data {

    private final ZenciiPlugin plugin;
    private final File file;
    private final YamlConfiguration yaml = new YamlConfiguration();
    private final Map<UUID, Double> balances = new ConcurrentHashMap<>();
    private final Map<UUID, Long> mutes = new ConcurrentHashMap<>();
    private final Map<UUID, Set<UUID>> ignores = new ConcurrentHashMap<>();
    private volatile boolean dirty;
    private long version;
    private long written;

    public Data(ZenciiPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "data.yml");
        if (file.exists()) {
            try {
                yaml.load(file);
            } catch (Exception e) {
                // Bozuk dosyanin uzerine bos veri yazilmasin
                throw new IllegalStateException("data.yml okunamadi, dosyayi kontrol et", e);
            }
        }
        ConfigurationSection section = yaml.getConfigurationSection("bakiye");
        if (section != null) {
            for (String key : section.getKeys(false)) {
                balances.put(UUID.fromString(key), section.getDouble(key));
            }
        }
        for (String key : keys("mute")) {
            mutes.put(UUID.fromString(key), yaml.getLong("mute." + key));
        }
        for (String key : keys("engel")) {
            Set<UUID> set = ConcurrentHashMap.newKeySet();
            yaml.getStringList("engel." + key).forEach(s -> set.add(UUID.fromString(s)));
            ignores.put(UUID.fromString(key), set);
        }
    }

    // ---- Susturma ve engel (sohbet thread'inden de okunur) ----
    public boolean isMuted(UUID id) {
        long until = mutes.getOrDefault(id, 0L);
        return until == -1 || until > System.currentTimeMillis();
    }

    /** until: -1 suresiz, 0 kaldir, aksi halde bitis zamani. */
    public void setMute(UUID id, long until) {
        if (until == 0) mutes.remove(id);
        else mutes.put(id, until);
        dirty = true;
    }

    public boolean isIgnoring(UUID receiver, UUID sender) {
        return ignores.getOrDefault(receiver, Set.of()).contains(sender);
    }

    /** @return artik engelliyse true */
    public boolean toggleIgnore(UUID receiver, UUID sender) {
        Set<UUID> set = ignores.computeIfAbsent(receiver, k -> ConcurrentHashMap.newKeySet());
        boolean added = set.add(sender);
        if (!added) set.remove(sender);
        dirty = true;
        return added;
    }

    // ---- Konumlar ----
    public void setLocation(String path, Location loc) {
        if (loc == null) {
            yaml.set(path, null);
        } else {
            yaml.set(path + ".world", loc.getWorld().getName());
            yaml.set(path + ".x", loc.getX());
            yaml.set(path + ".y", loc.getY());
            yaml.set(path + ".z", loc.getZ());
            yaml.set(path + ".yaw", (double) loc.getYaw());
            yaml.set(path + ".pitch", (double) loc.getPitch());
        }
        dirty = true;
    }

    public Location getLocation(String path) {
        String name = yaml.getString(path + ".world");
        if (name == null) return null;
        World world = Bukkit.getWorld(name);
        if (world == null) return null;
        return new Location(world, yaml.getDouble(path + ".x"), yaml.getDouble(path + ".y"),
                yaml.getDouble(path + ".z"), (float) yaml.getDouble(path + ".yaw"),
                (float) yaml.getDouble(path + ".pitch"));
    }

    public List<String> keys(String path) {
        ConfigurationSection section = yaml.getConfigurationSection(path);
        return section == null ? List.of() : new ArrayList<>(section.getKeys(false));
    }

    // ---- Genel degerler ----
    public long getLong(String path) { return yaml.getLong(path); }
    public boolean getBoolean(String path) { return yaml.getBoolean(path); }

    public void set(String path, Object value) {
        yaml.set(path, value);
        dirty = true;
    }

    // ---- Ekonomi ----
    public double balance(UUID id) {
        return balances.getOrDefault(id, plugin.getConfig().getDouble("ekonomi.baslangic", 1000));
    }

    public synchronized void setBalance(UUID id, double amount) {
        balances.put(id, round(Math.max(0, amount)));
        dirty = true;
    }

    public synchronized boolean withdraw(UUID id, double amount) {
        if (!valid(amount) || balance(id) < amount) return false;
        setBalance(id, balance(id) - amount);
        return true;
    }

    public synchronized boolean deposit(UUID id, double amount) {
        if (!valid(amount)) return false;
        setBalance(id, balance(id) + amount);
        return true;
    }

    public synchronized void createAccount(UUID id) {
        if (!balances.containsKey(id)) setBalance(id, balance(id));
    }

    public boolean hasAccount(UUID id) { return balances.containsKey(id); }

    public List<Map.Entry<UUID, Double>> top(int count) {
        return balances.entrySet().stream()
                .sorted(Map.Entry.<UUID, Double>comparingByValue().reversed())
                .limit(count)
                .toList();
    }

    public static boolean valid(double amount) {
        return Double.isFinite(amount) && amount >= 0 && amount <= 1_000_000_000_000d;
    }

    private static double round(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    // ---- Kayit ----
    private String snapshot() {
        yaml.set("bakiye", null);
        balances.forEach((id, value) -> yaml.set("bakiye." + id, value));
        yaml.set("mute", null);
        mutes.forEach((id, until) -> yaml.set("mute." + id, until));
        yaml.set("engel", null);
        ignores.forEach((id, set) -> yaml.set("engel." + id, set.stream().map(UUID::toString).toList()));
        return yaml.saveToString();
    }

    public void saveAsync() {
        if (!dirty) return;
        dirty = false;
        String content = snapshot();
        long v = ++version;
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> write(content, v));
    }

    public void saveNow() {
        write(snapshot(), ++version);
    }

    private synchronized void writeFile(String content) throws IOException {
        Files.createDirectories(file.getParentFile().toPath());
        File temp = new File(file.getParentFile(), "data.yml.tmp");
        Files.writeString(temp.toPath(), content, StandardCharsets.UTF_8);
        Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
    }

    private void write(String content, long v) {
        synchronized (file) {
            if (v <= written) return; // daha yeni bir kayit zaten yazildi
            try {
                writeFile(content);
                written = v;
            } catch (IOException e) {
                dirty = true;
                plugin.getLogger().log(Level.SEVERE, "Veri kaydedilemedi", e);
            }
        }
    }
}
