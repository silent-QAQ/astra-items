package dev.astra.items.model;

/** 物品库（多库支持）。 */
public record Library(String name, String title, long createdAt) {
    public Library {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("库名不能为空");
        }
    }

    public String displayTitle() {
        return title == null || title.isBlank() ? name : title;
    }
}
