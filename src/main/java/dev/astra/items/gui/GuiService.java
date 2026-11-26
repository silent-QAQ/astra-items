package dev.astra.items.gui;

import dev.astra.items.AstraItems;
import dev.astra.items.model.AitItem;
import dev.astra.items.model.ItemTag;
import dev.astra.items.util.Numbers;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** GUI 交互：打开、取出、上传、快捷删除、翻页、三连清空。 */
public final class GuiService implements Listener {
    private static final long CLEAR_WINDOW_MS = 3000L;

    private final AstraItems plugin;
    private volatile GuiConfig config;
    private final Map<UUID, List<Long>> clearClicks = new ConcurrentHashMap<>();

    public GuiService(AstraItems plugin, GuiConfig config) {
        this.plugin = plugin;
        this.config = config;
    }

    public GuiConfig config() {
        return config;
    }

    /** /ait reload 时热替换 GUI 配置（无需重新注册监听器）。 */
    public void setConfig(GuiConfig reloaded) {
        if (reloaded != null) {
            this.config = reloaded;
        }
    }

    /** 必须在玩家所属线程调用。 */
    public void open(Player player, String library, int page) {
        LibraryGui gui = new LibraryGui(plugin, config, library, player, page);
        player.openInventory(gui.getInventory());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = false)
    public void onDrag(InventoryDragEvent event) {
        if (event.getInventory().getHolder() instanceof LibraryGui) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = false)
    public void onClick(InventoryClickEvent event) {
        if (!(event.getInventory().getHolder() instanceof LibraryGui gui)) {
            return;
        }
        if (!(event.getWhoClicked() instanceof Player player)) {
            event.setCancelled(true);
            return;
        }
        if (!gui.viewer().getUniqueId().equals(player.getUniqueId())) {
            event.setCancelled(true);
            return;
        }
        int raw = event.getRawSlot();
        int topSize = event.getView().getTopInventory().getSize();
        if (raw < 0) {
            return;
        }
        if (raw >= topSize) {
            // 玩家背包普通点击放行；Shift 点击 = 上传该物品（背包物品不消耗）
            if (event.isShiftClick() && player.hasPermission("astraitems.open")) {
                ItemStack source = event.getCurrentItem();
                if (source != null && !source.getType().isAir()) {
                    event.setCancelled(true);
                    upload(player, gui, source);
                }
            }
            return;
        }
        event.setCancelled(true);
        GuiSlot def = config.slot(raw);
        if (def == null) {
            return;
        }
        if (def.container()) {
            ItemStack cursor = event.getCursor();
            if (cursor != null && !cursor.getType().isAir()) {
                // 光标带物品：视为"放入展示槽"，即快速上传
                if (def.allowPut() && player.hasPermission("astraitems.open")) {
                    upload(player, gui, cursor);
                }
                return;
            }
            AitItem template = gui.itemAt(raw);
            if (template == null) {
                return;
            }
            if (event.getClick() == ClickType.SHIFT_RIGHT) {
                deleteTemplate(player, gui, template);
            } else if (event.getClick() == ClickType.LEFT) {
                take(player, template);
            }
            return;
        }
        if (config.prevSlot() >= 0 && raw == config.prevSlot() && config.prevSlot() != config.nextSlot()) {
            if (gui.page() > 0) {
                gui.reload(gui.page() - 1);
            }
            return;
        }
        if (config.nextSlot() >= 0 && raw == config.nextSlot() && config.prevSlot() != config.nextSlot()) {
            if (gui.page() + 1 < gui.pages()) {
                gui.reload(gui.page() + 1);
            }
            return;
        }
        if (config.clearSlot() >= 0 && raw == config.clearSlot()) {
            handleClear(player, gui);
        }
    }

    private void take(Player player, AitItem template) {
        ItemStack stack = plugin.items().build(template, player, -1L, null);
        if (stack == null) {
            plugin.messages().send(player, "gui-take-failed");
            return;
        }
        Map<Integer, ItemStack> leftover = player.getInventory().addItem(stack);
        if (!leftover.isEmpty()) {
            for (ItemStack rest : leftover.values()) {
                player.getWorld().dropItem(player.getLocation(), rest);
            }
            plugin.messages().send(player, "gui-take-full");
        }
        plugin.items().count(template.aid(), "take");
        plugin.fireItem(dev.astra.items.api.event.AitItemEvent.Action.TAKE, template,
                player.getName(), "amount=" + stack.getAmount());
        plugin.audit().log(player, "take", template.key(),
                "aid=" + template.aid() + " amount=" + stack.getAmount());
        plugin.messages().send(player, "gui-take-ok", Map.of(
                "name", plugin.items().displayName(template),
                "aid", Long.toString(template.aid()),
                "amount", Integer.toString(stack.getAmount())));
    }

    private void deleteTemplate(Player player, LibraryGui gui, AitItem template) {
        if (!player.hasPermission("astraitems.admin")) {
            plugin.messages().send(player, "no-permission");
            return;
        }
        String library = gui.library();
        plugin.items().removeFromLibrary(library, template.aid()).whenComplete((removed, error) ->
                plugin.schedulers().entity(player, () -> {
                    if (error != null || !Boolean.TRUE.equals(removed)) {
                        plugin.messages().send(player, "gui-delete-failed");
                        return;
                    }
                    plugin.messages().send(player, "gui-delete-ok", Map.of(
                            "key", template.key(),
                            "aid", Long.toString(template.aid())));
                    gui.reload();
                }));
    }

    private void handleClear(Player player, LibraryGui gui) {
        if (!player.hasPermission("astraitems.admin")) {
            plugin.messages().send(player, "no-permission");
            return;
        }
        long now = System.currentTimeMillis();
        List<Long> clicks = clearClicks.computeIfAbsent(player.getUniqueId(), key -> new ArrayList<>());
        clicks.removeIf(time -> now - time > CLEAR_WINDOW_MS);
        clicks.add(now);
        if (clicks.size() < 3) {
            plugin.messages().send(player, "gui-clear-hint", Map.of("times", Integer.toString(3 - clicks.size())));
            return;
        }
        clicks.clear();
        List<AitItem> templates = gui.pageItems();
        if (templates.isEmpty()) {
            plugin.messages().send(player, "gui-clear-empty");
            return;
        }
        String library = gui.library();
        List<AitItem> targets = new ArrayList<>(templates);
        clearSequentially(player, gui, library, targets, 0, 0);
    }

    private void clearSequentially(Player player, LibraryGui gui, String library, List<AitItem> targets,
                                   int index, int removed) {
        if (index >= targets.size()) {
            int finalRemoved = removed;
            plugin.schedulers().entity(player, () -> {
                plugin.messages().send(player, "gui-clear-ok", Map.of("count", Integer.toString(finalRemoved)));
                gui.reload();
            });
            return;
        }
        AitItem target = targets.get(index);
        plugin.items().removeFromLibrary(library, target.aid()).whenComplete((ok, error) ->
                clearSequentially(player, gui, library, targets, index + 1,
                        removed + (Boolean.TRUE.equals(ok) ? 1 : 0)));
    }

    private void upload(Player player, LibraryGui gui, ItemStack source) {
        String library = gui.library();
        AitItem draft = draftFrom(source, library);
        plugin.items().create(draft).whenComplete((created, error) ->
                plugin.schedulers().entity(player, () -> {
                    if (error != null || created == null) {
                        String reason = error == null ? "未知错误" : String.valueOf(error.getMessage());
                        plugin.messages().send(player, "gui-upload-failed", Map.of("error", reason));
                        return;
                    }
                    plugin.fireItem(dev.astra.items.api.event.AitItemEvent.Action.UPLOAD, created,
                            player.getName(), "library=" + created.library());
                    plugin.messages().send(player, "gui-upload-ok", Map.of(
                            "key", created.key(),
                            "aid", Long.toString(created.aid()),
                            "expire", Numbers.formatExpire(created.expireAt())));
                    gui.reload();
                }));
    }

    /** 把背包物品转为模板草稿（完整 NBT + 展示名 + Lore）。 */
    public AitItem draftFrom(ItemStack source, String library) {
        ItemStack copy = source.clone();
        ItemMeta meta = copy.getItemMeta();
        String display = meta != null && meta.hasDisplayName() ? meta.getDisplayName() : "";
        List<String> lore = meta != null && meta.hasLore() ? new ArrayList<>(meta.getLore()) : new ArrayList<>();
        String baseName = display.isEmpty() ? copy.getType().name() : display;
        String key = plugin.items().ensureUniqueKey(baseName);
        long expireAt = ItemTag.expireOf(copy);
        if (expireAt == 0L && plugin.config().defaultExpireSeconds() > 0L) {
            expireAt = System.currentTimeMillis() / 1000L + plugin.config().defaultExpireSeconds();
        }
        byte[] data;
        try {
            data = copy.serializeAsBytes();
        } catch (RuntimeException ex) {
            plugin.getLogger().warning("物品序列化失败，退化为 material 模板: " + ex.getMessage());
            data = null;
        }
        return new AitItem(0L, library, key, copy.getType().name(), display, lore,
                Math.max(1, copy.getAmount()), expireAt, data, ItemTag.mmOf(copy),
                System.currentTimeMillis() / 1000L);
    }

    /** 上传一个物品到指定库（供指令复用）。 */
    public void upload(Player player, String library, ItemStack source) {
        AitItem draft = draftFrom(source, library);
        plugin.items().create(draft).whenComplete((created, error) ->
                plugin.schedulers().entity(player, () -> {
                    if (error != null || created == null) {
                        plugin.messages().send(player, "items-add-failed", Map.of(
                                "error", error == null ? "未知错误" : String.valueOf(error.getMessage())));
                        return;
                    }
                    plugin.messages().send(player, "items-add-ok", Map.of(
                            "key", created.key(),
                            "aid", Long.toString(created.aid()),
                            "library", created.library(),
                            "expire", Numbers.formatExpire(created.expireAt())));
                }));
    }

    public static ItemStack stackOf(Material material) {
        return new ItemStack(material == null ? Material.AIR : material);
    }
}
