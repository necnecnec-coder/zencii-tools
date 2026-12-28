package app.zencii.essentials;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.luckperms.api.LuckPerms;
import net.luckperms.api.LuckPermsProvider;
import org.bukkit.entity.Player;

/** LuckPerms yoksa bu sinif hic yuklenmez. */
public final class LuckPermsHook {

    private final LuckPerms api = LuckPermsProvider.get();

    public Component prefix(Player player) {
        return legacy(api.getPlayerAdapter(Player.class).getMetaData(player).getPrefix());
    }

    public Component suffix(Player player) {
        return legacy(api.getPlayerAdapter(Player.class).getMetaData(player).getSuffix());
    }

    private static Component legacy(String text) {
        if (text == null) return Component.empty();
        return LegacyComponentSerializer.legacyAmpersand().deserialize(text.replace('§', '&'));
    }
}
