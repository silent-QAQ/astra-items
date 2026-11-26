# AstraItems 实施计划（v1）

## 1. 目标与基线

- 目标：Paper/Folia 物品库插件 `AstraItems`（简称 `ait`），数据库支持 SQLite/MySQL，多物品库、aid 自增、有效期、掉落归属、MM 联动、PAPI 与传奇系统（LegendCore）兼容、箱子 GUI 物品库页。
- 基线：本机 Lecithin 26.3（MC 26.3、Folia 区域化调度、Java 25 运行时），编译使用真实 `lecithin-api-26.3.build.120-alpha`，`javac --release 21`，产物 `plugin.yml` 写 `api-version: '1.21'`、`folia-supported: true`。
- 兼容：Folia 为主（区域化调度），非 Folia 环境自动回退到 Bukkit 主线程调度。`softdepend`: MythicMobs、PlaceholderAPI、LegendCore。
- 构建：离线 `javac` + zip 打包脚本（本机无 Maven/Gradle，沿用 warehouse-addon 的离线构建方式），SQLite 驱动以 class 形式内嵌（避免依赖服务端 library 加载）。

## 2. 功能范围

### 2.1 物品与变量
- 物品变量：`名字`（库内物品名/key）、`material`、`name`（展示名）、`lore`、`nbt`。
  - PAPI 展开：`%astraitems_<变量>%` 读取玩家主手 AIT 物品；`%astraitems_item_<aid>_<变量>%` 读取指定库物品模板；`%astraitems_<库名>_size%` 库内数量。
  - `nbt` 输出 AIT 自有 NBT（aid/库/有效期/归属/来源）的 SNBT 片段；同时提供 `%astraitems_nbt_raw%` = ItemStack 序列化 Base64。
- 独有 NBT（实现为 Paper PersistentDataContainer，等价于物品 NBT）：
  - `aid`：全局唯一、自增，由数据库分配。
  - `expire`：绝对过期时间戳（秒），`0` = 永久。
  - `owner`：掉落归属玩家 UUID（仅掉落物携带）。
  - `library/key/source`：来源信息。
- Lore 模板语法（生成时解析，仅对 AIT 生成物品生效）：
  - `[a~b]`：闭区间随机（整数或小数，`a<=b`）。
  - `[...]`：数学表达式（`+ - * / % ^`、括号、小数，无变量/无脚本，安全递归下降解析器）；`[1+2*3]`。
  - `%papi_placeholder%`：PlaceholderAPI 变量（无 PAPI 时原样保留）。
  - `&` 颜色码与 `§` 六位色，支持 `&x` 十六进制色。
- 有效期：模板可设默认有效期；`give`/`drop` 可覆盖（`30d`、`12h`、`600s`、`0`=永久）。
  - 过期处理：定时任务删除过期模板（DB）→ 清理在线玩家背包/光标中的过期 AIT 物品 → 阻止拾取过期物品 →（可配置）清理已加载世界中的过期掉落物。
  - Folia 下清理玩家物品在玩家实体线程执行。

### 2.2 多物品库与存储
- 默认库 `normal`（按最终确认；首次启动自动建库）。
- 表结构（`{prefix}`，SQLite/MySQL 同构）：
  - `ait_library(name PK, title, created_at)`
  - `ait_item(aid PK AUTOINCREMENT, library, item_key, material, display_name, lore TEXT, item_data BLOB, amount, expire_at, created_at, updated_at)`，唯一键 `(library, item_key)`；`item_data` 为 ItemStack 序列化字节（保留完整 NBT/组件）。
  - `ait_meta(k PK, v)`：aid 序列兜底、schema 版本。
- 存储层：纯 JDBC（无 Hikari 依赖），全部 DB 操作在独立单线程执行器上执行，业务侧用 `CompletableFuture`；SQLite 使用单连接串行写，MySQL 每次操作短连接。所有 SQL 参数化，写操作显式事务。

### 2.3 掉落物归属
- `/ait drop <物品名|aid> <x> <y> <z> [玩家]`、`/ait dropis <库> <x> <y> <z> [玩家]`：掉落物携带 `owner`，只有该玩家能首次拾取（`EntityPickupItemEvent` / `PlayerAttemptPickupItemEvent` 拦截，其它玩家收到提示并取消拾取）；首次成功拾取后清除 `owner`。
- MM 掉落：归属 = 击杀者（可配 `owner-mode: killer|none`），在 `MythicMobDeathEvent` 统一处理；MM 自定义掉落类型 `ait{id=...}` 在生成时就写入 owner。

### 2.4 箱子 GUI（物品库页）
- 54 格箱子，标题 `&8<库名>`（可配）；0~44 为物品库区（每页 45 条，`aid` 升序）。
- 左键物品库物品 → 取出一份（不消耗库内条目）。
- Shift+右键 → 快捷删除该模板。
- 玩家把背包物品放入 0~44 → 快捷上传（不消耗背包物品，注册为新模板后还原展示）。
- 45 上一页（数量=上一页页码）、49 当前页信息（数量=当前页码，Lore 显示页码/总数/物品数）、52 清空（需连续点击 3 次，3 秒内）、53 下一页（数量=下一页页码）。
- GUI 由 `gui.yml` 驱动，采用与需求一致的字段：`界面标题 / 布局类型 / 动态槽组 / 槽位`，`container:N` 下的 `材质 数量 名称 描述 容器槽 允许玩家放入 放入后替换展示物品 开发备注`；未知字段忽略并保留注释说明。

### 2.5 MythicMobs 联动（MM 5.14 真实 API）
- 一键导入：`/ait mm import [库]`，通过 `ItemManager#getItems()` + `MythicItem#generateItemStack` 读取 MM 物品文件，写入 AIT 库（保留 `mm-item` 标记，可覆盖开关）。
- 读取 MM 怪物配置：直接解析 `plugins/MythicMobs/mobs/*.yml`、`droptables/*.yml`（SnakeYAML），识别 AIT 引用：
  - `Equipment:` 中 `ait:<aid>` / `ait:<库>:<key>` → 怪物生成时穿戴 AIT 物品（`MythicMobSpawnEvent`，写入 aid NBT）。
  - `Drops:` 中 `ait=<aid>` 或自定义掉落 `ait{id=<aid>}` → 由 AIT 在死亡时产出，带归属。
- MM 自定义掉落类型：监听 `MythicDropLoadEvent`，注册 `IDrop/IItemDrop` 实现，MM 原生处理数量/概率（`ait{id=1001;amount=1} 1-2 0.5`），物品自带 aid/有效期/owner。
- 穿戴掉落：`MythicMobDeathEvent` 扫描怪物装备中带 aid 的 AIT 物品 → 按配置概率/数量随机加入掉落列表（归属=击杀者），默认移除原版装备掉落避免重复。
- `ait mm scan` 输出解析结果（哪些怪物穿戴/掉落哪些 AIT 物品），`ait mm reload` 重新读取。

### 2.6 LegendCore（传奇系统）兼容
- 实现 `cn.mcdcs.legendcore.api.item.module.ItemModule#build(Player, String)`，并在 `onEnable` 调用 `ItemManagerAPI.getInstance().register(plugin, module, "ait", "astraitems")`；`onDisable` 调用 `unregister`。
- `build` 容忍 `ait:1001` / `ait:库:key` / `1001` / `key` 等 ID 形式，返回带 aid/有效期的 AIT ItemStack；解析失败返回 null（不影响传奇插件）。

### 2.7 指令与权限
| 指令 | 说明 | 权限 |
| --- | --- | --- |
| `/ait items create <库>` | 创建物品库 | `astraitems.admin` |
| `/ait items open [库]` | 打开物品库 GUI | `astraitems.open`（默认 true） |
| `/ait items give [库] <玩家>` | 给予该库全部物品 | `astraitems.admin` |
| `/ait items delete <库> [confirm]` | 删除物品库（需 confirm 防误删） | `astraitems.admin` |
| `/ait items join <库> <aid|物品名>` | 把指定物品同时加入指定库 | `astraitems.admin` |
| `/ait items add hand <库> <物品名> [有效期]` | 把手持物品注册为模板 | `astraitems.admin` |
| `/ait items add <库> <物品名> <material> [有效期]` | 注册简单模板 | `astraitems.admin` |
| `/ait items list [库] [页码]` | 列出模板（aid/名称/材质/数量） | `astraitems.admin` |
| `/ait give <玩家> <物品名|aid> [数量] [有效期]` | 给玩家物品 | `astraitems.admin` |
| `/ait drop <物品名|aid> <x> <y> <z> [玩家]` | 坐标掉落（可指定归属） | `astraitems.admin` |
| `/ait dropis <库> <x> <y> <z> [玩家]` | 掉落整库 | `astraitems.admin` |
| `/ait mm import [库]` / `/ait mm scan` / `/ait mm reload` | MM 导入/扫描/重载 | `astraitems.mm` |
| `/ait reload` | 重载配置与 MM 缓存（不动数据库） | `astraitems.admin` |

- 全部指令支持 Tab 补全、中文提示，控制台可用命令默认发送者为玩家时使用玩家名。

### 2.8 配置文件（中文注释）
- `config.yml`：数据库（sqlite/mysql、地址、端口、库名、账号、密码、表前缀、超时）、默认库、有效期默认值、清理周期、掉落归属开关/提示、拾取限制、lore 语法开关、调试日志。
- `gui.yml`：需求给定的槽位结构 + 中文注释。
- `messages.yml`：全部提示语（前缀、成功/失败、无权限、过期、归属拦截）。
- `mythic.yml`：MM 联动开关、owner-mode、穿戴掉落概率/数量、导入库名、是否修改原版装备掉落。

## 3. 模块边界
```
org.astra.items
├── AstraItems            插件入口（装配/生命周期）
├── platform/  Schedulers（Folia/Paper 兼容）、Debug
├── storage/   Storage 接口、SqlStorage、SqliteStorage、MysqlStorage、Schema、DbExecutor
├── model/     AitItem、ItemTag（PDC 读写）、Library
├── item/      ItemService（缓存/CRUD/构建）、LoreTemplate、Expression、DurationParser
├── library/   LibraryService（多库、join、分页）
├── drop/      DropService（归属掉落）、PickupListener、ExpiryService
├── gui/       GuiConfig、LibraryGui（InventoryHolder）
├── command/   AitCommand（含子命令分发、Tab 补全）
├── hook/      PapiHook、LegendCoreHook、MythicHook（扫描/掉落/装备）、MythicAitDrop
└── integration/ MythicMobsBridge 配置模型
```
- 纯逻辑（Expression、LoreTemplate、DurationParser、分页/归属判定）不依赖 Bukkit，便于离线单测。

## 4. 测试与验收
1. 离线编译（真实 API + MM + LegendCore + PAPI jar）。
2. 纯 Java 单测：表达式求值（优先级/括号/非法输入）、`[a~b]` 随机边界、时长解析、分页边界、归属判定、SQL DDL 生成（sqlite/mysql 方言）。
3. YAML 校验：`plugin.yml`、`config.yml`、`gui.yml`、`messages.yml`、`mythic.yml` 可被 SnakeYAML 解析且字段齐全。
4. 运行期：部署后（见确认项）检查 enable 日志、`/ait` 指令、GUI 打开、`/ait drop` 归属拾取、MM 怪穿戴/掉落、PAPI 变量、LegendCore 注册。未获批准不重启在线服务器。
5. 交付证据：jar 路径、构建命令、测试输出、配置样例、已知限制。

## 5. 风险与限制
- LegendCore 的 `register(plugin,module,String...)` 前缀匹配逻辑被混淆，前缀语义需运行期验证；实现做了多前缀/多 ID 形式容错。
- MM `ItemSupplier` 的命名空间解析未在本机文档中确认；主路径是 AIT 自行扫描 MM 配置 + `MythicDropLoadEvent` 自定义掉落类型，不依赖未公开内部实现。
- Folia 下 GUI/拾取事件在区域线程，DB 在异步线程；不做跨区域世界扫描，只清理在线玩家与（可选）当前区域附近掉落物。
- `nbt` 变量为 AIT 自有标签的 SNBT 片段 + 原始 Base64，不声称完整物品 SNBT 序列化。
- 内嵌 SQLite 驱动使 jar 约 15MB。

## 6. 待确认
1. 默认库名：`normal`（推荐，按插件惯例）还是原文 `nomal`。
2. 交付方式：构建并放入 `plugins/update` 等下次重启（推荐，不影响在线玩家）／构建后立即重启验证（会踢掉在线玩家）／仅构建产物。
3. 是否按本计划实施。
