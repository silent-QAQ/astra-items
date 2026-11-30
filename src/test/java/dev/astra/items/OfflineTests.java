package dev.astra.items;

import dev.astra.items.model.LoreCodec;
import dev.astra.items.storage.Schema;
import dev.astra.items.util.LoreTemplate;
import dev.astra.items.util.MathExpression;
import dev.astra.items.util.Numbers;
import dev.astra.items.util.Pages;
import dev.astra.items.util.Rules;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;

/**
 * 离线纯逻辑测试（不启动 Bukkit、不连接数据库）。
 * 运行：java -cp build/classes:build/test-classes dev.astra.items.OfflineTests
 */
public final class OfflineTests {
    private static int passed;
    private static int failed;

    private OfflineTests() {
    }

    public static void main(String[] args) {
        math();
        lore();
        numbers();
        pages();
        rules();
        schema();
        loreCodec();
        placeholders();
        probabilityLore();
        signature();
        skills();
        storage();
        resources();
        System.out.println("OfflineTests: passed=" + passed + ", failed=" + failed);
        if (failed > 0) {
            System.exit(1);
        }
    }

    private static void math() {
        eq("1+2*3", 7.0, MathExpression.eval("1+2*3"));
        eq("(1+2)*3", 9.0, MathExpression.eval("(1+2)*3"));
        eq("2^3^2", 512.0, MathExpression.eval("2^3^2"));
        eq("-3+5", 2.0, MathExpression.eval("-3+5"));
        eq("10/4", 2.5, MathExpression.eval("10/4"));
        eq("7%3", 1.0, MathExpression.eval("7%3"));
        eq(" 2 * ( 3 + 4 ) ", 14.0, MathExpression.eval(" 2 * ( 3 + 4 ) "));
        throwsOn("1//2");
        throwsOn("");
        throwsOn("5/0");
        throwsOn("(1+2");
        throwsOn("1e3");
        throwsOn("2 3");
    }

    private static void lore() {
        Random random = new Random(1234L);
        eq("[10~10]", "10", LoreTemplate.render("[10~10]", random));
        eq("[1+2*3]", "7", LoreTemplate.render("[1+2*3]", random));
        eq("[abc]", "[abc]", LoreTemplate.render("[abc]", random));
        eq("no brackets", "no brackets", LoreTemplate.render("no brackets", random));
        eq("[1.5~1.5]", "1.5", LoreTemplate.render("[1.5~1.5]", random));
        for (int i = 0; i < 200; i++) {
            String value = LoreTemplate.render("[1~3]", random);
            int number = Integer.parseInt(value);
            check("范围随机结果 " + value, number >= 1 && number <= 3);
        }
        for (int i = 0; i < 100; i++) {
            String value = LoreTemplate.render("[0.10~0.20]", random);
            double number = Double.parseDouble(value);
            check("小数随机结果 " + value, number >= 0.10 - 1e-9 && number <= 0.20 + 1e-9);
        }
        eq("&7攻击 &c[5~5]", "&7攻击 &c5", LoreTemplate.render("&7攻击 &c[5~5]", random));
        // 非法表达式保留原文，不破坏 Lore
        eq("[1+]", "[1+]", LoreTemplate.render("[1+]", random));
    }

    private static void numbers() {
        eq("30d", 2592000L, Numbers.parseSeconds("30d"));
        eq("1d2h", 93600L, Numbers.parseSeconds("1d2h"));
        eq("12h30m", 45000L, Numbers.parseSeconds("12h30m"));
        eq("600s", 600L, Numbers.parseSeconds("600s"));
        eq("0", 0L, Numbers.parseSeconds("0"));
        eq("1.5h", 5400L, Numbers.parseSeconds("1.5h"));
        eq("-5", -1L, Numbers.parseSeconds("-5"));
        eq("abc", -1L, Numbers.parseSeconds("abc"));
        eq("1x", -1L, Numbers.parseSeconds("1x"));
        eq("1.5", 1.5, Double.parseDouble(Numbers.format(1.5)));
        eq("2", "2", Numbers.format(2.0));
        eq("永久", "永久", Numbers.formatExpire(0L));
        eq("已过期", "已过期", Numbers.formatRemaining(100L, 200L));
        eq("1h", "1h", Numbers.formatRemaining(3600L, 0L));
    }

    private static void pages() {
        eq(1, Pages.pageCount(0, 45));
        eq(1, Pages.pageCount(45, 45));
        eq(2, Pages.pageCount(46, 45));
        eq(3, Pages.pageCount(135, 45));
        List<Integer> all = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            all.add(i);
        }
        eq(45, Pages.slice(all, 0, 45).size());
        eq(10, Pages.slice(all, 2, 45).size());
        eq(90, Pages.slice(all, 2, 45).get(0));
        eq(0, Pages.slice(all, 5, 45).size());
        eq(0, Pages.clampPage(-1, 100, 45));
        eq(2, Pages.clampPage(9, 100, 45));
    }

    private static void rules() {
        check("未到期", !Rules.expired(200L, 100L));
        check("到期边界", Rules.expired(100L, 100L));
        check("永久不过期", !Rules.expired(0L, Long.MAX_VALUE));
        UUID owner = UUID.randomUUID();
        check("归属玩家可拾取", Rules.canPickup(owner, owner));
        check("其他玩家不可拾取", !Rules.canPickup(owner, UUID.randomUUID()));
        check("无归属可拾取", Rules.canPickup(null, UUID.randomUUID()));
        check("首次拾取后释放归属", Rules.shouldReleaseOwner(owner, owner));
    }

    private static void schema() {
        List<String> sqlite = Schema.statements(false, "ait_");
        List<String> mysql = Schema.statements(true, "ait_");
        eq(6, sqlite.size());
        eq(5, mysql.size());
        check("SQLite 建表包含 AUTOINCREMENT", sqlite.stream().anyMatch(s -> s.contains("AUTOINCREMENT")));
        check("MySQL 建表包含 AUTO_INCREMENT", mysql.stream().anyMatch(s -> s.contains("AUTO_INCREMENT")));
        check("MySQL 使用 LONGBLOB", mysql.stream().anyMatch(s -> s.contains("LONGBLOB")));
        eq("ait_", Schema.sanitizePrefix(""));
        eq("ab", Schema.sanitizePrefix("a;b--"));
        eq("my_items_", Schema.sanitizePrefix("my_items_"));
    }

    private static void loreCodec() {
        List<String> lines = List.of("第一行", "第二行\\反斜杠", "第三行\n带换行");
        String encoded = LoreCodec.encode(lines);
        List<String> decoded = LoreCodec.decode(encoded);
        eq(lines, decoded);
        eq("", LoreCodec.encode(List.of()));
        eq(0, LoreCodec.decode("").size());
    }

    private static void probabilityLore() {
        Random random = new Random(7);
        // 概率 0 / 1 / 百分比
        eq(1, LoreTemplate.renderLines(List.of("$&ax$0", "$&ay$1"), random).size());
        eq(1, LoreTemplate.renderLines(List.of("$&ay$1"), random).size());
        eq("100%", true, LoreTemplate.parseChance("100%") == 1.0);
        eq(0.05, LoreTemplate.parseChance("5%"));
        eq(0.05, LoreTemplate.parseChance("5"));
        eq(1.0, LoreTemplate.parseChance("1"));
        eq(null, LoreTemplate.parseChance("abc"));
        eq(null, LoreTemplate.parseChance("-1"));
        eq(null, LoreTemplate.parseChance(""));
        eq(null, LoreTemplate.parseChance("$x"));

        // 概率行内容仍支持 [a~b] 与 [表达式]
        eq(List.of("7"), LoreTemplate.renderLines(List.of("$[3+4]$1"), random));
        eq(List.of("5"), LoreTemplate.renderLines(List.of("$[5~5]$1"), random));

        // 分组配额：从上向下判定，先出现者占名额
        List<String> lines = List.of(
                "$&aA$1@rare",
                "$&aB$1@rare",
                "$&aC$1@rare",
                "{@rare < 2}");
        List<String> rendered = LoreTemplate.renderLines(lines, random);
        eq(2, rendered.size());
        eq("&aA", rendered.get(0));
        eq("&aB", rendered.get(1));
        eq(false, rendered.stream().anyMatch(line -> line.contains("{@")));

        // 分组配额为 1
        eq(List.of("&aA"), LoreTemplate.renderLines(List.of("$&aA$1@rare", "$&aB$1@rare", "{@rare < 1}"), random));

        // 配额 0 表示永不出现
        eq(0, LoreTemplate.renderLines(List.of("$&aA$1@rare", "{@rare < 0}"), random).size());

        // 未声明的分组不受限制
        eq(3, LoreTemplate.renderLines(List.of("$a$1@x", "$b$1@x", "$c$1@x"), random).size());

        // 无分组的概率行照常工作
        eq(2, LoreTemplate.renderLines(List.of("$a$1", "$b$1"), random).size());

        // 多分组声明 + 普通行保持顺序
        List<String> mixed = LoreTemplate.renderLines(List.of("头部", "$&aA$1@g1", "中间", "$&bB$1@g2",
                "$&cC$1@g1", "{@g1 < 1,@g2 < 5}"), random);
        eq(List.of("头部", "&aA", "中间", "&bB"), mixed);

        // 声明行默认隐藏；开启显示时原样输出（且不占概率行名额）
        eq(false, LoreTemplate.renderLines(List.of("{@rare < 2}", "$a$1@rare"), random).stream()
                .anyMatch(line -> line.contains("{@")));
        eq(true, LoreTemplate.renderLines(List.of("{@rare < 2}", "$a$1@rare"), random, true).stream()
                .anyMatch(line -> line.contains("{@")));

        // 格式不完整时按普通文本处理，不吞行
        eq(List.of("$abc"), LoreTemplate.renderLines(List.of("$abc"), random));
        eq(List.of("$x$abc"), LoreTemplate.renderLines(List.of("$x$abc"), random));

        // 声明解析
        var declaration = LoreTemplate.parseDeclaration("{@a < 2,@b:1,@c<=3}");
        eq(true, declaration != null && declaration.quotas().get("a") == 2
                && declaration.quotas().get("b") == 1 && declaration.quotas().get("c") == 3);
        eq(null, LoreTemplate.parseDeclaration("{普通说明}"));
        eq(null, LoreTemplate.parseDeclaration("{@a < x}"));

        // 概率行解析
        var probability = LoreTemplate.parseProbability("$&a内容$25%@Rare");
        eq(true, probability != null && probability.chance() == 0.25 && "rare".equals(probability.group()));
        eq(true, LoreTemplate.parseProbability("$内容$0.5") != null
                && LoreTemplate.parseProbability("$内容$0.5").group() == null);
        eq(null, LoreTemplate.parseProbability("普通文本"));
        eq(null, LoreTemplate.parseProbability("$内容$"));
    }

    private static void signature() {
        eq("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                dev.astra.items.security.ItemSignature.sha256("abc"));
        String serial = dev.astra.items.security.ItemSignature.newSerial();
        eq(32, serial.length());
        String sign = dev.astra.items.security.ItemSignature.sign("secret", 7L, "blade", 0L, null, serial);
        eq(24, sign.length());
        check("指纹校验通过", dev.astra.items.security.ItemSignature.verify("secret", 7L, "blade", 0L, null, serial, sign));
        check("有效期变化后校验失败",
                !dev.astra.items.security.ItemSignature.verify("secret", 7L, "blade", 1L, null, serial, sign));
        check("密钥不同校验失败",
                !dev.astra.items.security.ItemSignature.verify("other", 7L, "blade", 0L, null, serial, sign));
        check("空序列号校验失败",
                !dev.astra.items.security.ItemSignature.verify("secret", 7L, "blade", 0L, null, "", sign));
        check("序列号每次不同", !serial.equals(dev.astra.items.security.ItemSignature.newSerial()));
    }

    private static void storage() {
        int result = StorageTests.run();
        if (result < 0) {
            failed++;
        } else {
            passed += result;
        }
    }

    private static void placeholders() {
        java.util.Map<String, String> values = java.util.Map.of("page", "2", "pages", "5", "library", "normal");
        eq("%page%/%pages%", "2/5", dev.astra.items.util.Colors.fill("%page%/%pages%", values));
        eq("{library}", "normal", dev.astra.items.util.Colors.fill("{library}", values));
        eq("第 2 页 共 5 页", "第 2 页 共 5 页",
                dev.astra.items.util.Colors.fill("第 %page% 页 共 %pages% 页", values));
        eq("no placeholders", "x", dev.astra.items.util.Colors.fill("x", java.util.Map.of()));
        eq("hex color converted", "\u00a7x\u00a75\u00a75\u00a7F\u00a7F\u00a75\u00a75\u00a7lHex",
                dev.astra.items.util.Colors.color("&#55FF55&lHex"));
        eq("plain color converted", "\u00a76gold", dev.astra.items.util.Colors.color("&6gold"));
        eq("stripped name", "Hex", dev.astra.items.util.Colors.strip("&#55FF55&lHex"));
    }

    private static void resources() {
        String root = System.getProperty("ait.root", ".");
        var result = ResourceTests.run(new java.io.File(root, "src/main/resources"));
        if (result < 0) {
            failed++;
            return;
        }
        passed += result;
    }

    // ------------------------------------------------------------- 断言

    /** 支持 eq(expected, actual) 或 eq(label, expected, actual)。 */
    private static void eq(Object... args) {
        Object actual = args[args.length - 1];
        Object expected = args[args.length - 2];
        StringBuilder label = new StringBuilder();
        for (int i = 0; i < args.length - 2; i++) {
            label.append(args[i]).append(' ');
        }
        check(label + "期望 " + expected + " 实际 " + actual,
                java.util.Objects.equals(expected, actual));
    }

    private static void skills() {
        dev.astra.items.skill.SkillLine ok =
                dev.astra.items.skill.SkillLines.parse("skill{s=横刀普攻技能} @self ~onLeftClick");
        eq(true, ok.valid());
        eq("横刀普攻技能", ok.skillName());
        eq("onleftclick", ok.trigger());
        eq(0, ok.timerSeconds());

        dev.astra.items.skill.SkillLine timer =
                dev.astra.items.skill.SkillLines.parse("skill{s=毒雾} @target ~onTimer:5");
        eq(true, timer.valid());
        eq("毒雾", timer.skillName());
        eq("ontimer", timer.trigger());
        eq(5, timer.timerSeconds());
        eq(true, timer.timer());

        dev.astra.items.skill.SkillLine noTrigger =
                dev.astra.items.skill.SkillLines.parse("skill{s=无触发} @self");
        eq(false, noTrigger.valid());
        check("缺少触发条件应报错", noTrigger.error() != null && noTrigger.error().contains("~on"));

        dev.astra.items.skill.SkillLine noName =
                dev.astra.items.skill.SkillLines.parse("ignite{ticks=20} @self ~onAttack");
        eq(false, noName.valid());

        dev.astra.items.skill.SkillLine badTimer =
                dev.astra.items.skill.SkillLines.parse("skill{s=x} @self ~onTimer:abc");
        eq(false, badTimer.valid());

        List<dev.astra.items.skill.SkillLine> parsed = dev.astra.items.skill.SkillLines.parseAll(
                List.of("skill{s=a} @self ~onLeftClick", "", "# 注释", "bad"));
        eq(2, parsed.size());

        dev.astra.items.model.AitItem withSkills = new dev.astra.items.model.AitItem(1, "normal", "k", "STONE",
                "", List.of(), 1, 0L, null, "", 0L, List.of("skill{s=a} @self ~onLeftClick"));
        eq(1, withSkills.skills().size());
        eq(1, withSkills.withLibrary("x").skills().size());
        eq(1, withSkills.withExpireAt(9L).skills().size());
        eq(1, withSkills.withContent("DIRT", "", List.of(), 1, null).skills().size());
        eq(0, new dev.astra.items.model.AitItem(2, "normal", "k2", "STONE", "", List.of(), 1, 0L,
                null, "", 0L).skills().size());
        eq("", dev.astra.items.util.SkillCodec.encode(List.of()));
        eq(List.of("a", "b"), dev.astra.items.util.SkillCodec.decode(
                dev.astra.items.util.SkillCodec.encode(List.of("a", "b"))));
    }

    private static void throwsOn(String expression) {
        try {
            MathExpression.eval(expression);
            check("应抛出异常: [" + expression + "]", false);
        } catch (IllegalArgumentException expected) {
            passed++;
        }
    }

    private static void check(String message, boolean condition) {
        if (condition) {
            passed++;
        } else {
            failed++;
            System.out.println("FAIL: " + message);
        }
    }
}
