package dev.astra.items;

import dev.astra.items.model.AitItem;
import org.bukkit.configuration.file.YamlConfiguration;
import dev.astra.items.storage.StorageConverter;
import dev.astra.items.storage.YamlStorage;

import java.io.File;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;

/** YAML 存储读写、成员关系、过期清理、显式 aid 与跨后端迁移的离线测试。 */
public final class StorageTests {
    private static int passed;
    private static int failed;

    private StorageTests() {
    }

    public static int run() {
        passed = 0;
        failed = 0;
        Logger logger = Logger.getLogger("AstraItemsTest");
        try {
            File root = Files.createTempDirectory("ait-yaml-test").toFile();
            roundTrip(logger, new File(root, "a"));
            explicitAid(logger, new File(root, "b"));
            convert(logger, new File(root, "src"), new File(root, "dst"));
            wipe(logger, new File(root, "c"));
            autoLibrary(logger, new File(root, "d"));
            stats(logger, new File(root, "e"));
            subfolders(logger, new File(root, "f"));
        } catch (Exception error) {
            System.out.println("FAIL: StorageTests 异常 " + error);
            error.printStackTrace();
            failed++;
        }
        if (failed > 0) {
            return -1;
        }
        return passed;
    }

    private static void roundTrip(Logger logger, File dir) {
        YamlStorage storage = new YamlStorage(logger, dir);
        storage.init().join();
        check("创建库 normal", storage.createLibrary("normal", "normal").join());
        check("重复创建返回 false", !storage.createLibrary("normal", "normal").join());

        AitItem sword = storage.insert(new AitItem(0, "normal", "sword", "DIAMOND_SWORD", "&a剑",
                List.of("第一行", "第二行"), 2, 0L, new byte[]{1, 2, 3}, "", 0L), "normal").join();
        check("首个模板 aid=1", sword.aid() == 1L);
        check("加入第二个库", storage.addToLibrary("mythic", sword.aid()).join());
        AitItem apple = storage.insert(new AitItem(0, "normal", "apple", "GOLDEN_APPLE", "", List.of(),
                1, 12345L, null, "mm_apple", 0L), "normal").join();
        check("第二个模板 aid=2", apple.aid() == 2L);
        check("模板总数 2", storage.countAll().join() == 2L);
        check("mythic 成员数 1", storage.count("mythic").join() == 1L);
        storage.close();

        YamlStorage reloaded = new YamlStorage(logger, dir);
        reloaded.init().join();
        check("重载后库数量 2", reloaded.libraries().join().size() == 2);
        check("重载后模板总数 2", reloaded.countAll().join() == 2L);
        AitItem loaded = reloaded.byAid(1L).join();
        check("重载 key", loaded != null && "sword".equals(loaded.key()));
        check("重载展示名", "&a剑".equals(loaded.displayName()));
        check("重载 Lore 行数", loaded.lore().size() == 2);
        check("重载数量", loaded.amount() == 2);
        check("重载 NBT 字节", loaded.data() != null && loaded.data().length == 3);
        check("byKey 忽略大小写", reloaded.byKey("APPLE").join() != null);
        check("重载 mm 标记", "mm_apple".equals(reloaded.byKey("apple").join().mmItem()));
        check("重载过期时间", reloaded.byAid(2L).join().expireAt() == 12345L);
        check("跨库成员关系保留", reloaded.items("mythic").join().size() == 1);
        check("库内模板按 aid 升序", reloaded.items("normal").join().get(0).aid() == 1L);
        check("删除过期模板 1 个", reloaded.deleteExpired(20000L).join() == 1);
        check("删除后总数 1", reloaded.countAll().join() == 1L);
        check("从 normal 移除但 mythic 仍在", reloaded.removeFromLibrary("normal", 1L).join()
                && reloaded.countAll().join() == 1L);
        check("从 mythic 移除后清理孤立模板", reloaded.removeFromLibrary("mythic", 1L).join()
                && reloaded.countAll().join() == 0L);
        reloaded.close();
    }

    private static void explicitAid(Logger logger, File dir) {
        YamlStorage storage = new YamlStorage(logger, dir);
        storage.init().join();
        AitItem stored = storage.insert(new AitItem(42L, "normal", "k", "STONE", "", List.of(), 1, 0L,
                null, "", 0L), "normal").join();
        check("显式 aid 原样写入", stored.aid() == 42L);
        AitItem next = storage.insert(new AitItem(0, "normal", "k2", "STONE", "", List.of(), 1, 0L,
                null, "", 0L), "normal").join();
        check("后续自增 aid=43", next.aid() == 43L);
        check("重复显式 aid 抛错", fails(() -> storage.insert(new AitItem(42L, "normal", "dup", "STONE",
                "", List.of(), 1, 0L, null, "", 0L), "normal").join()));
        storage.close();
    }

    private static void convert(Logger logger, File sourceDir, File targetDir) {
        YamlStorage source = new YamlStorage(logger, sourceDir);
        source.init().join();
        source.createLibrary("normal", "normal").join();
        source.createLibrary("mythic", "Mythic 库").join();
        AitItem item = source.insert(new AitItem(0, "normal", "a", "STONE", "n", List.of("x"), 1, 0L,
                new byte[]{9}, "mm_a", 0L), "normal").join();
        source.addToLibrary("mythic", item.aid()).join();

        YamlStorage target = new YamlStorage(logger, targetDir);
        target.init().join();
        StorageConverter.Result result = StorageConverter.copy(source, target, message -> {
        }).join();
        check("迁移库数量 2", result.libraries() == 2);
        check("迁移模板数量 1", result.items() == 1);
        check("迁移成员关系 2", result.memberships() == 2);
        check("目标模板总数 1", target.countAll().join() == 1L);
        check("目标 mythic 成员 1", target.count("mythic").join() == 1L);
        check("目标 aid 保留 1", target.byAid(1L).join() != null);
        check("目标 key 保留", "a".equals(target.byAid(1L).join().key()));
        check("目标 NBT 保留", target.byAid(1L).join().data().length == 1);
        check("目标库标题保留", target.libraries().join().stream()
                .anyMatch(library -> "Mythic 库".equals(library.displayTitle())));
        source.close();
        target.close();
    }

    /** 手工写的 items.yml 只有 library 字段、没有成员关系时，应自动建库并把修补结果写回 libraries.yml。 */
    private static void autoLibrary(Logger logger, File dir) {
        try {
            if (!dir.exists() && !dir.mkdirs()) {
                check("创建测试目录", false);
                return;
            }
            org.bukkit.configuration.file.YamlConfiguration items = new org.bukkit.configuration.file.YamlConfiguration();
            items.set("next-aid", 5);
            java.util.Map<String, Object> one = new java.util.LinkedHashMap<>();
            one.put("aid", 4);
            one.put("library", "handmade");
            one.put("key", "manual_item");
            one.put("material", "STONE");
            one.put("display-name", "");
            one.put("lore", java.util.List.of());
            one.put("amount", 1);
            one.put("expire-at", 0);
            one.put("mm-item", "");
            one.put("created-at", 1);
            one.put("data", "");
            items.set("items", java.util.List.of(one));
            items.save(new File(dir, "items.yml"));
        } catch (Exception error) {
            check("写测试 items.yml", false);
            return;
        }
        YamlStorage storage = new YamlStorage(logger, dir);
        storage.init().join();
        check("自动识别手工库", storage.libraries().join().stream()
                .anyMatch(library -> "handmade".equals(library.name())));
        check("成员自动补上", storage.count("handmade").join() == 1L);
        storage.close();
        String saved = "";
        try {
            saved = java.nio.file.Files.readString(new File(dir, "libraries.yml").toPath());
        } catch (Exception error) {
            saved = "";
        }
        check("自动建库结果写回文件", saved.contains("handmade"));
    }

    private static void subfolders(Logger logger, File dir) throws Exception {
        YamlStorage storage = new YamlStorage(logger, dir);
        storage.init().join();
        storage.createLibrary("normal", "normal").join();
        AitItem rootItem = storage.insert(new AitItem(0, "normal", "root_gem", "EMERALD", "", List.of(),
                1, 0L, null, "", 0L), "normal").join();

        File nested = new File(dir, "mm-drop/deep");
        nested.mkdirs();
        YamlConfiguration extra = new YamlConfiguration();
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("aid", 100);
        row.put("library", "normal");
        row.put("key", "sub_gem");
        row.put("material", "DIAMOND");
        row.put("display-name", "&b子目录宝石");
        row.put("lore", List.of("来自子目录"));
        row.put("amount", 3);
        row.put("expire-at", 0L);
        row.put("mm-item", "");
        row.put("created-at", 0L);
        extra.set("items", List.of(row));
        extra.set("libraries", List.of(Map.of("name", "sublib", "title", "子库", "created-at", 0L,
                "members", List.of(Map.of("aid", 100, "added-at", 0L)))));
        extra.save(new File(nested, "items.yml"));
        storage.close();

        YamlStorage merged = new YamlStorage(logger, dir);
        merged.init().join();
        check("子目录模板被加载", merged.countAll().join() == 2L);
        check("子目录 aid 保留", merged.byAid(100L).join() != null);
        check("子目录标题/Lore 正确", "&b子目录宝石".equals(merged.byAid(100L).join().displayName())
                && merged.byAid(100L).join().lore().size() == 1);
        check("子目录库被合并", merged.libraries().join().stream().anyMatch(lib -> "sublib".equals(lib.name())));
        check("子目录成员关系生效", merged.items("sublib").join().size() == 1);

        AitItem updated = merged.byAid(100L).join().withContent("DIAMOND_BLOCK", "&b子目录宝石",
                List.of("已修改"), 5, null);
        merged.update(updated).join();
        AitItem created = merged.insert(new AitItem(0, "normal", "new_root", "STONE", "", List.of(),
                1, 0L, null, "", 0L), "normal").join();
        merged.close();

        YamlConfiguration subFile = YamlConfiguration.loadConfiguration(new File(nested, "items.yml"));
        YamlConfiguration rootFile = YamlConfiguration.loadConfiguration(new File(dir, "items.yml"));
        check("子目录改动写回原子文件", "DIAMOND_BLOCK".equals(subFile.getMapList("items").get(0).get("material")));
        check("新建模板写入根 items.yml", rootFile.getMapList("items").size() == 2);
        check("根文件不含子目录模板", rootFile.getMapList("items").stream()
                .noneMatch(entry -> Long.valueOf(100L).equals(entry.get("aid"))));

        YamlStorage reloaded = new YamlStorage(logger, dir);
        reloaded.init().join();
        check("重载后合并数量 3", reloaded.countAll().join() == 3L);
        check("删除子目录模板", reloaded.delete(100L).join());
        reloaded.close();

        YamlConfiguration afterDelete = YamlConfiguration.loadConfiguration(new File(nested, "items.yml"));
        check("子目录文件删除后为空列表", afterDelete.getMapList("items").isEmpty());
        YamlStorage finalLoad = new YamlStorage(logger, dir);
        finalLoad.init().join();
        check("删除后剩余 2 个模板", finalLoad.countAll().join() == 2L);
        finalLoad.close();
        check("根模板仍在", rootItem.aid() > 0L && created.aid() > 0L);
        withSkills(logger, new File(dir.getParentFile(), "g"));
    }

    private static void withSkills(Logger logger, File dir) {
        YamlStorage storage = new YamlStorage(logger, dir);
        storage.init().join();
        storage.createLibrary("normal", "normal").join();
        AitItem blade = storage.insert(new AitItem(0, "normal", "blade", "IRON_SWORD", "&f刀", List.of(),
                1, 0L, null, "", 0L, List.of("skill{s=横刀普攻技能} @self ~onLeftClick")), "normal").join();
        storage.close();

        YamlStorage reloaded = new YamlStorage(logger, dir);
        reloaded.init().join();
        AitItem loaded = reloaded.byAid(blade.aid()).join();
        check("YAML 技能行持久化", loaded != null && loaded.skills().size() == 1
                && loaded.skills().get(0).contains("横刀普攻技能"));
        reloaded.update(loaded.withSkills(List.of("skill{s=a} @self ~onLeftClick",
                "skill{s=b} @self ~onRightClick"))).join();
        reloaded.close();

        YamlStorage again = new YamlStorage(logger, dir);
        again.init().join();
        check("YAML 技能行更新后持久化", again.byAid(blade.aid()).join().skills().size() == 2);
        again.close();
    }

    private static void stats(Logger logger, File dir) {
        YamlStorage storage = new YamlStorage(logger, dir);
        storage.init().join();
        storage.createLibrary("normal", "normal").join();
        AitItem item = storage.insert(new AitItem(0, "normal", "gem", "EMERALD", "", List.of(),
                1, 0L, null, "", 0L), "normal").join();
        storage.addStat(item.aid(), "give", 3L).join();
        storage.addStat(item.aid(), "give", 2L).join();
        storage.addStat(item.aid(), "drop", 1L).join();
        check("YAML 统计累加", storage.stats().join().get(item.aid()).get("give") == 5L);
        check("YAML 统计 drop", storage.stats().join().get(item.aid()).get("drop") == 1L);
        check("YAML 版本号恒为 0", storage.revision().join() == 0L);
        storage.bumpRevision().join();
        check("YAML bumpRevision 无副作用", storage.revision().join() == 0L);
        storage.close();

        YamlStorage reloaded = new YamlStorage(logger, dir);
        reloaded.init().join();
        check("统计持久化到 stats.yml", reloaded.stats().join().get(item.aid()).get("give") == 5L);
        reloaded.close();
    }

    private static void wipe(Logger logger, File dir) {
        YamlStorage storage = new YamlStorage(logger, dir);
        storage.init().join();
        storage.createLibrary("normal", "normal").join();
        storage.insert(new AitItem(0, "normal", "k", "STONE", "", List.of(), 1, 0L, null, "", 0L),
                "normal").join();
        storage.wipe().join();
        check("wipe 后模板为 0", storage.countAll().join() == 0L);
        check("wipe 后库为 0", storage.libraries().join().isEmpty());
        check("wipe 后 aid 从 1 重新开始", storage.insert(new AitItem(0, "normal", "k", "STONE", "",
                List.of(), 1, 0L, null, "", 0L), "normal").join().aid() == 1L);
        storage.close();
    }

    private static boolean fails(Runnable runnable) {
        try {
            runnable.run();
            return false;
        } catch (RuntimeException error) {
            return true;
        }
    }

    private static void check(String label, boolean condition) {
        if (condition) {
            passed++;
        } else {
            System.out.println("FAIL: " + label);
            failed++;
        }
    }
}
