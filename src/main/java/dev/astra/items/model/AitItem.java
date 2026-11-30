package dev.astra.items.model;

import java.util.ArrayList;
import java.util.List;

/** 物品库模板（不可变；跨库共享同一 aid）。 */
public final class AitItem {
    private final long aid;
    private final String library;
    private final String key;
    private final String material;
    private final String displayName;
    private final List<String> lore;
    private final int amount;
    private final long expireAt;
    private final byte[] data;
    private final String mmItem;
    private final long createdAt;
    /** MythicMobs 技能行，例如 skill{s=横刀普攻技能} @self ~onLeftClick。 */
    private final List<String> skills;

    public AitItem(long aid, String library, String key, String material, String displayName, List<String> lore,
                   int amount, long expireAt, byte[] data, String mmItem, long createdAt) {
        this(aid, library, key, material, displayName, lore, amount, expireAt, data, mmItem, createdAt, List.of());
    }

    public AitItem(long aid, String library, String key, String material, String displayName, List<String> lore,
                   int amount, long expireAt, byte[] data, String mmItem, long createdAt, List<String> skills) {
        this.aid = aid;
        this.library = library;
        this.key = key;
        this.material = material == null ? "STONE" : material;
        this.displayName = displayName == null ? "" : displayName;
        this.lore = lore == null ? List.of() : List.copyOf(lore);
        this.amount = Math.max(1, amount);
        this.expireAt = Math.max(0L, expireAt);
        this.data = data;
        this.mmItem = mmItem == null ? "" : mmItem;
        this.createdAt = createdAt;
        this.skills = skills == null ? List.of() : List.copyOf(skills);
    }

    public long aid() {
        return aid;
    }

    public String library() {
        return library;
    }

    public String key() {
        return key;
    }

    public String material() {
        return material;
    }

    public String displayName() {
        return displayName;
    }

    public List<String> lore() {
        return lore;
    }

    public int amount() {
        return amount;
    }

    public long expireAt() {
        return expireAt;
    }

    public byte[] data() {
        return data;
    }

    public String mmItem() {
        return mmItem;
    }

    public long createdAt() {
        return createdAt;
    }

    public List<String> skills() {
        return skills;
    }

    public AitItem withAid(long newAid) {
        return new AitItem(newAid, library, key, material, displayName, lore, amount, expireAt, data, mmItem,
                createdAt, skills);
    }

    public AitItem withLibrary(String newLibrary) {
        return new AitItem(aid, newLibrary, key, material, displayName, lore, amount, expireAt, data, mmItem,
                createdAt, skills);
    }

    public AitItem withKey(String newKey) {
        return new AitItem(aid, library, newKey, material, displayName, lore, amount, expireAt, data, mmItem,
                createdAt, skills);
    }

    public AitItem withCreatedAt(long newCreatedAt) {
        return new AitItem(aid, library, key, material, displayName, lore, amount, expireAt, data, mmItem,
                newCreatedAt, skills);
    }

    /** 用新材质/NBT/名称/Lore/数量覆盖内容，保留 aid、key、库、有效期与 MM 关联。 */
    public AitItem withContent(String newMaterial, String newDisplayName, List<String> newLore,
                               int newAmount, byte[] newData) {
        return new AitItem(aid, library, key, newMaterial, newDisplayName, newLore, newAmount,
                expireAt, newData, mmItem, createdAt, skills);
    }

    public AitItem withExpireAt(long newExpireAt) {
        return new AitItem(aid, library, key, material, displayName, lore, amount, newExpireAt, data, mmItem,
                createdAt, skills);
    }

    public AitItem withSkills(List<String> newSkills) {
        return new AitItem(aid, library, key, material, displayName, lore, amount, expireAt, data, mmItem,
                createdAt, newSkills);
    }

    /** 复制一份 Lore 列表用于渲染，避免调用方修改内部状态。 */
    public List<String> loreCopy() {
        return new ArrayList<>(lore);
    }

    @Override
    public String toString() {
        return "AitItem{aid=" + aid + ", library='" + library + "', key='" + key + "', material='" + material + "'}";
    }
}
