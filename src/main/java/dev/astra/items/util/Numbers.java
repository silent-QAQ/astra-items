package dev.astra.items.util;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/** 数值与时长格式化工具，纯 Java，便于离线测试。 */
public final class Numbers {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private Numbers() {
    }

    /** 整数去掉小数点，小数最多保留 6 位并去除尾部 0。 */
    public static String format(double value) {
        if (!Double.isFinite(value)) {
            return "0";
        }
        if (value == Math.rint(value) && Math.abs(value) < 1.0E15) {
            return Long.toString((long) value);
        }
        BigDecimal decimal = BigDecimal.valueOf(value).setScale(6, RoundingMode.HALF_UP).stripTrailingZeros();
        return decimal.toPlainString();
    }

    /** 解析 "30d" / "12h" / "90m" / "600s" / "1d2h"；纯数字按秒；0 表示永久。非法返回 -1。 */
    public static long parseSeconds(String text) {
        if (text == null) {
            return -1L;
        }
        String value = text.trim().toLowerCase(java.util.Locale.ROOT);
        if (value.isEmpty()) {
            return -1L;
        }
        if (value.chars().allMatch(Character::isDigit)) {
            try {
                return Long.parseLong(value);
            } catch (NumberFormatException ex) {
                return -1L;
            }
        }
        long total = 0L;
        int index = 0;
        boolean matched = false;
        while (index < value.length()) {
            int start = index;
            while (index < value.length() && (Character.isDigit(value.charAt(index)) || value.charAt(index) == '.')) {
                index++;
            }
            if (start == index || index >= value.length()) {
                return -1L;
            }
            double amount;
            try {
                amount = Double.parseDouble(value.substring(start, index));
            } catch (NumberFormatException ex) {
                return -1L;
            }
            if (amount < 0) {
                return -1L;
            }
            long unit;
            switch (value.charAt(index)) {
                case 's' -> unit = 1L;
                case 'm' -> unit = 60L;
                case 'h' -> unit = 3600L;
                case 'd' -> unit = 86400L;
                case 'w' -> unit = 604800L;
                default -> {
                    return -1L;
                }
            }
            index++;
            long seconds = (long) Math.floor(amount * unit);
            if (seconds < 0 || Long.MAX_VALUE - total < seconds) {
                return -1L;
            }
            total += seconds;
            matched = true;
        }
        return matched ? total : -1L;
    }

    /** 过期时间戳格式化为可读文本；0 或负数表示永久。 */
    public static String formatExpire(long expireAt) {
        if (expireAt <= 0L) {
            return "永久";
        }
        return DATE.format(Instant.ofEpochSecond(expireAt).atZone(ZoneId.systemDefault()));
    }

    /** 剩余秒数格式化为 "1d2h3m4s" 形式，已过期返回 "已过期"。 */
    public static String formatRemaining(long expireAt, long now) {
        if (expireAt <= 0L) {
            return "永久";
        }
        long left = expireAt - now;
        if (left <= 0L) {
            return "已过期";
        }
        long days = left / 86400L;
        left %= 86400L;
        long hours = left / 3600L;
        left %= 3600L;
        long minutes = left / 60L;
        long seconds = left % 60L;
        StringBuilder builder = new StringBuilder();
        if (days > 0L) {
            builder.append(days).append('d');
        }
        if (hours > 0L) {
            builder.append(hours).append('h');
        }
        if (minutes > 0L) {
            builder.append(minutes).append('m');
        }
        if (seconds > 0L || builder.length() == 0) {
            builder.append(seconds).append('s');
        }
        return builder.toString();
    }
}
