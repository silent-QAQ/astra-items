package dev.astra.items.drop;

import dev.astra.items.AstraItems;
import dev.astra.items.model.ItemTag;
import dev.astra.items.util.Rules;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import java.util.Map;

/** 有效期清理：删除过期模板 + 清理在线玩家背包/护甲/副手/光标中的过期物品。 */
public final class ExpiryService {
    private final AstraItems plugin;
    private volatile boolean running;

    public ExpiryService(AstraItems plugin) {
        this.plugin = plugin;
    }

    public void start() {
        running = true;
        plugin.schedulers().globalTimer(this::sweep, 100L, plugin.config().sweepIntervalTicks());
    }

    public void stop() {
        running = false;
    }

    private void sweep() {
        if (!running) {
            return;
        }
        long now = System.currentTimeMillis() / 1000L;
        plugin.items().deleteExpired(now).exceptionally(error -> {
            plugin.getLogger().warning("删除过期模板失败: " + error.getMessage());
            return 0;
        });
        if (!plugin.config().removeExpiredFromPlayers()) {
            return;
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            plugin.schedulers().entity(player, () -> sweepPlayer(player));
        }
    }

    private void sweepPlayer(Player player) {
        long now = System.currentTimeMillis() / 1000L;
        PlayerInventory inventory = player.getInventory();
        int removed = 0;
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            if (expired(inventory.getItem(slot), now)) {
                ItemStack expiredStack = inventory.getItem(slot);
                inventory.setItem(slot, null);
                removed++;
                plugin.fireItem(dev.astra.items.api.event.AitItemEvent.Action.EXPIRE,
                        ItemTag.aidOf(expiredStack), ItemTag.keyOf(expiredStack), "",
                        player.getName(), "inventory");
            }
        }
        ItemStack[] armor = inventory.getArmorContents();
        boolean armorChanged = false;
        for (int slot = 0; slot < armor.length; slot++) {
            if (expired(armor[slot], now)) {
                armor[slot] = null;
                armorChanged = true;
                removed++;
            }
        }
        if (armorChanged) {
            inventory.setArmorContents(armor);
        }
        if (expired(inventory.getItemInOffHand(), now)) {
            inventory.setItemInOffHand(null);
            removed++;
        }
        if (expired(player.getItemOnCursor(), now)) {
            player.setItemOnCursor(new ItemStack(Material.AIR));
            removed++;
        }
        if (removed > 0) {
            plugin.messages().send(player, "expire-removed", Map.of("count", Integer.toString(removed)));
        }
    }

    private boolean expired(ItemStack stack, long now) {
        return stack != null && !stack.getType().isAir() && ItemTag.isAit(stack)
                && Rules.expired(ItemTag.expireOf(stack), now);
    }
}
