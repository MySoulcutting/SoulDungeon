# SoulDungeon 插件策划文档

> 文档类型：Minecraft 副本 / 地牢插件策划案  
> 插件暂定名：SoulDungeon  
> 参考对象：DungeonPlus 文档结构与核心设计  
> 编写日期：2026-05-04

---

## 1. 插件定位

**SoulDungeon** 是一款面向 Minecraft 服务器的副本 / 地牢系统插件，用于让服主通过配置文件与游戏内编辑器快速创建多人副本、怪物波次、机关交互、区域判定、任务流程、通关奖励与剧情演出。

参考 DungeonPlus 的设计，本插件核心围绕以下能力展开：

- 地牢副本
- 队伍挑战
- 怪物组
- 障碍物组
- 区域系统
- 交互脚本
- 定时 / 循环任务
- 在线编辑器
- 占位符与变量系统
- 奖励与通关记录

SoulDungeon 的核心目标是：

> **降低配置难度，提高流程可视化能力，增强脚本系统可读性，并适配更现代版本的服务端。**

---

## 2. 目标用户

| 用户类型 | 核心需求 |
|---|---|
| RPG 服务器服主 | 创建副本、剧情关卡、世界 Boss、团队挑战 |
| 生存服服主 | 创建每日副本、材料副本、限时挑战 |
| 商业服开发者 | 需要 API、事件、扩展脚本、跨服副本 |
| 普通管理员 | 希望通过 GUI 在线编辑副本，而不是手写大量 YAML |

---

## 3. 核心玩法目标

玩家可以通过命令或 GUI 进入副本：

```text
/sd start <副本名>
```

进入副本后，插件会根据配置执行完整流程：

1. 检查队伍人数、等级、权限、入场券等条件。
2. 复制或载入副本地图。
3. 传送玩家到副本出生点。
4. 执行副本初始化脚本。
5. 启动怪物波次、区域检测、机关交互、计时任务。
6. 玩家完成击杀、解谜、护送、占点、存活等目标。
7. 达成通关条件后发放奖励。
8. 清理副本实例、怪物、掉落物、临时方块。
9. 将玩家传送回大厅或原位置。

---

## 4. 插件核心模块

### 4.1 副本实例系统

每一次挑战都会创建一个独立的 `DungeonInstance`。

#### 设计目标

- 同一个副本可以被多个队伍同时挑战。
- 每个队伍拥有独立怪物、变量、计时器、进度。
- 副本结束后自动清理。
- 支持失败、通关、队长退出、全员死亡、超时等结束类型。

#### 实例状态

| 状态 | 说明 |
|---|---|
| WAITING | 等待创建 / 准备中 |
| LOADING | 地图加载中 |
| RUNNING | 副本进行中 |
| COMPLETED | 已通关 |
| FAILED | 挑战失败 |
| CLEANING | 清理中 |
| CLOSED | 已关闭 |

---

### 4.2 队伍系统

SoulDungeon 内置轻量队伍系统，也可以预留 API 对接第三方组队插件。

#### 基础命令

| 命令 | 说明 |
|---|---|
| `/sd team create` | 创建队伍 |
| `/sd team disband` | 解散队伍 |
| `/sd team quit` | 离开队伍 |
| `/sd team invite <玩家>` | 邀请玩家 |
| `/sd team kick <玩家>` | 踢出队员 |
| `/sd team transfer <玩家>` | 转让队长 |
| `/sd team accept <玩家>` | 接受邀请 |
| `/sd team deny <玩家>` | 拒绝邀请 |

#### 副本人数限制

```yml
team:
  enable: true
  min-size: 1
  max-size: 5
  leader-only-start: true
```

---

### 4.3 副本地图系统

#### 地图来源

| 模式 | 说明 |
|---|---|
| 静态地图模式 | 所有队伍共用同一张地图，适合简单副本 |
| 实例地图模式 | 每次挑战复制一份地图，适合可破坏、可恢复副本 |

#### 推荐文件结构

```text
plugins/SoulDungeon/
 ├─ config.yml
 ├─ lang/
 ├─ maps/
 │   └─ goblin_cave/
 ├─ dungeons/
 │   └─ goblin_cave/
 │      ├─ option.yml
 │      ├─ monster.yml
 │      ├─ obstacle.yml
 │      ├─ reward.yml
 │      ├─ scripts.yml
 │      ├─ tasks/
 │      └─ interacts/
 └─ data/
```

---

## 5. 副本基础配置设计

每个副本拥有独立的 `option.yml`。

```yml
name: "哥布林洞穴"
description:
  - "&7适合 1~3 人挑战的初级副本"
  - "&7推荐等级：10"

map:
  mode: INSTANCE
  source: "goblin_cave"
  world-prefix: "sd_goblin_"

spawn:
  location: "world,100,65,100"
  yaw: 0
  pitch: 0

leave-location:
  type: LOBBY
  location: "world,0,80,0"

team:
  min-size: 1
  max-size: 3

start-condition:
  - "$team{min=1;max=3;message=队伍人数需要 1~3 人} @system"
  - "$permission{node=souldungeon.goblin;message=你没有挑战权限} @player"

start-script:
  - "$message{type=title;text=&a哥布林洞穴,&7挑战开始} @player"
  - "$teleport{point=spawn} @player"
  - "$monstergroup{group=wave_1;operation=start} @dungeon"

complete-script:
  - "$reward{group=default} @player"
  - "$end{type=COMPLETE;delay=5} @dungeon"

fail-script:
  - "$message{type=title;text=&c挑战失败,&7请重新尝试} @player"
```

---

## 6. 怪物组系统

SoulDungeon 的怪物组用于控制刷怪波次、Boss、阶段推进和击杀条件。

### 设计目标

- 支持 MythicMobs。
- 支持原版实体。
- 支持一波一波刷新。
- 支持击杀条件推进下一阶段。
- 支持怪物死亡触发脚本。
- 支持区域内刷怪。
- 支持随机刷怪点。

### 示例配置

```yml
groups:
  wave_1:
    auto-start: false
    spawn:
      - "$mob{type=MYTHIC;name=Goblin;point=spawn_1;amount=5;radius=3} @dungeon"
      - "$mob{type=MYTHIC;name=GoblinArcher;point=spawn_2;amount=2;radius=2} @dungeon"

    condition:
      - "$kill{mob=Goblin;amount=5} @system"
      - "$kill{mob=GoblinArcher;amount=2} @system"

    start-script:
      - "$message{type=text;text=&e第一波怪物出现了！} @player"

    end-script:
      - "$message{type=text;text=&a第一波已清理，第二波即将到来。} @player"
      - "$delay{time=5;script=start_wave_2} @dungeon"

  boss:
    auto-start: false
    spawn:
      - "$mob{type=MYTHIC;name=CaveBoss;point=boss_spawn;amount=1} @dungeon"
    condition:
      - "$kill{mob=CaveBoss;amount=1} @system"
    end-script:
      - "$script{name=complete_dungeon} @dungeon"
```

---

## 7. 障碍物组系统

障碍物组用于副本内机关门、封印墙、可恢复方块区域等机制。

### 功能

| 功能 | 说明 |
|---|---|
| 清除障碍 | 打开门、移除墙体 |
| 恢复障碍 | 重新生成墙、封路 |
| 保存区域方块 | 在线选择区域后保存原始方块 |
| 临时方块 | 副本结束自动清理 |
| 与脚本联动 | 击杀怪物、踩点、交互后打开障碍 |

### 示例配置

```yml
obstacles:
  door_1:
    region: "100,60,100/105,65,100"
    trigger-script:
      - "$message{type=text;text=&7石门缓缓开启...} @player"

  boss_gate:
    region: "130,60,100/135,68,100"
```

### 脚本示例

```text
$obstacle{group=door_1;operation=delete} @dungeon
$obstacle{group=door_1;operation=restore} @dungeon
```

---

## 8. 区域系统

每个副本可以定义多个独立区域。

### 区域用途

- 判断玩家进入某区域。
- 判断区域内玩家数量。
- 判断区域内怪物数量。
- 限制脚本只影响某区域玩家。
- 制作占点、机关、Boss 房、结算区。

### 示例配置

```yml
areas:
  start_room:
    pos1: "100,60,100"
    pos2: "120,80,120"

  boss_room:
    pos1: "150,60,150"
    pos2: "180,90,180"

  reward_room:
    pos1: "200,60,200"
    pos2: "215,75,215"
```

### 区域脚本限制

```text
$message{type=text;text=你进入了 Boss 房！} @player ~[boss_room]
```

---

## 9. 交互系统

交互系统用于监听副本内各种玩家行为、实体行为、区域行为，并触发脚本。

### 交互类型

| 类型 | 触发条件 | 用途 |
|---|---|---|
| KILL | 玩家击杀指定怪物 | 击杀任务、波次推进 |
| ENTITY_DEATH | 指定实体死亡 | Boss 阶段、特殊 NPC 死亡 |
| WALK | 玩家经过坐标或区域 | 陷阱、剧情触发 |
| AREA | 玩家进入指定区域 | Boss 房、占点、结算区 |
| ENTITY_AREA | 怪物进入指定区域 | 护送、防守、引怪 |
| BLOCK_INTERACT | 玩家点击指定方块 | 机关、开门、解谜 |
| BLOCK_BREAK | 玩家破坏指定方块 | 采集、破坏核心 |
| BLOCK_PLACE | 玩家放置指定方块 | 修复机关、搭建目标 |
| COMMAND | 玩家输入指定命令 | 指令触发剧情 |
| PLAYER_DEATH | 玩家死亡 | 复活、失败判定 |
| PLAYER_DROP | 玩家丢弃物品 | 祭坛、献祭、钥匙提交 |
| TIMER | 副本时间到达某节点 | 倒计时、超时失败 |
| CUSTOM | API 注册的自定义交互 | 扩展玩法 |

### 示例：点击机关开门

```yml
type: BLOCK_INTERACT
first: true
auto-start: true

parameter:
  location: "120,65,130"
  action: RIGHT
  hand: "none"
  permission: "none"

script:
  - "$message{type=text;text=&e机关被启动了！} @player"
  - "$obstacle{group=door_1;operation=delete} @dungeon"
  - "$monstergroup{group=wave_2;operation=start} @dungeon"
```

### 示例：玩家进入 Boss 房

```yml
type: AREA
first: true
auto-start: true

parameter:
  area: "boss_room"
  player-size: "1"

script:
  - "$message{type=title;text=&cBoss苏醒了,&7准备战斗} @player"
  - "$monstergroup{group=boss;operation=start} @dungeon"
```

---

## 10. 任务系统

任务系统支持定时任务与循环任务，用于副本倒计时、定期检测、区域统计、阶段推进等。

### 任务模式

| 模式 | 说明 |
|---|---|
| TIMING | 到指定时间点执行 |
| CYCLE | 按固定间隔循环执行 |
| COUNTDOWN | 倒计时任务 |
| ASYNC | 异步任务，适合数据库、排行榜等 |

### 示例配置

```yml
auto-start:
  - "countdown false timing"
  - "area_check false cycle"

tasks:
  countdown:
    mode: TIMING
    async: false
    script:
      60:
        - "$message{type=text;text=&e副本剩余 60 秒} @player"
      300:
        - "$end{type=FAILURE;text=挑战超时;reward=false} @dungeon"

  area_check:
    mode: CYCLE
    period: 5
    async: false
    script:
      - "$condition{type=area;area=boss_room;player-size=>0;then=boss_enter} @system"
```

---

## 11. 脚本系统设计

SoulDungeon 使用类 ActionScript 的脚本 DSL。

### 脚本格式

```text
$脚本名{参数=值;参数=值} @执行类型 ~[区域]
```

### 执行类型

| 类型 | 说明 |
|---|---|
| `@init` | 副本开始前执行 |
| `@dungeon` | 由副本实例执行，无具体玩家 |
| `@player` | 对副本内所有玩家执行 |
| `@self` | 对触发者执行 |
| `@system` | 系统条件判断或内部逻辑执行 |

### 内置脚本

| 脚本 | 说明 |
|---|---|
| `$message` | 发送文本、标题、ActionBar |
| `$command` | 执行控制台 / 玩家命令 |
| `$teleport` | 传送玩家 |
| `$mob` | 生成怪物 |
| `$monstergroup` | 启动 / 停止怪物组 |
| `$obstacle` | 清除 / 恢复障碍组 |
| `$task` | 启动 / 停止 / 重启任务 |
| `$interact` | 启动 / 停止交互 |
| `$data` | 修改副本变量 |
| `$condition` | 条件判断 |
| `$reward` | 发放奖励 |
| `$end` | 结束副本 |
| `$delay` | 延迟执行脚本 |
| `$script` | 调用脚本组 |
| `$kether` | 调用 Kether 脚本 |

---

## 12. 变量与占位符系统

### 变量类型

| 类型 | 示例 |
|---|---|
| 副本变量 | `<dungeon:name>`、`<dungeon:time>` |
| 玩家变量 | `<player:name>`、`<player:level>` |
| 队伍变量 | `<team:size>`、`<team:leader>` |
| 区域变量 | `<area:boss_room:players>` |
| 数据变量 | `<data:kill_count>` |
| 怪物变量 | `<mob:alive>` |
| 物品变量 | `<item:副本钥匙 *1 *true>` |

### 用途

- 判断入场券。
- 判断队伍人数。
- 判断副本进度。
- 判断区域人数。
- 控制 Boss 阶段。
- 与 PlaceholderAPI 联动。

---

## 13. 奖励系统

### 奖励类型

| 类型 | 说明 |
|---|---|
| COMMAND | 执行命令奖励 |
| ITEM | 发放物品 |
| MONEY | 经济奖励，依赖 Vault |
| EXP | 经验奖励 |
| POINT | 积分奖励 |
| RANDOM | 随机奖励池 |
| FIRST_CLEAR | 首通奖励 |
| DAILY | 每日奖励 |
| WEEKLY | 每周奖励 |

### 示例配置

```yml
rewards:
  default:
    first-clear:
      - "$command{text=eco give <player:name> 1000;console=true} @self"
      - "$message{type=text;text=&a你获得了首通奖励！} @self"

    normal:
      - "$command{text=eco give <player:name> 300;console=true} @self"
      - "$item{name=副本宝箱钥匙;amount=1} @self"
```

---

## 14. 在线编辑器

SoulDungeon 提供游戏内在线编辑器，降低 YAML 配置门槛。

### 编辑器命令

| 命令 | 说明 |
|---|---|
| `/sd editor create <副本>` | 创建副本 |
| `/sd editor edit <副本>` | 进入编辑模式 |
| `/sd editor menu <副本>` | 打开编辑菜单 |
| `/sd editor save <副本>` | 保存副本 |
| `/sd editor test <副本>` | 测试运行副本 |
| `/sd editor exit` | 退出编辑模式 |

### 可编辑内容

- 副本出生点
- 返回点
- 怪物刷新点
- 怪物组
- 障碍物区域
- 地牢区域
- 交互脚本
- 任务脚本
- 通关条件
- 奖励组
- 副本图标
- 副本描述
- 队伍人数限制

---

## 15. 命令与权限设计

### 玩家命令

| 命令 | 权限 | 说明 |
|---|---|---|
| `/sd` | `souldungeon.user` | 打开主菜单 |
| `/sd start <副本>` | `souldungeon.start` | 开始副本 |
| `/sd leave` | `souldungeon.leave` | 离开副本 |
| `/sd team create` | `souldungeon.team` | 创建队伍 |
| `/sd team invite <玩家>` | `souldungeon.team` | 邀请玩家 |

### 管理命令

| 命令 | 权限 | 说明 |
|---|---|---|
| `/sd reload` | `souldungeon.admin` | 重载配置 |
| `/sd import <地图>` | `souldungeon.admin` | 导入地图 |
| `/sd editor edit <副本>` | `souldungeon.editor` | 编辑副本 |
| `/sd debug <副本>` | `souldungeon.admin` | 调试副本 |
| `/sd stop <副本实例>` | `souldungeon.admin` | 强制结束副本 |

---

## 16. 全局配置设计

```yml
options:
  debug: false
  lang: "zh_CN.yml"

server:
  lobby-world: "world"
  default-gamemode: "SURVIVAL"

dungeon:
  allow-commands:
    - "sd"
    - "$msg"

  chat:
    enable: true
    team-prefix: "&f[&6副本队伍&f] &7<player:name>&f: "
    global-prefix-symbol: "*"

  revive:
    all-death-timeout: 10
    allow-revive: true

  instance:
    auto-clean: true
    clean-delay: 30

hooks:
  placeholder-api: true
  mythic-mobs: true
  vault: false
  kether: true
```

---

## 17. 差异化亮点

相比单纯复刻 DungeonPlus，SoulDungeon 可以重点做这些改进。

### 17.1 更清晰的配置结构

- 默认模板副本。
- 配置注释自动生成。
- `/sd doctor <副本>` 检查配置错误。
- 错误定位到具体文件、节点、行号。

### 17.2 更强的在线编辑器

- GUI 选择怪物组。
- GUI 创建交互脚本。
- 粒子显示区域边界。
- 一键保存方块区域为障碍组。
- 一键生成怪物刷新点。
- 一键测试当前阶段。

### 17.3 副本流程可视化

新增“阶段系统”：

```yml
stages:
  stage_1:
    start:
      - "$monstergroup{group=wave_1;operation=start} @dungeon"
    complete:
      - "$kill{mob=Goblin;amount=5} @system"
    next: stage_2

  stage_2:
    start:
      - "$obstacle{group=door_1;operation=delete} @dungeon"
      - "$monstergroup{group=boss;operation=start} @dungeon"
    complete:
      - "$kill{mob=CaveBoss;amount=1} @system"
    next: complete
```

这样比单纯靠脚本链更直观。

### 17.4 更完整的数据统计

- 玩家通关次数。
- 最快通关时间。
- 每日挑战次数。
- 副本失败次数。
- 队伍伤害排行。
- Boss 击杀排行。
- 首通记录。
- 最近通关记录。

---

## 18. 数据存储设计

### 玩家数据

```yml
players:
  uuid:
    clear-count:
      goblin_cave: 5
    first-clear:
      goblin_cave: true
    daily-count:
      goblin_cave: 1
    best-time:
      goblin_cave: 312
```

### 副本记录

```yml
records:
  goblin_cave:
    first-clear:
      team:
        - player1
        - player2
      time: 420
      date: "2026-05-04"
    best-time:
      team:
        - player3
      time: 260
```

后期可支持：

- SQLite
- MySQL
- Redis 缓存
- 跨服数据同步

---

## 19. API 与扩展设计

### 开发者事件

| 事件 | 说明 |
|---|---|
| DungeonStartEvent | 副本开始 |
| DungeonEndEvent | 副本结束 |
| DungeonCompleteEvent | 副本通关 |
| DungeonFailEvent | 副本失败 |
| DungeonPlayerJoinEvent | 玩家进入副本 |
| DungeonPlayerLeaveEvent | 玩家离开副本 |
| DungeonStageChangeEvent | 阶段变化 |
| DungeonInteractTriggerEvent | 交互触发 |
| DungeonRewardEvent | 发放奖励 |

### 可扩展内容

- 自定义脚本动作。
- 自定义交互类型。
- 自定义条件判断。
- 自定义奖励类型。
- 自定义副本结算面板。
- 自定义队伍匹配规则。

---

## 20. MVP 开发范围

第一版建议不要做太大，先完成核心闭环。

| 模块 | 是否进入 MVP |
|---|---|
| 副本基础配置 | 是 |
| 单实例副本运行 | 是 |
| 队伍系统 | 是 |
| 怪物组 | 是 |
| MythicMobs 支持 | 是 |
| 障碍物组 | 是 |
| 区域系统 | 是 |
| 基础脚本系统 | 是 |
| 交互系统 | 是 |
| 在线编辑器基础版 | 是 |
| 奖励系统 | 是 |
| 排行榜 | 否 |
| 跨服副本 | 否 |
| 高级 GUI 编辑器 | 后续版本 |
| 数据库同步 | 后续版本 |

---

## 21. 版本路线图

### v0.1.0：核心副本运行

- 副本加载
- 玩家进入 / 离开
- 副本实例
- 基础配置
- 基础命令
- 地图导入
- 简单奖励

### v0.2.0：怪物与条件

- 怪物组
- MythicMobs 对接
- 击杀条件
- 怪物波次
- Boss 通关逻辑

### v0.3.0：交互与区域

- 区域系统
- 方块交互
- 玩家进入区域
- 玩家死亡触发
- 命令触发
- 机关门 / 障碍组

### v0.4.0：编辑器

- 在线编辑模式
- GUI 编辑副本基础信息
- 选择区域
- 设置出生点
- 设置怪物刷新点
- 设置障碍物区域

### v0.5.0：数据与奖励

- 通关记录
- 每日挑战限制
- 首通奖励
- 随机奖励池
- 排行榜基础版

### v1.0.0：稳定发布版

- 完整文档
- 示例副本
- API
- 配置检查器
- 性能优化
- 错误提示完善

---

## 22. 参考文档

本文档主要参考 DungeonPlus 文档中的以下页面结构与机制：

- DungeonPlus 首页：https://ersha.gitbook.io/dungeonplus
- 插件命令：https://ersha.gitbook.io/dungeonplus/cha-jian-ming-ling
- 插件配置：https://ersha.gitbook.io/dungeonplus/cha-jian-pei-zhi
- 地牢介绍：https://ersha.gitbook.io/dungeonplus/di-lao/di-lao-jie-shao
- 地牢占位符：https://ersha.gitbook.io/dungeonplus/di-lao/di-lao-zhan-wei-fu
- 地牢任务：https://ersha.gitbook.io/dungeonplus/di-lao/di-lao-ren-wu-dungeontask
- 地牢怪物：https://ersha.gitbook.io/dungeonplus/di-lao/di-lao-ren-wu-dungeontask-1
- 地牢区域：https://ersha.gitbook.io/dungeonplus/di-lao/di-lao-qu-yu
- 地牢脚本：https://ersha.gitbook.io/dungeonplus/di-lao/untitled
- 地牢交互：https://ersha.gitbook.io/dungeonplus/di-lao/di-lao-jiao-hu-jiao-ben-dungeoninteract
- 地牢编辑：https://ersha.gitbook.io/dungeonplus/di-lao/di-lao-bian-ji-dungeoneditor

---

## 23. 一句话总结

**SoulDungeon 是一个以“副本实例 + 脚本流程 + 在线编辑 + 怪物波次 + 机关交互”为核心的现代化地牢插件。**

它可以参考 DungeonPlus 的成熟结构，但在可视化编辑、配置易读性、错误检查、阶段化流程和现代版本兼容上做出差异化。
