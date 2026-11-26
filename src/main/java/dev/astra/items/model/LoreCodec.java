package dev.astra.items.model;

import java.util.ArrayList;
import java.util.List;

/** Lore 文本与字符串列表互转（数据库存单列 TEXT，避免依赖特定数据库数组类型）。 */
public final class LoreCodec {
    private LoreCodec() {
    }

    public static String encode(List<String> lore) {
        if (lore == null || lore.isEmpty()) {
            return "";
        }
        StringBuilder out = new StringBuilder();
        for (String line : lore) {
            if (out.length() > 0) {
                out.append('\n');
            }
            out.append(line.replace("\\", "\\\\").replace("\n", "\\n"));
        }
        return out.toString();
    }

    public static List<String> decode(String text) {
        if (text == null || text.isEmpty()) {
            return new ArrayList<>();
        }
        List<String> lines = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\\' && i + 1 < text.length()) {
                char next = text.charAt(++i);
                if (next == 'n') {
                    current.append('\n');
                } else if (next == '\\') {
                    current.append('\\');
                } else {
                    current.append('\\').append(next);
                }
            } else if (c == '\n') {
                lines.add(current.toString());
                current.setLength(0);
            } else {
                current.append(c);
            }
        }
        lines.add(current.toString());
        return lines;
    }
}
