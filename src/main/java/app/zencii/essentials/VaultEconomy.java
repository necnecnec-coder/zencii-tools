package app.zencii.essentials;

import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import net.milkbowl.vault.economy.EconomyResponse.ResponseType;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.ServicePriority;

import java.util.List;
import java.util.UUID;

/** Diger pluginler (market vb.) parayi Vault uzerinden buradan kullanir. */
@SuppressWarnings("deprecation")
public final class VaultEconomy implements Economy {

    private final ZenciiPlugin plugin;

    private VaultEconomy(ZenciiPlugin plugin) {
        this.plugin = plugin;
    }

    static void register(ZenciiPlugin plugin) {
        Bukkit.getServicesManager().register(Economy.class, new VaultEconomy(plugin), plugin, ServicePriority.High);
    }

    private static UUID id(String name) {
        return Bukkit.getOfflinePlayer(name).getUniqueId();
    }

    private EconomyResponse change(UUID id, double amount, boolean add) {
        boolean ok = add ? plugin.data().deposit(id, amount) : plugin.data().withdraw(id, amount);
        return new EconomyResponse(ok ? amount : 0, plugin.data().balance(id),
                ok ? ResponseType.SUCCESS : ResponseType.FAILURE, ok ? null : "Gecersiz islem veya yetersiz bakiye");
    }

    private static EconomyResponse noBank() {
        return new EconomyResponse(0, 0, ResponseType.NOT_IMPLEMENTED, "Banka desteklenmiyor");
    }

    @Override public boolean isEnabled() { return plugin.isEnabled(); }
    @Override public String getName() { return "ZenciiEssentials"; }
    @Override public boolean hasBankSupport() { return false; }
    @Override public int fractionalDigits() { return 2; }
    @Override public String format(double amount) { return plugin.commands().money(amount); }
    @Override public String currencyNamePlural() { return plugin.getConfig().getString("ekonomi.birim", "₺"); }
    @Override public String currencyNameSingular() { return currencyNamePlural(); }

    @Override public boolean hasAccount(String name) { return plugin.data().hasAccount(id(name)); }
    @Override public boolean hasAccount(OfflinePlayer p) { return plugin.data().hasAccount(p.getUniqueId()); }
    @Override public boolean hasAccount(String name, String world) { return hasAccount(name); }
    @Override public boolean hasAccount(OfflinePlayer p, String world) { return hasAccount(p); }

    @Override public double getBalance(String name) { return plugin.data().balance(id(name)); }
    @Override public double getBalance(OfflinePlayer p) { return plugin.data().balance(p.getUniqueId()); }
    @Override public double getBalance(String name, String world) { return getBalance(name); }
    @Override public double getBalance(OfflinePlayer p, String world) { return getBalance(p); }

    @Override public boolean has(String name, double amount) { return getBalance(name) >= amount; }
    @Override public boolean has(OfflinePlayer p, double amount) { return getBalance(p) >= amount; }
    @Override public boolean has(String name, String world, double amount) { return has(name, amount); }
    @Override public boolean has(OfflinePlayer p, String world, double amount) { return has(p, amount); }

    @Override public EconomyResponse withdrawPlayer(String name, double amount) { return change(id(name), amount, false); }
    @Override public EconomyResponse withdrawPlayer(OfflinePlayer p, double amount) { return change(p.getUniqueId(), amount, false); }
    @Override public EconomyResponse withdrawPlayer(String name, String world, double amount) { return withdrawPlayer(name, amount); }
    @Override public EconomyResponse withdrawPlayer(OfflinePlayer p, String world, double amount) { return withdrawPlayer(p, amount); }

    @Override public EconomyResponse depositPlayer(String name, double amount) { return change(id(name), amount, true); }
    @Override public EconomyResponse depositPlayer(OfflinePlayer p, double amount) { return change(p.getUniqueId(), amount, true); }
    @Override public EconomyResponse depositPlayer(String name, String world, double amount) { return depositPlayer(name, amount); }
    @Override public EconomyResponse depositPlayer(OfflinePlayer p, String world, double amount) { return depositPlayer(p, amount); }

    @Override public boolean createPlayerAccount(String name) { plugin.data().createAccount(id(name)); return true; }
    @Override public boolean createPlayerAccount(OfflinePlayer p) { plugin.data().createAccount(p.getUniqueId()); return true; }
    @Override public boolean createPlayerAccount(String name, String world) { return createPlayerAccount(name); }
    @Override public boolean createPlayerAccount(OfflinePlayer p, String world) { return createPlayerAccount(p); }

    @Override public EconomyResponse createBank(String name, String player) { return noBank(); }
    @Override public EconomyResponse createBank(String name, OfflinePlayer player) { return noBank(); }
    @Override public EconomyResponse deleteBank(String name) { return noBank(); }
    @Override public EconomyResponse bankBalance(String name) { return noBank(); }
    @Override public EconomyResponse bankHas(String name, double amount) { return noBank(); }
    @Override public EconomyResponse bankWithdraw(String name, double amount) { return noBank(); }
    @Override public EconomyResponse bankDeposit(String name, double amount) { return noBank(); }
    @Override public EconomyResponse isBankOwner(String name, String player) { return noBank(); }
    @Override public EconomyResponse isBankOwner(String name, OfflinePlayer player) { return noBank(); }
    @Override public EconomyResponse isBankMember(String name, String player) { return noBank(); }
    @Override public EconomyResponse isBankMember(String name, OfflinePlayer player) { return noBank(); }
    @Override public List<String> getBanks() { return List.of(); }
}
