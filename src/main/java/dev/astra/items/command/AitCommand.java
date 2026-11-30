package dev.astra.items.command;

import dev.astra.items.AstraItems;
import dev.astra.items.gui.LibraryGui;
import dev.astra.items.model.AitItem;
import dev.astra.items.model.Library;
import dev.astra.items.model.ItemTag;
import dev.astra.items.util.Colors;
import dev.astra.items.util.Numbers;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/** /ait 主指令（含子命令与 Tab 补全）。 */
public final class AitCommand implements TabExecutor {
    private static final String PERM_ADMIN = "astraitems.admin";
    private static final String PERM_OPEN = "astraitems.open";

    private final AstraItems plugin;

    public AitCommand(AstraItems plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            help(sender);
            return true;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "items", "item" -> items(sender, args);
            case "give" -> give(sender, args);
            case "drop" -> drop(sender, args);
            case "dropis" -> dropis(sender, args);
            case "mm" -> mythic(sender, args);
            case "reload" -> reload(sender);
            case "storage" -> storage(sender);
            case "stats" -> stats(sender, args);
            case "backup" -> backup(sender, args);
            case "audit" -> auditTail(sender, args);
            case "api" -> apiStatus(sender);
            case "verify" -> verify(sender, args);
            case "sync" -> syncStatus(sender);
            case "debug" -> debug(sender, args);
            case "help", "?" -> help(sender);
            default -> {
                plugin.messages().send(sender, "usage");
                return true;
            }
        }
        return true;
    }

    private void help(CommandSender sender) {
        for (String line : plugin.messages().raw("help").split("\n")) {
            sender.sendMessage(ChatColor.translateAlternateColorCodes('&',
                    line.replace("{prefix}", plugin.messages().raw("prefix"))));
        }
    }

    // ------------------------------------------------------------- items

    private void items(CommandSender sender, String[] args) {
        if (args.length < 2) {
            plugin.messages().send(sender, "usage");
            return;
        }
        String action = args[1].toLowerCase(Locale.ROOT);
        switch (action) {
            case "create" -> itemsCreate(sender, args);
            case "open" -> itemsOpen(sender, args);
            case "give" -> itemsGive(sender, args);
            case "delete" -> itemsDelete(sender, args);
            case "join" -> itemsJoin(sender, args);
            case "add" -> itemsAdd(sender, args);
            case "list" -> itemsList(sender, args);
            case "update" -> itemsUpdate(sender, args);
            case "copy" -> itemsCopy(sender, args);
            case "rename" -> itemsRename(sender, args);
            case "move" -> itemsMove(sender, args);
            case "check" -> itemsCheck(sender, args);
            default -> plugin.messages().send(sender, "usage");
        }
    }

    private void itemsCreate(CommandSender sender, String[] args) {
        if (!require(sender, PERM_ADMIN)) {
            return;
        }
        if (args.length < 3) {
            plugin.messages().send(sender, "usage");
            return;
        }
        String name = args[2].toLowerCase(Locale.ROOT);
        if (!name.matches("[a-z0-9_\\-]{1,32}")) {
            plugin.messages().send(sender, "library-name-invalid");
            return;
        }
        if (!plugin.items().ready()) {
            plugin.messages().send(sender, "not-ready");
            return;
        }
        plugin.items().createLibrary(name, name).whenComplete((created, error) -> {
            if (error != null) {
                reply(sender, "library-create-failed", Map.of("error", String.valueOf(error.getMessage())));
            } else if (Boolean.TRUE.equals(created)) {
                reply(sender, "library-created", Map.of("library", name));
            } else {
                reply(sender, "library-exists", Map.of("library", name));
            }
        });
    }

    private void itemsOpen(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            plugin.messages().send(sender, "player-only");
            return;
        }
        if (!player.hasPermission(PERM_OPEN)) {
            plugin.messages().send(player, "no-permission");
            return;
        }
        String requested = args.length >= 3 ? args[2] : plugin.config().defaultLibrary();
        Optional<String> library = plugin.items().canonicalLibrary(requested);
        if (library.isEmpty()) {
            plugin.messages().send(player, "library-missing", Map.of("library", requested));
            return;
        }
        if (!plugin.items().ready()) {
            plugin.messages().send(player, "not-ready");
            return;
        }
        String resolved = library.get();
        plugin.schedulers().entity(player, () -> plugin.gui().open(player, resolved, 0));
    }

    private void itemsGive(CommandSender sender, String[] args) {
        if (!require(sender, PERM_ADMIN)) {
            return;
        }
        if (args.length < 3) {
            plugin.messages().send(sender, "usage");
            return;
        }
        String library;
        String playerName;
        if (args.length >= 4) {
            library = args[2];
            playerName = args[3];
        } else if (Bukkit.getPlayerExact(args[2]) != null) {
            library = plugin.config().defaultLibrary();
            playerName = args[2];
        } else {
            library = args[2];
            playerName = sender instanceof Player player ? player.getName() : null;
        }
        if (playerName == null) {
            plugin.messages().send(sender, "player-only");
            return;
        }
        Player target = Bukkit.getPlayerExact(playerName);
        if (target == null) {
            plugin.messages().send(sender, "player-offline", Map.of("player", playerName));
            return;
        }
        Optional<String> canonical = plugin.items().canonicalLibrary(library);
        if (canonical.isEmpty()) {
            plugin.messages().send(sender, "library-missing", Map.of("library", library));
            return;
        }
        List<AitItem> templates = plugin.items().items(canonical.get());
        if (templates.isEmpty()) {
            plugin.messages().send(sender, "items-empty", Map.of("library", canonical.get()));
            return;
        }
        long now = System.currentTimeMillis() / 1000L;
        List<ItemStack> stacks = new ArrayList<>();
        for (AitItem template : templates) {
            if (plugin.items().isExpired(template, now)) {
                continue;
            }
            ItemStack stack = plugin.items().build(template, target, -1L, null);
            if (stack != null) {
                stacks.add(stack);
            }
        }
        plugin.schedulers().entity(target, () -> {
            int given = 0;
            for (ItemStack stack : stacks) {
                Map<Integer, ItemStack> leftover = target.getInventory().addItem(stack);
                plugin.items().count(ItemTag.aidOf(stack), "give");
                given++;
                if (!leftover.isEmpty()) {
                    for (ItemStack rest : leftover.values()) {
                        target.getWorld().dropItem(target.getLocation(), rest);
                    }
                }
            }
            plugin.audit().log(sender, "give-library", target.getName(),
                    "library=" + canonical.get() + " count=" + given);
            plugin.messages().send(sender, "items-given", Map.of(
                    "player", target.getName(),
                    "library", canonical.get(),
                    "count", Integer.toString(given)));
        });
    }

    private void itemsDelete(CommandSender sender, String[] args) {
        if (!require(sender, PERM_ADMIN)) {
            return;
        }
        if (args.length < 3) {
            plugin.messages().send(sender, "usage");
            return;
        }
        Optional<String> canonical = plugin.items().canonicalLibrary(args[2]);
        if (canonical.isEmpty()) {
            plugin.messages().send(sender, "library-missing", Map.of("library", args[2]));
            return;
        }
        if (args.length < 4 || !args[3].equalsIgnoreCase("confirm")) {
            plugin.messages().send(sender, "library-delete-confirm", Map.of("library", canonical.get()));
            return;
        }
        int size = plugin.items().items(canonical.get()).size();
        plugin.items().deleteLibrary(canonical.get()).whenComplete((removed, error) -> {
            if (error != null) {
                reply(sender, "library-delete-failed", Map.of("error", String.valueOf(error.getMessage())));
            } else if (Boolean.TRUE.equals(removed)) {
                plugin.audit().log(sender, "delete-library", canonical.get(), "templates=" + size);
                reply(sender, "library-deleted", Map.of(
                        "library", canonical.get(),
                        "count", Integer.toString(size)));
            } else {
                reply(sender, "library-missing", Map.of("library", canonical.get()));
            }
        });
    }

    private void itemsJoin(CommandSender sender, String[] args) {
        if (!require(sender, PERM_ADMIN)) {
            return;
        }
        if (args.length < 4) {
            plugin.messages().send(sender, "usage");
            return;
        }
        Optional<String> canonical = plugin.items().canonicalLibrary(args[2]);
        if (canonical.isEmpty()) {
            plugin.messages().send(sender, "library-missing", Map.of("library", args[2]));
            return;
        }
        Optional<AitItem> template = plugin.items().resolve(args[3]);
        if (template.isEmpty()) {
            plugin.messages().send(sender, "item-not-found", Map.of("item", args[3]));
            return;
        }
        String library = canonical.get();
        plugin.items().join(library, template.get().aid()).whenComplete((added, error) -> {
            if (error != null) {
                reply(sender, "item-join-failed", Map.of("error", String.valueOf(error.getMessage())));
            } else if (Boolean.TRUE.equals(added)) {
                reply(sender, "item-joined", Map.of(
                        "library", library,
                        "key", template.get().key(),
                        "aid", Long.toString(template.get().aid())));
            } else {
                reply(sender, "item-join-exists", Map.of("aid", Long.toString(template.get().aid())));
            }
        });
    }

    private void itemsAdd(CommandSender sender, String[] args) {
        if (!require(sender, PERM_ADMIN)) {
            return;
        }
        if (args.length < 5) {
            plugin.messages().send(sender, "usage");
            return;
        }
        boolean hand = args[2].equalsIgnoreCase("hand");
        String libraryToken = hand ? args[3] : args[2];
        String keyToken = hand ? args[4] : args[3];
        String materialToken = hand ? null : args[4];
        String expireToken = args.length >= (hand ? 6 : 6) ? args[5] : null;
        Optional<String> canonical = plugin.items().canonicalLibrary(libraryToken);
        if (canonical.isEmpty()) {
            plugin.messages().send(sender, "library-missing", Map.of("library", libraryToken));
            return;
        }
        long expireSeconds = plugin.config().defaultExpireSeconds();
        if (expireToken != null) {
            long parsed = Numbers.parseSeconds(expireToken);
            if (parsed < 0L) {
                plugin.messages().send(sender, "expire-invalid", Map.of("expire", expireToken));
                return;
            }
            expireSeconds = parsed;
        }
        long expireAt = expireSeconds > 0L ? System.currentTimeMillis() / 1000L + expireSeconds : 0L;
        String library = canonical.get();
        String key = plugin.items().ensureUniqueKey(keyToken);
        if (hand) {
            if (!(sender instanceof Player player)) {
                plugin.messages().send(sender, "player-only");
                return;
            }
            ItemStack inHand = player.getInventory().getItemInMainHand();
            if (inHand == null || inHand.getType().isAir()) {
                plugin.messages().send(sender, "hand-empty");
                return;
            }
            AitItem draftFromHand = plugin.gui().draftFrom(inHand, library);
            AitItem draft = new AitItem(0L, library, key, draftFromHand.material(),
                    draftFromHand.displayName(), draftFromHand.lore(), draftFromHand.amount(),
                    expireAt, draftFromHand.data(), draftFromHand.mmItem(), System.currentTimeMillis() / 1000L);
            createAndReport(sender, draft);
            return;
        }
        Material material = Material.matchMaterial(materialToken);
        if (material == null || material.isAir()) {
            plugin.messages().send(sender, "material-invalid", Map.of("material", String.valueOf(materialToken)));
            return;
        }
        AitItem draft = new AitItem(0L, library, key, material.name(), "", List.of(), 1,
                expireAt, null, "", System.currentTimeMillis() / 1000L);
        createAndReport(sender, draft);
    }

    private void createAndReport(CommandSender sender, AitItem draft) {
        plugin.items().create(draft).whenComplete((created, error) -> {
            if (error != null || created == null) {
                reply(sender, "items-add-failed", Map.of(
                        "error", error == null ? "unknown" : String.valueOf(error.getMessage())));
                return;
            }
            plugin.audit().log(sender, "create", created.key(), "aid=" + created.aid() + " library=" + created.library());
            reply(sender, "items-add-ok", Map.of(
                    "key", created.key(),
                    "aid", Long.toString(created.aid()),
                    "library", created.library(),
                    "expire", Numbers.formatExpire(created.expireAt())));
        });
    }

    private void itemsList(CommandSender sender, String[] args) {
        if (!require(sender, PERM_ADMIN)) {
            return;
        }
        String libraryToken = args.length >= 3 ? args[2] : plugin.config().defaultLibrary();
        Optional<String> canonical = plugin.items().canonicalLibrary(libraryToken);
        if (canonical.isEmpty()) {
            plugin.messages().send(sender, "library-missing", Map.of("library", libraryToken));
            return;
        }
        int page = 1;
        if (args.length >= 4) {
            try {
                page = Math.max(1, Integer.parseInt(args[3]));
            } catch (NumberFormatException ex) {
                page = 1;
            }
        }
        List<AitItem> items = plugin.items().items(canonical.get());
        int perPage = 10;
        int pages = Math.max(1, (items.size() + perPage - 1) / perPage);
        page = Math.min(page, pages);
        sender.sendMessage(plugin.messages().format("list-header", Map.of(
                "library", canonical.get(),
                "page", Integer.toString(page),
                "pages", Integer.toString(pages),
                "total", Integer.toString(items.size()))));
        int from = (page - 1) * perPage;
        for (int index = from; index < Math.min(items.size(), from + perPage); index++) {
            AitItem item = items.get(index);
            sender.sendMessage(plugin.messages().format("list-line", Map.of(
                    "aid", Long.toString(item.aid()),
                    "key", item.key(),
                    "material", item.material(),
                    "amount", Integer.toString(item.amount()),
                    "expire", Numbers.formatExpire(item.expireAt()),
                    "mm", item.mmItem())));
        }
    }

    // ------------------------------------------------------------- give / drop

    private void give(CommandSender sender, String[] args) {
        if (!require(sender, PERM_ADMIN)) {
            return;
        }
        if (args.length < 3) {
            plugin.messages().send(sender, "usage");
            return;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) {
            plugin.messages().send(sender, "player-offline", Map.of("player", args[1]));
            return;
        }
        Optional<AitItem> resolved = plugin.items().resolve(args[2]);
        if (resolved.isEmpty()) {
            plugin.messages().send(sender, "item-not-found", Map.of("item", args[2]));
            return;
        }
        AitItem template = resolved.get();
        int amount = template.amount();
        if (args.length >= 4) {
            try {
                amount = Math.max(1, Integer.parseInt(args[3]));
            } catch (NumberFormatException ex) {
                plugin.messages().send(sender, "amount-invalid", Map.of("amount", args[3]));
                return;
            }
        }
        long expireOverride = -1L;
        if (args.length >= 5) {
            long parsed = Numbers.parseSeconds(args[4]);
            if (parsed < 0L) {
                plugin.messages().send(sender, "expire-invalid", Map.of("expire", args[4]));
                return;
            }
            expireOverride = parsed;
        }
        ItemStack base = plugin.items().build(template, target, expireOverride, null);
        if (base == null) {
            plugin.messages().send(sender, "item-not-found", Map.of("item", args[2]));
            return;
        }
        int max = Math.max(1, base.getType().getMaxStackSize());
        String finalTarget = target.getName();
        int finalAmount = amount;
        plugin.schedulers().entity(target, () -> {
            int remaining = finalAmount;
            int given = 0;
            while (remaining > 0) {
                int stackAmount = Math.min(remaining, max);
                ItemStack stack = base.clone();
                stack.setAmount(stackAmount);
                Map<Integer, ItemStack> leftover = target.getInventory().addItem(stack);
                given += stackAmount - leftover.values().stream().mapToInt(ItemStack::getAmount).sum();
                for (ItemStack rest : leftover.values()) {
                    target.getWorld().dropItem(target.getLocation(), rest);
                }
                remaining -= stackAmount;
            }
            if (given > 0) {
                plugin.items().count(template.aid(), "give");
            }
            plugin.audit().log(sender, "give", finalTarget,
                    template.key() + " x" + given + " (aid=" + template.aid() + ")");
            plugin.messages().send(sender, "item-given", Map.of(
                    "player", finalTarget,
                    "item", template.key(),
                    "aid", Long.toString(template.aid()),
                    "amount", Integer.toString(given)));
            if (sender instanceof Player giver && !giver.getUniqueId().equals(target.getUniqueId())) {
                plugin.messages().send(target, "item-received", Map.of(
                        "item", plugin.items().displayName(template),
                        "amount", Integer.toString(given)));
            }
        });
    }

    private void drop(CommandSender sender, String[] args) {
        if (!require(sender, PERM_ADMIN)) {
            return;
        }
        if (args.length < 5) {
            plugin.messages().send(sender, "usage");
            return;
        }
        Optional<AitItem> resolved = plugin.items().resolve(args[1]);
        if (resolved.isEmpty()) {
            plugin.messages().send(sender, "item-not-found", Map.of("item", args[1]));
            return;
        }
        Location location = parseLocation(sender, args, 2);
        if (location == null) {
            return;
        }
        java.util.UUID owner = resolveOptionalOwner(sender, args, 5);
        if (args.length >= 6 && owner == null && !"none".equalsIgnoreCase(args[5])) {
            return;
        }
        ItemStack stack = plugin.items().build(resolved.get(), sender instanceof Player player ? player : null, -1L, owner);
        if (stack == null) {
            plugin.messages().send(sender, "item-not-found", Map.of("item", args[1]));
            return;
        }
        plugin.drops().drop(location, stack, owner);
        plugin.messages().send(sender, "dropped", Map.of(
                "item", resolved.get().key(),
                "aid", Long.toString(resolved.get().aid()),
                "x", format(location.getX()),
                "y", format(location.getY()),
                "z", format(location.getZ())));
    }

    private void dropis(CommandSender sender, String[] args) {
        if (!require(sender, PERM_ADMIN)) {
            return;
        }
        if (args.length < 5) {
            plugin.messages().send(sender, "usage");
            return;
        }
        Optional<String> canonical = plugin.items().canonicalLibrary(args[1]);
        if (canonical.isEmpty()) {
            plugin.messages().send(sender, "library-missing", Map.of("library", args[1]));
            return;
        }
        Location location = parseLocation(sender, args, 2);
        if (location == null) {
            return;
        }
        java.util.UUID owner = resolveOptionalOwner(sender, args, 5);
        if (args.length >= 6 && owner == null && !"none".equalsIgnoreCase(args[5])) {
            return;
        }
        List<AitItem> templates = plugin.items().items(canonical.get());
        if (templates.isEmpty()) {
            plugin.messages().send(sender, "items-empty", Map.of("library", canonical.get()));
            return;
        }
        long now = System.currentTimeMillis() / 1000L;
        int count = 0;
        for (AitItem template : templates) {
            if (plugin.items().isExpired(template, now)) {
                continue;
            }
            ItemStack stack = plugin.items().build(template,
                    sender instanceof Player player ? player : null, -1L, owner);
            if (stack != null) {
                plugin.drops().drop(location, stack, owner);
                count++;
            }
        }
        plugin.messages().send(sender, "dropped-all", Map.of(
                "library", canonical.get(),
                "count", Integer.toString(count)));
    }

    private Location parseLocation(CommandSender sender, String[] args, int from) {
        World world = sender instanceof Player player ? player.getWorld() : Bukkit.getWorlds().get(0);
        try {
            double x = coordinate(args[from], sender instanceof Player player ? player.getLocation().getX() : 0.0);
            double y = coordinate(args[from + 1], sender instanceof Player player ? player.getLocation().getY() : 64.0);
            double z = coordinate(args[from + 2], sender instanceof Player player ? player.getLocation().getZ() : 0.0);
            return new Location(world, x, y, z);
        } catch (RuntimeException ex) {
            plugin.messages().send(sender, "coord-invalid");
            return null;
        }
    }

    private double coordinate(String token, double base) {
        if (token.startsWith("~")) {
            if (token.length() == 1) {
                return base;
            }
            return base + Double.parseDouble(token.substring(1));
        }
        return Double.parseDouble(token);
    }

    /** 第 index 个参数为可选归属玩家；未提供或 none 时返回 null（不视为错误）。 */
    private java.util.UUID resolveOptionalOwner(CommandSender sender, String[] args, int index) {
        if (args.length <= index) {
            return null;
        }
        String token = args[index];
        if (token == null || token.isBlank() || token.equalsIgnoreCase("none")) {
            return null;
        }
        return resolveOwner(sender, token);
    }

    private java.util.UUID resolveOwner(CommandSender sender, String token) {
        if (token == null || token.equalsIgnoreCase("none")) {
            return null;
        }
        Player online = Bukkit.getPlayerExact(token);
        if (online != null) {
            return online.getUniqueId();
        }
        Player self = sender instanceof Player player ? player : null;
        if (self != null && self.getName().equalsIgnoreCase(token)) {
            return self.getUniqueId();
        }
        plugin.messages().send(sender, "player-offline", Map.of("player", token));
        return null;
    }

    private String format(double value) {
        return Numbers.format(value);
    }

    // ------------------------------------------------------------- mm / reload

    private void mythic(CommandSender sender, String[] args) {
        if (!require(sender, PERM_ADMIN)) {
            return;
        }
        if (args.length < 2) {
            plugin.messages().send(sender, "mm-usage");
            return;
        }
        switch (args[1].toLowerCase(Locale.ROOT)) {
            case "import" -> {
                if (!plugin.mythic().available()) {
                    plugin.messages().send(sender, "mm-unavailable");
                    return;
                }
                String library = args.length >= 3 ? args[2] : plugin.config().mythicImportLibrary();
                Optional<String> canonical = plugin.items().canonicalLibrary(library);
                if (canonical.isEmpty()) {
                    String created = library.toLowerCase(Locale.ROOT);
                    plugin.items().createLibrary(created, library)
                            .thenRun(() -> runImport(sender, created));
                    return;
                }
                runImport(sender, canonical.get());
            }
            case "scan" -> {
                if (!plugin.mythic().available()) {
                    plugin.messages().send(sender, "mm-unavailable");
                    return;
                }
                plugin.mythic().scan();
                plugin.messages().send(sender, "mm-scan-done", Map.of(
                        "mobs", Integer.toString(plugin.mythic().links().mobCount()),
                        "tables", Integer.toString(plugin.mythic().links().tableCount()),
                        "equipment", Integer.toString(plugin.mythic().links().equipment().size())));
            }
            case "reload" -> {
                if (!plugin.mythic().available()) {
                    plugin.messages().send(sender, "mm-unavailable");
                    return;
                }
                plugin.mythic().scan();
                plugin.mythic().reloadDropTablesLater();
                plugin.messages().send(sender, "mm-reloaded");
            }
            default -> plugin.messages().send(sender, "mm-usage");
        }
    }

    private void runImport(CommandSender sender, String library) {
        // MythicMobs API 必须在服务器线程调用，避免异步访问注册表/实体
        plugin.schedulers().global(() -> {
            plugin.messages().send(sender, "mm-import-start", Map.of("library", library));
            plugin.mythic().importItems(library).whenComplete((count, error) -> {
                if (error != null) {
                    reply(sender, "mm-import-failed", Map.of("error", String.valueOf(error.getMessage())));
                    return;
                }
                reply(sender, "mm-import-done", Map.of(
                        "library", library,
                        "count", Integer.toString(count == null ? 0 : count)));
                plugin.schedulers().global(() -> plugin.mythic().scan());
            });
        });
    }

    /** 查看当前存储方式、数据位置与数量（切换存储后可用它确认迁移结果）。 */
    private void storage(CommandSender sender) {
        if (!require(sender, PERM_ADMIN)) {
            return;
        }
        dev.astra.items.storage.StorageState state = new dev.astra.items.storage.StorageState(plugin);
        String active = state.readActive();
        plugin.storage().libraries().thenCombine(plugin.storage().countAll(), (libraries, count) ->
                plugin.messages().format("storage-status", Map.of(
                        "type", plugin.storageType(),
                        "path", dev.astra.items.storage.StorageFactory.describe(plugin, plugin.config(),
                                plugin.storageType()),
                        "active", active == null ? "无记录" : active,
                        "libraries", Integer.toString(libraries.size()),
                        "items", Long.toString(count))))
                .thenAccept(text -> plugin.schedulers().global(() -> sender.sendMessage(text)))
                .exceptionally(error -> {
                    plugin.getLogger().warning("读取存储状态失败: " + error);
                    return null;
                });
    }

    /** 诊断：构建一次物品，打印材质/攻击力修饰符/技能行/模板标签。 */
    private void debugItem(CommandSender sender, String token) {
        AitItem item = resolveAid(token);
        if (item == null) {
            sender.sendMessage(Colors.color("&c模板不存在: " + token));
            return;
        }
        org.bukkit.inventory.ItemStack stack = plugin.items().build(item, null, -1L, null);
        sender.sendMessage(Colors.color("&b模板 #" + item.aid() + " " + item.key()
                + " 材质=" + stack.getType() + " 数量=" + stack.getAmount()));
        org.bukkit.inventory.meta.ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            sender.sendMessage(Colors.color("&7显示名=" + meta.getDisplayName()
                    + " Lore行=" + (meta.getLore() == null ? 0 : meta.getLore().size())));
            var modifiers = meta.getAttributeModifiers();
            if (modifiers == null || modifiers.isEmpty()) {
                sender.sendMessage(Colors.color("&7属性修饰符：无（原版攻击力照常生效）"));
            } else {
                for (var entry : modifiers.entries()) {
                    sender.sendMessage(Colors.color("&7属性 " + entry.getKey()
                            + " " + entry.getValue().getOperation() + " " + entry.getValue().getAmount()
                            + " 槽位=" + entry.getValue().getSlotGroup()));
                }
            }
        }
        sender.sendMessage(Colors.color("&7模板标签 aid=" + dev.astra.items.model.ItemTag.aidOf(stack)
                + " 技能行=" + item.skills().size()
                + " 解析=" + plugin.skills().lines(item).size()));
    }

    /** 诊断：解析并打印模板里的 MythicMobs 技能行。 */
    private void debugSkills(CommandSender sender, String[] args) {
        if (args.length < 3) {
            sender.sendMessage(Colors.color("&c用法: /ait debug skills <aid|物品名>"));
            return;
        }
        AitItem item = resolveAid(args[2]);
        if (item == null) {
            sender.sendMessage(Colors.color("&c模板不存在: " + args[2]));
            return;
        }
        long aid = item.aid();
        List<dev.astra.items.skill.SkillLine> lines = plugin.skills().lines(item);
        sender.sendMessage(Colors.color("&b模板 #" + aid + " " + item.key() + " 共 " + lines.size() + " 条技能行"));
        for (dev.astra.items.skill.SkillLine line : lines) {
            String state = line.valid() ? "&a有效" : "&c无效：" + line.error();
            sender.sendMessage(Colors.color("&7- " + state + " &f" + line.raw()
                    + (line.valid() ? " &7(技能=" + line.skillName() + " 触发=" + line.trigger()
                    + (line.timer() ? ":" + line.timerSeconds() + "s" : "") + ")" : "")));
        }
    }

    /** 诊断：渲染指定库的 GUI 并把槽位内容打印到控制台，便于无客户端时校验布局。 */
    private void debug(CommandSender sender, String[] args) {
        if (!require(sender, PERM_ADMIN)) {
            return;
        }
        if (args.length >= 2 && args[1].equalsIgnoreCase("skills")) {
            debugSkills(sender, args);
            return;
        }
        if (args.length >= 3 && args[1].equalsIgnoreCase("item")) {
            debugItem(sender, args[2]);
            return;
        }
        if (args.length >= 3 && args[1].equalsIgnoreCase("skill")) {
            String name = args[2];
            boolean exists = plugin.skills().mmHasSkill(name);
            sender.sendMessage(Colors.color("&bMythicMobs 技能 " + name + "："
                    + (exists ? "&a存在" : "&c不存在（或未安装 MythicMobs）")));
            return;
        }
        if (args.length < 3 || !args[1].equalsIgnoreCase("gui")) {
            plugin.messages().send(sender, "debug-usage");
            return;
        }
        // /ait debug gui <库> [玩家] [页码]
        Optional<String> canonical = plugin.items().canonicalLibrary(args[2]);
        if (canonical.isEmpty()) {
            plugin.messages().send(sender, "library-missing", Map.of("library", args[2]));
            return;
        }
        // 控制台预览时 viewer 为 null：跳过 PAPI 解析，仅校验布局与物品渲染
        Player viewer = null;
        if (args.length >= 4 && !args[3].equals("-") && !args[3].equalsIgnoreCase("console")) {
            viewer = Bukkit.getPlayerExact(args[3]);
            if (viewer == null) {
                plugin.messages().send(sender, "player-offline", Map.of("player", args[3]));
                return;
            }
        } else if (sender instanceof Player player) {
            viewer = player;
        }
        int page = 0;
        if (args.length >= 5) {
            try {
                page = Math.max(0, Integer.parseInt(args[4]) - 1);
            } catch (NumberFormatException ignored) {
                page = 0;
            }
        }
        LibraryGui gui = new LibraryGui(plugin, plugin.gui().config(), canonical.get(), viewer, page);
        sender.sendMessage(plugin.messages().format("debug-gui-header", Map.of(
                "library", canonical.get(),
                "page", Integer.toString(gui.page() + 1),
                "pages", Integer.toString(gui.pages()),
                "total", Integer.toString(gui.total()))));
        for (int slot = 0; slot < gui.getInventory().getSize(); slot++) {
            ItemStack stack = gui.getInventory().getItem(slot);
            if (stack == null || stack.getType().isAir()) {
                continue;
            }
            String name = stack.getItemMeta() != null && stack.getItemMeta().hasDisplayName()
                    ? stack.getItemMeta().getDisplayName() : "";
            String lore = "";
            if (stack.getItemMeta() != null && stack.getItemMeta().hasLore()
                    && stack.getItemMeta().getLore() != null && !stack.getItemMeta().getLore().isEmpty()) {
                List<String> lines = stack.getItemMeta().getLore();
                lore = String.join(" / ", lines.subList(0, Math.min(12, lines.size())));
            }
            sender.sendMessage(plugin.messages().format("debug-gui-line", Map.of(
                    "slot", Integer.toString(slot),
                    "material", stack.getType().name(),
                    "amount", Integer.toString(stack.getAmount()),
                    "name", name,
                    "lore", lore)));
        }
    }

    private void reload(CommandSender sender) {
        if (!require(sender, PERM_ADMIN)) {
            return;
        }
        plugin.reloadEverything().whenComplete((done, error) -> {
            if (error != null) {
                reply(sender, "reload-failed", Map.of("error", String.valueOf(error.getMessage())));
            } else {
                reply(sender, "reload-done", Map.of());
            }
        });
    }

    // ------------------------------------------------------------- 工具

    private boolean require(CommandSender sender, String permission) {
        if (sender.hasPermission(permission) || sender.hasPermission(PERM_ADMIN)) {
            return true;
        }
        plugin.messages().send(sender, "no-permission");
        return false;
    }

    private void reply(CommandSender sender, String key, Map<String, String> placeholders) {
        Runnable task = () -> plugin.messages().send(sender, key, placeholders);
        if (sender instanceof org.bukkit.entity.Entity entity) {
            plugin.schedulers().entity(entity, task);
        } else {
            plugin.schedulers().global(task);
        }
    }

    // ------------------------------------------------------------- Tab

    // ------------------------------------------------------------- 模板维护与新功能

    private void itemsUpdate(CommandSender sender, String[] args) {
        if (!require(sender, PERM_ADMIN)) {
            return;
        }
        if (args.length < 4 || !"hand".equalsIgnoreCase(args[2])) {
            plugin.messages().send(sender, "update-usage");
            return;
        }
        if (!(sender instanceof Player player)) {
            plugin.messages().send(sender, "player-only");
            return;
        }
        AitItem item = resolveAid(args[3]);
        if (item == null) {
            plugin.messages().send(sender, "item-not-found", Map.of("item", args[3]));
            return;
        }
        plugin.schedulers().entity(player, () -> {
            ItemStack hand = player.getInventory().getItemInMainHand();
            if (hand == null || hand.getType().isAir()) {
                plugin.messages().send(sender, "update-hand-empty");
                return;
            }
            String material = hand.getType().name();
            plugin.items().updateFromStack(item, hand).thenAccept(updated ->
                    plugin.schedulers().entity(player, () -> {
                        if (updated) {
                            plugin.messages().send(sender, "update-ok", Map.of(
                                    "aid", Long.toString(item.aid()), "key", item.key(), "material", material));
                            plugin.audit().log(sender, "update-hand", item.key(),
                                    "aid=" + item.aid() + " material=" + material);
                        } else {
                            plugin.messages().send(sender, "update-failed");
                        }
                    })).exceptionally(error -> {
                plugin.schedulers().global(() -> plugin.messages().send(sender, "update-failed"));
                return null;
            });
        });
    }

    private void itemsCopy(CommandSender sender, String[] args) {
        if (!require(sender, PERM_ADMIN)) {
            return;
        }
        if (args.length < 5) {
            plugin.messages().send(sender, "copy-usage");
            return;
        }
        AitItem source = findInLibrary(args[2], args[3]);
        if (source == null) {
            plugin.messages().send(sender, "item-not-found", Map.of("item", args[3]));
            return;
        }
        String newKey = dev.astra.items.item.ItemService.sanitizeKey(args[4]);
        if (plugin.items().byKey(newKey) != null) {
            plugin.messages().send(sender, "copy-exists", Map.of("key", newKey));
            return;
        }
        String target = args.length >= 6 ? args[5] : source.library();
        Optional<String> canonical = plugin.items().canonicalLibrary(target);
        if (canonical.isEmpty()) {
            plugin.messages().send(sender, "library-missing", Map.of("library", target));
            return;
        }
        plugin.items().copy(source, newKey, canonical.get()).thenAccept(created ->
                plugin.schedulers().global(() -> {
                    plugin.messages().send(sender, "copy-ok", Map.of(
                            "key", created.key(), "aid", Long.toString(created.aid()),
                            "library", created.library()));
                    plugin.audit().log(sender, "copy", created.key(),
                            "from=" + source.key() + " aid=" + created.aid() + " library=" + created.library());
                })).exceptionally(error -> {
            plugin.schedulers().global(() -> plugin.messages().send(sender, "copy-failed",
                    Map.of("error", String.valueOf(error.getMessage()))));
            return null;
        });
    }

    private void itemsRename(CommandSender sender, String[] args) {
        if (!require(sender, PERM_ADMIN)) {
            return;
        }
        if (args.length < 5) {
            plugin.messages().send(sender, "rename-usage");
            return;
        }
        AitItem item = findInLibrary(args[2], args[3]);
        if (item == null) {
            plugin.messages().send(sender, "item-not-found", Map.of("item", args[3]));
            return;
        }
        String newKey = dev.astra.items.item.ItemService.sanitizeKey(args[4]);
        AitItem existing = plugin.items().byKey(newKey);
        if (existing != null && existing.aid() != item.aid()) {
            plugin.messages().send(sender, "rename-exists", Map.of("key", newKey));
            return;
        }
        String oldKey = item.key();
        plugin.items().rename(item, newKey).thenAccept(done ->
                plugin.schedulers().global(() -> {
                    if (done) {
                        plugin.messages().send(sender, "rename-ok", Map.of(
                                "old", oldKey, "key", newKey, "aid", Long.toString(item.aid())));
                        plugin.audit().log(sender, "rename", newKey, "old=" + oldKey + " aid=" + item.aid());
                    } else {
                        plugin.messages().send(sender, "rename-failed");
                    }
                })).exceptionally(error -> {
            plugin.schedulers().global(() -> plugin.messages().send(sender, "rename-failed"));
            return null;
        });
    }

    private void itemsMove(CommandSender sender, String[] args) {
        if (!require(sender, PERM_ADMIN)) {
            return;
        }
        if (args.length < 5) {
            plugin.messages().send(sender, "move-usage");
            return;
        }
        AitItem item = findInLibrary(args[2], args[3]);
        if (item == null) {
            plugin.messages().send(sender, "item-not-found", Map.of("item", args[3]));
            return;
        }
        Optional<String> from = plugin.items().canonicalLibrary(args[2]);
        Optional<String> to = plugin.items().canonicalLibrary(args[4]);
        if (from.isEmpty()) {
            plugin.messages().send(sender, "library-missing", Map.of("library", args[2]));
            return;
        }
        if (to.isEmpty()) {
            plugin.messages().send(sender, "library-missing", Map.of("library", args[4]));
            return;
        }
        if (from.get().equalsIgnoreCase(to.get())) {
            plugin.messages().send(sender, "move-same", Map.of("library", to.get()));
            return;
        }
        plugin.items().move(item, from.get(), to.get()).thenAccept(done ->
                plugin.schedulers().global(() -> {
                    if (done) {
                        plugin.messages().send(sender, "move-ok", Map.of(
                                "key", item.key(), "from", from.get(), "to", to.get()));
                        plugin.audit().log(sender, "move", item.key(), from.get() + " -> " + to.get());
                    } else {
                        plugin.messages().send(sender, "move-failed");
                    }
                })).exceptionally(error -> {
            plugin.schedulers().global(() -> plugin.messages().send(sender, "move-failed"));
            return null;
        });
    }

    private void itemsCheck(CommandSender sender, String[] args) {
        if (!require(sender, PERM_ADMIN)) {
            return;
        }
        plugin.schedulers().global(() -> {
            List<String> issues = plugin.items().validate();
            if (issues.isEmpty()) {
                plugin.messages().send(sender, "check-clean", Map.of(
                        "items", Integer.toString(plugin.items().allItems().size())));
                return;
            }
            plugin.messages().send(sender, "check-header", Map.of("count", Integer.toString(issues.size())));
            int limit = Math.min(40, issues.size());
            for (int index = 0; index < limit; index++) {
                plugin.messages().send(sender, "check-issue", Map.of("issue", issues.get(index)));
            }
            if (issues.size() > limit) {
                plugin.messages().send(sender, "check-footer", Map.of(
                        "more", Integer.toString(issues.size() - limit)));
            }
            plugin.audit().log(sender, "check", "-", "issues=" + issues.size());
        });
    }

    private void stats(CommandSender sender, String[] args) {
        if (!require(sender, PERM_ADMIN)) {
            return;
        }
        String metric = args.length >= 2 ? args[1].toLowerCase(Locale.ROOT) : "give";
        int page = 1;
        if (args.length >= 3) {
            try {
                page = Math.max(1, Integer.parseInt(args[2]));
            } catch (NumberFormatException error) {
                plugin.messages().send(sender, "stats-usage");
                return;
            }
        }
        int requested = page;
        plugin.storage().stats().thenAccept(stats -> {
            List<Map.Entry<Long, Long>> ranked = new ArrayList<>();
            stats.forEach((aid, metrics) -> {
                Long value = metrics.get(metric);
                if (value != null) {
                    ranked.add(Map.entry(aid, value));
                }
            });
            ranked.sort((left, right) -> Long.compare(right.getValue(), left.getValue()));
            int size = 10;
            int pages = Math.max(1, (ranked.size() + size - 1) / size);
            int current = Math.min(requested, pages);
            List<String> lines = new ArrayList<>();
            for (int index = (current - 1) * size; index < Math.min(ranked.size(), current * size); index++) {
                Map.Entry<Long, Long> entry = ranked.get(index);
                AitItem item = plugin.items().byAid(entry.getKey());
                lines.add(plugin.messages().format("stats-line", Map.of(
                        "rank", Integer.toString(index + 1),
                        "aid", Long.toString(entry.getKey()),
                        "key", item == null ? "-" : item.key(),
                        "name", item == null ? "-" : Colors.strip(item.displayName()),
                        "count", Long.toString(entry.getValue()))));
            }
            String header = plugin.messages().format("stats-header", Map.of(
                    "metric", metric, "page", Integer.toString(current),
                    "pages", Integer.toString(pages), "total", Integer.toString(ranked.size())));
            plugin.schedulers().global(() -> {
                if (ranked.isEmpty()) {
                    plugin.messages().send(sender, "stats-empty", Map.of("metric", metric));
                    return;
                }
                sender.sendMessage(header);
                lines.forEach(sender::sendMessage);
            });
        }).exceptionally(error -> {
            plugin.schedulers().global(() -> plugin.messages().send(sender, "stats-empty",
                    Map.of("metric", metric)));
            return null;
        });
    }

    private void backup(CommandSender sender, String[] args) {
        if (!require(sender, PERM_ADMIN)) {
            return;
        }
        String tag = args.length >= 2 ? args[1] : "manual";
        if (plugin.backup() == null) {
            plugin.messages().send(sender, "backup-failed", Map.of("error", "服务未初始化"));
            return;
        }
        plugin.messages().send(sender, "backup-start", Map.of("tag", tag));
        plugin.backup().snapshot(tag).thenAccept(path -> plugin.schedulers().global(() -> {
            plugin.messages().send(sender, "backup-ok", Map.of(
                    "file", path.getFileName().toString(), "size", humanSize(path)));
            plugin.audit().log(sender, "backup", path.getFileName().toString(), "tag=" + tag);
        })).exceptionally(error -> {
            plugin.schedulers().global(() -> plugin.messages().send(sender, "backup-failed",
                    Map.of("error", String.valueOf(error.getMessage()))));
            return null;
        });
    }

    private void auditTail(CommandSender sender, String[] args) {
        if (!require(sender, PERM_ADMIN)) {
            return;
        }
        if (plugin.audit() == null || !plugin.audit().enabled()) {
            plugin.messages().send(sender, "audit-disabled");
            return;
        }
        int count = 20;
        if (args.length >= 2) {
            try {
                count = Math.max(1, Math.min(200, Integer.parseInt(args[1])));
            } catch (NumberFormatException error) {
                plugin.messages().send(sender, "audit-usage");
                return;
            }
        }
        int limit = count;
        java.nio.file.Path path = plugin.audit().path();
        plugin.schedulers().async(() -> {
            List<String> lines = new ArrayList<>();
            try {
                if (java.nio.file.Files.isRegularFile(path)) {
                    List<String> all = java.nio.file.Files.readAllLines(path);
                    int from = Math.max(0, all.size() - limit);
                    lines.addAll(all.subList(from, all.size()));
                }
            } catch (java.io.IOException error) {
                plugin.getLogger().warning("读取审计日志失败：" + error.getMessage());
            }
            plugin.schedulers().global(() -> {
                if (lines.isEmpty()) {
                    plugin.messages().send(sender, "audit-empty", Map.of("file", path.getFileName().toString()));
                    return;
                }
                plugin.messages().send(sender, "audit-header", Map.of("count", Integer.toString(lines.size())));
                lines.forEach(line -> plugin.messages().send(sender, "audit-line", Map.of("line", line)));
            });
        });
    }

    private void apiStatus(CommandSender sender) {
        if (!require(sender, PERM_ADMIN)) {
            return;
        }
        boolean running = plugin.httpApi() != null && plugin.httpApi().running();
        plugin.messages().send(sender, "api-status", Map.of(
                "enabled", plugin.config().apiEnabled() ? "是" : "否",
                "running", running ? "是" : "否",
                "bind", plugin.config().apiBind(),
                "port", Integer.toString(plugin.config().apiPort()),
                "url", running ? plugin.httpApi().url() : "-",
                "token", plugin.config().apiToken().isBlank() ? "未设置" : "已设置",
                "readonly", plugin.config().apiReadOnly() ? "只读" : "可写"));
    }

    private void verify(CommandSender sender, String[] args) {
        if (!require(sender, PERM_ADMIN)) {
            return;
        }
        List<Player> targets = new ArrayList<>();
        if (args.length >= 2) {
            Player target = Bukkit.getPlayerExact(args[1]);
            if (target == null) {
                plugin.messages().send(sender, "player-offline", Map.of("player", args[1]));
                return;
            }
            targets.add(target);
        } else {
            targets.addAll(Bukkit.getOnlinePlayers());
        }
        if (targets.isEmpty() || plugin.scanner() == null) {
            plugin.messages().send(sender, "verify-clean", Map.of("players", "0"));
            return;
        }
        plugin.messages().send(sender, "verify-start", Map.of("players", Integer.toString(targets.size())));
        plugin.schedulers().async(() -> {
            List<String> issues = plugin.scanner().scan(targets);
            plugin.schedulers().global(() -> {
                if (issues.isEmpty()) {
                    plugin.messages().send(sender, "verify-clean", Map.of("players", Integer.toString(targets.size())));
                } else {
                    plugin.messages().send(sender, "verify-header", Map.of("count", Integer.toString(issues.size())));
                    issues.forEach(issue -> plugin.messages().send(sender, "verify-issue", Map.of("issue", issue)));
                }
                plugin.audit().log(sender, "verify", "-", "players=" + targets.size() + " issues=" + issues.size());
            });
        });
    }

    private void syncStatus(CommandSender sender) {
        if (!require(sender, PERM_ADMIN)) {
            return;
        }
        plugin.messages().send(sender, "sync-status", Map.of(
                "type", plugin.storageType(),
                "mode", plugin.syncService() == null ? "未启动" : plugin.syncService().describe()));
    }

    private AitItem resolveAid(String token) {
        try {
            long aid = Long.parseLong(token);
            return aid > 0L ? plugin.items().byAid(aid) : null;
        } catch (NumberFormatException error) {
            return plugin.items().byKey(token);
        }
    }

    private AitItem findInLibrary(String library, String token) {
        Optional<String> canonical = plugin.items().canonicalLibrary(library);
        if (canonical.isEmpty()) {
            return null;
        }
        AitItem item = resolveAid(token);
        if (item == null) {
            return null;
        }
        boolean member = plugin.items().items(canonical.get()).stream()
                .anyMatch(candidate -> candidate.aid() == item.aid());
        return member ? item : null;
    }

    private static String humanSize(java.nio.file.Path path) {
        try {
            long bytes = java.nio.file.Files.size(path);
            if (bytes < 1024L) {
                return bytes + " B";
            }
            if (bytes < 1024L * 1024L) {
                return String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0);
            }
            return String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0));
        } catch (java.io.IOException error) {
            return "?";
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        if (args.length == 1) {
            return filter(List.of("items", "give", "drop", "dropis", "mm", "reload", "storage", "debug",
                    "stats", "backup", "audit", "api", "verify", "sync", "help"), args[0]);
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "items" -> {
                if (args.length == 2) {
                    return filter(List.of("create", "open", "give", "delete", "join", "add", "list",
                            "update", "copy", "rename", "move", "check"), args[1]);
                }
                String action = args[1].toLowerCase(Locale.ROOT);
                switch (action) {
                    case "open", "delete", "list" -> {
                        return filter(libraryNames(), args[args.length - 1]);
                    }
                    case "give" -> {
                        if (args.length == 3) {
                            List<String> options = new ArrayList<>(libraryNames());
                            options.addAll(playerNames());
                            return filter(options, args[2]);
                        }
                        if (args.length == 4) {
                            return filter(playerNames(), args[3]);
                        }
                    }
                    case "join" -> {
                        if (args.length == 3) {
                            return filter(libraryNames(), args[2]);
                        }
                        return filter(itemTokens(), args[3]);
                    }
                    case "add" -> {
                        if (args.length == 3) {
                            return filter(List.of("hand"), args[2]);
                        }
                        if (args.length == 4) {
                            return filter(libraryNames(), args[3]);
                        }
                    }
                    case "update" -> {
                        if (args.length == 3) {
                            return filter(List.of("hand"), args[2]);
                        }
                        if (args.length == 4) {
                            return filter(itemTokens(), args[3]);
                        }
                    }
                    case "copy", "rename", "move" -> {
                        if (args.length == 3) {
                            return filter(libraryNames(), args[2]);
                        }
                        if (args.length == 4) {
                            return filter(itemTokens(), args[3]);
                        }
                        if (args.length == 6 && action.equals("copy") || args.length == 5 && action.equals("move")) {
                            return filter(libraryNames(), args[args.length - 1]);
                        }
                    }
                    default -> {
                        return List.of();
                    }
                }
            }
            case "give" -> {
                if (args.length == 2) {
                    return filter(playerNames(), args[1]);
                }
                if (args.length == 3) {
                    return filter(itemTokens(), args[2]);
                }
            }
            case "drop" -> {
                if (args.length == 2) {
                    return filter(itemTokens(), args[1]);
                }
            }
            case "dropis" -> {
                if (args.length == 2) {
                    return filter(libraryNames(), args[1]);
                }
            }
            case "debug" -> {
                if (args.length == 2) {
                    return filter(List.of("gui"), args[1]);
                }
                if (args.length == 3) {
                    return filter(libraryNames(), args[2]);
                }
                if (args.length == 4) {
                    return filter(playerNames(), args[3]);
                }
            }
            case "stats" -> {
                if (args.length == 2) {
                    return filter(List.of("give", "drop", "pickup", "take"), args[1]);
                }
            }
            case "verify" -> {
                if (args.length == 2) {
                    return filter(playerNames(), args[1]);
                }
            }
            case "mm" -> {
                if (args.length == 2) {
                    return filter(List.of("import", "scan", "reload"), args[1]);
                }
                if (args.length == 3 && args[1].equalsIgnoreCase("import")) {
                    return filter(libraryNames(), args[2]);
                }
            }
            default -> {
                return List.of();
            }
        }
        return out;
    }

    private List<String> filter(List<String> options, String prefix) {
        String start = prefix == null ? "" : prefix.toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<>();
        for (String option : options) {
            if (option.toLowerCase(Locale.ROOT).startsWith(start)) {
                out.add(option);
            }
        }
        return out;
    }

    private List<String> libraryNames() {
        List<String> out = new ArrayList<>();
        for (Library library : plugin.items().libraries()) {
            out.add(library.name());
        }
        return out;
    }

    private List<String> playerNames() {
        List<String> out = new ArrayList<>();
        for (Player player : Bukkit.getOnlinePlayers()) {
            out.add(player.getName());
        }
        return out;
    }

    private List<String> itemTokens() {
        Map<String, String> unique = new LinkedHashMap<>();
        for (AitItem item : plugin.items().keysMatching("")) {
            unique.put(item.key(), Long.toString(item.aid()));
        }
        List<String> out = new ArrayList<>(unique.keySet());
        out.addAll(unique.values());
        return out;
    }
}
