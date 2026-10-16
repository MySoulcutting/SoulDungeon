# SoulDungeon

SoulDungeon 是一个基于 TabooLib 的 Minecraft 副本插件。它用 YAML 组合地图实例、怪物波次、任务、区域、交互、障碍、奖励和阶段流程，适合制作刷怪副本、Boss 战与剧情关卡。

当前构建版本为 `1.1.0`。本文只描述仓库中已经实现的行为，不包含 `SPEC.md` 中尚未实现的规划功能。

## 已实现功能

- `INSTANCE` 独立世界和 `STATIC` 静态世界两种地图模式。
- 实例世界异步复制、关键区块预加载、空闲实例池和结束清理。
- 原版实体与 MythicMobs 怪物、按阶段推进的击杀条件与自动通关。
- 区域、定时/循环任务、12 种交互、障碍组和阶段流程。
- 队伍邀请与组队进本。
- 脚本动作、实例变量、条件、占位符和区域目标限制。
- 通关次数、首通队伍、最快时间、每日限制和奖励组。
- 命令式在线编辑器、配置检查和性能诊断。
- 9 个 Bukkit 事件，以及自定义占位符和 `CUSTOM` 交互扩展点。

## 运行环境

- Java 21。
- 推荐 Paper 1.21.11；当前项目按 1.21 系列 API 构建。
- 不支持 Folia，构建产物会声明 `folia-supported: false`。
- MythicMobs 可选，仅 `type=MYTHIC` 的刷怪规则需要。
- Vault 与任意 Vault 经济实现可选，仅 `$money` 动作需要。
- Spigot/Bukkit 服务端没有在本项目中完成运行时验证，生产环境建议使用 Paper。

## 安装与构建

在项目根目录构建：

```bash
bash ./gradlew build
```

产物位于 `build/libs/SoulDungeon-1.1.0.jar`。将 JAR 放入服务端 `plugins` 目录并启动服务器，插件会释放主配置和示例副本。

首次启动后的主要目录：

```text
plugins/SoulDungeon/
├── config.yml
├── maps/<地图模板>/
├── dungeons/<副本ID>/
│   ├── option.yml
│   ├── stages.yml
│   ├── task.yml
│   └── interacts/<交互ID>.yml
└── data/players.yml
```

## 快速开始

以服务端已加载的 `world` 为模板：

```text
/sd import world
/sd doctor example
/sd start example
```

`/sd import world` 会执行以下操作：

1. 保存已加载的 `world`。
2. 异步复制 `level.dat` 和主世界 `region/*.mca` 到 `plugins/SoulDungeon/maps/world`。
3. 如果不存在，则创建 `dungeons/world/option.yml`。
4. 自动重载副本定义和实例池。

仓库自带的 `example` 副本也引用 `maps/world`。示例的 Boss 阶段使用 MythicMobs 的 `CaveBoss`；未安装或未配置时，该阶段无法刷出 Boss。

地图导入不会覆盖已有的 `maps/<世界>`。要重新导入模板，需要先自行备份并移走旧模板目录。

## 权限

| 权限 | 用途 |
|---|---|
| `souldungeon.user` | `/sd list`、`info`、`records` |
| `souldungeon.start` | `/sd start` |
| `souldungeon.leave` | `/sd leave`，也可取消正在准备的实例 |
| `souldungeon.team` | 全部队伍命令；命令注解默认允许玩家使用 |
| `souldungeon.editor` | 在线编辑器；命令注解默认仅 OP |
| `souldungeon.admin` | 重载、导入、实例控制、调试、检查和性能命令 |

`souldungeon.admin` 会绕过玩家基础命令处理器中的权限检查，但不会自动授予 `souldungeon.editor`。当前生成的 `plugin.yml` 没有声明 `souldungeon.user`、`souldungeon.start` 和 `souldungeon.leave` 的默认值，因此普通玩家需要由权限插件显式获得这三个节点。

例如使用 LuckPerms：

```text
/lp group default permission set souldungeon.user true
/lp group default permission set souldungeon.start true
/lp group default permission set souldungeon.leave true
```

## 命令

主命令为 `/sd`，别名为 `/souldungeon`。

### 玩家命令

| 命令 | 权限 | 说明 |
|---|---|---|
| `/sd`、`/sd help` | 无额外节点 | 显示当前发送者可见的帮助 |
| `/sd list` | `souldungeon.user` | 列出已加载副本 |
| `/sd info <副本>` | `souldungeon.user` | 显示名称、说明、地图模式、阶段数和脚本组数 |
| `/sd start <副本> [参数...]` | `souldungeon.start` | 单人或全体在线队员进入副本；仅队长可带队启动 |
| `/sd leave` | `souldungeon.leave` | 离开副本；准备阶段使用时只取消自己的进入 |
| `/sd records <副本>` | `souldungeon.user` | 查看总通关、首通和最快记录 |

命令最多接收 10 个空格分隔的启动参数，推荐写成 `key=value`：

```text
/sd start example difficulty=hard mode=challenge seed=42
```

参数按顺序写入 `<data:arg_0>`、`<data:arg_1>` 等；`key=value` 还会同时写入对应的小写变量，例如 `<data:difficulty>`。

### 队伍命令

所有队伍只保存在内存中，玩家退出服务器时会离队；队长退出时会转让给最早加入的在线成员，无人可接任则解散。

| 命令 | 说明 |
|---|---|
| `/sd team create` | 创建队伍并成为队长 |
| `/sd team info` | 查看成员、队长和在线状态 |
| `/sd team invite <玩家>` | 队长邀请在线玩家，邀请 60 秒过期 |
| `/sd team accept [邀请者]` | 接受指定邀请；省略时接受最后一条有效邀请 |
| `/sd team deny [邀请者]` | 拒绝指定邀请；省略时拒绝最后一条有效邀请 |
| `/sd team kick <玩家>` | 队长踢出成员 |
| `/sd team transfer <玩家>` | 转让队长 |
| `/sd team quit` | 成员离队；队长使用等同于解散 |
| `/sd team disband` | 队长解散队伍 |

只有队长能执行 `/sd start` 并把当前队伍的全部在线成员带入副本。启动条件和每日限制会逐人检查，只要一人不通过就不会创建实例。副本正在准备或运行时不能创建、邀请、接受、退出、踢人、转让或解散队伍；邀请和队伍变更会通知相关在线玩家。

### 管理员命令

| 命令 | 执行者 | 说明 |
|---|---|---|
| `/sd reload` | 玩家/控制台 | 重载主配置、副本定义，并重建空闲实例池 |
| `/sd import <已加载世界>` | 玩家/控制台 | 异步导入地图，完成后自动重载 |
| `/sd instances` | 玩家/控制台 | 查看运行实例、玩家数、怪物数和运行时间 |
| `/sd stop <实例ID>` | 玩家/控制台 | 强制停止实例 |
| `/sd complete` | 副本内玩家 | 将所在实例判定为通关 |
| `/sd fail` | 副本内玩家 | 将所在实例判定为失败 |
| `/sd stage enter <阶段>` | 副本内玩家 | 手动切换到指定阶段 |
| `/sd stage list` | 副本内玩家 | 列出阶段与当前阶段 |
| `/sd mobs` | 副本内玩家 | 查看当前阶段、追踪怪物数与阶段条件 |
| `/sd doctor <副本>` | 玩家/控制台 | 检查模板、引用和常见配置问题 |
| `/sd bench map <副本> [1-20]` | 玩家/控制台 | 顺序创建并销毁实例，输出复制/加载/预载耗时 |
| `/sd bench load` | 玩家/控制台 | 测量副本定义重载耗时 |
| `/sd bench runtime` | 玩家/控制台 | 查看实例、追踪玩家、世界数和 JVM 内存 |

`bench map` 会真实创建世界并产生磁盘 I/O，只应在测试环境或低峰期使用。

### 编辑器命令

编辑器命令只能由玩家执行。

| 命令 | 说明 |
|---|---|
| `/sd editor create <副本ID>` | 创建最小副本目录并立即加载；之后需放入对应地图模板 |
| `/sd editor edit <副本>` | 启动一个实例并进入编辑模式 |
| `/sd editor exit` | 离开编辑实例并清除编辑状态 |
| `/sd editor wand` | 获得金斧选区工具 |
| `/sd editor pos1`、`pos2` | 将脚下方块中心设为两个角点 |
| `/sd editor stage create <ID> [下一阶段]` | 在 `stages.yml` 创建阶段骨架 |
| `/sd editor stage list` | 列出阶段与推进关系 |
| `/sd editor stage remove <ID>` | 删除阶段 |
| `/sd editor mob add <阶段> <VANILLA\|MYTHIC> <怪物名> [数量]` | 把当前站位写成该阶段的刷怪点 |
| `/sd editor mob list <阶段>` | 列出该阶段的刷怪点 |
| `/sd editor mob remove <阶段> <序号>` | 删除刷怪点 |
| `/sd editor interact create <ID> <TYPE>` | 按注视的方块（`BLOCK_INTERACT`）或站位生成 `interacts/<ID>.yml` 骨架 |
| `/sd editor interact list` | 列出交互 |
| `/sd editor visualize <all\|off\|areas,obstacles,spawns>` | 开关粒子可视化；进入编辑模式时默认显示刷怪点 |
| `/sd editor area create <ID>` | 把选区写入 `option.yml` 的 `areas` |
| `/sd editor obstacle create <ID>` | 把选区写入 `option.yml` 的 `obstacles` |
| `/sd editor spawn` | 将当前位置映射到模板世界并保存为出生点 |
| `/sd editor leave-point` | 把进入编辑实例前的位置保存为固定返回点 |
| `/sd editor menu <副本>` | 打开获取工具、保存出生点、退出三个按钮的菜单 |

金斧左键设置 `pos1`，右键设置 `pos2`。编辑模式下，副本内的方块破坏和放置不会被保护规则拦截。

没有可借用的预热实例时，`editor edit` 会保持编辑状态并异步准备世界，准备完成后自动传送并发放选区工具。保存区域、障碍、出生点或返回点时只重载当前副本及其空闲实例池，不会重建其他副本的预制世界。区域和障碍 ID 只允许字母、数字、下划线和连字符。

## 主配置 `config.yml`

| 节点 | 默认资源值 | 说明 |
|---|---:|---|
| `options.debug` | `false` | 输出实例池、脚本、怪物、任务等调试日志 |
| `options.prefix` | SoulDungeon 前缀 | 消息前缀，支持 `&` 颜色代码 |
| `server.default-gamemode` | `SURVIVAL` | 无法取得进本前模式时使用的兜底游戏模式；正常退出会恢复原模式 |
| `instance.world-folder` | `souldungeon` | 服务端世界容器下的实例子目录 |
| `instance.auto-clean` | `true` | 结束后是否删除实例世界目录 |
| `hooks.mythic-mobs` | `true` | 是否允许 MythicMobs 刷怪规则 |
| `monster.remove-on-cleanup` | `true` | 实例结束时是否移除仍存活的追踪怪物 |
| `team.max-size` | `5` | 队伍人数上限 |
| `protection.block-break` | `true` | 禁止未被 `BREAK` 交互接管的破坏 |
| `protection.block-place` | `true` | 禁止未被 `PLACE` 交互接管的放置 |
| `protection.block-interact` | `true` | 禁止未被交互接管的门、按钮、容器等右键操作 |
| `performance.chunk-preload.radius` | `0` | 出生点和刷怪点的预载区块半径；`1` 为每个点 `3x3` |
| `performance.obstacle-snapshot.max-blocks-per-instance` | `100000` | 单实例全部障碍区域允许快照的总方块数 |
| `performance.instance-pool.enable` | `true` | 是否启用预创建实例池 |
| `performance.instance-pool.min-idle` | `2` | 每个 `INSTANCE` 副本期望保留的空闲世界数 |
| `performance.instance-pool.max-idle` | `4` | 每个副本最多缓存的空闲世界数 |

主配置中的无效游戏模式会回退为 `SURVIVAL`。`min-idle` 大于 `max-idle` 时，运行时会把 `max-idle` 提高到 `min-idle`。

实例池的补充延迟、构建间隔、重载预热与纯净世界回收属于内部调度参数，依赖世界复制与加载的时序，固定为 `40`/`60` tick、开启、开启，不再提供配置项。

## 副本配置结构

一个副本是 `plugins/SoulDungeon/dungeons/<副本ID>/` 下的一个目录，由四类文件描述：

| 文件 | 内容 |
|---|---|
| `option.yml` | 元数据、地图、出生点/返回点、区域、障碍、奖励组、顶层脚本组、启动条件与生命周期脚本 |
| `stages.yml` | 阶段流程：刷怪、推进条件、阶段脚本 |
| `task.yml` | 定时与循环任务 |
| `interacts/*.yml` | 交互，一个文件一个交互 |

只有 `option.yml` 是必需的，其余文件缺失时对应功能为空。

## 副本基础配置 `option.yml`

最小可运行结构：

```yaml
display-name: "示例副本"
description:
  - "&7副本说明"

map:
  mode: INSTANCE
  world: "world"

spawn: "world,0,80,0,0,0"
# leave-location: "world,0,80,0,0,0"

daily-limit: 0

revive:
  enable: true
  all-death-timeout: 10

areas:
  boss_room: "0,70,0/20,100,20"

obstacles:
  door_1: "0,79,-3/2,82,-3"

rewards:
  default:
    - "$message{text=&a你获得了副本奖励！} @player"

scripts:
  wave_cleared:
    - "$message{text=&a第一波已清理} @player"
```

字段说明：

| 节点 | 说明 |
|---|---|
| `display-name` | 命令和消息中的显示名；省略时使用目录名 |
| `description` | `/sd info` 逐行显示的说明 |
| `map.mode` | `INSTANCE` 或 `STATIC`；无法识别的值会回退为 `INSTANCE` |
| `map.world` | `INSTANCE` 时对应 `maps/<名称>`；`STATIC` 时对应已加载世界 |
| `spawn` | `world,x,y,z,yaw,pitch`；实例模式会把世界名替换成实例世界 |
| `leave-location` | 固定返回点；省略或世界未加载时返回玩家进本前的位置 |
| `daily-limit` | `0` 不限制；实例完成初始化并准备传送时累计一次，失败或主动离开同样消耗次数 |
| `revive.enable` | 死亡后是否自动复活到副本出生点 |
| `revive.all-death-timeout` | 全员死亡后等待多少秒判负；`0` 立即失败 |
| `areas.<ID>` | 两个对角点：`x1,y1,z1/x2,y2,z2`，配合脚本 `~[区域]` 与 `<area:...>` 占位符使用 |
| `obstacles.<ID>` | 同样的区域格式；实例启动时分批快照，供 `$obstacle{group=...;operation=delete\|restore}` 使用 |
| `rewards.<ID>` | 奖励组，内容是普通脚本，由 `$reward{group=...}` 发放 |
| `scripts.<ID>` | 顶层脚本组，由 `$script{name=...}`、`$delay{time=...;script=...}`、`$condition{then=...}` 调用 |

`STATIC` 模式不会复制或删除地图。插件会在结束时恢复障碍快照以及 `$block` 修改的方块，但玩家直接破坏、放置或其他插件造成的修改仍可能保留；需要完整干净重置的副本应使用 `INSTANCE`。

### 启动条件和生命周期脚本

```yaml
start-condition:
  - "$permission{node=dungeon.example;message=&c你还没有解锁该副本} @player"
  - "$team{min=1;max=5;message=&c队伍人数应为 1-5 人} @player"
  - "$item{material=TRIPWIRE_HOOK;amount=1;message=&c缺少副本钥匙} @player"
  - "$level{min=10;message=&c需要 10 级} @player"

init-script:
  - "$data{key=phase;value=ready} @dungeon"
start-script:
  - "$message{text=&a挑战开始} @player"
complete-script:
  - "$reward{group=default} @player"
fail-script:
  - "$message{text=&c挑战失败} @player"
```

- 所有启动条件都通过后才会准备世界；组队时逐个在线成员检查。
- `$item` 只检查数量，不会消耗物品。
- `init-script` 在玩家传送前执行，`start-script` 在传送后执行。
- `complete-script` 和 `fail-script` 在传送离开前执行。

## 阶段流程 `stages.yml`

阶段是副本唯一的流程单元：副本同时只进行一个阶段，声明顺序即推进顺序，第一个阶段在副本开始时自动进入。

```yaml
wave_1:
  spawn:
    - "$mob{type=VANILLA;name=ZOMBIE;point=0,80,0;amount=2;radius=2}"
    - "$mob{type=VANILLA;name=SKELETON;point=2,80,0;amount=1;radius=2}"
  condition:
    - "$kill-any{mobname=ZOMBIE,SKELETON;amount=3} @system"
  end-script:
    - "$script{name=wave_cleared} @dungeon"
  next: boss

boss:
  spawn:
    - "$mob{type=MYTHIC;name=CaveBoss;point=5,80,0;amount=1;level=1}"
  condition:
    - "$kill{mob=CaveBoss;amount=1} @system"
  end-script:
    - "$title{title=&a副本通关！;subtitle=&7奖励已发放;stay=60} @player"
  next: complete
```

| 节点 | 说明 |
|---|---|
| `spawn` | 进入阶段时按列表刷怪，用 `$mob` 语句；省略表示该阶段不刷怪 |
| `condition` | 每秒检查一次，全部成立后推进；省略或为空表示进入后立即推进 |
| `start` | 进入阶段时执行，在刷怪之前 |
| `end-script` | 条件成立后、跳转前执行 |
| `next` | 下一阶段 ID，或 `complete`／`fail`；省略按通关处理 |

`spawn` 只接受专用的 `$mob` 语句：

- `type=VANILLA|MYTHIC`
- `name=<EntityType 或 MythicMob ID>`
- `point=x,y,z`
- `amount` 默认 `1`
- `level` 默认 `1`，仅 MythicMobs 使用
- `radius` 默认 `0`，在水平圆形区域内随机刷怪

`$mob` 不是通用脚本动作，只能写在阶段的 `spawn` 中。

推进最多有 1 秒延迟：阶段条件成立后由下一次轮询（每秒一次）触发跳转，而不是击杀瞬间。

需要等待外部触发时，把第一阶段的 `condition` 写成 `$data` 判断，再由交互或任务脚本写入该变量：

```yaml
door:
  condition:
    - "$data{key=door_opened;value=yes} @system"
  end-script:
    - "$message{text=&a石门开启，准备战斗} @player"
  next: wave_1
```

也可以用 `$stage{next=<阶段ID>}` 直接切换阶段，并用 `clear-mobs=stage` 在切换前清掉当前阶段残留的怪物。

副本同时只能有一个阶段在运行。需要"两个区域同时刷怪"这类并行场景时，请改写为阶段链，或把并行内容放进同一阶段的 `spawn` 列表。

## 任务 `task.yml`

```yaml
auto-start:
  - countdown

tasks:
  countdown:
    mode: TIMING
    script:
      60:
        - "$message{text=&e副本已进行 60 秒} @player"
      300:
        - "$end{type=FAILURE;text=&c挑战超时} @dungeon"

  area_check:
    mode: CYCLE
    period: 5
    script:
      - "$condition{type=area;area=boss_room;player-size=>0;then=open_boss} @system"
```

- `TIMING` 的时间键是副本开始后的秒数。
- `CYCLE` 的 `period` 单位是秒，可用小数，运行时换算成 tick，最少 1 tick。
- `$task{name=countdown;operation=start|stop|restart}` 可控制任务。
- `taskcontain`/`task` 条件可判断任务是否仍在运行。

## 障碍（`option.yml` 的 `obstacles`）

ID 直接对应区域字符串：

```yaml
obstacles:
  door_1: "0,79,-3/2,82,-3"
  boss_gate: "10,70,10/15,80,10"
```

实例启动时，插件每 tick 分批读取这些区域的完整 `BlockState`，全部快照完成后才传送玩家。脚本可清空或恢复：

```text
$obstacle{group=door_1;operation=delete} @dungeon
$obstacle{group=door_1;operation=restore} @dungeon
$block{location=1,80,-2;material=REDSTONE_BLOCK} @dungeon
```

障碍快照会恢复方块类型、方块数据以及容器/告示牌等方块实体状态。大区域仍会增加初始化时间和内存占用，应控制区域大小并使用 `max-blocks-per-instance` 设置上限；超过上限会拒绝启动。

## 奖励（`option.yml` 的 `rewards`）

```yaml
rewards:
  default:
    - "$give-item{material=DIAMOND;amount=1;name=&b副本奖励;lore=&7首行|&7第二行} @self"
    - "$exp{amount=100} @self"
    - "$money{amount=500} @self"
    - "$message{text=&a奖励已发放} @self"
```

在通关脚本中发放：

```text
$reward{group=default} @player
$reward{group=first_clear;first=true} @player
$reward{group=daily;daily=true} @player
```

`first=true` 只在玩家尚未有首通标记时发放，`daily=true` 只在当天第一次进入时发放。奖励组内容仍是普通脚本；运行时会阻止直接/间接递归并限制调用深度为 32，`/sd doctor` 也会报告立即调用环。

## 交互 `interacts/*.yml`

每个文件定义一个交互，文件名就是交互 ID：

```yaml
type: BLOCK_INTERACT
first: true
auto-start: true

parameter:
  location: "1,80,-2"
  action: "RIGHT"
  permission: "none"

script:
  - "$message{text=&e机关已启动} @self"
  - "$obstacle{group=door_1;operation=delete} @dungeon"
```

| 类型 | 常用 `parameter` | 触发规则 |
|---|---|---|
| `KILL` | `mob`/`name` | 副本玩家击杀匹配的追踪怪物 |
| `BREAK` | `material`/`type`、`location`/`region` | 玩家破坏匹配方块 |
| `PLACE` | `material`/`type`、`location`/`region` | 玩家放置匹配方块 |
| `WALK` | `location`/`point` + `radius`，或 `area` | 玩家从范围外进入范围内 |
| `AREA` | `area`、可选 `player-size` | 玩家进入区域，且区域人数满足表达式 |
| `ENTITY_AREA` | `area`、可选 `mob`/`name` | 追踪怪物进入区域 |
| `COMMAND` | `command` | 玩家输入完全相同的命令；开头 `/` 可省略 |
| `BLOCK_INTERACT` | `location`/`region`、`action=RIGHT|LEFT|ANY`、`permission` | 玩家点击方块 |
| `ENTITY_DEATH` | 可选 `mob`/`name` | 匹配的追踪怪物死亡，不要求玩家击杀 |
| `PLAYER_DROP` | `material`/`type`、可选显示名 `name` | 玩家丢弃匹配物品 |
| `PLAYER_DEATH` | 无 | 副本玩家死亡 |
| `CUSTOM` | 自定义 | 由其他插件调用 API 触发 |

`first: true` 表示整个实例只成功触发一次，不是每名玩家一次。`auto-start: false` 时需要脚本执行 `$interact{name=<ID>;operation=start}`。

WALK、AREA 和 ENTITY_AREA 每 10 tick 轮询一次，其余类型由 Bukkit 事件触发。BREAK、PLACE 和 BLOCK_INTERACT 命中活动交互后会绕过对应保护规则。

## 脚本系统

通用语法：

```text
$动作名{参数=值;参数=值} @目标 ~[区域ID]
```

- 参数使用分号分隔，目前没有分号转义语法。
- `@self`：仅交互或击杀等上下文中的触发者。
- `@player`：实例内全部在线玩家。
- `@dungeon`：副本级语义；需要玩家目标的动作同样作用于全部在线玩家。
- `@system`/`@console`：控制台语义。
- 省略目标时，需要玩家目标的动作会作用于实例内全部在线玩家。
- `~[区域ID]` 只筛选玩家目标。
- `init-script` 是生命周期节点，不存在专用的 `@init` 目标。

动作目标和区域 ID 会在加载时严格校验。可用目标只有 `player`、`dungeon`、`self`、`system` 和 `console`；运行时即使遇到漏网的未知目标或区域也会拒绝选择玩家，不会误作用于全队。

### 通用动作

| 动作 | 主要参数 | 说明 |
|---|---|---|
| `$message` | `text`、`type=text|actionbar|bar` | 聊天、ActionBar 或标题栏消息；`bar` 的文本用 `标题|副标题` |
| `$title` | `title`、`subtitle`、`fadein`、`stay`、`fadeout` | 标题时间单位为 tick |
| `$sound` | `name`、`volume`、`pitch`、可选 `point=x,y,z` | 在玩家位置或固定点播放声音 |
| `$command` | `sender=console|player`、`command` | 控制台或每名目标玩家执行命令 |
| `$heal` | `health`、`food`、`clear-effect` | 恢复生命/饥饿并可清除效果 |
| `$effect` | `name`、`duration`、`amplifier`、`ambient`、`particles`、`icon` | `duration` 单位为 tick |
| `$move`/`$teleport` | `x`、`y`、`z`、`yaw`、`pitch` | 传送到当前实例世界坐标 |
| `$end` | `type=COMPLETE|FAILURE|ADMIN_STOP`、`delay`、`text` | 结束副本；`delay` 单位为 tick |
| `$delay` | `time`、`script` | 延迟调用 `option.yml` 顶层脚本组，单位为 tick |
| `$script` | `name` | 立即调用顶层脚本组 |
| `$reward` | `group`、`first`、`daily` | 对目标玩家执行奖励组 |
| `$data` | `key`、`value`、`operation=set|remove` | 写入或删除实例变量 |
| `$task` | `name`、`operation=start|stop|restart` | 控制任务 |
| `$interact` | `name`、`operation=start|stop` | 控制交互 |
| `$obstacle` | `group`、`operation=delete|restore` | 清空或恢复障碍区域 |
| `$block` | `location=x,y,z`、`material` | 设置一个临时方块 |
| `$condition` | `type`、条件参数、`then`、`else` | 根据条件调用脚本组 |
| `$give-item` | `material`、`amount`、`name`、`lore` | 发物品；背包满时掉落脚下，lore 用 `|` 分行 |
| `$exp` | `amount` | 增加经验 |
| `$money` | `amount` | 通过 Vault 存款，只接受非负数 |
| `$stage` | `next`、`clear-mobs=stage|all` | 切换阶段；`clear-mobs` 在切换前清理当前阶段或全部追踪怪物 |

顶层脚本组可以通过 `$script` 和 `$delay` 互相调用。立即调用和奖励组调用具备递归检测与 32 层深度限制；`$delay` 是异步调度，仍应避免配置成无休止的循环任务。

### `$condition` 与阶段条件

| `type` | 参数 | 成立条件 |
|---|---|---|
| `kill` | `mob`、`amount`、可选 `scope=stage\|dungeon` | 击杀数达到数量；`scope` 默认 `stage` 只统计当前阶段，`dungeon` 统计副本累计 |
| `kill-any` | `mobname=A,B`、`amount`、可选 `scope` | 多种怪物合计击杀数达到数量，`scope` 含义同上 |
| `taskcontain`/`task` | `name` | 任务仍在运行 |
| `data-condition`/`data` | `key`、`value`、`operation` | 实例变量比较 |
| `team-condition`/`team` | `min`、`max` | 当前队伍人数在范围内 |
| `area` | `area`、`player-size` | 区域内玩家数量满足表达式 |

数据比较操作支持 `equals`、`notequals`、`contains`、`>`、`<`、`>=`、`<=`；区域人数支持如 `>0`、`>=2`、`=1`。

## 占位符

占位符参数用“空格加星号”分隔，最多进行 3 轮嵌套解析：

| 类型 | 可用形式 |
|---|---|
| 玩家 | `<player:name>`、`uuid`、`level`、`health`、`food`、`world`、`x`、`y`、`z`、`gamemode` |
| 触发者 | `<self:player-name>`、`player-uuid`、`health`、`world` |
| 副本 | `<dungeon:id>`、`name`、`time`、`players`、`world` |
| 实例 | `<instance:id>`、`world`、`time` |
| 变量 | `<data:key>` |
| 随机数 | `<random:int *1 *100>`、`<random:double *0 *1>` |
| 时间 | `<time:anything>`，返回副本运行秒数 |
| 区域 | `<area:boss_room:players>`、`<area:boss_room:mobs>` |
| 怪物 | `<mob:kill-amount *ZOMBIE>`、`<mob:kills>`、`<mob:alive *ZOMBIE>`、`<mob:alive>` |
| 队伍 | `<team:size>`、`<team:leader>`、`<team:members>` |
| 条件 | `<if:<data:phase>==ready *是 *否>` |
| 物品 | `<item:DIAMOND>` 返回数量；`<item:DIAMOND *3 *true>` 返回是否至少有 3 个 |
| 旧格式 | `<player>`、`<dungeon>`、`<instance>`、`<time>` |

玩家相关占位符需要玩家目标或触发者。未注册、参数错误或缺少上下文的占位符会保留原文。

## 数据记录

数据保存在 `plugins/SoulDungeon/data/players.yml`，包含：

- 每名玩家的名字、各副本通关次数、首通标记、最快时间和按日期记录的次数。
- 每个副本的总通关数、服务器首通队伍/时间/日期、最快队伍/时间。

数据修改后延迟约 60 tick 异步落盘，插件正常关闭时同步保存。不要在服务器运行期间直接编辑该文件。

## 开发者 API

事件包：`com.whitesoul.souldungeon.dungeon.event`。

| 事件 | 说明 |
|---|---|
| `DungeonStartEvent` | 实例登记后、玩家进入前触发，可取消 |
| `DungeonPlayerJoinEvent` | 每名玩家进入前触发，可取消 |
| `DungeonPlayerLeaveEvent` | 玩家主动离开或退出服务器 |
| `DungeonEndEvent` | 所有结束原因都会触发 |
| `DungeonCompleteEvent` | 通关时在 `DungeonEndEvent` 之后触发 |
| `DungeonFailEvent` | 失败时在 `DungeonEndEvent` 之后触发 |
| `DungeonInteractTriggerEvent` | 交互脚本前触发，可取消 |
| `DungeonStageChangeEvent` | 阶段改变时触发 |
| `DungeonRewardEvent` | 单名玩家发奖前触发，可取消并修改奖励组 ID |

自定义占位符：

```kotlin
DungeonPlaceholderService.register("my_head", object : DungeonPlaceholder {
    override fun onRequest(
        instance: DungeonInstance,
        params: List<String>,
        trigger: Player?,
    ): String? {
        return "value"
    }
})
```

触发 `CUSTOM` 交互：

```kotlin
DungeonInteractService.triggerCustom(instance, "my_interact", player)
```

## 排错建议

1. 使用 `/sd reload` 并检查失败数量与控制台错误。
2. 使用 `/sd doctor <副本>` 检查模板、阶段和常见引用。
3. 开启 `options.debug: true` 查看实例池、脚本、怪物、任务和交互日志。
4. 玩家卡在“正在准备”时，检查 `maps/<map.world>` 是否存在，并查看世界加载异常。
5. MythicMobs 怪物不生成时，确认 hook 开启、插件已启用且怪物 ID 存在。
6. `$money` 失败时，确认 Vault 和经济插件都已启用。

`/sd doctor` 会扫描生命周期、阶段刷怪、任务、交互、奖励和阶段脚本，检查常用必填参数、跨文件引用、启动条件、阶段后继关系与立即递归环。它仍不是每个动作所有取值的完整 schema 校验器，重载成功和 doctor 通过也不能替代测试服完整走一遍副本流程。
