package dev.astra.items.util;

import java.util.List;
import java.util.Map;

/** 颜色与占位符替换工具（仅依赖 JDK，便于离线测试）。 */
public final class Colors {
    private Colors() {
    }

    /** 支持 & 颜色码、&#RRGGBB 十六进制色，并透传 § 颜色码。 */
    public static String color(String input) {
        if (input == null || input.isEmpty()) {
            return input;
        }
        String text = hex(input);
        return org.bukkit.ChatColor.translateAlternateColorCodes('&', text);
    }

    private static String hex(String input) {
        StringBuilder out = new StringBuilder(input.length() + 8);
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if ((c == '&' || c == '\u00a7') && i + 7 < input.length() && input.charAt(i + 1) == '#'
                    && isHex(input, i + 2, i + 8)) {
                out.append('\u00a7').append('x');
                for (int k = i + 2; k < i + 8; k++) {
                    out.append('\u00a7').append(input.charAt(k));
                }
                i += 7;
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    private static boolean isHex(String text, int from, int to) {
        for (int i = from; i < to; i++) {
            if (Character.digit(text.charAt(i), 16) < 0) {
                return false;
            }
        }
        return true;
    }

    /** 去掉颜色码，用于生成物品名/日志。 */
    public static String strip(String input) {
        if (input == null) {
            return null;
        }
        return org.bukkit.ChatColor.stripColor(color(input));
    }

    public static List<String> colorAll(List<String> lines) {
        return lines == null ? List.of() : lines.stream().map(Colors::color).toList();
    }

    /** 支持 {key} 与 %key% 两种占位符写法（消息用前者，GUI 模板用后者）。 */
    public static String fill(String text, Map<String, String> values) {
        if (text == null || values == null || values.isEmpty()) {
            return text;
        }
        String out = text;
        for (Map.Entry<String, String> entry : values.entrySet()) {
            String value = entry.getValue() == null ? "" : entry.getValue();
            out = out.replace("{" + entry.getKey() + "}", value)
                    .replace("%" + entry.getKey() + "%", value);
        }
        return out;
    }
}
