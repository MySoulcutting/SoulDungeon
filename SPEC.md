# SoulDungeon 功能规格与对标对齐说明（SPEC）

> 对标文档：DungeonPlus（https://ersha.gitbook.io/dungeonplus ，最新发布版 1.4.2）
> 本文档基于 DungeonPlus 官方文档全站功能清单与 SoulDungeon v0.2.0 源码现状逐项对齐编写。
> 更新日期：2026-08-16

---

## 1. 对标总览（功能对齐矩阵）

状态说明：✅ 已实现并超过 / ✅ 已实现 / ◐ 部分实现 / ❌ 未实现

| # | 功能模块 | DungeonPlus 对应 | SoulDungeon 现状 | 目标版本 |
|---|---|---|---|---|
| 1 | 副本实例与地图复制 | 地牢介绍（基础） | ✅ 实例世界复制 + 地图导入 | — |
| 2 | 实例池预热 | 无 | ✅（差异化优势） | — |
| 3 | 阶段内刷怪 | 地牢怪物（仅 MythicMobs 4.X/5.X） | ✅ 阶段的 spawn 支持 VANILLA + MYTHIC（超出） | — |
| 4 | 击杀条件 | Kill / Kill-Any 脚本 | ✅ kill / kill-any | — |
| 5 | ActionScript 脚本系统 | 地牢脚本 | ◐ 已实现 11 个动作，目标 30+ | v0.2.x ~ v0.4.0 |
| 6 | 脚本类型 | @init/@dungeon/@player/@self/@system | ◐ 解析器已支持 @target，执行语义待补全 | v0.2.x |
| 7 | 脚本组 | Script 脚本 / 脚本组 | ◐ 顶层 `scripts` + `$delay` 调用，缺通用 `$script` | v0.2.x |
| 8 | 区域系统 | 地牢区域 | ❌ | v0.3.0 |
| 9 | 区域限制（脚本作用于区域内玩家） | `~[区域]` 后缀 | ❌ | v0.3.0 |
| 10 | 地牢任务（定时/循环） | DungeonTask（TIMING/CYCLE） | ❌ | v0.3.0 |
| 11 | 地牢交互（11 种原生类型） | DungeonInteract | ❌ | v0.3.0 |
| 12 | 障碍物组 | Obstacle / Block 脚本 | ❌ | v0.3.0 |
| 13 | 复活与全员死亡判定 | Revive-Setting / Player_Death | ❌ | v0.3.0 |
| 14 | 队伍系统 | 组队命令 / Team-Condition | ❌ | v0.4.0 |
| 15 | 地牢占位符系统 | 每行脚本可用 + 注册 API | ◐ 仅 5 个硬编码占位符 | v0.4.0 |
| 16 | 副本变量（Data） | Data 脚本 / `<data:...>` | ❌ | v0.4.0 |
| 17 | 启动参数 | 地牢启动参数 | ❌ | v0.2.x |
| 18 | NPC 支持 | Npc 脚本 | ❌ | v0.4.0（可选） |
| 19 | 在线编辑器 | DungeonEditor + 快捷选择工具 | ❌ | v0.5.0 |
| 20 | 开发者事件 API | DungeonEvent 等三族事件 | ❌ | v0.3.0 起分批 |
| 21 | 奖励系统 | 无系统化奖励（靠 Command） | ❌（策划已有 8 类奖励设计） | v0.2.x 简版 / v0.6.0 完整 |
| 22 | 副本挑战限制（每日次数） | 教程小知识 | ❌ | v0.6.0 |
| 23 | 通关记录 / 排行榜 | 无 | ❌ | v0.6.0 |
| 24 | Kether 脚本联动 | Kether 脚本 | ❌ | v1.0.0 |
| 25 | PlaceholderAPI / Vault | Placeholder 占位符 | ❌ | v0.6.0 |
| 26 | BC 跨服副本 | 赞助扩展 | ❌ | v1.x+ |
| 27 | 全息交互 | 赞助扩展（Hologram 脚本） | ❌ | v1.x+ |
| 28 | UI 组队界面 | 赞助扩展 | ❌ | v1.x+ |
| 29 | 阶段系统（stages） | 无 | ✅ 副本唯一流程单元，含刷怪与推进条件（策划文档 17.3 差异化项） | — |
| 30 | 配置检查器 | 无 | ◐ 加载报告 DungeonLoadReport | v1.0.0（/sd doctor） |

---

## 2. 目标功能规格

### 2.1 脚本系统（对齐 ActionScript）

格式（解析器 `DungeonActionParser` 已实现）：

```text
$脚本名{参数=值;参数=值} @执行类型 ~[区域]
```

#### 脚本类型（执行语义）

| 类型 | 说明 | 现状 |
|---|---|---|
| `@init` | 副本实例创建后、玩家传送前执行，无玩家上下文 | 待实现 |
| `@dungeon` | 由副本实例执行，无具体玩家（任务/系统脚本默认） | 已实现 |
| `@player` | 对副本内所有玩家执行 | 已实现 |
| `@self` | 对触发者执行（交互/条件类脚本） | 待实现（随交互系统） |
| `@system` | 系统条件判断，不产生副作用输出 | 待实现（随条件类动作） |

#### 脚本动作全集

分类对齐 DungeonPlus 脚本列表，✅ 为已实现，➕ 为 SoulDungeon 扩展（DungeonPlus 没有）。

**初始类**

| 动作 | 说明 | 状态 |
|---|---|---|
| `setspawn` | @init 中动态设置副本出生点 | 待实现 |
| `setmap` | @init 中动态指定地图模板 | 待实现 |
| `revive-setting` | 设置本副本复活规则（允许复活/复活超时） | 待实现（v0.3.0） |
| `setting` | 运行时修改副本设置 | 待实现 |

**任务类**

| 动作 | 说明 | 状态 |
|---|---|---|
| `task` | 启动/停止/重启任务：`$task{name=xxx;operation=start\|stop\|restart}` | 待实现（v0.3.0） |
| `taskcontain` | 判断任务是否正在运行（条件类用法） | 待实现（v0.3.0） |

**障碍组类**

| 动作 | 说明 | 状态 |
|---|---|---|
| `obstacle` | 清除/恢复障碍组区域方块 | 待实现（v0.3.0） |
| `block` | 设置临时方块（副本结束自动还原） | 待实现（v0.3.0） |

**刷怪类**

| 动作 | 说明 | 状态 |
|---|---|---|
| `mob` | 生成 VANILLA/MYTHIC 怪物（仅阶段 `spawn` 使用） | ✅ |
| `stage` | 切换阶段，可顺带清理当前阶段或全部追踪怪物 | ✅ |

**条件判断类**（condition 专用，@system）

| 动作 | 说明 | 状态 |
|---|---|---|
| `kill` | 击杀指定怪物达到数量 | ✅ |
| `kill-any` | 多怪物合计击杀达到数量 | ✅ |
| `team-condition` | 队伍人数/队长条件 | 待实现（v0.4.0） |
| `data-condition` | 副本变量条件比较 | 待实现（v0.4.0） |
| `js-condition` | JavaScript 表达式条件 | 待实现（远期，可选） |

**通用类**

| 动作 | 说明 | 状态 |
|---|---|---|
| `message` | 发送文本（type=text/action/bar） | ✅（补 action/bar 模式） |
| `command` | 控制台/玩家执行命令，支持占位符 | ✅ |
| `teleport` | 传送玩家到点位 | ✅（现名 `move`，增加 `teleport` 别名） |
| `script` | 调用顶层脚本组：`$script{name=xxx}` | 待实现（v0.2.x） |
| `end` | 结束副本（COMPLETE/FAILURE，可延迟） | ✅ |
| `data` | 读写副本变量 | 待实现（v0.4.0） |
| `interact` | 启停交互：`$interact{type=...;name=...;operation=start\|stop}` | 待实现（v0.3.0） |
| `sound` | 播放声音 | ✅ ➕ |
| `kether` | 调用 Kether 脚本 | 待实现（v1.0.0） |
| `npc` | 生成/移除 Citizens NPC | 待实现（v0.4.0，可选） |
| `reward` | 发放奖励组 | ➕ 待实现（v0.2.x 简版） |
| `title` | 标题 | ✅ ➕ |
| `heal` | 恢复生命/饥饿/清效果 | ✅ ➕ |
| `effect` | 药水效果 | ✅ ➕ |
| `delay` | 延迟执行脚本组 | ✅ ➕（DungeonPlus 需靠任务实现） |

> DungeonPlus 依赖 TIMING 任务实现延迟，SoulDungeon 的 `$delay` 直接内置，保留为易用性优势。

#### 区域限制

脚本尾部 `~[区域ID]` 后缀：将 `@player`/`@self` 类动作的作用对象限定在该区域内的玩家。随 v0.3.0 区域系统实现。

### 2.2 地牢占位符系统（对标 DungeonPlus 1.0.8+）

DungeonPlus 核心特色：占位符可在**每一行脚本**中解析（不限于消息文本），且开放注册 API。

- 格式：`<头:参数1 *参数2 *...>`，参数以 ` *`（空格+星号）分隔。
- 语义类型：`SELF`（数据来源触发者）/ `ALL`（全副本通用）。
- 现状：SoulDungeon 仅有 `<player>`、`<player:name>`、`<player:uuid>`、`<dungeon>`、`<dungeon:name>`、`<instance>`、`<time>`，且只在 `$command` 中替换。

内置占位符头规划：

| 头 | 语义 | 示例 | 目标版本 |
|---|---|---|---|
| `player` | 玩家信息 | `<player:name>`、`<player:uuid>`、`<player:level>` | ✅ 部分 / v0.4.0 扩展 |
| `dungeon` | 副本信息 | `<dungeon:id>`、`<dungeon:name>`、`<dungeon:time>` | ✅ 部分 / v0.4.0 扩展 |
| `instance` | 实例信息 | `<instance:id>`、`<instance:world>` | ✅ / v0.4.0 扩展 |
| `self` (SELF) | 触发者信息 | `<self:player-name>`、`<self:health>` | v0.3.0（随交互） |
| `random` (ALL) | 随机值 | `<random:int *1 *100>` | v0.4.0 |
| `data` (ALL) | 副本变量 | `<data:kill_count>` | v0.4.0 |
| `if` (ALL) | 条件占位 | `<if:<data:x>==1 *是 *否>` | v0.4.0 |
| `item` (!INIT) | 背包物品检测 | `<item:副本钥匙 *1 *true>` | v0.4.0 |
| `mob` (!INIT) | 怪物统计 | `<mob:kill-amount *ZOMBIE>`、`<mob:alive>` | v0.4.0 |
| `area` (!INIT) | 区域统计 | `<area:boss_room:players>` | v0.3.0（随区域） |
| `team` | 队伍信息 | `<team:size>`、`<team:leader>` | v0.4.0 |
| `placeholder` (SELF) | 嵌套 PlaceholderAPI | `<placeholder:%vault_eco_balance%>` | v0.6.0 |

注册 API（对齐 DungeonPlaceholder 接口设计）：

```kotlin
interface SoulDungeonPlaceholder {
    val head: String                 // 占位符头
    val example: String              // 示例（用于 /sd doctor 与文档生成）
    fun supportTargets(): Array<ScriptTarget>?  // 空则全类型支持
    fun onRequest(instance: DungeonInstance, params: List<String>, trigger: Player?): String?
}
```

### 2.3 地牢交互系统（DungeonInteract 对齐）

配置位于 `dungeons/<副本>/interacts/<名称>.yml`，格式对齐 DungeonPlus：

```yaml
type: PLAYER_DEATH          # 交互类型（大写）
parameter:                  # 交互参数（值用 "" 包括）
  level: "100"
  permission: "none"
first: false                # 是否仅触发一次
auto-start: false           # 副本启动时自启
script:                     # 触发后执行的 ActionScript
  - "$message{type=text;text=<self:player-name> 死翘翘了} @self"
```

原生交互类型（对齐 DungeonPlus 11 种 + 扩展 2 种）：

| 类型 | 触发条件 | 典型用途 | 目标版本 |
|---|---|---|---|
| `KILL` | 玩家击杀指定怪物 | 击杀任务、剧情触发 | v0.3.0 |
| `BREAK` | 玩家破坏指定方块 | 采集、破坏核心 | v0.3.0 |
| `PLACE` | 玩家放置指定方块 | 修复机关 | v0.3.0 |
| `WALK` | 玩家经过坐标/区域 | 陷阱、剧情触发 | v0.3.0 |
| `AREA` | 玩家进入指定区域 | Boss 房、结算区 | v0.3.0 |
| `ENTITY_AREA` | 怪物进入指定区域 | 护送、防守 | v0.3.0 |
| `COMMAND` | 玩家输入指定命令 | 指令剧情 | v0.3.0 |
| `BLOCK_INTERACT` | 玩家点击指定方块 | 机关门、解谜 | v0.3.0 |
| `ENTITY_DEATH` | 指定实体死亡 | Boss 阶段 | v0.3.0 |
| `PLAYER_DROP` | 玩家丢弃指定物品 | 祭坛、献祭 | v0.3.0 |
| `PLAYER_DEATH` | 玩家死亡 | 复活、失败判定 | v0.3.0 |
| `TIMER` ➕ | 副本时间到达节点 | 倒计时、超时失败 | v0.3.0（亦可用任务实现） |
| `CUSTOM` ➕ | API 注册的自定义交互 | 扩展玩法 | v0.4.0 |

配套能力：

- `$interact{type=...;name=...;operation=start|stop}` 启停交互。
- 自定义交互类型注册 API（对齐 BasicInteractScript）。
- 交互触发时以 `@self` 执行脚本，触发者可用 `<self:...>` 读取。

### 2.4 地牢任务系统（DungeonTask 对齐）

任务没有触发者，脚本一律以 `@dungeon` 执行。

```yaml
auto-start:
  - "countdown"          # 副本启动时自启的任务
  - "area_check"

tasks:
  countdown:
    mode: TIMING         # 时间点执行
    script:
      60:  ["$message{type=text;text=&e剩余 60 秒} @player"]
      300: ["$end{type=FAILURE;text=挑战超时} @dungeon"]

  area_check:
    mode: CYCLE           # 周期循环
    period: 5             # 秒
    script:
      - "$condition{...} @system"
```

| 模式 | 说明 | 来源 |
|---|---|---|
| `TIMING` | 副本运行到指定秒数执行 | DungeonPlus |
| `CYCLE` | 按固定间隔循环执行 | DungeonPlus |
| `COUNTDOWN` ➕ | 倒计时任务（配合 `<dungeon:time-left>` 占位符） | 扩展 |
| `ASYNC` ➕ | 异步任务（数据库/排行榜 IO） | 扩展 |

配套动作：`$task{name=...;operation=start|stop|restart}`、`$taskcontain{name=...}`。

### 2.5 区域系统（地牢区域对齐）

```yaml
# dungeons/<副本>/option.yml
areas:
  start_room:
    pos1: "100,60,100"
    pos2: "120,80,120"
  boss_room:
    pos1: "150,60,150"
    pos2: "180,90,180"
```

- 区域用于：交互（AREA/ENTITY_AREA）、任务区域检测、脚本区域限制 `~[区域ID]`、`<area:...>` 占位符。
- 编辑器中以粒子显示区域边界（v0.5.0）。

### 2.6 障碍物组系统（Obstacle 对齐）

```yaml
# dungeons/<副本>/option.yml
obstacles:
  door_1: "100,60,100/105,65,100"
  boss_gate: "130,60,100/135,68,100"
```

- 保存模板世界内区域方块，副本内 `$obstacle{group=door_1;operation=delete}` 清除、`operation=restore` 恢复。
- `$block{location=...;material=...}` 设置临时方块，副本结束自动还原。
- 与交互联动：击杀 Boss / 踩机关后开门。

### 2.7 队伍系统（组队命令对齐）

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

配套：`team.min-size/max-size/leader-only-start` 配置、`team-condition` 条件动作、`<team:...>` 占位符、队伍聊天（team-prefix）。

### 2.8 复活与死亡判定

- `revive-setting`：@init 设置本副本是否允许复活、全员死亡判定超时（`all-death-timeout`）。
- `PLAYER_DEATH` 交互：死亡观战/直接失败/复活脚本三种模式的默认模板。
- 全员死亡倒计时结束后触发 `$end{type=FAILURE}`。

### 2.9 启动参数

```text
/sd start goblin_cave hard mode=speed
```

- 启动参数写入副本 `data` 变量（`<data:arg_0>`、`<data:mode>`），供 start-script 条件分支使用。
- API：`DungeonService.start(player, dungeonId, args)`。

### 2.10 在线编辑器（DungeonEditor 对齐）

| 命令 | 说明 |
|---|---|
| `/sd editor create <副本>` | 创建副本骨架 |
| `/sd editor edit <副本>` | 进入在线编辑模式（独立实例，不影响玩家） |
| `/sd editor info <副本>` | 打开快捷编辑面板 |
| `/sd editor save <副本>` | 保存编辑 |
| `/sd editor test <副本>` | 测试运行 |
| `/sd editor exit` | 退出编辑模式 |

可编辑内容（对齐 DungeonPlus）：阶段与刷怪点、障碍组配置、交互脚本配置、地牢地图、地牢基础内容（出生点/返回点/区域/队伍限制）。

快捷选择工具 ➕：金斧选区工具，左键/右键选 pos1/pos2，一键保存为区域或障碍组（对标 DungeonPlus 快捷选择工具并整合粒子预览）。

### 2.11 开发者 API 与事件

对齐 DungeonPlus 三族事件并按策划文档细化：

| 事件 | 说明 | 目标版本 |
|---|---|---|
| `DungeonStartEvent` | 副本开始（可取消） | v0.3.0 |
| `DungeonEndEvent` | 副本结束（含原因） | v0.3.0 |
| `DungeonCompleteEvent` / `DungeonFailEvent` | 通关/失败（EndEvent 子类） | v0.3.0 |
| `DungeonPlayerJoinEvent` / `DungeonPlayerLeaveEvent` | 玩家进出副本（可取消） | v0.3.0 |
| `DungeonInteractTriggerEvent` | 交互触发（可取消） | v0.3.0 |
| `DungeonTeamEvent` 族 | 队伍创建/解散/邀请/加入/退出 | v0.4.0 |
| `DungeonStageChangeEvent` | 阶段变化 | v0.6.0 |
| `DungeonRewardEvent` | 奖励发放（可修改奖励列表） | v0.6.0 |

注册扩展点（对齐 DungeonPlus API 设计）：

- 自定义脚本动作（BasicActionScript 对应物）
- 自定义交互类型（BasicInteractScript 对应物）
- 自定义占位符（DungeonPlaceholder 对应物）
- 自定义条件/奖励类型

### 2.12 长期扩展（对标 DungeonPlus 赞助计划功能）

| 功能 | DungeonPlus 状态 | SoulDungeon 规划 |
|---|---|---|
| 全息交互（`$hologram`） | 赞助扩展 | v1.x，可选对接 DecentHolograms |
| BC 跨服副本 | 赞助扩展 | v1.x+，跨服数据同步优先 |
| UI 组队界面 | 赞助扩展 | v1.x，基于队伍系统 GUI 化 |

---

## 3. 后续路线图（修订版）

在原策划文档 v0.1~v1.0 路线基础上，按对标结果重排。已完成的 v0.1.0/v0.2.0 主体不再列出。

### v0.2.x —— 对标收尾（当前阶段）

- [ ] `$script{name=...}` 通用脚本组调用动作
- [ ] `$teleport` 动作（`move` 保留为别名）
- [ ] `$remove-monstergroup` 动作
- [ ] 副本级 `start-condition` / `start-script` / `complete-script` / `fail-script`（当前仅有怪物组级钩子）
- [ ] 启动参数（`/sd start <副本> <参数...>` → 临时变量）
- [ ] `$reward` 简版奖励（COMMAND 类型，读取 `reward.yml`）
- [ ] `@init` / `@system` 执行语义补全
- [ ] 玩家死亡默认处理（死亡不计离场，掉线/死亡区分）
- [ ] 提交或忽略工作区 `docs/` 删除、`libs/` 未跟踪问题

### v0.3.0 —— 交互与区域（对齐 DungeonPlus 玩法核心层）

- [ ] 区域系统（`areas` 定义 + 加载）
- [ ] 脚本区域限制 `~[区域ID]`
- [ ] `<area:...>` 占位符与 `<self:...>` 触发者占位符
- [ ] 交互框架 + 11 种原生交互类型（KILL/BREAK/PLACE/WALK/AREA/ENTITY_AREA/COMMAND/BLOCK_INTERACT/ENTITY_DEATH/PLAYER_DROP/PLAYER_DEATH）+ `$interact`
- [ ] 任务系统（TIMING/CYCLE/COUNTDOWN + `$task` / `$taskcontain` + auto-start）
- [ ] 障碍物组（obstacle.yml + `$obstacle` / `$block`）
- [ ] 复活系统（`revive-setting`、全员死亡超时失败）
- [ ] 第一批事件 API（Start/End/Join/Leave/InteractTrigger）

### v0.4.0 —— 队伍与占位符（对标 DungeonPlus 数据与组队层）

- [ ] 队伍系统全套命令与邀请流程
- [ ] `team-condition` 动作、`<team:...>` 占位符、队伍聊天
- [ ] 地牢占位符框架（每行脚本解析 + 注册 API）
- [ ] 内置占位符头补全：random / data / if / item / mob / player / dungeon / instance 扩展
- [ ] 副本变量系统（`$data` + `data-condition` + `<data:...>`）
- [ ] `CUSTOM` 自定义交互类型 API
- [ ] NPC 支持（可选， Citizens 对接 `$npc`）

### v0.5.0 —— 在线编辑器（对标 DungeonEditor）

- [ ] `/sd editor` 全套命令与独立编辑实例
- [ ] 快捷选择工具（选区 + 粒子边界预览）
- [ ] GUI 快捷编辑面板（基础信息/刷怪点/区域/障碍组）
- [ ] 一键保存区域/障碍组、一键生成刷怪点

### v0.6.0 —— 数据与奖励（超出 DungeonPlus 的差异化层）

- [ ] 通关记录/首通记录/最快通关（本地 data 存储，预留 SQLite/MySQL）
- [ ] 每日/每周挑战限制与次数统计
- [ ] 完整奖励系统（COMMAND/ITEM/MONEY/EXP/RANDOM/FIRST_CLEAR/DAILY/WEEKLY）+ `DungeonRewardEvent`
- [ ] 排行榜基础版
- [ ] 阶段系统（stages，策划文档 17.3）
- [ ] PlaceholderAPI / Vault 联动（`<placeholder:...>` 占位符头 + `%souldungeon_...%` 对外占位符）

### v1.0.0 —— 稳定发布版

- [ ] Kether 脚本联动（`$kether`）
- [ ] `/sd doctor <副本>` 配置检查器（错误定位到文件/节点/行号）
- [ ] 完整文档（VitePress 文档站重建）、示例副本、API 冻结
- [ ] 性能优化与错误提示完善

### v1.x+ —— 长期扩展

- [ ] BC 跨服副本与跨服数据同步
- [ ] 全息交互（`$hologram`）
- [ ] UI 组队界面
- [ ] js-condition（JavaScript 条件，视需求决定）

---

## 4. SoulDungeon 保留的差异化优势（不向 DungeonPlus 靠拢的部分）

1. **原版实体支持**：DungeonPlus 仅支持 MythicMobs，SoulDungeon 原生支持 VANILLA + MYTHIC 双通道。
2. **实例池预热**：预创建空闲实例世界，降低进本卡顿（DungeonPlus 无此能力）。
3. **内置便捷动作**：`$delay` / `$title` / `$sound` / `$heal` / `$effect` 直接可用，DungeonPlus 需绕道任务或命令实现。
4. **性能调试**：`/sd bench <map|load|runtime>` 基准测试命令。
5. **规划中的差异化**：阶段系统（stages）、`/sd doctor` 配置检查、现代版本适配（1.21.x / Java 21 / TabooLib 6.3）。

---

## 5. 变更记录

| 日期 | 变更 |
|---|---|
| 2026-08-16 | 基于 DungeonPlus 官方文档全站对齐创建本规格；重排 v0.2.x ~ v1.x 路线图 |
