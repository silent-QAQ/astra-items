package dev.astra.items.drop;

import dev.astra.items.AstraItems;
import dev.astra.items.model.ItemTag;
import dev.astra.items.util.Rules;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.player.PlayerAttemptPickupItemEvent;
import org.bukkit.inventory.ItemStack;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** 掉落归属与过期拾取拦截。 */
public final class PickupListener implements Listener {
    private final AstraItems plugin;
    private final Map<UUID, Long> lastOwnerMessage = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastExpiredMessage = new ConcurrentHashMap<>();

    public PickupListener(AstraItems plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onAttempt(PlayerAttemptPickupItemEvent event) {
        Player player = event.getPlayer();
        Item item = event.getItem();
        ItemStack stack = item.getItemStack();
        if (stack == null || stack.getType().isAir()) {
            return;
        }
        long now = System.currentTimeMillis() / 1000L;
        if (plugin.config().blockExpiredPickup() && Rules.expired(ItemTag.expireOf(stack), now)) {
            event.setCancelled(true);
            item.remove();
            throttle(player, lastExpiredMessage, () -> plugin.messages().send(player, "pickup-expired"));
            return;
        }
        if (plugin.config().serialEnabled()) {
            String serial = ItemTag.serialOf(stack);
            String sign = ItemTag.signOf(stack);
            if (serial != null && sign != null
                    && !dev.astra.items.security.ItemSignature.verify(plugin.secret(), ItemTag.aidOf(stack),
                    ItemTag.keyOf(stack), ItemTag.expireOf(stack), ItemTag.ownerOf(stack), serial, sign)) {
                if (plugin.config().blockInvalidPickup()) {
                    event.setCancelled(true);
                    item.remove();
                }
                plugin.audit().log(player.getName(), "pickup-invalid",
                        "aid=" + ItemTag.aidOf(stack), "serial=" + serial);
                throttle(player, lastOwnerMessage, () -> plugin.messages().send(player, "pickup-invalid"));
                return;
            }
        }
        if (!plugin.config().ownerPickupOnly()) {
            plugin.items().count(ItemTag.aidOf(stack), "pickup");
            plugin.fireItem(dev.astra.items.api.event.AitItemEvent.Action.PICKUP, ItemTag.aidOf(stack),
                    ItemTag.keyOf(stack), "", player.getName(), "pickup");
            return;
        }
        UUID owner = ItemTag.ownerOf(stack);
        if (owner == null) {
            return;
        }
        if (!Rules.canPickup(owner, player.getUniqueId())) {
            event.setCancelled(true);
            throttle(player, lastOwnerMessage, () -> plugin.messages().send(player, "pickup-owned",
                    Map.of("owner", ownerName(owner))));
            return;
        }
        plugin.items().count(ItemTag.aidOf(stack), "pickup");
        plugin.fireItem(dev.astra.items.api.event.AitItemEvent.Action.PICKUP, ItemTag.aidOf(stack),
                ItemTag.keyOf(stack), "", player.getName(), "pickup");
        if (Rules.shouldReleaseOwner(owner, player.getUniqueId())) {
            item.setItemStack(ItemTag.clearOwner(stack));
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        if (!plugin.config().blockNonPlayerPickup()) {
            return;
        }
        if (event.getEntity() instanceof Player) {
            return;
        }
        ItemStack stack = event.getItem().getItemStack();
        if (stack == null || stack.getType().isAir()) {
            return;
        }
        UUID owner = ItemTag.ownerOf(stack);
        if (owner != null) {
            event.setCancelled(true);
            return;
        }
        long now = System.currentTimeMillis() / 1000L;
        if (plugin.config().blockExpiredPickup() && Rules.expired(ItemTag.expireOf(stack), now)) {
            event.setCancelled(true);
            event.getItem().remove();
        }
    }

    private void throttle(Player player, Map<UUID, Long> map, Runnable action) {
        long now = System.currentTimeMillis();
        Long last = map.get(player.getUniqueId());
        if (last != null && now - last < plugin.config().pickupMessageCooldownMs()) {
            return;
        }
        map.put(player.getUniqueId(), now);
        action.run();
    }

    private String ownerName(UUID owner) {
        Player online = plugin.getServer().getPlayer(owner);
        if (online != null) {
            return online.getName();
        }
        String name = plugin.getServer().getOfflinePlayer(owner).getName();
        return name == null ? owner.toString().substring(0, 8) : name;
    }
}
