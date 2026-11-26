package dev.astra.items;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.util.List;

/** 校验打包资源（plugin.yml / gui.yml / messages.yml / config.yml）的结构与关键字段。 */
public final class ResourceTests {
    private ResourceTests() {
    }

    public static int run(File resources) {
        int passed = 0;
        int failed = 0;

        File guiFile = new File(resources, "gui.yml");
        YamlConfiguration gui = YamlConfiguration.loadConfiguration(guiFile);
        String title = gui.getString("界面标题");
        passed += check("gui 标题", "&8%library%".equals(title));
        ConfigurationSection slots = gui.getConfigurationSection("槽位");
        passed += check("gui 槽位段存在", slots != null);
        if (slots == null) {
            return passed + failed;
        }
        int containers = 0;
        for (String key : slots.getKeys(false)) {
            ConfigurationSection entry = slots.getConfigurationSection(key);
            if (entry != null && entry.getBoolean("容器槽")) {
                containers++;
            }
            if (entry != null && "container:52".equals(key)) {
                passed += check("清空槽开发备注", "清空此页仓库，需要连续点3下".equals(entry.getString("开发备注")));
                passed += check("清空槽材质", "minecraft:glass_bottle".equals(entry.getString("材质")));
            }
            if (entry != null && "container:53".equals(key)) {
                passed += check("下一页数量为页码", entry.getInt("数量") == 2);
            }
            if (entry != null && "container:49".equals(key)) {
                List<String> lore = entry.getStringList("描述");
                passed += check("页码槽描述含 %page%", lore.stream().anyMatch(line -> line.contains("%page%")));
            }
        }
        passed += check("库区容器槽数量=45", containers == 45);
        passed += check("槽位总数=49", slots.getKeys(false).size() == 49);

        YamlConfiguration messages = YamlConfiguration.loadConfiguration(new File(resources, "messages.yml"));
        for (String key : new String[]{"prefix", "no-permission", "gui-take-ok", "gui-upload-ok", "gui-delete-ok",
                "gui-clear-hint", "pickup-owned", "pickup-expired", "expire-removed", "list-header", "list-line",
                "mm-import-done", "reload-done", "help"}) {
            passed += check("messages 含键 " + key, messages.isString(key) && !messages.getString(key).isEmpty());
        }

        YamlConfiguration config = YamlConfiguration.loadConfiguration(new File(resources, "config.yml"));
        passed += check("默认库 normal", "normal".equals(config.getString("default-library")));
        passed += check("yaml 默认", "yaml".equals(config.getString("database.type")));
        passed += check("yaml 目录", "libraries".equals(config.getString("database.yaml.folder")));
        passed += check("自动迁移默认开启", config.getBoolean("database.convert.enabled"));
        passed += check("迁移来源 auto", "auto".equals(config.getString("database.convert.from")));
        passed += check("表前缀", "ait_".equals(config.getString("database.table-prefix")));
        passed += check("GUI 每页 45", config.getInt("gui.per-page") == 45);

        YamlConfiguration plugin = YamlConfiguration.loadConfiguration(new File(resources, "plugin.yml"));
        passed += check("plugin main", "dev.astra.items.AstraItems".equals(plugin.getString("main")));
        passed += check("folia-supported", plugin.getBoolean("folia-supported"));
        passed += check("api-version", "1.21".equals(plugin.getString("api-version")));
        passed += check("指令 ait", plugin.getConfigurationSection("commands") != null
                && plugin.getConfigurationSection("commands").contains("ait"));
        passed += check("权限 astraitems.admin", plugin.getConfigurationSection("permissions") != null
                && plugin.getConfigurationSection("permissions").contains("astraitems.admin"));

        if (failed > 0) {
            return -1;
        }
        return passed;
    }

    private static int check(String label, boolean condition) {
        if (!condition) {
            System.out.println("FAIL: " + label);
            return -1;
        }
        return 1;
    }
}
