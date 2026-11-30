package dev.astra.items.util;

import java.util.ArrayList;
import java.util.List;

/** 技能行在数据库 TEXT 字段里的编码（换行分隔，行内换行会被压平）。 */
public final class SkillCodec {
    private SkillCodec() {
    }

    public static String encode(List<String> lines) {
        if (lines == null || lines.isEmpty()) {
            return "";
        }
        StringBuilder builder = new StringBuilder();
        for (String line : lines) {
            if (line == null || line.isBlank()) {
                continue;
            }
            if (builder.length() > 0) {
                builder.append('\n');
            }
            builder.append(line.replace('\n', ' ').replace('\r', ' ').trim());
        }
        return builder.toString();
    }

    public static List<String> decode(String raw) {
        List<String> out = new ArrayList<>();
        if (raw == null || raw.isBlank()) {
            return out;
        }
        for (String line : raw.split("\n")) {
            if (!line.isBlank()) {
                out.add(line.trim());
            }
        }
        return out;
    }
}
