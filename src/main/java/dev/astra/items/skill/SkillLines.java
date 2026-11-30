package dev.astra.items.skill;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 技能行解析：skill{s=技能名} @self ~onLeftClick / ~onTimer:20。 */
public final class SkillLines {
    private static final Pattern NAME = Pattern.compile("(?:^|[\\s{,;])s\\s*=\\s*([^\\s;,}]+)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern TRIGGER = Pattern.compile("~(on[A-Za-z]+)(?::(\\d+))?");

    /** 常见触发条件（用于校验与调试提示）。 */
    public static final List<String> KNOWN_TRIGGERS = List.of(
            "onleftclick", "onrightclick", "onattack", "ondamaged", "ondeath", "onkill",
            "onconsume", "oninteract", "ontimer", "onequip");

    private SkillLines() {
    }

    public static List<SkillLine> parseAll(List<String> rawLines) {
        List<SkillLine> out = new ArrayList<>();
        if (rawLines == null) {
            return out;
        }
        for (String raw : rawLines) {
            if (raw == null || raw.isBlank() || raw.trim().startsWith("#")) {
                continue;
            }
            out.add(parse(raw));
        }
        return out;
    }

    public static SkillLine parse(String raw) {
        String line = raw == null ? "" : raw.trim();
        if (line.isEmpty()) {
            return new SkillLine(line, "", "", 0, "技能行为空");
        }
        String name = null;
        Matcher nameMatcher = NAME.matcher(line);
        if (nameMatcher.find()) {
            name = nameMatcher.group(1);
        }
        String trigger = null;
        int timer = 0;
        Matcher triggerMatcher = TRIGGER.matcher(line);
        while (triggerMatcher.find()) {
            trigger = triggerMatcher.group(1).toLowerCase(Locale.ROOT);
            String seconds = triggerMatcher.group(2);
            timer = seconds == null ? 0 : parseInt(seconds);
        }
        if (name == null || name.isBlank()) {
            return new SkillLine(line, "", trigger == null ? "" : trigger, timer,
                    "找不到技能名，请写成 skill{s=技能名} 形式");
        }
        if (trigger == null) {
            return new SkillLine(line, name, "", 0, "缺少 ~onXxx 触发条件");
        }
        if ("ontimer".equals(trigger) && timer <= 0) {
            return new SkillLine(line, name, trigger, 0, "~onTimer 需要写秒数，例如 ~onTimer:5");
        }
        return new SkillLine(line, name, trigger, timer, null);
    }

    private static int parseInt(String raw) {
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException error) {
            return 0;
        }
    }
}
