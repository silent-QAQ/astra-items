package dev.astra.items.item;

import dev.astra.items.AstraItems;
import dev.astra.items.model.AitItem;
import dev.astra.items.model.ItemTag;
import dev.astra.items.model.Library;
import dev.astra.items.security.ItemSignature;
import dev.astra.items.storage.Storage;
import dev.astra.items.util.Colors;
import dev.astra.items.util.LoreTemplate;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentSkipListMap;

/**
 * 物品库核心服务：库/模板缓存、CRUD、物品构建（PAPI + 随机 Lore + aid/有效期 NBT）。
 */
public final class ItemService {
    private final AstraItems plugin;
    private final Storage storage;
    private final Random random = new Random();

    private final Map<String, Library> libraries = new ConcurrentHashMap<>();
    private final Map<String, ConcurrentSkipListMap<Long, AitItem>> byLibrary = new ConcurrentHashMap<>();
    private final Map<Long, AitItem> byAid = new ConcurrentHashMap<>();
    private final Map<String, Long> keyIndex = new ConcurrentHashMap<>();
    private volatile boolean ready;

    public ItemService(AstraItems plugin, Storage storage) {
        this.plugin = plugin;
        this.storage = storage;
    }

    public boolean ready() {
        return ready;
    }

    public Storage storage() {
        return storage;
    }

    // ------------------------------------------------------------- 加载

    public CompletableFuture<Void> loadAll() {
        return storage.libraries().thenCompose(libs -> {
            libraries.clear();
            byLibrary.clear();
            byAid.clear();
            keyIndex.clear();
            for (Library library : libs) {
                libraries.put(library.name().toLowerCase(Locale.ROOT), library);
            }
            List<CompletableFuture<?>> futures = new ArrayList<>();
            for (Library library : libs) {
                futures.add(storage.items(library.name()).thenAccept(list -> replaceLibrary(library.name(), list)));
            }
            return CompletableFuture.allOf(futures.toArray(new CompletableFuture[0]));
        }).thenRun(() -> {
            ready = true;
            plugin.getLogger().info("已加载 " + libraries.size() + " 个物品库，" + byAid.size() + " 个物品模板");
        });
    }

    private void replaceLibrary(String library, List<AitItem> items) {
        ConcurrentSkipListMap<Long, AitItem> map = new ConcurrentSkipListMap<>();
        for (AitItem item : items) {
            map.put(item.aid(), item);
            byAid.put(item.aid(), item);
            if (item.key() != null && !item.key().isBlank()) {
                keyIndex.put(item.key().toLowerCase(Locale.ROOT), item.aid());
            }
        }
        byLibrary.put(library.toLowerCase(Locale.ROOT), map);
    }

    /** 确保默认库存在。 */
    public CompletableFuture<Boolean> ensureDefaultLibrary() {
        String name = plugin.config().defaultLibrary();
        if (library(name).isPresent()) {
            return CompletableFuture.completedFuture(false);
        }
        return createLibrary(name, plugin.config().defaultLibrary());
    }

    // ------------------------------------------------------------- 库

    public CompletableFuture<Boolean> createLibrary(String name, String title) {
        plugin.fireSystem(dev.astra.items.api.event.AitSystemEvent.Action.LIBRARY_CREATE, name);
        String cleaned = name.toLowerCase(Locale.ROOT);
        return storage.createLibrary(cleaned, title).thenApply(created -> {
            if (created) {
                libraries.put(cleaned, new Library(cleaned, title, System.currentTimeMillis() / 1000L));
                byLibrary.putIfAbsent(cleaned, new ConcurrentSkipListMap<>());
            }
            return created;
        });
    }

    public CompletableFuture<Boolean> deleteLibrary(String name) {
        plugin.fireSystem(dev.astra.items.api.event.AitSystemEvent.Action.LIBRARY_DELETE, name);
        String cleaned = name.toLowerCase(Locale.ROOT);
        plugin.markLocalWrite();
        return storage.deleteLibrary(cleaned).thenApply(removed -> {
            if (removed) {
                libraries.remove(cleaned);
                ConcurrentSkipListMap<Long, AitItem> map = byLibrary.remove(cleaned);
                if (map != null) {
                    for (Long aid : map.keySet()) {
                        boolean stillUsed = byLibrary.values().stream().anyMatch(other -> other.containsKey(aid));
                        if (!stillUsed) {
                            AitItem item = byAid.remove(aid);
                            if (item != null) {
                                keyIndex.remove(item.key().toLowerCase(Locale.ROOT));
                            }
                        }
                    }
                }
            }
            return removed;
        });
    }

    public Collection<Library> libraries() {
        List<Library> list = new ArrayList<>(libraries.values());
        list.sort(Comparator.comparing(Library::name));
        return list;
    }

    public Optional<Library> library(String name) {
        if (name == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(libraries.get(name.toLowerCase(Locale.ROOT)));
    }

    /** 库名补全：优先精确匹配，否则忽略大小写。 */
    public Optional<String> canonicalLibrary(String name) {
        if (name == null || name.isBlank()) {
            return Optional.empty();
        }
        String key = name.toLowerCase(Locale.ROOT);
        if (libraries.containsKey(key)) {
            return Optional.of(libraries.get(key).name());
        }
        for (Library library : libraries.values()) {
            if (library.name().equalsIgnoreCase(name)) {
                return Optional.of(library.name());
            }
        }
        return Optional.empty();
    }

    // ------------------------------------------------------------- 物品缓存

    public List<AitItem> items(String library) {
        ConcurrentSkipListMap<Long, AitItem> map = byLibrary.get(library == null ? "" : library.toLowerCase(Locale.ROOT));
        if (map == null) {
            return List.of();
        }
        return new ArrayList<>(map.values());
    }

    public AitItem byAid(long aid) {
        return byAid.get(aid);
    }

    public AitItem byKey(String key) {
        if (key == null) {
            return null;
        }
        Long aid = keyIndex.get(key.toLowerCase(Locale.ROOT));
        return aid == null ? null : byAid.get(aid);
    }

    public List<AitItem> allItems() {
        return new ArrayList<>(byAid.values());
    }

    /** 解析命令参数：aid、库:物品名、物品名（大小写不敏感）。 */
    public Optional<AitItem> resolve(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        String value = token.trim();
        try {
            long aid = Long.parseLong(value);
            AitItem item = byAid.get(aid);
            if (item != null) {
                return Optional.of(item);
            }
        } catch (NumberFormatException ignored) {
            // 不是 aid，继续按物品名解析
        }
        AitItem exact = byKey(value);
        if (exact != null) {
            return Optional.of(exact);
        }
        int colon = value.indexOf(':');
        if (colon > 0) {
            String library = value.substring(0, colon);
            String key = value.substring(colon + 1);
            if (canonicalLibrary(library).isPresent()) {
                AitItem item = byKey(key);
                if (item != null && item.library() != null && item.library().equalsIgnoreCase(library)) {
                    return Optional.of(item);
                }
            }
        }
        AitItem unique = null;
        for (AitItem item : byAid.values()) {
            if (item.key().equalsIgnoreCase(value)) {
                if (unique != null) {
                    return Optional.empty();
                }
                unique = item;
            }
        }
        return Optional.ofNullable(unique);
    }

    public List<AitItem> keysMatching(String prefix) {
        String start = prefix == null ? "" : prefix.toLowerCase(Locale.ROOT);
        List<AitItem> out = new ArrayList<>();
        for (AitItem item : byAid.values()) {
            if (start.isEmpty() || item.key().toLowerCase(Locale.ROOT).startsWith(start)) {
                out.add(item);
            }
        }
        out.sort(Comparator.comparing(AitItem::key));
        return out;
    }

    public String ensureUniqueKey(String base) {
        String key = sanitizeKey(base);
        if (!keyIndex.containsKey(key.toLowerCase(Locale.ROOT))) {
            return key;
        }
        for (int index = 2; index < 10000; index++) {
            String candidate = key + "-" + index;
            if (!keyIndex.containsKey(candidate.toLowerCase(Locale.ROOT))) {
                return candidate;
            }
        }
        return key + "-" + System.currentTimeMillis();
    }

    public static String sanitizeKey(String base) {
        String text = base == null ? "" : Colors.strip(base).trim();
        if (text.isEmpty()) {
            text = "item";
        }
        text = text.replaceAll("[\\s\\p{Cntrl}]+", "_").replaceAll("[^A-Za-z0-9_\\-\\u4e00-\\u9fa5]", "");
        if (text.isEmpty()) {
            text = "item";
        }
        if (text.length() > 48) {
            text = text.substring(0, 48);
        }
        return text;
    }

    // ------------------------------------------------------------- 写操作

    public CompletableFuture<AitItem> create(AitItem draft) {
        plugin.markLocalWrite();
        return storage.insert(draft, draft.library()).thenApply(item -> {
            cache(item);
            plugin.fireItem(dev.astra.items.api.event.AitItemEvent.Action.CREATE, item, null, "service");
            return item;
        });
    }

    public CompletableFuture<Boolean> save(AitItem item) {
        plugin.markLocalWrite();
        return storage.update(item).thenApply(updated -> {
            if (updated) {
                // 重新读取库归属，保持缓存一致
                cache(item);
                plugin.fireItem(dev.astra.items.api.event.AitItemEvent.Action.UPDATE, item, null, "service");
            }
            return updated;
        });
    }

    /** 累计统计计数（give/drop/pickup/take），失败只记日志不影响主流程。 */
    public void count(long aid, String metric) {
        plugin.markLocalWrite();
        if (aid <= 0L) {
            return;
        }
        storage.addStat(aid, metric, 1L).exceptionally(error -> {
            plugin.getLogger().warning("统计写入失败（" + metric + "/" + aid + "）：" + error.getMessage());
            return null;
        });
    }

    /** 复制模板：新 aid、新物品名，可指定目标库（默认与原库相同）。 */
    public CompletableFuture<AitItem> copy(AitItem source, String newKey, String library) {
        String target = library == null || library.isBlank() ? source.library() : library;
        AitItem draft = new AitItem(0L, target, newKey, source.material(), source.displayName(),
                new ArrayList<>(source.lore()), source.amount(), source.expireAt(), source.data(),
                source.mmItem(), 0L);
        return create(draft);
    }

    /** 重命名（只改物品名，aid 与成员关系不变）。 */
    public CompletableFuture<Boolean> rename(AitItem item, String newKey) {
        return save(item.withKey(newKey));
    }

    /** 移动到另一个库：加入目标库、移出源库，aid 保持不变。 */
    public CompletableFuture<Boolean> move(AitItem item, String from, String to) {
        return storage.addToLibrary(to, item.aid())
                .thenCompose(added -> storage.removeFromLibrary(from, item.aid()))
                .thenCompose(removed -> loadAll().thenApply(loaded -> removed));
    }

    /** 用手持物品覆盖材质、NBT、名称、Lore、数量，保留 aid / 物品名 / 有效期 / MM 关联。 */
    public CompletableFuture<Boolean> updateFromStack(AitItem item, ItemStack hand) {
        ItemMeta meta = hand.getItemMeta();
        String display = meta != null && meta.hasDisplayName() ? meta.getDisplayName() : "";
        List<String> lore = meta != null && meta.hasLore() && meta.getLore() != null
                ? new ArrayList<>(meta.getLore()) : new ArrayList<>();
        byte[] data;
        try {
            data = hand.serializeAsBytes();
        } catch (RuntimeException error) {
            plugin.getLogger().warning("手持物品序列化失败：" + error.getMessage());
            data = item.data();
        }
        return save(item.withContent(hand.getType().name(), display, lore, hand.getAmount(), data));
    }

    /** 模板校验：材质、物品名、过期时间、NBT、Lore 概率语法、MM 关联。 */
    public List<String> validate() {
        List<String> issues = new ArrayList<>();
        long now = System.currentTimeMillis() / 1000L;
        for (AitItem item : allItems()) {
            String prefix = "#" + item.aid() + " " + item.key();
            if (item.key() == null || item.key().isBlank()) {
                issues.add(prefix + "：物品名为空");
            }
            Material material = Material.matchMaterial(item.material());
            if (material == null || material.isAir()) {
                issues.add(prefix + "：材质无效 " + item.material());
            } else if (item.amount() > material.getMaxStackSize() && item.data() == null) {
                issues.add(prefix + "：数量 " + item.amount() + " 超过最大堆叠 " + material.getMaxStackSize());
            }
            if (item.expireAt() > 0L && item.expireAt() <= now) {
                issues.add(prefix + "：模板已过期（启动时通常会清理）");
            }
            if (item.data() != null && item.data().length > 0) {
                try {
                    ItemStack restored = ItemStack.deserializeBytes(item.data());
                    if (restored == null || restored.getType().isAir()) {
                        issues.add(prefix + "：NBT 数据反序列化为空");
                    }
                } catch (RuntimeException error) {
                    issues.add(prefix + "：NBT 数据损坏（" + error.getMessage() + "）");
                }
            }
            if (!item.mmItem().isBlank() && plugin.mythic() != null && plugin.mythic().available()
                    && !plugin.mythic().itemExists(item.mmItem())) {
                issues.add(prefix + "：MythicMobs 物品不存在 " + item.mmItem());
            }
            for (dev.astra.items.skill.SkillLine line : plugin.skills().lines(item)) {
                if (!line.valid()) {
                    issues.add(prefix + "：技能行无效（" + line.error() + "）：" + line.raw());
                    continue;
                }
                if (!dev.astra.items.skill.SkillLines.KNOWN_TRIGGERS.contains(line.trigger())) {
                    issues.add(prefix + "：技能行触发条件不受支持 ~" + line.trigger() + "：" + line.raw());
                }
                if (plugin.mythic() != null && plugin.mythic().available()
                        && !plugin.skills().mmHasSkill(line.skillName())) {
                    issues.add(prefix + "：MythicMobs 技能不存在 " + line.skillName());
                }
            }
            List<String> lore = item.lore();
            for (int index = 0; index < lore.size(); index++) {
                String line = lore.get(index);
                if (line == null) {
                    issues.add(prefix + "：Lore 第 " + (index + 1) + " 行为 null");
                    continue;
                }
                String trimmed = line.trim();
                if (trimmed.startsWith("$") && LoreTemplate.parseProbability(trimmed) == null) {
                    issues.add(prefix + "：Lore 第 " + (index + 1) + " 行概率格式错误 " + trimmed);
                }
                if (trimmed.startsWith("{@") && LoreTemplate.parseDeclaration(trimmed) == null) {
                    issues.add(prefix + "：Lore 第 " + (index + 1) + " 行分组声明格式错误 " + trimmed);
                }
            }
        }
        return issues;
    }

    public CompletableFuture<Boolean> removeFromLibrary(String library, long aid) {
        plugin.markLocalWrite();
        return storage.removeFromLibrary(library, aid).thenApply(removed -> {
            if (removed) {
                ConcurrentSkipListMap<Long, AitItem> map = byLibrary.get(library.toLowerCase(Locale.ROOT));
                if (map != null) {
                    map.remove(aid);
                }
                boolean stillUsed = byLibrary.values().stream().anyMatch(other -> other.containsKey(aid));
                if (!stillUsed) {
                    AitItem item = byAid.remove(aid);
                    if (item != null) {
                        keyIndex.remove(item.key().toLowerCase(Locale.ROOT));
                    }
                }
            }
            return removed;
        });
    }

    public CompletableFuture<Boolean> join(String library, long aid) {
        plugin.markLocalWrite();
        AitItem item = byAid.get(aid);
        if (item == null) {
            return CompletableFuture.completedFuture(false);
        }
        return storage.addToLibrary(library, aid).thenApply(added -> {
            if (added) {
                // aid 为全局身份：物品仍保留原始 library 字段，仅追加到目标库的索引中
                byLibrary.computeIfAbsent(library.toLowerCase(Locale.ROOT),
                        key -> new ConcurrentSkipListMap<>()).put(aid, item);
            }
            return added;
        });
    }

    public CompletableFuture<Integer> deleteExpired(long nowSeconds) {
        plugin.markLocalWrite();
        return storage.deleteExpired(nowSeconds).thenApply(count -> {
            if (count > 0) {
                for (AitItem item : new ArrayList<>(byAid.values())) {
                    if (item.expireAt() > 0L && item.expireAt() <= nowSeconds) {
                        forget(item.aid());
                    }
                }
                plugin.getLogger().info("已删除 " + count + " 个过期物品模板");
            }
            return count;
        });
    }

    private void forget(long aid) {
        byAid.remove(aid);
        for (ConcurrentSkipListMap<Long, AitItem> map : byLibrary.values()) {
            map.remove(aid);
        }
        keyIndex.entrySet().removeIf(entry -> entry.getValue() == aid);
    }

    private void cache(AitItem item) {
        byAid.put(item.aid(), item);
        keyIndex.put(item.key().toLowerCase(Locale.ROOT), item.aid());
        byLibrary.computeIfAbsent(item.library().toLowerCase(Locale.ROOT), key -> new ConcurrentSkipListMap<>())
                .put(item.aid(), item);
    }

    // ------------------------------------------------------------- 构建

    public boolean isExpired(AitItem item, long nowSeconds) {
        return item != null && item.expireAt() > 0L && item.expireAt() <= nowSeconds;
    }

    public ItemStack display(AitItem item, Player viewer) {
        return build(item, viewer, -1L, null);
    }

    /**
     * 构建实际物品。
     *
     * @param expireOverride 覆盖有效期秒数（相对现在），负数表示沿用模板；0 表示永久
     * @param owner          掉落归属玩家，null 表示无归属
     */
    public ItemStack build(AitItem item, Player viewer, long expireOverride, UUID owner) {
        if (item == null) {
            return null;
        }
        ItemStack stack = base(item);
        int max = Math.max(1, stack.getType().getMaxStackSize());
        stack.setAmount(Math.min(Math.max(1, item.amount()), max));
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            if (!item.displayName().isEmpty()) {
                meta.setDisplayName(Colors.color(papi(viewer, item.displayName())));
            }
            List<String> lore = item.lore();
            if (!lore.isEmpty()) {
                List<String> withPapi = new ArrayList<>(lore.size());
                for (String line : lore) {
                    if (line != null) {
                        withPapi.add(papi(viewer, line));
                    }
                }
                // 概率行 + 分组配额在这里生效；{@组 < 上限} 声明行默认隐藏，不占用 Lore 行
                List<String> rendered = new ArrayList<>();
                for (String line : LoreTemplate.renderLines(withPapi, random,
                        plugin.config().groupHintsVisible())) {
                    rendered.add(Colors.color(line));
                }
                meta.setLore(rendered);
            }
            if (plugin.config().zeroVanillaAttack()
                    && (!item.skills().isEmpty() || stack.getType() == org.bukkit.Material.IRON_SWORD)) {
                // 技能武器：把原版攻击力压到 0，伤害完全交给 MythicMobs 技能
                meta.addAttributeModifier(org.bukkit.attribute.Attribute.ATTACK_DAMAGE,
                        new org.bukkit.attribute.AttributeModifier(
                                new org.bukkit.NamespacedKey(plugin, "zero-attack"), -1.0D,
                                org.bukkit.attribute.AttributeModifier.Operation.ADD_SCALAR,
                                org.bukkit.inventory.EquipmentSlotGroup.MAINHAND));
                meta.addItemFlags(org.bukkit.inventory.ItemFlag.HIDE_ATTRIBUTES);
            }
            stack.setItemMeta(meta);
        }
        long expireAt = expireOverride >= 0L
                ? (expireOverride == 0L ? 0L : System.currentTimeMillis() / 1000L + expireOverride)
                : item.expireAt();
        ItemStack tagged = ItemTag.tag(stack, item.aid(), item.library(), item.key(), expireAt, owner);
        if (!item.mmItem().isEmpty()) {
            tagged = ItemTag.tagMm(tagged, item.mmItem());
        }
        if (plugin.config().serialEnabled()) {
            String serial = ItemSignature.newSerial();
            String sign = ItemSignature.sign(plugin.secret(), item.aid(), item.key(), expireAt, owner, serial);
            tagged = ItemTag.stamp(tagged, serial, sign);
        }
        return tagged;
    }

    private ItemStack base(AitItem item) {
        if (item.data() != null && item.data().length > 0) {
            try {
                ItemStack restored = ItemStack.deserializeBytes(item.data());
                if (restored != null && !restored.getType().isAir()) {
                    return restored;
                }
            } catch (RuntimeException ex) {
                plugin.getLogger().warning("物品模板 " + item.aid() + " 的 NBT 反序列化失败，回退到 material: " + ex.getMessage());
            }
        }
        Material material = Material.matchMaterial(item.material());
        if (material == null || material.isAir()) {
            material = Material.STONE;
        }
        return new ItemStack(material);
    }

    public String papi(Player viewer, String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        return plugin.applyPapi(viewer, text);
    }

    /** 物品展示名（用于提示/占位符），取模板展示名或物品名。 */
    public String displayName(AitItem item) {
        if (item == null) {
            return "";
        }
        if (!item.displayName().isEmpty()) {
            return Colors.strip(item.displayName());
        }
        return item.key();
    }
}
