# AstraItems
AstraItems（/ait）是 Paper/Folia 物品模板库插件：模板保存材质、完整 NBT、名称、Lore、有效期，带唯一 aid 与防伪指纹；支持多库、YAML/SQLite/MySQL 存储及切换自动迁移。Lore 可用随机、数学表达式、PAPI 变量、概率行与分组配额。提供 GUI 取用/上传、按库发放、坐标掉落与归属、MythicMobs 导入联动、到期清理、统计、模板校验、自动备份、审计日志、多服同步、HTTP 与 42 方法 Java API、防复制扫描。
面向 Paper / Folia 的物品库插件：YAML（默认）/ SQLite / MySQL 存储（切换后自动迁移）、多物品库、全局自增 `aid`、有效期、掉落归属，
并与 MythicMobs、PlaceholderAPI、传奇系统（LegendCore）联动。

- 指令：`/ait`（别名 `/astraitems`）
- 构建：`python3 build.py` → `build/AstraItems-1.0.0.jar`
- 服务端：Lecithin 26.3（Folia 区域化调度，Java 25 运行时），`plugin.yml` 声明 `folia-supported: true`、`api-version: '1.21'`

## 1. 功能

| 功能 | 说明 |
| --- | --- |
| 存储 | 默认 YAML 文件（可读可直接改），可选 SQLite / MySQL；切换 `database.type` 后重启自动迁移全部数据（保留 aid） |
| 多物品库 | `/ait items create <库>` 创建；默认库 `normal` 首次启动自动创建 |
| 模板变量 | 物品名（key）、`material`、展示名、Lore、完整 NBT（含 MM 物品 NBT） |
| 唯一 NBT | `astraitems:aid`（库内自增 id）、`library`、`key`、`expire`、`owner`、`mm` |
| 有效期 | 模板可设绝对过期时间；`give/drop` 可临时覆盖；到期自动删除模板并清理玩家背包/护甲/副手/光标中的过期物品 |
| 掉落归属 | `/ait drop`、`/ait dropis`、MM 掉落可指定归属玩家，首次拾取仅限该玩家 |
| 图形界面 | 54 格箱子，0~44 为库区；左键取副本（不消耗）、Shift+右键删除模板、放入物品即快捷上传（不消耗） |
| 翻页与清空 | 45 上一页（数量=上一页页码）、49 页码信息（数量=当前页码）、52 清空（3 秒内连点 3 次）、53 下一页（数量=下一页页码） |
| MythicMobs | 一键导入 MM 物品；MM 怪物生成时穿戴 AIT 装备；死亡按概率掉落身上 AIT 装备（带击杀者归属）；支持 `ait{id=...}` 自定义掉落 |
| PlaceholderAPI | `%astraitems_*%` 与 `%ait_*%` 双标识符 |
| 传奇系统 | 实现 `cn.mcdcs.legendcore.api.item.module.ItemModule`，注册前缀 `ait` / `astraitems` / `ai` |

## 2. 指令与权限

| 指令 | 说明 | 权限 |
| --- | --- | --- |
| `/ait items create <库>` | 创建物品库 | `astraitems.admin` |
| `/ait items open [库]` | 打开 GUI | `astraitems.open` |
| `/ait items give [库] <玩家>` | 把整库模板发给玩家 | `astraitems.admin` |
| `/ait items delete <库> confirm` | 删除物品库（含库内模板） | `astraitems.admin` |
| `/ait items join <库> <aid\|物品名>` | 把已有模板加入另一个库（共用同一 aid） | `astraitems.admin` |
| `/ait items add hand <库> <物品名> [有效期]` | 手持物品注册为模板 | `astraitems.admin` |
| `/ait items add <库> <物品名> <material> [有效期]` | 注册简单模板 | `astraitems.admin` |
| `/ait items list [库] [页码]` | 列出模板 | `astraitems.admin` |
| `/ait give <玩家> <物品名\|aid> [数量] [有效期]` | 给玩家物品 | `astraitems.admin` |
| `/ait drop <物品名\|aid> <x> <y> <z> [归属玩家]` | 在坐标掉落（支持 `~`） | `astraitems.admin` |
| `/ait dropis <库> <x> <y> <z> [归属玩家]` | 掉落整库 | `astraitems.admin` |
| `/ait mm import [库]` | 一键导入 MythicMobs 物品 | `astraitems.admin` |
| `/ait mm scan` | 扫描 MM 怪物/掉落表配置 | `astraitems.admin` |
| `/ait mm reload` | 重载 MM 配置与掉落表 | `astraitems.admin` |
| `/ait reload` | 重载配置/提示/GUI/物品缓存（YAML 会重新读盘；数据库连接需重启） | `astraitems.admin` |
| `/ait storage` | 查看当前存储方式、数据位置与库/模板数量 | `astraitems.admin` |
| `/ait debug gui <库> [玩家] [页码]` | 渲染预览：把 GUI 槽位内容打印到控制台（无客户端也能校验布局） | `astraitems.admin` |
| `/ait debug skills <aid\|物品名>` | 解析并打印模板的技能行（是否有效、技能名、触发条件、定时秒数） | `astraitems.admin` |
| `/ait debug skill <技能名>` | 检查 MythicMobs 里是否存在该技能 | `astraitems.admin` |
| `/ait debug item <aid\|物品名>` | 打印构建结果的材质、原版攻击力修饰符、模板标签、技能行数 | `astraitems.admin` |
| `/ait items update hand <aid>` | 用主手物品覆盖模板的材质/NBT/名称/Lore/数量（保留 aid、物品名、有效期、MM 关联） | `astraitems.admin` |
| `/ait items copy <库> <aid\|名> <新名> [目标库]` | 复制模板（新 aid、新物品名） | `astraitems.admin` |
| `/ait items rename <库> <aid\|名> <新名>` | 重命名模板（aid 与成员关系不变） | `astraitems.admin` |
| `/ait items move <源库> <aid\|名> <目标库>` | 移动到另一个库（aid 不变） | `astraitems.admin` |
| `/ait items check` | 校验全部模板：材质、物品名、数量、过期、NBT、Lore 概率/分组语法、MM 关联 | `astraitems.admin` |
| `/ait stats [give\|drop\|pickup\|take] [页码]` | 发放/使用统计排行 | `astraitems.admin` |
| `/ait backup [备注]` | 导出一份备份到 `backups/`（zip） | `astraitems.admin` |
| `/ait audit [行数]` | 查看最近审计日志 | `astraitems.admin` |
| `/ait api` | 查看 HTTP API 状态 | `astraitems.admin` |
| `/ait verify [玩家]` | 扫描背包，检查无指纹/指纹错误/跨玩家重复序列号 | `astraitems.admin` |
| `/ait sync` | 查看多服同步模式 | `astraitems.admin` |

有效期写法：`30d`、`12h`、`90m`、`600s`、`1d2h`、纯数字=秒、`0`=永久。

## 3. 配置

`config.yml` 主要项：

```yaml
default-library: normal
database:
  type: yaml                      # yaml（默认）/ sqlite / mysql；修改后重启生效
  table-prefix: ait_              # sqlite / mysql 使用
  yaml:
    folder: libraries             # plugins/AstraItems/libraries/
  convert:
    enabled: true                 # 启动时自动迁移
    overwrite: true               # 目标已有数据时覆盖
    from: auto                    # auto / yaml / sqlite / mysql / none
  sqlite:
    file: data.sqlite
  mysql: { host, port, database, username, password, parameters }
lore:
  # 是否把 {@分组 < 上限,...} 声明行显示在游戏内（默认隐藏，且不占用 Lore 行）
  group-hints-visible: false
skills:
  enabled: true            # 模板 skills: 行是否生效（需要 MythicMobs）
  debug: false             # 调试：把每次触发的 aid、技能行数、释放结果打到控制台
  zero-vanilla-attack: true # 带 skills: 的物品和 IRON_SWORD 统一把原版攻击力压到 0（伤害全交给技能），并隐藏原版属性行
backup:
  enabled: true
  on-start: false          # 启动时备份一次
  interval-minutes: 0      # 定时备份（分钟），0 关闭
  keep: 10                 # 保留份数
audit:x
  enabled: true
  file: audit.log
api:
  enabled: false           # 只读查询 + 发放接口，默认关闭
  bind: 127.0.0.1
  port: 8765
  token: ""                # 必填，留空则拒绝启动
sync:
  enabled: true
  poll-seconds: 5          # MySQL 版本号轮询间隔
security:
  serial: true             # 物品写入实例序列号 + 指纹
  block-invalid-pickup: false
  scan-interval-minutes: 0 # 定时扫描在线玩家背包
gui:
  per-page: 45
  title: "&8%library%"
expire:
  default-seconds: 0
  sweep-interval-ticks: 600
  remove-from-player: true
  block-expired-pickup: true
drop:
  owner-pickup-only: true
  block-non-player-pickup: true
mythic:
  enabled: true
  adopt-mm-items: true
  import-library: mythic
  owner-mode: killer
  worn-drop: { enabled: true, chance: 0.25, min-amount: 1, max-amount: 1 }
  reload-drop-tables-on-enable: true
```

`gui.yml`：`界面标题`、`布局类型`、`动态槽组`、`槽位`（`container:<0~53>`，字段 `材质/数量/名称/描述/容器槽/允许玩家放入/放入后替换展示物品/开发备注`）。
默认 45 个库区槽位 + 45/49/52/53 四个功能按钮，字段与需求一致。

按钮的名称/描述支持 `%library%`、`%page%`、`%pages%`、`%total%`、`%prev%`、`%next%` 占位符（也兼容 `{page}` 写法）。
`gui.per-page` 控制每页模板数（上限为 gui.yml 中容器槽数量）；`gui.title` 仅在 gui.yml 未填写 `界面标题` 时作为兜底。

升级插件后若 `messages.yml` 缺少新增提示键，插件会在内存中自动用 jar 内置默认值补齐（日志会提示补齐数量），不会覆盖你已改过的文本。

### 3.1 Lore 概率行与分组

普通 Lore 行照常显示；想让某行**按概率出现**，用下面的格式：

```text
$内容$概率@分组
```

- 概率：`0.5`（0~1 小数）、`10%`、`5`（大于 1 时按百分比处理）；`0` 永不出现，`1` 必定出现
- `@分组` 可省略；省略时只按概率出现，不受分组配额限制
- `内容` 里仍可使用 `[a~b]` 随机、`[数学表达式]` 与 PAPI 变量
- 概率按“每次生成物品”独立计算（give / drop / GUI 预览各自重新随机）

**分组配额**用单独一行声明（通常放在 Lore 末尾，位置随意）：

```text
{@分组 < 上限,@其它分组 < 上限}
```

- `上限` 表示该分组**最多同时出现多少条**
- 判定顺序：Lore **从上往下**；同组前面的行先占用名额，名额用完后，下方同组行一定不出现
- 未在声明里出现的分组不受限制；`上限 0` 表示该组永不出现
- 这一行**默认隐藏**，不会出现在游戏内 Lore 里，也不占用 Lore 行；`{普通说明}` 这种不是配额声明的花括号文本会按普通行正常显示
- 若确实想让配额声明行也显示出来，把 `config.yml` 的 `lore.group-hints-visible` 设为 `true`

示例（YAML 存储直接写在 `items.yml`，改完 `/ait reload` 生效）：

```yaml
- aid: 16
  library: normal
  key: prob_test
  material: STONE
  display-name: '&e概率测试'
  lore:
  - '&7固定行：永远显示'
  - '$&a稀有词条 A$0.5@rare'
  - '$&a稀有词条 B$0.5@rare'
  - '$&a稀有词条 C$0.5@rare'
  - '$&b必得奖励$1@bonus'
  - '$&c低概率行 10%$10%'
  - '&7力量 +[10~20]'
  - '{@rare < 2,@bonus < 1}'
```

实际生成效果（多次预览）：

```text
固定行：永远显示 / 稀有词条 B / 必得奖励 / 力量 +19
固定行：永远显示 / 稀有词条 A / 稀有词条 C / 必得奖励 / 力量 +15
固定行：永远显示 / 稀有词条 A / 稀有词条 B / 必得奖励 / 低概率行 50% / 力量 +10
```

- A/B/C 每次各 50% 概率，`rare` 分组上限 2 → 最多同时出现两条
- `必得奖励` 100% 且 `bonus` 上限 1 → 只会出现一条
- 低概率行与 `力量 +[10~20]` 独立随机

## 4. 存储与数据格式

### 4.1 YAML（默认）

```
plugins/AstraItems/
  libraries/
    libraries.yml   # 库元数据 + 每个库的成员（aid 列表）
    items.yml       # 根目录模板数据（aid 为全局身份，跨库共享一行）
    <子目录>/*.yml   # 可选：递归合并，可写 items: / libraries: 片段，删改会写回原文件
  storage-state.yml # 记录上次使用的后端，用于切换后自动迁移
```

`libraries.yml`：

```yaml
libraries:
- name: normal
  title: normal
  created-at: 1795684709
  members:
  - aid: 12
    added-at: 1795684053
```

`items.yml`：

```yaml
next-aid: 16
items:
- aid: 12
  library: normal
  key: king_sword
  material: DIAMOND_SWORD
  display-name: '&6王者之剑'
  lore:
  - '&7攻击力 +[10~20]'
  amount: 1
  expire-at: 1796288746   # 0 = 永久
  mm-item: ''
  created-at: 1795683946
  data: ''                # 整件物品 NBT，Base64（MM 物品/自定义 NBT 才有内容）
```

手工编辑后在控制台执行 `/ait reload` 即可生效（无需重启）；`amount/expire-at/key/material/display-name/lore/data` 均可直接改。
删除成员会导致该 aid 没有任何库引用，插件会自动清理孤立模板。

### 4.2 SQLite / MySQL 表结构

前缀可配（默认 `ait_`）：

- `ait_library(name PK, title, created_at)`
- `ait_item(aid PK AUTO_INCREMENT, item_key UNIQUE, material, display_name, lore, item_data BLOB, amount, expire_at, mm_item, created_at, updated_at)`
- `ait_library_item(library, aid, added_at, PK(library, aid))`：多对多，`join` 共用同一 `aid`，删除库只删成员关系，孤儿模板自动回收

所有 SQL 参数化；单线程 DB 执行器串行执行；写操作显式事务；SQLite 开启 WAL / busy_timeout / 外键。

### 4.3 技能行（MythicMobs）

模板可以带 `skills:` 列表，用 MythicMobs 的技能行语法，物品被点击/攻击等时释放：

```yaml
items:
- aid: 1001
  key: hengdao_1
  material: IRON_SWORD
  display-name: "&f粗糙横刀"
  skills:
  - "skill{s=横刀普攻技能} @self ~onLeftClick"
  - "skill{s=横刀右键} @self ~onRightClick"
  - "skill{s=横刀被动} @self ~onTimer:5"
```

支持写法：

- 技能名：`skill{s=名字}`（也接受 `Skill{S=名字}`，取第一个 `s=`）
- 触发条件：`~onLeftClick`、`~onRightClick`、`~onAttack`、`~onDamaged`、`~onDeath`、`~onKill`、`~onConsume`、`~onTimer:<秒>`
- 只处理主手物品；`~onTimer` 由插件每秒检查一次，按行独立计时

释放方式：通过 MythicMobs 的 `BukkitAPIHelper#castSkill`（反射调用，未装 MM 时自动跳过，不产生硬依赖）。

配合 `skills.zero-vanilla-attack`（默认开）：带 `skills:` 的物品以及所有 `IRON_SWORD` 在构建时会加一条 `minecraft:attack_damage = -100%` 的修饰符并隐藏原版属性行，因此这些武器原版攻击力恒为 0，伤害完全由技能打——同时左键攻击不会产生原版伤害事件，必须依赖下面的挥臂判定。

左键判定走 `PlayerAnimationEvent` 挥臂事件 + 视线射线找目标，因此 **0 攻击力的武器**（靠技能打伤害、原版不产生伤害事件）也能触发 `~onLeftClick` / `~onAttack`；右键走 `PlayerInteractEvent`/`PlayerInteractEntityEvent`，同一玩家同一触发条件 250ms 内去重，避免“挥臂 + 伤害事件”重复释放。技能必须已在 MM 里定义，否则控制台会提示“技能不存在”，`/ait items check` 也会列出。

相关指令：`/ait debug skills <aid>` 看解析结果，`/ait debug skill <名字>` 查 MM 是否存在该技能；开关为 `skills.enabled`。

注意：技能行只存在模板里（不写进物品 NBT），因此 GUI 上传/API 新建的模板默认没有技能行，需要手工在 YAML 里补。


### 4.4 备份 / 统计 / 审计 / 接口

| 内容 | 位置 | 说明 |
| --- | --- | --- |
| 统计 | YAML：`libraries/stats.yml`；SQLite/MySQL：`ait_stat` 表 | `give`（发放）、`drop`（掉落）、`pickup`（拾取）、`take`（GUI 取用）四类计数 |
| 备份 | `plugins/AstraItems/backups/backup-<备注>-<时间>.zip` | 把当前存储导出成 `items.yml` + `libraries.yml` 打包；保留 `backup.keep` 份，切换存储前也会自动快照 |
| 审计 | `plugins/AstraItems/audit.log` | `时间 \| 操作者 \| 动作 \| 目标 \| 详情`，覆盖创建/复制/重命名/移动/删除/发放/手持覆盖/备份/校验/启停 |
| 序列号 | 物品 NBT `astraitems:serial` + `astraitems:sign` | 每次生成物品随机序列号，指纹 = SHA-256(secret + aid + 物品名 + 有效期 + 归属 + 序列号)，密钥在 `secret.key` |
| HTTP API | `http://<bind>:<port>/api/...` | 需 `Authorization: Bearer <token>` 或 `?token=`；接口见下 |

HTTP API：

| 接口 | 说明 |
| --- | --- |
| `GET /api/health` | 版本、存储方式、库/模板数量 |
| `GET /api/libraries` | 库列表与各库模板数 |
| `GET /api/items?library=&page=&size=` | 分页查询模板 |
| `GET /api/item?aid=` / `?key=` / `?id=` | 单个模板详情 |
| `GET /api/stats?metric=give&limit=10` | 统计排行 |
| `POST /api/give?player=&item=&amount=` | 给在线玩家发放（异步执行，返回 `accepted`） |

多服同步（不依赖 Redis）：

- YAML：`sync.enabled: true` 时监听共享目录里的 `items.yml` / `libraries.yml` / `stats.yml`，其它服务器改写后自动刷新缓存（自己写入会被忽略，避免抖动）；
- MySQL：轮询 `ait_meta.revision`，任一台服务器写数据后其它服自动刷新；
- SQLite：单机存储，不参与同步。

### 4.5 切换存储后的自动迁移

1. 每次启动把当前生效的后端写入 `storage-state.yml` 的 `active`。
2. 如果 `database.type` 与 `active` 不一致，且来源后端有数据：先按 `convert.overwrite` 决定是否清空目标，再用**显式 aid** 写入全部库、模板与成员关系（NBT 里的 aid 在切换后继续有效）。
3. 首次升级（还没有 `storage-state.yml`）时，会探测 `yaml` / `sqlite` 哪个已有数据并自动迁移到当前配置；也可以用 `convert.from` 固定来源。
4. `convert.enabled: false` 可关闭自动迁移；`convert.from: none` 表示不做任何迁移。
5. 迁移失败不写 `active`，下次启动会重试；只有来源确实没有数据时才跳过。

迁移日志示例：

```
[存储切换：目标 sqlite 已有数据，按配置执行覆盖迁移]
[存储切换：开始从 yaml 迁移到 sqlite ...]
[存储切换完成：库 2 个、模板 3 个、成员关系 4 条（yaml → sqlite）]
```

## 5. MythicMobs 用法

**导入物品**

```
/ait mm import mythic
```

读取 `ItemManager.getItems()`，把每个 MM 物品（展示名、Lore、完整 NBT、`mm_item` 标记）写入指定库；重复导入会更新原模板（保留 aid）。

**怪物穿戴 AIT 装备**（`plugins/MythicMobs/mobs/*.yml`）

```yaml
MyBoss:
  Type: ZOMBIE
  Equipment:
  - ait:1001 HEAD                # 按 aid
  - ait:normal:king_sword HAND   # 按 库:物品名
  - mm_KingsCrown CHEST          # 已导入的 MM 物品（按 mm_item 自动映射为 AIT 模板）
```

生成时在实体线程延迟 1 tick 穿戴，装备带上 `aid` / 有效期 NBT。

**死亡掉落 AIT 装备**：`mythic.worn-drop.enabled` 开启后，怪物死亡时按概率把身上的 AIT 装备加入掉落列表并写入击杀者归属（`owner-mode: killer`），同时清空其装备槽避免原版重复掉落。

**自定义掉落类型**

```yaml
Drops:
- ait{id=1001} 1-2 0.5
- ait{id=normal:king_sword;amount=2} 1 1
```

插件监听 `MythicDropLoadEvent` 注册 `IItemDrop`；启用后会调用 `DropExecutor.loadDropTables()` 重新解析已存在的掉落表（`mythic.reload-drop-tables-on-enable`）。

## 6. 占位符（PlaceholderAPI）

| 变量 | 说明 |
| --- | --- |
| `%astraitems_material%` / `%astraitems_name%` / `%astraitems_lore%` | 主手 AIT 物品 |
| `%astraitems_nbt%` | AIT 标签 SNBT（aid/library/key/expire/owner/mm） |
| `%astraitems_nbt_raw%` | 整件物品 Base64（`serializeAsBytes`） |
| `%astraitems_aid%` `key` `library` `amount` `expire` `expire_seconds` `expire_remaining` `owner` `mm` | 主手物品字段 |
| `%astraitems_item_<aid>_<变量>%` | 指定模板字段（name/lore/key/material/amount/expire…） |
| `%astraitems_lib_<库>_size%` | 库内模板数量 |

同义标识符 `%ait_*%` 已一并注册。

## 7. 传奇系统（LegendCore）

插件启用时调用 `ItemManagerAPI.getInstance().register(plugin, module, "ait", "astraitems", "ai")`，
`ItemModule#build(Player, String)` 支持 `ait:1001`、`ait:库:物品名`、`normal:item`、`1001` 等写法；找不到或模板过期返回 `null`。

## 8. 物品生成工具（HTML）

单文件离线工具：[tools/item-generator.html](tools/item-generator.html)，浏览器直接打开即可，无需安装依赖或联网。

- 可视化编辑库名、key、aid、材质、展示名、Lore、数量、有效期、MM 物品名、NBT Base64
- 实时游戏内悬浮提示预览，支持 `&`、`&#RRGGBB` 颜色与粗体/斜体等格式
- 颜色快捷插入：展示名与 Lore 下方各有一条色板（`&0`~`&f` 共 16 色、`&l/&o/&n/&m/&k/&r`、HEX 取色器），点一下插到光标处；有选区时插在选区前、不覆盖已选文字
- Lore 支持 `[10~20]` 随机、`[5+2*2]` 表达式、`%papi_placeholder%`；预览可「重掷随机」
- 「下载 items.yml」导出可直接放入 `plugins/AstraItems/libraries/`，`/ait reload` 生效
- 「导入 items.yml」可读回现有文件继续编辑（往返无损），并自动重算 `next-aid`
- 校验 aid/key 重复、库名/材质格式、Base64、过期时间；有错误时禁止导出
- 附带给指令列表：`/ait give <玩家> <key> <数量>`

导出格式与 [4.1 YAML](#41-yaml默认) 完全一致，示例：

```yaml
next-aid: 4
items:
- aid: 1
  library: 'normal'
  key: 'king_sword'
  material: 'DIAMOND_SWORD'
  display-name: '&6&l王者之剑'
  lore:
  - '&c攻击力 &f+[10~20]'
  amount: 1
  expire-at: 0
  mm-item: ''
  created-at: 1795685878
  data: ''
```

工具逻辑自测：`node tools/test-tool.cjs`（45 项断言：YAML 生成/解析往返、表达式求值、确定性随机、颜色渲染、颜色快捷插入（末尾/中间/选区/HEX）、校验规则、next-aid）。
插件端到端已验证：生成的 items.yml 经 `/ait reload` 后 3 个模板正常加载，GUI 显示彩色名称、Lore、数量与有效期。

## 9. 构建与测试

```
cd /root/Astra/AstraItems
python3 build.py
```

- `javac --release 21` 编译（离线，无 Maven/Gradle），依赖本机服务端 `lecithin-api` 与插件 jar
- 内嵌 `sqlite-jdbc 3.49.1.0`、`mysql-connector-j 9.2.0`（含 `META-INF/services/java.sql.Driver` 合并）
- 运行纯逻辑测试（数学表达式、Lore 随机/表达式/概率与分组、有效期解析、分页、过期与归属规则、DDL、Lore 编解码、YAML 资源结构、YAML 存储读写/成员关系/过期清理/显式 aid、统计累加与持久化、指纹签名/校验、跨后端迁移与 wipe），共 525 项
- 产物：`build/AstraItems-1.0.0.jar`

## 10. 已实测（本地 Lecithin 26.3）

- 启用无异常：SQLite 初始化、默认库 `normal`、PAPI 双标识符注册、LegendCore ItemModule 注册
- `/ait items create|add|list|join|delete`、`/ait drop`、`/ait mm import|scan|reload`、`/ait reload` 均按预期输出
- 数据持久化：重启后库/模板/成员关系完整；`aid` 全局自增；`join` 复用同一 aid
- 有效期：2 秒模板被周期任务删除（日志“已删除 1 个过期物品模板”）
- PAPI：`papi parse --null` 实测 `lib=1 / name=Crown of the King / key=mm_KingsCrown`
- YAML 存储：`database.type: yaml` 为默认值；启动创建 `libraries/items.yml`、`libraries/libraries.yml`、`storage-state.yml`
- 自动迁移（实测双向）：`sqlite → yaml` 迁移 2 库/2 模板/3 成员，aid 12、13、过期时间与 mm 标记保留；切回 `sqlite` 覆盖迁移为 3 模板/4 成员；再次切回 `yaml` 同样完整；迁移后 `/ait items list`、GUI 渲染、`/ait storage` 输出一致
- 手工编辑 `items.yml` 的 `display-name` / `lore` 后执行 `/ait reload`，GUI 立即显示改后的名称与 Lore
- 新增功能实测（控制台）：`items copy/rename/move` 正常改 aid/物品名/库归属；`items check` 对坏材质与坏 Lore 概率行各报一条；`stats give` 显示 `#1 gem 7 / #2 gem3 2`；`backup manual` 生成 561 B 的 zip（内含 `items.yml`/`libraries.yml`）；`audit 10` 回读 9 条记录；`verify` 在无玩家时提示未发现异常；`sync` 显示文件监听；外部改动 `items.yml` 后 4 秒内自动刷新缓存；HTTP API `health/libraries/items/item/stats` 返回正确 JSON，无 token 返回 401，`give` 对离线玩家返回 404
- 开发者 API 实测：`/api/capabilities` 返回 `folia/gui/stats/backup/audit/sync/mythic/papi/legendcore/security` 能力表且 `readOnly` 随配置变化；`api.read-only: true` 时 `POST /api/give`、`/api/item/create` 均返回 `api.read-only is enabled`；改为 `false` 后建模板（aid 20，名称/Lore/数量/有效期均正确回读）、改模板、建库 `http_lib`、删库、`/api/drop`（world=world）、`/api/backup`（生成 zip）、`/api/item/delete` 全部成功；HTTP 写操作在 `audit.log` 留下 `HTTP | item-create/item-delete/...` 记录；`/ait api` 显示 `模式=可写`
- Java API：`AstraItemsApiProvider.get()` 与 `Bukkit.getServicesManager().load(AstraItemsApi.class)` 双入口，接口覆盖库/模板 CRUD、复制/重命名/移动/进出库、手持覆盖、生成/发放/掉落、统计读写、备份/校验/重载/MM 导入/审计、GUI 打开、物品标签读取，共 42 个方法；事件 `AitItemEvent`（13 种动作）与 `AitSystemEvent`（8 种动作）已挂到创建/更新/库增删/掉落/拾取/过期/上传/备份等路径
- Lore 概率与分组：同一模板连续 6 次预览，`rare` 组始终 ≤2 条且顺序从上往下；`必得奖励` 每次都在；50% 行按预期随机出现/消失；`{@rare < 2,@bonus < 1}` 默认不显示，`lore.group-hints-visible: true` 时原样显示在末尾
- HTML 生成工具：导出的 items.yml 在服务器 `/ait reload` 后加载为 3 个模板（钻石剑/皮甲/铁剑），GUI 预览显示 `王者之剑`、`强盗外衣`、`测试剑` 与对应 Lore、数量 3、到期时间 2026-12-26；恢复原文件后回到 0 模板
- GUI 渲染（`/ait debug gui`）：库区槽位按 aid 升序填充，MM 物品保留展示名/Lore；45/49/52/53 按钮材质正确；`gui.per-page=2` 时页码变为 `1/3`、上一页数量 1、页码信息数量=当前页、下一页数量=下一页页码；`%page%/%pages%/%library%` 全部替换成功
- MM 扫描：真实读取 9 个怪物、2 个掉落表，解析 `ait:` 装备引用与 `mm_item` 映射；`ait{id=...}` 自定义掉落注册成功（日志确认两次注册）

## 12. 开发者 API（其它插件调用）

依赖：把 `AstraItems-1.0.0.jar` 放进 `plugins/` 并 `depend: [AstraItems]`（或 `softdepend` + 可空判断）。

### 12.1 获取入口

```java
AstraItemsApi api = AstraItemsApiProvider.get();          // 可能为 null
if (api == null || !api.capabilities().get("gui").equals(true)) return;

// 也可以走 Bukkit 服务
AstraItemsApi viaService = Bukkit.getServicesManager().load(AstraItemsApi.class);
```

`capabilities()` 返回 `version/storage/folia/libraries/items/gui/stats/backup/audit/sync/api/mythic/papi/legendcore/security/readOnlyHttp`，用于运行时探测能力，不必绑定版本号。

### 12.2 接口一览（`dev.astra.items.api.AstraItemsApi`）

| 分类 | 方法 |
| --- | --- |
| 基础 | `pluginVersion()` `storageType()` `capabilities()` |
| 库 | `libraries()` `library(name)` `createLibrary(name,title)` `deleteLibrary(name)` |
| 模板查询 | `items()` `items(library)` `item(aid)` `item(keyOrName)` |
| 模板写入 | `createItem(ApiItemDraft)` `updateItem(ApiItem)` `deleteItem(aid)` `copyItem(aid,newKey,library)` `renameItem(aid,newKey)` `moveItem(aid,from,to)` `joinLibrary(aid,library)` `leaveLibrary(aid,library)` `uploadFromStack(library,key,stack,expireSeconds)` |
| 生成/发放 | `build(aid,viewer,expireOverride,owner)` `give(player,aid,amount,expireSeconds)` `give(player,keyOrName,amount,expireSeconds)` `drop(location,aid,amount,owner)` `dropLibrary(location,library,owner)` |
| 统计 | `stats()` `top(metric,limit)` `count(aid,metric)` |
| 运维 | `backup(tag)` `backups()` `validate()` `audit(actor,action,target,detail)` `verify(players)` `reload()` `importMythic(library)` |
| GUI | `openGui(player,library)` `openGui(player,library,page)` |
| 物品工具 | `aidOf(stack)` `keyOf(stack)` `ownerOf(stack)` `expireOf(stack)` `isAit(stack)` |

数据对象：`ApiItem`（模板快照）、`ApiItemDraft`（新建草稿，`expireSeconds` 为相对秒数）、`ApiLibrary`、`ApiStat`、`ApiResult(ok,message,aid)`。

示例：

```java
api.createItem(new ApiItemDraft("normal", "event_sword", "DIAMOND_SWORD",
        "&6活动之剑", List.of("&7活动限定"), 1, 7 * 86400L, ""))
   .thenAccept(result -> {
       if (result.ok()) {
           api.give(player, result.aid(), 1, 0L);
       }
   });
```

### 12.3 事件

`dev.astra.items.api.event.AitItemEvent`：`CREATE / UPDATE / DELETE / GIVE / TAKE / DROP / PICKUP / EXPIRE / UPLOAD / JOIN / LEAVE / RENAME / MOVE`，字段 `action/aid/key/library/player/detail/timestamp`。

`dev.astra.items.api.event.AitSystemEvent`：`LIBRARY_CREATE / LIBRARY_DELETE / STORAGE_SWITCH / BACKUP / RELOAD / MYTHIC_IMPORT / VERIFY / API_START`。

两者都是通知型（不可取消），**可能在异步线程触发**，监听者需要自行切回服务端/区域线程再操作世界或玩家。

### 12.4 HTTP 接口扩充

`api.read-only: true` 时所有写接口返回 403；`false` 时可用。全部需要 token。

| 方法 | 接口 | 说明 |
| --- | --- | --- |
| GET | `/api/health` `/api/capabilities` `/api/libraries` `/api/items` `/api/item` `/api/stats` | 查询 |
| POST | `/api/give?player=&item=&amount=` | 发放 |
| POST | `/api/drop?item=&world=&x=&y=&z=&amount=` | 坐标掉落 |
| POST | `/api/item/create?library=&key=&material=&name=&amount=&expire=&lore=a\|b` | 新建模板 |
| POST | `/api/item/update?aid=&material=&name=&lore=&amount=&expire=&key=` | 修改模板（`key` 变化时自动重命名） |
| POST | `/api/item/delete?aid=` | 删除模板 |
| POST | `/api/library/create?name=&title=` | 建库 |
| POST | `/api/library/delete?name=` | 删库 |
| POST | `/api/reload` `/api/backup?tag=` | 重载 / 备份 |

## 11. 已知限制

- YAML 子目录读取实测：`libraries/子目录测试/deep/extra.yml` 启动即被合并（日志“已合并模板文件 …：1 个模板”，模板 aid 自动分配为 38，名称/材质/数量 4 正确）；`items rename` 后改动写回子文件且根 `items.yml` 不含该 aid；运行中新建 `libraries/运行中新建/new.yml` 6 秒内被递归监听并刷新（模板数 15→16），改文件、删文件同样触发刷新（16→15）；删除测试目录后恢复 14 个模板
- 0 攻击力实测：`/ait debug item 1001` 输出 `材质=IRON_SWORD`、`属性 attack_damage ADD_SCALAR -1.0 槽位=mainhand`、`模板标签 aid=1001 技能行=1`；无技能的重剑模板（#1002）同样带该修饰符；`/ait items check` 校验通过
- 技能行实测：0 攻击力武器左键攻击实体时原版不产生 `EntityDamageByEntityEvent`，已改为挥臂事件+射线判定（`skills.debug` 可打印每次触发的 aid/技能行/释放结果）；`装备/武器.yml` 中 `skill{s=横刀普攻技能} @self ~onLeftClick` 被正确解析为「技能=横刀普攻技能 触发=onleftclick」（`/ait debug skills 1001`）；探针模板 4 行分别验证有效/无效判定；`/ait debug skill 梦魂灯普攻` 返回存在、`横刀普攻技能` 返回不存在，说明已通过反射接到 MythicMobs 技能表；`/ait items check` 对 194 个装备模板列出缺失技能（这些技能名尚未在 MM 中定义）
- `%astraitems_nbt%` 只输出插件自有标签，不是整件物品的 SNBT；整件物品可用 `%astraitems_nbt_raw%`
- 世界中的过期掉落物不会被主动清除（Folia 区域安全考虑），只拦截拾取；玩家背包内过期物品会被清理
- 存储类型/连接修改需重启服务器（重启时自动迁移）；`/ait reload` 只重载配置、提示、GUI、物品缓存（YAML 会重新读盘）与 MM 扫描
- YAML 每次修改会重写整个 `items.yml`，适合几千条以内的模板；更大规模建议切到 SQLite / MySQL（同样自动迁移）
- YAML 会递归读取 `libraries/` 子目录中的 `.yml/.yaml`（每个文件可含 `items:` / `libraries:` 片段，`aid` 省略时自动分配）；子目录模板改动会写回原文件，根目录条目仍写 `items.yml`，`aid` 冲突时先加载者优先并打印告警；多服同步也会递归监听子目录
- `data` 字段是 Base64 的整件物品 NBT，手工编辑时建议留空或保持原值，避免物品损坏；`aid` 必须唯一
- Lore 概率行在“生成物品”时结算：已经发到玩家手上的物品不会随模板变化；分组配额是“每次生成”的上限，不是账号级累计
- `$...$概率` 中概率按 `0~1` 小数或百分比理解（`5` = 5%，`1` = 100%，需要 1% 请写 `1%`）
- 备份只导出库与模板（`items.yml` + `libraries.yml`），不含统计与审计日志
- 指纹校验只能发现“无指纹/指纹不匹配/跨玩家同序列号”这类异常；玩家正常拆分堆叠会共用同一序列号，属正常现象
- HTTP API 发放只对在线玩家生效，离线补发需由其它插件/定时任务实现
- 技能行只支持 `skill{s=技能名}` 形式与常用 `~onXxx` 触发；`@target`/`@trigger` 会把事件目标作为 MM 目标传入，其余复杂选择器（`@EntitiesInRadius` 等）与行内其它机制（`ignite{...}`）不支持
- 技能行保存在模板层，不写入物品 NBT：模板改名/复制会保留，GUI 上传和 API 新建不会带技能行
- `~onLeftClick`/`~onRightClick` 在空挥与点方块时都会触发，需要更精细的判定请用 MM 技能内部条件
- 迁移不会保留库的创建时间（`created-at` 记为迁移时间），模板的 `created-at` 会保留
