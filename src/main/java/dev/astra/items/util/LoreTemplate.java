package dev.astra.items.util;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Lore 模板渲染（纯 Java）：
 * <ul>
 *   <li>{@code [a~b]}：闭区间随机，两侧都是整数时取整数，否则保留最多 6 位小数；</li>
 *   <li>{@code [数学表达式]}：由 {@link MathExpression} 求值；</li>
 *   <li>{@code $内容$概率@分组}：按概率出现的一行，分组可省略；</li>
 *   <li>{@code {@分组 < 上限,@其它 < 上限}}：分组配额声明行，默认不显示在游戏内；</li>
 *   <li>其它方括号内容原样保留，不抛异常。</li>
 * </ul>
 * 概率行按 Lore 从上到下依次判定：同组前面的行先占用配额，配额用完后下方的同组行一定不出现。
 * PAPI 变量由调用方在渲染前替换，表达式内也支持先替换后的数值。
 */
public final class LoreTemplate {
    private static final Pattern BRACKETS = Pattern.compile("\\[([^\\[\\]]*)]");
    /** {@code @组 < 上限} / {@code @组<=上限} / {@code @组:上限} 均可。 */
    private static final Pattern QUOTA = Pattern.compile("@([^\\s<>=:,]+)\\s*(?:<=|<|>=|>|=|:)?\\s*(\\d+)");

    private LoreTemplate() {
    }

    // ------------------------------------------------------------- 单行渲染

    public static String render(String line, Random random) {
        if (line == null || line.isEmpty()) {
            return line;
        }
        Matcher matcher = BRACKETS.matcher(line);
        StringBuilder out = new StringBuilder();
        int last = 0;
        while (matcher.find()) {
            out.append(line, last, matcher.start());
            out.append(resolve(matcher.group(1), random, matcher.group(0)));
            last = matcher.end();
        }
        out.append(line.substring(last));
        return out.toString();
    }

    // ------------------------------------------------------------- 多行渲染（概率 + 分组）

    /**
     * 渲染整段 Lore：处理概率行、分组配额与 {@code [a~b]} / {@code [表达式]}。
     *
     * @param lines          模板 Lore（每项一行）
     * @param random         随机源
     * @param showGroupHints 是否把 {@code {@组 < 上限}} 声明行原样显示在游戏内
     */
    public static List<String> renderLines(List<String> lines, Random random, boolean showGroupHints) {
        if (lines == null || lines.isEmpty()) {
            return List.of();
        }
        Map<String, Integer> quotas = new HashMap<>();
        for (String line : lines) {
            Declaration declaration = parseDeclaration(line);
            if (declaration != null) {
                for (Map.Entry<String, Integer> entry : declaration.quotas().entrySet()) {
                    quotas.merge(entry.getKey(), entry.getValue(), Math::max);
                }
            }
        }
        Map<String, Integer> used = new HashMap<>();
        List<String> out = new ArrayList<>(lines.size());
        for (String line : lines) {
            if (line == null) {
                continue;
            }
            Declaration declaration = parseDeclaration(line);
            if (declaration != null) {
                if (showGroupHints) {
                    out.add(render(line, random));
                }
                continue;
            }
            Probability probability = parseProbability(line);
            if (probability == null) {
                out.add(render(line, random));
                continue;
            }
            if (probability.group() != null) {
                int limit = quotas.getOrDefault(probability.group(), Integer.MAX_VALUE);
                if (used.getOrDefault(probability.group(), 0) >= limit) {
                    continue;
                }
            }
            if (random.nextDouble() >= probability.chance()) {
                continue;
            }
            if (probability.group() != null) {
                used.merge(probability.group(), 1, Integer::sum);
            }
            out.add(render(probability.content(), random));
        }
        return out;
    }

    /** 便捷方法：不显示分组声明行。 */
    public static List<String> renderLines(List<String> lines, Random random) {
        return renderLines(lines, random, false);
    }

    // ------------------------------------------------------------- 解析

    /** 解析 {@code $内容$概率@分组}；不是概率行时返回 null。 */
    public static Probability parseProbability(String line) {
        if (line == null) {
            return null;
        }
        String text = line.trim();
        if (text.length() < 4 || !text.startsWith("$")) {
            return null;
        }
        int end = text.indexOf('$', 1);
        if (end <= 0) {
            return null;
        }
        String content = text.substring(1, end);
        String rest = text.substring(end + 1).trim();
        if (content.isEmpty() || rest.isEmpty()) {
            return null;
        }
        String group = null;
        int at = rest.indexOf('@');
        if (at >= 0) {
            group = normalizeGroup(rest.substring(at + 1));
            rest = rest.substring(0, at).trim();
            if (group.isEmpty()) {
                return null;
            }
        }
        Double chance = parseChance(rest);
        if (chance == null) {
            return null;
        }
        return new Probability(content, chance, group);
    }

    /** 解析 {@code {@组 < 上限,@其它 < 上限}}；不是声明行时返回 null。 */
    public static Declaration parseDeclaration(String line) {
        if (line == null) {
            return null;
        }
        String text = line.trim();
        if (text.length() < 4 || !text.startsWith("{") || !text.endsWith("}")) {
            return null;
        }
        String inner = text.substring(1, text.length() - 1).trim();
        if (!inner.startsWith("@")) {
            return null;
        }
        Map<String, Integer> quotas = new HashMap<>();
        for (String part : inner.split(",")) {
            String item = part.trim();
            if (item.isEmpty()) {
                continue;
            }
            if (!item.startsWith("@")) {
                return null;
            }
            Matcher matcher = QUOTA.matcher(item.trim());
            if (!matcher.matches()) {
                return null;
            }
            String group = normalizeGroup(matcher.group(1));
            if (group.isEmpty()) {
                return null;
            }
            try {
                int limit = Integer.parseInt(matcher.group(2));
                if (limit < 0) {
                    return null;
                }
                quotas.put(group, limit);
            } catch (NumberFormatException error) {
                return null;
            }
        }
        if (quotas.isEmpty()) {
            return null;
        }
        return new Declaration(quotas);
    }

    /** 解析概率：0~1 小数、{@code 5%}、{@code 5}（大于 1 时按百分比处理）。 */
    public static Double parseChance(String text) {
        if (text == null) {
            return null;
        }
        String value = text.trim();
        if (value.isEmpty() || value.startsWith("$") || value.startsWith("@")) {
            return null;
        }
        boolean percent = value.endsWith("%");
        if (percent) {
            value = value.substring(0, value.length() - 1).trim();
        }
        try {
            double parsed = Double.parseDouble(value);
            if (Double.isNaN(parsed) || parsed < 0.0) {
                return null;
            }
            if (percent || parsed > 1.0) {
                parsed = parsed / 100.0;
            }
            return Math.min(1.0, parsed);
        } catch (NumberFormatException error) {
            return null;
        }
    }

    private static String normalizeGroup(String group) {
        return group == null ? "" : group.trim().toLowerCase(Locale.ROOT);
    }

    /** 概率行：内容、概率（0~1）、可选分组。 */
    public record Probability(String content, double chance, String group) {
    }

    /** 分组配额声明。 */
    public record Declaration(Map<String, Integer> quotas) {
    }

    // ------------------------------------------------------------- 内部

    private static String resolve(String content, Random random, String original) {
        String inner = content.trim();
        if (inner.isEmpty()) {
            return original;
        }
        int tilde = inner.indexOf('~');
        if (tilde >= 0 && inner.indexOf('~', tilde + 1) < 0) {
            String left = inner.substring(0, tilde).trim();
            String right = inner.substring(tilde + 1).trim();
            try {
                double min = MathExpression.eval(left);
                double max = MathExpression.eval(right);
                if (min > max) {
                    double swap = min;
                    min = max;
                    max = swap;
                }
                if (min == Math.rint(min) && max == Math.rint(max)) {
                    long low = (long) min;
                    long high = (long) max;
                    long span = high - low + 1L;
                    long value = span <= 0L || span > Integer.MAX_VALUE
                            ? low
                            : low + random.nextInt((int) span);
                    return Long.toString(value);
                }
                return Numbers.format(min + random.nextDouble() * (max - min));
            } catch (RuntimeException ex) {
                return original;
            }
        }
        try {
            return Numbers.format(MathExpression.eval(inner));
        } catch (RuntimeException ex) {
            return original;
        }
    }
}
