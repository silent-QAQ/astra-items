package dev.astra.items.hook;

import cn.mcdcs.legendcore.api.item.ItemManagerAPI;
import cn.mcdcs.legendcore.api.item.module.ItemModule;
import dev.astra.items.AstraItems;
import dev.astra.items.model.AitItem;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.Locale;
import java.util.Optional;

/**
 * 传奇系统兼容：实现 cn.mcdcs.legendcore.api.item.module.ItemModule 并注册前缀。
 * 注册后传奇系列插件（仓库/图鉴/天赋等）可通过 "ait:1001" 构建 AIT 物品。
 */
public final class LegendCoreHook implements ItemModule {
    private final AstraItems plugin;
    private boolean registered;

    public LegendCoreHook(AstraItems plugin) {
        this.plugin = plugin;
    }

    @Override
    public ItemStack build(Player player, String id) {
        if (id == null || id.isBlank()) {
            return null;
        }
        String token = stripPrefix(id.trim());
        Optional<AitItem> resolved = plugin.items().resolve(token);
        if (resolved.isEmpty()) {
            return null;
        }
        AitItem template = resolved.get();
        long now = System.currentTimeMillis() / 1000L;
        if (plugin.items().isExpired(template, now)) {
            return null;
        }
        return plugin.items().build(template, player, -1L, null);
    }

    private String stripPrefix(String id) {
        String lower = id.toLowerCase(Locale.ROOT);
        for (String prefix : new String[]{"astraitems:", "ait:", "ai:"}) {
            if (lower.startsWith(prefix)) {
                return id.substring(prefix.length());
            }
        }
        return id;
    }

    public boolean register() {
        try {
            ItemManagerAPI api = ItemManagerAPI.getInstance();
            if (api == null) {
                plugin.getLogger().warning("LegendCore ItemManagerAPI 尚未初始化，跳过传奇系统注册");
                return false;
            }
            api.register(plugin, this, "ait", "astraitems", "ai");
            registered = true;
            plugin.getLogger().info("已注册传奇系统 ItemModule（前缀 ait / astraitems / ai）");
            return true;
        } catch (Throwable error) {
            plugin.getLogger().warning("注册传奇系统 ItemModule 失败: " + error);
            return false;
        }
    }

    public void unregister() {
        if (!registered) {
            return;
        }
        try {
            ItemManagerAPI api = ItemManagerAPI.getInstance();
            if (api != null) {
                api.unregister(plugin);
            }
        } catch (Throwable error) {
            plugin.getLogger().warning("注销传奇系统 ItemModule 失败: " + error);
        }
        registered = false;
    }
}
