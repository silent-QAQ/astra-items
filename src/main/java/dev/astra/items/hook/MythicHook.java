package dev.astra.items.hook;

import dev.astra.items.AstraItems;
import dev.astra.items.model.AitItem;
import dev.astra.items.model.ItemTag;
import io.lumine.mythic.api.adapters.AbstractEntity;
import io.lumine.mythic.api.adapters.AbstractItemStack;
import io.lumine.mythic.api.drops.DropMetadata;
import io.lumine.mythic.api.items.ItemManager;
import io.lumine.mythic.api.skills.SkillCaster;
import io.lumine.mythic.bukkit.BukkitAdapter;
import io.lumine.mythic.bukkit.MythicBukkit;
import io.lumine.mythic.bukkit.events.MythicDropLoadEvent;
import io.lumine.mythic.bukkit.events.MythicMobDeathEvent;
import io.lumine.mythic.bukkit.events.MythicMobSpawnEvent;
import io.lumine.mythic.core.drops.DropExecutor;
import io.lumine.mythic.core.items.MythicItem;
import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * MythicMobs 5.x 联动：
 * <ul>
 *   <li>读取 mobs / droptables 配置，解析 AIT 装备与 ait 自定义掉落；</li>
 *   <li>怪物生成时穿戴 AIT 物品（MythicMobSpawnEvent）；</li>
 *   <li>死亡时按概率掉落怪物身上的 AIT 物品并写入击杀者归属（MythicMobDeathEvent）；</li>
 *   <li>注册 ait{id=...} 自定义掉落类型（MythicDropLoadEvent）；</li>
 *   <li>一键导入 MM 物品（ItemManager API）。</li>
 * </ul>
 * 所有事件处理器都在服务器区域线程内执行，不直接跨线程访问世界/实体。
 */
public final class MythicHook implements Listener {
    private static final EquipmentSlot[] WORN_SLOTS = {
            EquipmentSlot.HAND, EquipmentSlot.OFF_HAND, EquipmentSlot.HEAD,
            EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET
    };

    private final AstraItems plugin;
    private final MythicMobLinks links = new MythicMobLinks();
    private final Map<String, Long> mmIndex = new HashMap<>();
    private boolean available;
    private boolean registered;

    public MythicHook(AstraItems plugin) {
        this.plugin = plugin;
    }

    public boolean available() {
        return available;
    }

    public MythicMobLinks links() {
        return links;
    }

    /** 插件启用阶段（服务器线程）探测依赖并注册监听器；MythicMobs 不存在时安全降级。 */
    public void probe() {
        if (Bukkit.getPluginManager().getPlugin("MythicMobs") == null) {
            plugin.getLogger().info("未检测到 MythicMobs，MM 联动已关闭");
            return;
        }
        try {
            Class.forName("io.lumine.mythic.bukkit.MythicBukkit");
            available = true;
        } catch (ClassNotFoundException ex) {
            plugin.getLogger().warning("MythicMobs 类不可用，MM 联动已关闭");
            return;
        }
        if (!plugin.config().mythicEnabled()) {
            plugin.getLogger().info("config.yml 中 mythic.enabled=false，MM 联动已关闭");
            return;
        }
        Bukkit.getPluginManager().registerEvents(this, plugin);
        registered = true;
        plugin.getLogger().info("MythicMobs 联动已启用（等待物品缓存加载后扫描配置）");
    }

    /** 物品缓存就绪后执行：扫描 MM 配置并重载掉落表。 */
    public void start() {
        if (!available || !registered) {
            return;
        }
        scan();
        if (plugin.config().mythicReloadDropTables()) {
            reloadDropTablesLater();
        }
    }

    public void disable() {
        registered = false;
    }

    /** MM 物品是否还存在（模板校验用）。 */
    public boolean itemExists(String id) {
        if (!available() || id == null || id.isBlank()) {
            return false;
        }
        try {
            return MythicBukkit.inst().getItemManager().getItem(id) != null;
        } catch (RuntimeException error) {
            return false;
        }
    }

    public boolean registered() {
        return registered;
    }

    /** 重新读取 MM 配置（需在物品缓存加载完成后调用）。 */
    public void scan() {
        if (!available) {
            return;
        }
        mmIndex.clear();
        for (AitItem item : plugin.items().allItems()) {
            if (!item.mmItem().isEmpty()) {
                mmIndex.put(item.mmItem().toLowerCase(Locale.ROOT), item.aid());
            }
        }
        File dir = new File("plugins/MythicMobs");
        if (!dir.isDirectory()) {
            plugin.getLogger().warning("未找到 MythicMobs 配置目录，跳过 MM 配置扫描");
            return;
        }
        links.load(dir, this::resolveAitToken, mmIndex);
        plugin.getLogger().info("MM 配置扫描完成：怪物 " + links.mobCount() + " 个、掉落表 " + links.tableCount()
                + " 个，识别 " + links.equipment().size() + " 个怪物的 AIT 装备引用");
        if (plugin.config().debug()) {
            links.equipment().forEach((mob, refs) -> plugin.getLogger().info("MM 装备: " + mob + " -> " + refs));
            links.dropLines().forEach((id, lines) -> plugin.getLogger().info("MM AIT 掉落: " + id + " -> " + lines));
        }
    }

    private long resolveAitToken(String token) {
        if (token == null || token.isBlank()) {
            return 0L;
        }
        String value = token.trim();
        try {
            long aid = Long.parseLong(value);
            return plugin.items().byAid(aid) == null ? 0L : aid;
        } catch (NumberFormatException ignored) {
            // 继续按物品名解析
        }
        Optional<AitItem> resolved = plugin.items().resolve(value);
        return resolved.map(AitItem::aid).orElse(0L);
    }

    /** 延迟重载 MM 掉落表，让已解析的 CustomDrop 重新触发注册。 */
    public void reloadDropTablesLater() {
        if (!available) {
            return;
        }
        plugin.schedulers().globalLater(() -> {
            try {
                DropExecutor manager = MythicBukkit.inst().getDropManager();
                manager.loadDropTables();
                plugin.getLogger().info("已重载 MythicMobs 掉落表，ait{...} 自定义掉落注册完成");
            } catch (Throwable error) {
                plugin.getLogger().warning("重载 MythicMobs 掉落表失败: " + error);
            }
        }, 2L);
    }

    // ------------------------------------------------------------- 事件

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDropLoad(MythicDropLoadEvent event) {
        if (!"ait".equalsIgnoreCase(event.getDropName())) {
            return;
        }
        MythicAitDrop drop = new MythicAitDrop(plugin, event.getConfig(), this::ownerOf);
        event.register(drop);
        if (plugin.config().debug()) {
            plugin.getLogger().info("已注册 MythicMobs 自定义掉落 ait{id=" + drop.idToken() + "}");
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onSpawn(MythicMobSpawnEvent event) {
        if (!plugin.items().ready()) {
            return;
        }
        String mobId = event.getMobType() == null ? null : event.getMobType().getInternalName();
        List<MythicMobLinks.EquipRef> refs = links.equipment(mobId);
        if (refs.isEmpty()) {
            return;
        }
        LivingEntity entity = event.getLivingEntity();
        if (entity == null) {
            return;
        }
        plugin.schedulers().entityLater(entity, () -> applyEquipment(entity, refs), 1L);
    }

    private void applyEquipment(LivingEntity entity, List<MythicMobLinks.EquipRef> refs) {
        if (entity == null || !entity.isValid()) {
            return;
        }
        EntityEquipment equipment = entity.getEquipment();
        if (equipment == null) {
            return;
        }
        for (MythicMobLinks.EquipRef ref : refs) {
            AitItem template = plugin.items().byAid(ref.aid());
            if (template == null || plugin.items().isExpired(template, System.currentTimeMillis() / 1000L)) {
                continue;
            }
            ItemStack stack = plugin.items().build(template, null, -1L, null);
            if (stack == null || stack.getType().isAir()) {
                continue;
            }
            switch (ref.slot()) {
                case "HEAD" -> equipment.setHelmet(stack);
                case "CHEST" -> equipment.setChestplate(stack);
                case "LEGS" -> equipment.setLeggings(stack);
                case "FEET" -> equipment.setBoots(stack);
                case "OFFHAND" -> equipment.setItemInOffHand(stack);
                default -> equipment.setItemInMainHand(stack);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(MythicMobDeathEvent event) {
        if (!plugin.items().ready()) {
            return;
        }
        if (!(event.getEntity() instanceof LivingEntity living)) {
            return;
        }
        UUID owner = ownerModeKiller() ? playerId(event.getKiller()) : null;
        List<ItemStack> drops = new ArrayList<>(event.getDrops());
        EntityEquipment equipment = living.getEquipment();
        if (equipment != null && plugin.config().wornDropEnabled()) {
            for (EquipmentSlot slot : WORN_SLOTS) {
                ItemStack worn = equipment.getItem(slot);
                if (worn == null || worn.getType().isAir() || !ItemTag.isAit(worn)) {
                    continue;
                }
                equipment.setItem(slot, null);
                if (Math.random() > plugin.config().wornDropChance()) {
                    continue;
                }
                int min = plugin.config().wornDropMin();
                int max = plugin.config().wornDropMax();
                int amount = min + (max > min ? (int) (Math.random() * (max - min + 1)) : 0);
                ItemStack copy = worn.clone();
                copy.setAmount(Math.max(1, Math.min(amount, copy.getType().getMaxStackSize())));
                drops.add(ItemTag.withOwner(copy, owner));
            }
        }
        for (int index = 0; index < drops.size(); index++) {
            ItemStack stack = drops.get(index);
            if (stack != null && !stack.getType().isAir() && ItemTag.isAit(stack)) {
                drops.set(index, ItemTag.withOwner(stack, owner));
            }
        }
        event.setDrops(drops);
    }

    // ------------------------------------------------------------- 归属

    private boolean ownerModeKiller() {
        return "killer".equalsIgnoreCase(plugin.config().mythicOwnerMode());
    }

    private UUID playerId(LivingEntity entity) {
        return entity instanceof Player player ? player.getUniqueId() : null;
    }

    /** 供自定义掉落使用：从 DropMetadata 解析击杀者/施法者。 */
    public UUID ownerOf(DropMetadata metadata) {
        if (metadata == null || !ownerModeKiller()) {
            return null;
        }
        try {
            Optional<AbstractEntity> cause = metadata.getCause();
            if (cause.isPresent()) {
                Entity entity = BukkitAdapter.adapt(cause.get());
                if (entity instanceof Player player) {
                    return player.getUniqueId();
                }
            }
        } catch (Throwable ignored) {
            // 元数据缺少击杀者时忽略
        }
        try {
            SkillCaster caster = metadata.getCaster();
            if (caster != null) {
                AbstractEntity abstractEntity = caster.getEntity();
                if (abstractEntity != null) {
                    Entity entity = BukkitAdapter.adapt(abstractEntity);
                    if (entity instanceof Player player) {
                        return player.getUniqueId();
                    }
                }
            }
        } catch (Throwable ignored) {
            // 施法者不是实体时忽略
        }
        return null;
    }

    // ------------------------------------------------------------- 导入

    /** 一键导入 MM 物品（需在服务器线程调用 MM API）。 */
    public CompletableFuture<Integer> importItems(String library) {
        if (!available) {
            return CompletableFuture.failedFuture(new IllegalStateException("MythicMobs 不可用"));
        }
        List<String> names = new ArrayList<>();
        List<ItemStack> stacks = new ArrayList<>();
        try {
            ItemManager manager = MythicBukkit.inst().getItemManager();
            for (MythicItem mythicItem : manager.getItems()) {
                try {
                    AbstractItemStack abstractStack = mythicItem.generateItemStack(1);
                    ItemStack stack = BukkitAdapter.adapt(abstractStack);
                    if (stack == null || stack.getType().isAir()) {
                        continue;
                    }
                    names.add(mythicItem.getInternalName());
                    stacks.add(stack);
                } catch (RuntimeException error) {
                    plugin.getLogger().warning("MM 物品构建失败 " + mythicItem.getInternalName() + ": " + error);
                }
            }
        } catch (Throwable error) {
            return CompletableFuture.failedFuture(error);
        }
        if (stacks.isEmpty()) {
            return CompletableFuture.completedFuture(0);
        }
        AtomicInteger counter = new AtomicInteger();
        CompletableFuture<Integer> chain = CompletableFuture.completedFuture(0);
        for (int index = 0; index < stacks.size(); index++) {
            String name = names.get(index);
            ItemStack stack = stacks.get(index);
            chain = chain.thenCompose(imported -> importOne(name, stack, library)
                    .thenApply(ok -> {
                        if (ok) {
                            counter.incrementAndGet();
                        }
                        return imported + (ok ? 1 : 0);
                    }));
        }
        return chain;
    }

    private CompletableFuture<Boolean> importOne(String mmName, ItemStack stack, String library) {
        try {
            ItemMeta meta = stack.getItemMeta();
            String display = meta != null && meta.hasDisplayName() ? meta.getDisplayName() : "";
            List<String> lore = meta != null && meta.hasLore() ? new ArrayList<>(meta.getLore()) : new ArrayList<>();
            byte[] data = stack.serializeAsBytes();
            long now = System.currentTimeMillis() / 1000L;
            AitItem existing = plugin.items().allItems().stream()
                    .filter(item -> item.mmItem().equalsIgnoreCase(mmName))
                    .findFirst()
                    .orElse(null);
            if (existing != null) {
                AitItem updated = new AitItem(existing.aid(), existing.library(), existing.key(),
                        stack.getType().name(), display, lore, Math.max(1, stack.getAmount()),
                        existing.expireAt(), data, mmName, existing.createdAt());
                return plugin.items().save(updated);
            }
            String key = plugin.items().ensureUniqueKey("mm_" + mmName);
            AitItem draft = new AitItem(0L, library, key, stack.getType().name(), display, lore,
                    Math.max(1, stack.getAmount()), 0L, data, mmName, now);
            return plugin.items().create(draft).thenApply(created -> created != null);
        } catch (RuntimeException error) {
            plugin.getLogger().warning("导入 MM 物品 " + mmName + " 失败: " + error);
            return CompletableFuture.completedFuture(false);
        }
    }
}
