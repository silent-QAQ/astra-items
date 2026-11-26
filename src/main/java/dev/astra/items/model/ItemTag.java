package dev.astra.items.model;

import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.util.UUID;

/**
 * AIT 物品独有 NBT（Paper PersistentDataContainer，等价物品 NBT）。
 * 键：aid（物品库 id）、library、key、expire（过期时间戳秒）、owner（掉落归属）、mm（MM 物品 id）。
 */
public final class ItemTag {
    private static NamespacedKey aidKey;
    private static NamespacedKey libraryKey;
    private static NamespacedKey itemKey;
    private static NamespacedKey expireKey;
    private static NamespacedKey ownerKey;
    private static NamespacedKey mmKey;
    private static NamespacedKey serialKey;
    private static NamespacedKey signKey;

    private ItemTag() {
    }

    public static void init(Plugin plugin) {
        aidKey = new NamespacedKey(plugin, "aid");
        libraryKey = new NamespacedKey(plugin, "library");
        itemKey = new NamespacedKey(plugin, "key");
        expireKey = new NamespacedKey(plugin, "expire");
        ownerKey = new NamespacedKey(plugin, "owner");
        mmKey = new NamespacedKey(plugin, "mm");
        serialKey = new NamespacedKey(plugin, "serial");
        signKey = new NamespacedKey(plugin, "sign");
    }

    public static boolean isAit(ItemStack stack) {
        return aidOf(stack) > 0L;
    }

    public static long aidOf(ItemStack stack) {
        if (stack == null || stack.getType().isAir() || !stack.hasItemMeta()) {
            return 0L;
        }
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) {
            return 0L;
        }
        Long value = meta.getPersistentDataContainer().get(aidKey, PersistentDataType.LONG);
        return value == null ? 0L : value;
    }

    public static String libraryOf(ItemStack stack) {
        return readString(stack, libraryKey);
    }

    public static String keyOf(ItemStack stack) {
        return readString(stack, itemKey);
    }

    public static String mmOf(ItemStack stack) {
        return readString(stack, mmKey);
    }

    public static long expireOf(ItemStack stack) {
        if (stack == null || !stack.hasItemMeta()) {
            return 0L;
        }
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) {
            return 0L;
        }
        Long value = meta.getPersistentDataContainer().get(expireKey, PersistentDataType.LONG);
        return value == null ? 0L : value;
    }

    public static UUID ownerOf(ItemStack stack) {
        String text = readString(stack, ownerKey);
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(text);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    public static ItemStack tag(ItemStack stack, long aid, String library, String key, long expireAt, UUID owner) {
        if (stack == null) {
            return null;
        }
        ItemStack copy = stack.clone();
        ItemMeta meta = copy.getItemMeta();
        if (meta == null) {
            return copy;
        }
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        pdc.set(aidKey, PersistentDataType.LONG, aid);
        if (library != null && !library.isBlank()) {
            pdc.set(libraryKey, PersistentDataType.STRING, library);
        }
        if (key != null && !key.isBlank()) {
            pdc.set(itemKey, PersistentDataType.STRING, key);
        }
        if (expireAt > 0L) {
            pdc.set(expireKey, PersistentDataType.LONG, expireAt);
        } else {
            // 模板为永久或本次未指定有效期时，清除可能残留的旧过期标签
            pdc.remove(expireKey);
        }
        if (owner != null) {
            pdc.set(ownerKey, PersistentDataType.STRING, owner.toString());
        } else {
            // 避免从旧掉落物上传的模板把旧归属带进新物品
            pdc.remove(ownerKey);
        }
        copy.setItemMeta(meta);
        return copy;
    }

    public static ItemStack withOwner(ItemStack stack, UUID owner) {
        if (stack == null) {
            return null;
        }
        ItemStack copy = stack.clone();
        ItemMeta meta = copy.getItemMeta();
        if (meta == null) {
            return copy;
        }
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        if (owner == null) {
            pdc.remove(ownerKey);
        } else {
            pdc.set(ownerKey, PersistentDataType.STRING, owner.toString());
        }
        copy.setItemMeta(meta);
        return copy;
    }

    public static ItemStack clearOwner(ItemStack stack) {
        if (stack == null || !stack.hasItemMeta()) {
            return stack;
        }
        ItemStack copy = stack.clone();
        ItemMeta meta = copy.getItemMeta();
        if (meta == null) {
            return copy;
        }
        meta.getPersistentDataContainer().remove(ownerKey);
        copy.setItemMeta(meta);
        return copy;
    }

    public static ItemStack tagMm(ItemStack stack, String mmItem) {
        if (stack == null || mmItem == null || mmItem.isBlank()) {
            return stack;
        }
        ItemStack copy = stack.clone();
        ItemMeta meta = copy.getItemMeta();
        if (meta == null) {
            return copy;
        }
        meta.getPersistentDataContainer().set(mmKey, PersistentDataType.STRING, mmItem);
        copy.setItemMeta(meta);
        return copy;
    }

    public static String serialOf(ItemStack stack) {
        return readString(stack, serialKey);
    }

    public static String signOf(ItemStack stack) {
        return readString(stack, signKey);
    }

    /** 写入实例序列号与指纹（防复制校验用）。 */
    public static ItemStack stamp(ItemStack stack, String serial, String sign) {
        if (stack == null || serial == null || sign == null) {
            return stack;
        }
        ItemStack copy = stack.clone();
        ItemMeta meta = copy.getItemMeta();
        if (meta == null) {
            return copy;
        }
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        pdc.set(serialKey, PersistentDataType.STRING, serial);
        pdc.set(signKey, PersistentDataType.STRING, sign);
        copy.setItemMeta(meta);
        return copy;
    }

    /** AIT 自有标签的 SNBT 片段，供 %astraitems_nbt% 变量使用。 */
    public static String snbt(ItemStack stack) {
        if (stack == null || !stack.hasItemMeta()) {
            return "{}";
        }
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) {
            return "{}";
        }
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        StringBuilder out = new StringBuilder("{astraitems:{");
        boolean first = true;
        Long aid = pdc.get(aidKey, PersistentDataType.LONG);
        if (aid != null) {
            out.append("aid:").append(aid).append('L');
            first = false;
        }
        String library = pdc.get(libraryKey, PersistentDataType.STRING);
        if (library != null) {
            first = appendString(out, "library", library, first);
        }
        String key = pdc.get(itemKey, PersistentDataType.STRING);
        if (key != null) {
            first = appendString(out, "key", key, first);
        }
        Long expire = pdc.get(expireKey, PersistentDataType.LONG);
        if (expire != null) {
            if (!first) {
                out.append(',');
            }
            out.append("expire:").append(expire).append('L');
            first = false;
        }
        String owner = pdc.get(ownerKey, PersistentDataType.STRING);
        if (owner != null) {
            first = appendString(out, "owner", owner, first);
        }
        String mm = pdc.get(mmKey, PersistentDataType.STRING);
        if (mm != null) {
            first = appendString(out, "mm", mm, first);
        }
        String serial = pdc.get(serialKey, PersistentDataType.STRING);
        if (serial != null) {
            first = appendString(out, "serial", serial, first);
        }
        String sign = pdc.get(signKey, PersistentDataType.STRING);
        if (sign != null) {
            appendString(out, "sign", sign, first);
        }
        return out.append("}}").toString();
    }

    private static boolean appendString(StringBuilder out, String name, String value, boolean first) {
        if (!first) {
            out.append(',');
        }
        out.append(name).append(":\"").append(value.replace("\\", "\\\\").replace("\"", "\\\"")).append('"');
        return false;
    }

    private static String readString(ItemStack stack, NamespacedKey key) {
        if (stack == null || !stack.hasItemMeta() || key == null) {
            return null;
        }
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) {
            return null;
        }
        return meta.getPersistentDataContainer().get(key, PersistentDataType.STRING);
    }
}
