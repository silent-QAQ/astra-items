package dev.astra.items.hook;

import dev.astra.items.AstraItems;
import dev.astra.items.model.AitItem;
import io.lumine.mythic.api.adapters.AbstractItemStack;
import io.lumine.mythic.api.config.MythicLineConfig;
import io.lumine.mythic.api.drops.DropMetadata;
import io.lumine.mythic.api.drops.IItemDrop;
import io.lumine.mythic.bukkit.BukkitAdapter;
import org.bukkit.inventory.ItemStack;

import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

/**
 * MythicMobs 自定义掉落类型：
 * <pre>
 * Drops:
 * - ait{id=1001} 1-2 0.5
 * - ait{id=king_sword;amount=1} 1 1
 * </pre>
 * 由 MM 处理概率与数量，AIT 负责生成带 aid / 有效期 / 归属的物品。
 */
public final class MythicAitDrop implements IItemDrop {
    private final AstraItems plugin;
    private final String id;
    private final int configuredAmount;
    private final Function<DropMetadata, UUID> ownerResolver;

    public MythicAitDrop(AstraItems plugin, MythicLineConfig config, Function<DropMetadata, UUID> ownerResolver) {
        this.plugin = plugin;
        this.id = config.getString(new String[]{"id", "aid", "item"}, "");
        this.configuredAmount = config.getInteger(new String[]{"amount", "a"}, 1);
        this.ownerResolver = ownerResolver;
    }

    @Override
    public AbstractItemStack getDrop(DropMetadata metadata, double amount) {
        if (id == null || id.isBlank()) {
            if (plugin.config().debug()) {
                plugin.getLogger().warning("MythicMobs 自定义掉落 ait{} 未指定 id，已跳过");
            }
            return null;
        }
        Optional<AitItem> resolved = plugin.items().resolve(id);
        if (resolved.isEmpty()) {
            plugin.getLogger().warning("MythicMobs 自定义掉落引用不存在的 AIT 物品: " + id);
            return null;
        }
        AitItem template = resolved.get();
        if (plugin.items().isExpired(template, System.currentTimeMillis() / 1000L)) {
            plugin.getLogger().warning("MythicMobs 自定义掉落引用的模板已过期，已跳过: aid=" + template.aid());
            return null;
        }
        UUID owner = ownerResolver == null ? null : ownerResolver.apply(metadata);
        ItemStack stack = plugin.items().build(template, null, -1L, owner);
        if (stack == null || stack.getType().isAir()) {
            return null;
        }
        int count = configuredAmount > 1 ? configuredAmount : (int) Math.floor(Math.max(1.0, amount));
        count = Math.max(1, Math.min(count, stack.getType().getMaxStackSize()));
        stack.setAmount(count);
        return BukkitAdapter.adapt(stack);
    }

    public String idToken() {
        return id;
    }
}
