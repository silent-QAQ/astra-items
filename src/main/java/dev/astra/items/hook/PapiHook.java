package dev.astra.items.hook;

import dev.astra.items.AstraItems;
import dev.astra.items.model.AitItem;
import dev.astra.items.model.ItemTag;
import dev.astra.items.util.Colors;
import dev.astra.items.util.Numbers;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * PlaceholderAPI 变量：
 * <ul>
 *   <li>%astraitems_material/name/lore/nbt/aid/key/library/amount/expire/expire_seconds/owner% 读取主手 AIT 物品；</li>
 *   <li>%astraitems_item_&lt;aid&gt;_&lt;变量&gt;% 读取指定模板；</li>
 *   <li>%astraitems_lib_&lt;库&gt;_size% 库内模板数量。</li>
 * </ul>
 * 同时注册 ait 标识符，两种写法均可用。
 */
public final class PapiHook extends PlaceholderExpansion {
    private static final Pattern ITEM_AID = Pattern.compile("^item_(\\d+)_(.+)$");
    private static final Pattern LIB_SIZE = Pattern.compile("^lib_(.+)_size$");

    private final AstraItems plugin;
    private final String identifier;

    public PapiHook(AstraItems plugin, String identifier) {
        this.plugin = plugin;
        this.identifier = identifier;
    }

    @Override
    public String getIdentifier() {
        return identifier;
    }

    @Override
    public String getAuthor() {
        return "Astra";
    }

    @Override
    public String getVersion() {
        return plugin.getPluginMeta().getVersion();
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public String onRequest(OfflinePlayer offlinePlayer, String params) {
        if (params == null || params.isEmpty()) {
            return "";
        }
        String query = params.toLowerCase(Locale.ROOT);
        Player player = offlinePlayer == null ? null : offlinePlayer.getPlayer();

        Matcher aidMatcher = ITEM_AID.matcher(query);
        if (aidMatcher.matches()) {
            long aid;
            try {
                aid = Long.parseLong(aidMatcher.group(1));
            } catch (NumberFormatException ex) {
                return "";
            }
            AitItem template = plugin.items().byAid(aid);
            if (template == null) {
                return "";
            }
            String value = variableOf(template, aidMatcher.group(2));
            return value == null ? "" : value;
        }

        Matcher sizeMatcher = LIB_SIZE.matcher(query);
        if (sizeMatcher.matches()) {
            return Integer.toString(plugin.items().items(sizeMatcher.group(1)).size());
        }

        if (player == null) {
            return "";
        }
        ItemStack stack = player.getInventory().getItemInMainHand();
        if (stack == null || stack.getType().isAir()) {
            return "";
        }
        String value = variableOf(stack, query);
        return value == null ? "" : value;
    }

    private String variableOf(ItemStack stack, String variable) {
        String var = variable.toLowerCase(Locale.ROOT);
        ItemMeta meta = stack.getItemMeta();
        switch (var) {
            case "material":
                return stack.getType().name();
            case "name":
                return meta != null && meta.hasDisplayName() ? meta.getDisplayName() : "";
            case "lore": {
                if (meta == null || !meta.hasLore()) {
                    return "";
                }
                List<String> lore = meta.getLore();
                return lore == null ? "" : String.join("\\n", lore);
            }
            case "nbt":
                return ItemTag.snbt(stack);
            case "nbt_raw": {
                try {
                    return Base64.getEncoder().encodeToString(stack.serializeAsBytes());
                } catch (RuntimeException ex) {
                    return "";
                }
            }
            case "aid":
            case "id":
                return Long.toString(ItemTag.aidOf(stack));
            case "key":
            case "item":
            case "aname":
                return nullToEmpty(ItemTag.keyOf(stack));
            case "library":
            case "ais":
                return nullToEmpty(ItemTag.libraryOf(stack));
            case "amount":
                return Integer.toString(stack.getAmount());
            case "expire":
                return Numbers.formatExpire(ItemTag.expireOf(stack));
            case "expire_seconds":
                return Long.toString(ItemTag.expireOf(stack));
            case "expire_remaining":
                return Numbers.formatRemaining(ItemTag.expireOf(stack), System.currentTimeMillis() / 1000L);
            case "owner":
                return ItemTag.ownerOf(stack) == null ? "" : ItemTag.ownerOf(stack).toString();
            case "mm":
                return nullToEmpty(ItemTag.mmOf(stack));
            default:
                return "";
        }
    }

    private String variableOf(AitItem template, String variable) {
        String var = variable.toLowerCase(Locale.ROOT);
        switch (var) {
            case "material":
                return template.material();
            case "name":
                return template.displayName().isEmpty() ? "" : Colors.color(template.displayName());
            case "lore": {
                if (template.lore().isEmpty()) {
                    return "";
                }
                List<String> lore = template.lore().stream().map(Colors::color).toList();
                return String.join("\\n", lore);
            }
            case "nbt": {
                String owner = "";
                StringBuilder out = new StringBuilder("{astraitems:{aid:").append(template.aid()).append('L');
                if (template.library() != null) {
                    out.append(",library:\"").append(template.library()).append('"');
                }
                out.append(",key:\"").append(template.key()).append('"');
                out.append(",expire:").append(template.expireAt()).append('L');
                if (!owner.isEmpty()) {
                    out.append(",owner:\"").append(owner).append('"');
                }
                return out.append("}}").toString();
            }
            case "aid":
            case "id":
                return Long.toString(template.aid());
            case "key":
            case "item":
            case "aname":
                return template.key();
            case "library":
            case "ais":
                return nullToEmpty(template.library());
            case "amount":
                return Integer.toString(template.amount());
            case "expire":
                return Numbers.formatExpire(template.expireAt());
            case "expire_seconds":
                return Long.toString(template.expireAt());
            case "expire_remaining":
                return Numbers.formatRemaining(template.expireAt(), System.currentTimeMillis() / 1000L);
            case "mm":
                return template.mmItem();
            default:
                return "";
        }
    }

    private String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
