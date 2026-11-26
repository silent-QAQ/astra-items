package dev.astra.items.api;

import dev.astra.items.model.AitItem;

import java.util.List;

/** 模板快照（只读，跨线程安全）。 */
public record ApiItem(long aid, String library, String key, String material, String displayName,
                      List<String> lore, int amount, long expireAt, String mmItem,
                      boolean hasData, long createdAt) {

    public static ApiItem from(AitItem item) {
        if (item == null) {
            return null;
        }
        return new ApiItem(item.aid(), item.library(), item.key(), item.material(), item.displayName(),
                List.copyOf(item.lore()), item.amount(), item.expireAt(), item.mmItem(),
                item.data() != null && item.data().length > 0, item.createdAt());
    }
}
