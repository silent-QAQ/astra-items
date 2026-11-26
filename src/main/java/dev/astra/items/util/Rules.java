package dev.astra.items.util;

import java.util.UUID;

/** 有效期与掉落归属的纯逻辑判定。 */
public final class Rules {
    private Rules() {
    }

    /** expireAt<=0 表示永久。 */
    public static boolean expired(long expireAt, long nowSeconds) {
        return expireAt > 0L && nowSeconds >= expireAt;
    }

    /**
     * 首次拾取判定：无归属时可拾取；指定归属存在时仅归属玩家可拾取。
     *
     * @param owner 归属玩家，null 表示无归属
     * @param player 尝试拾取的玩家
     */
    public static boolean canPickup(UUID owner, UUID player) {
        return owner == null || owner.equals(player);
    }

    /** 归属在首次被归属玩家拾取后解除。 */
    public static boolean shouldReleaseOwner(UUID owner, UUID player) {
        return owner != null && owner.equals(player);
    }
}
