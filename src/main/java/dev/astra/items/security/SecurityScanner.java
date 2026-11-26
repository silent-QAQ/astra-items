package dev.astra.items.security;

import dev.astra.items.AstraItems;
import dev.astra.items.model.ItemTag;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** 扫描在线玩家背包，检测无指纹物品与跨玩家重复序列号（疑似外部克隆）。 */
public final class SecurityScanner {
    private final AstraItems plugin;

    public SecurityScanner(AstraItems plugin) {
        this.plugin = plugin;
    }

    public List<String> scan(List<? extends Player> players) {
        Map<String, Set<String>> bySerial = new ConcurrentHashMap<>();
        Map<String, Long> serialAid = new ConcurrentHashMap<>();
        List<String> invalid = new ArrayList<>();
        CountDownLatch latch = new CountDownLatch(players.size());
        for (Player player : players) {
            plugin.schedulers().entity(player, () -> {
                try {
                    for (ItemStack stack : player.getInventory().getContents()) {
                        inspect(player.getName(), stack, bySerial, serialAid, invalid);
                    }
                } finally {
                    latch.countDown();
                }
            });
        }
        try {
            latch.await(5L, TimeUnit.SECONDS);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
        }
        List<String> issues = new ArrayList<>(invalid);
        bySerial.forEach((serial, owners) -> {
            if (owners.size() > 1) {
                issues.add("疑似复制：serial=" + serial + " aid=" + serialAid.getOrDefault(serial, 0L)
                        + " 出现在 " + owners);
            }
        });
        return issues;
    }

    private void inspect(String playerName, ItemStack stack, Map<String, Set<String>> bySerial,
                         Map<String, Long> serialAid, List<String> invalid) {
        if (stack == null || stack.getType().isAir()) {
            return;
        }
        long aid = ItemTag.aidOf(stack);
        if (aid <= 0L) {
            return;
        }
        String serial = ItemTag.serialOf(stack);
        String sign = ItemTag.signOf(stack);
        if (serial == null || serial.isBlank() || sign == null || sign.isBlank()) {
            invalid.add("无指纹：玩家 " + playerName + " 持有 aid=" + aid + "（可能是外部插件复制）");
            return;
        }
        if (!ItemSignature.verify(plugin.secret(), aid, ItemTag.keyOf(stack), ItemTag.expireOf(stack),
                ItemTag.ownerOf(stack), serial, sign)) {
            invalid.add("指纹错误：玩家 " + playerName + " 持有 aid=" + aid + " serial=" + serial);
            return;
        }
        serialAid.putIfAbsent(serial, aid);
        bySerial.computeIfAbsent(serial, key -> ConcurrentHashMap.newKeySet()).add(playerName);
    }
}
