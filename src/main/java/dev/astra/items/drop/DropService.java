package dev.astra.items.drop;

import dev.astra.items.AstraItems;
import dev.astra.items.model.ItemTag;
import org.bukkit.Location;
import org.bukkit.entity.Item;
import org.bukkit.inventory.ItemStack;

import java.util.List;
import java.util.UUID;

/** 掉落物生成（带归属）。所有生成都在坐标所属区域线程执行。 */
public final class DropService {
    private final AstraItems plugin;

    public DropService(AstraItems plugin) {
        this.plugin = plugin;
    }

    public void drop(Location location, ItemStack stack, UUID owner) {
        if (location == null || location.getWorld() == null || stack == null || stack.getType().isAir()) {
            return;
        }
        long aid = ItemTag.aidOf(stack);
        plugin.items().count(aid, "drop");
        var template = plugin.items().byAid(aid);
        plugin.fireItem(dev.astra.items.api.event.AitItemEvent.Action.DROP, aid, ItemTag.keyOf(stack),
                template == null ? "" : template.library(), owner == null ? "" : owner.toString(),
                "world=" + location.getWorld().getName());
        ItemStack copy = stack.clone();
        plugin.schedulers().region(location, () -> {
            ItemStack tagged = owner == null ? copy : ItemTag.withOwner(copy, owner);
            Item item = location.getWorld().dropItem(location.clone().add(0.0, 0.2, 0.0), tagged);
            item.setPickupDelay(0);
        });
    }

    public void dropAll(Location location, List<ItemStack> stacks, UUID owner) {
        if (stacks == null) {
            return;
        }
        for (ItemStack stack : stacks) {
            drop(location, stack, owner);
        }
    }
}
