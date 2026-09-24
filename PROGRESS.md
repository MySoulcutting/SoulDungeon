# SoulDungeon 功能实现进度记录

> 配套文档：[SPEC.md](SPEC.md)（功能规格与路线图）
> 规则：每完成一轮实现，记录"本轮已完成 / 本轮未完成 / 下一轮计划"。
> 最后更新：2026-08-21（第 8 轮：配置体系简化重构）

## 总体看板

| 里程碑 | 内容 | 状态 |
|---|---|---|
| M1 / v0.2.x | 对标收尾：脚本服务重构、占位符、副本级脚本钩子、启动参数、死亡处理、简版奖励 | ✅ 已完成（第 1 轮） |
| M2 / v0.3.0 | 区域系统、任务系统、交互系统、障碍组、条件引擎、事件 API | ✅ 已完成（第 2 轮） |
| M3 / v0.4.0 | 队伍系统、组队进本、占位符补全、CUSTOM 交互 API | ✅ 已完成（第 3 轮） |
| M4 / v0.5.0 | 在线编辑器 + 选区工具 + 菜单 | ✅ 已完成（第 4 轮） |
| M5 / v0.6.0 | 数据记录、每日限制、完整奖励动作、阶段系统 | ✅ 已完成（第 5 轮） |
| M6 / v1.0.0 | doctor 配置检查器、README、帮助文本 | ✅ 已完成（第 6 轮） |
| M7 | 配置体系简化：阶段统一刷怪、合并空壳文件、编辑器写入阶段/刷怪点/交互 | ✅ 已完成（第 8 轮，版本号仍为 1.0.0） |

---

## 第 1 轮（2026-08-16）—— M1 / v0.2.x 对标收尾

### 本轮已完成

**1. 脚本系统重构与新动作**（`dungeon/script/DungeonScriptService.kt` 新建）

- 动作执行从 `DungeonMonsterService` 抽取到独立的 `DungeonScriptService`，怪物服务只保留怪物逻辑。
- 动作解析器 `DungeonActionParser` 支持 `~[区域ID]` 后缀（与 `@类型` 顺序任意），`DungeonParsedAction` 新增 `area` 字段。
- 新增脚本动作：
  - `$script{name=...}` —— 调用顶层脚本组；
  - `$teleport{...}` —— 与 `$move` 等价的别名；
  - `$remove-monstergroup{group=...}` —— 强制停止并移除怪物组；
  - `$reward{group=...}` —— 发放 reward.yml 奖励组（简版，组内为普通脚本动作）；
  - `$data{key=...;value=...;operation=set|remove}` —— 副本变量读写；
  - `$message` 新增 `type=action|bar` 消息模式；
  - `$end` 新增 `text=` 结束提示文本。
- `@self` 执行语义：交互/击杀触发者作为动作目标（`trigger` 参数贯通怪物组 end-script、延迟脚本）。
- 区域限制：动作带 `~[区域]` 时只作用于区域内玩家；区域未定义时回退全部玩家并输出调试警告。

**2. 地牢占位符系统**（`dungeon/script/DungeonPlaceholderService.kt` 新建）

- 格式 `<头:参数1 *参数2>`，参数以 " *" 分隔，支持一层嵌套迭代解析（最多 3 次）。
- **每一行动作的所有参数**在执行前统一过占位符解析（对标 DungeonPlus 语义），并保留旧版裸占位符 `<player>`、`<dungeon>`、`<instance>`、`<time>`。
- 内置头：`player`、`self`、`dungeon`、`instance`、`data`、`random(int/double)`、`time`。
- 开放注册 API：`DungeonPlaceholder` 接口 + `register/unregister`。

**3. 副本级脚本钩子与启动条件**（option.yml）

- 新节点：`init-script`（实例创建后、传送前，@init 语义）、`start-script`（传送后）、`complete-script`、`fail-script`（结束判定后、传送返回前执行，内部 `$end` 自动忽略防递归——实例新增 `endingReason` 防重入标记）。
- 新节点 `start-condition`：`$permission` / `$team` / `$item` / `$level` 四种启动条件，失败即拒绝开本。
- 新节点 `areas`：区域定义加载（`DungeonArea` 模型 + 解析）。

**4. 启动参数**

- `/sd start <副本> [参数...]`：位置参数写入 `<data:arg_0>`、`<data:arg_1>`…，`key=value` 写入 `<data:key>`。
- `DungeonRuntime.start` 增加 args 通道，异步准备实例场景同样生效。

**5. 玩家死亡与复活**

- `option.yml` 新节点 `revive.enable`（默认 true：死亡 1 tick 后自动复活到副本出生点）、`revive.all-death-timeout`（默认 10 秒：全员死亡倒计时判负，0=立即）。
- 监听 `PlayerDeathEvent` / `PlayerRespawnEvent`；离开/退出时清理死亡状态。

**6. 基础设施**

- `DungeonInstance` 新增 `variables`（副本变量）、`deadPlayers`、`endingReason`。
- `DungeonTeamService` 最小骨架（队伍数据模型与查询，命令与邀请流程留待 M3）。
- 动作白名单统一由 `DungeonScriptService.supportedActions` 提供，配置加载校验同步生效。
- 示例资源更新：`option.yml` 新节点示例、新增 `reward.yml` 示例。

### 本轮验证

- `./gradlew build` 通过，产物 `build/libs/SoulDungeon-1.0.0.jar`。
- 未做运行时服务器实测（本环境无 Paper 服务端），待用户在测试服验证。

### 本轮未完成（顺延）

- `setspawn` / `setmap` / `revive-setting` / `setting` 初始类动作（需要任务/交互系统配合，排入 M2/M3）。
- `task` / `taskcontain` / `obstacle` / `block` / `interact` 动作 —— M2 实现。
- `data-condition` / `team-condition` 条件动作 —— M3 实现。
- `<area:...>`、`<if:...>`、`<item:...>`、`<mob:...>`、`<team:...>` 占位符头 —— M2/M3 实现。
- Kether / NPC / PAPI / Vault —— 远期（外部依赖不在 libs/）。
- 工作区 `docs/` 已删除未提交、`libs/` 未跟踪 —— git 整理待用户决定（不擅自提交）。

### 下一轮计划（M2 / v0.3.0）

1. 任务系统：`task.yml`（TIMING/CYCLE）+ auto-start + `$task`/`$taskcontain`。
2. 交互系统：`interacts/*.yml` + 11 种原生类型 + `$interact`。
3. 障碍组：`obstacle.yml` + `$obstacle`/`$block`。
4. `<area:...>` 占位符与 AREA/ENTITY_AREA 判定辅助。
5. 事件 API 第一批（Start/End/Join/Leave/InteractTrigger）。

---

## 第 2 轮（2026-08-16）—— M2 / v0.3.0 交互与区域

### 本轮已完成

**1. 区域系统**

- `option.yml` 新节点 `areas`（区域定义加载，`DungeonArea` 模型：对角立方体 + 包含判定）。
- 脚本 `~[区域ID]` 后缀全面生效：动作只作用于区域内玩家（`DungeonScriptService.targets`）。
- `<area:区域ID:players|mobs>` 占位符。

**2. 任务系统**（`task.yml` + `DungeonTaskService`）

- `TIMING` 模式：到点执行（`script` 下以秒数为键，可多个时间点）。
- `CYCLE` 模式：`period` 秒循环执行。
- `auto-start` 列表；`$task{name=...;operation=start|stop|restart}` 动作。
- 任务状态查询（`/sd` 内部可扩展 `DungeonTaskService.statusLines`）。

**3. 交互系统**（`interacts/<ID>.yml` + `DungeonInteractService`）

- 11 种原生交互类型全部实现：KILL / BREAK / PLACE / WALK / AREA / ENTITY_AREA / COMMAND / BLOCK_INTERACT / ENTITY_DEATH / PLAYER_DROP / PLAYER_DEATH + CUSTOM（API 触发入口）。
- `first`（仅一次）、`auto-start`、`$interact{name=...;operation=start|stop}`。
- WALK/AREA/ENTITY_AREA 由每 10 tick 的实例级监听任务驱动；AREA 检测进入（区域外→区域内）瞬间。
- 交互脚本以 `@self` 语义执行，触发者经 `<self:...>` 读取。
- 保护系统协调：BREAK/PLACE/BLOCK_INTERACT 命中交互时放行并触发，否则按保护配置拦截。

**4. 条件引擎**（`DungeonConditionService`）

- 条件类型：`kill` / `kill-any`（实例级击杀统计 `killTotals`）/ `taskcontain` / `data-condition` / `team-condition` / `area`（player-size 比较）。
- `$condition{type=...;then=脚本组;else=脚本组}` 动作：条件成立/不成立分别执行脚本组。

**5. 障碍组系统**（`obstacle.yml` + `DungeonObstacleService`）

- 实例启动时对全部障碍组区域做方块快照（新实例=模板原貌）。
- `$obstacle{group=...;operation=delete|restore}` 清除/恢复；`$block{location=x,y,z;material=...}` 临时方块。

**6. 事件 API 第一批**（`dungeon/event/DungeonEvents.kt`）

- `DungeonStartEvent`（可取消）、`DungeonPlayerJoinEvent`（可取消）、`DungeonPlayerLeaveEvent`、`DungeonEndEvent`、`DungeonCompleteEvent`、`DungeonFailEvent`、`DungeonInteractTriggerEvent`（可取消）。
- 全部实现 `DungeonInstanceHolder` 统一获取实例。

**7. 配套**

- 示例资源：`task.yml`、`obstacle.yml`、`interacts/open_door.yml`（机关开门示例）。
- `$script`/`$delay` 的触发者在任务与延迟链路中保持传递。

### 本轮验证

- `./gradlew build` 通过。

### 本轮未完成（顺延）

- `setspawn` / `setmap` / `revive-setting` / `setting` 初始类动作（v0.4.0+ 按需实现）。
- `COUNTDOWN` / `ASYNC` 任务模式（TIMING/CYCLE 已覆盖主场景，扩展模式排入后续版本）。
- 队伍系统命令与组队进入副本流程 —— M3。
- `<if:...>`、`<item:...>`、`<team:...>` 占位符头 —— M3。
- NPC（需 Citizens 依赖，libs/ 中无此 jar，无法编译对接，标记为外部依赖阻塞）。
- 运行时服务器实测仍待用户执行。

### 下一轮计划（M3 / v0.4.0）

1. 队伍系统：`DungeonTeamService` 全量（创建/邀请/接受/拒绝/踢人/转让/解散）+ `/sd team` 命令 + 组队进入副本。
2. 占位符补全：`<if:...>`、`<item:...>`、`<team:...>`。
3. `team-condition` 接入真实队伍数据。

---

## 第 3 轮（2026-08-16）—— M3 / v0.4.0 队伍与占位符

### 本轮已完成

**1. 队伍系统全量**（`DungeonTeamService` 重写）

- 创建 / 解散 / 退出 / 邀请 / 接受 / 拒绝 / 踢人 / 转让 / 查看信息全套流程，邀请 60 秒过期。
- 队长退出自动转让给最早加入的在线成员；无人可转让时解散。
- 全局配置 `team.max-size`（config.yml，默认 5）。
- `/sd team <create|disband|quit|invite|accept|deny|kick|transfer|info>` 命令（权限 `souldungeon.team`）。

**2. 组队进入副本**

- `/sd start` 时玩家在队伍中则全体在线成员一起进入：逐人校验（已在副本/准备中/启动条件/每日限制），逐人记录返回点、发送消息、触发 Join 事件。
- 异步实例准备路径支持多成员取消（任一成员 `/sd leave` 取消准备，全员取消才回收世界）。

**3. 占位符补全**

- `<team:size|leader|members>`（队伍信息，无队伍时回退副本内玩家）。
- `<if:表达式 *真值 *假值>`（支持 ==/!=/>/</>=/<=，数值与文本比较，嵌套解析）。
- `<item:物品 [*数量] [*true]>`（触发者背包物品计数/数量判断）。

**4. 其他**

- `team-condition` / start-condition `$team` 接入真实队伍数据。
- 玩家退出服务器时清理队伍关系。

### 本轮验证

- `./gradlew build` 通过。

### 本轮未完成（顺延）

- 队伍聊天（team-prefix 频道）——远期。
- UI 组队界面 —— v1.x+（对标 DungeonPlus 赞助功能）。
- NPC 支持 —— 外部依赖阻塞（libs/ 无 Citizens）。

---

## 第 4 轮（2026-08-16）—— M4 / v0.5.0 在线编辑器

### 本轮已完成

**1. 编辑器服务**（`DungeonEditorService`）

- 选区工具（金斧）：左键 pos1、右键 pos2；`/sd editor pos1|pos2` 命令兜底。
- `/sd editor create <副本>`：创建副本骨架目录与 option.yml。
- `/sd editor edit <副本>` / `exit`：进入独立编辑实例（编辑模式下放行方块破坏/放置，不受副本保护拦截），退出时结束实例。
- `/sd editor area create <ID>`：选区写入 option.yml `areas`。
- `/sd editor obstacle create <ID>`：选区写入 obstacle.yml。
- `/sd editor spawn` / `leave-point`：当前位置写入出生点/返回点（实例坐标自动映射回模板世界名）。
- 保存后自动重载副本与实例池。

**2. 编辑菜单**

- `/sd editor menu <副本>`：BukkitUI 三键菜单（获取选区工具/保存出生点/退出编辑）。

### 本轮验证

- `./gradlew build` 通过。

### 本轮未完成（顺延）

- 粒子显示区域边界 —— 后续版本（需要粒子任务调度，命令工作流已可用）。
- GUI 编辑怪物组/交互脚本 —— 后续版本（当前为命令式编辑 + 手写 YAML）。
- 怪物刷怪点 GUI 设置 —— 后续版本。

---

## 第 5 轮（2026-08-16）—— M5 / v0.6.0 数据与奖励

### 本轮已完成

**1. 数据记录**（`DungeonRecordService`，存储 `data/players.yml`）

- 玩家维度：通关次数、首通标记、最快通关、每日挑战次数（按日期自动重置）。
- 副本维度：总通关数、首通队伍/时间/日期、最快通关队伍。
- 通关结算挂在 `DungeonCompleteEvent` 之后；脏数据异步延迟保存，插件关闭时落盘。
- `/sd records <副本>` 查看记录。

**2. 每日挑战限制**

- option.yml `daily-limit: N`（0=不限制），`/sd start` 时逐人校验。

**3. 完整奖励动作**

- `$give-item{material=...;amount=...;name=...;lore=a|b}`：发物品（背包满掉落脚下）。
- `$exp{amount=N}`：给经验。
- `$money{amount=N}`：Vault 经济发放（运行时反射对接 `VaultEconomyHook`，未装 Vault 时提示失败）。
- `$reward{group=...;first=true|daily=true}`：首通/每日限领奖励标记 + `DungeonRewardEvent`（可取消/可改组）。

**4. 阶段系统**（option.yml `stages`）

- 阶段定义：`start` 脚本 / `condition` 条件列表（复用条件引擎）/ `end-script` / `next`。
- 每秒轮询当前阶段条件，满足后执行 end-script 并推进；`next: complete` 判定通关、`next: fail` 判定失败。
- `$stage{next=阶段ID}` 动作可强制跳转；`DungeonStageChangeEvent` 事件。

### 本轮验证

- `./gradlew build` 通过。

### 本轮未完成（顺延）

- 随机奖励池（RANDOM 类型）—— 可用 `<random:int *1 *N>` + `$condition` 组合实现同效，独立类型排后续。
- SQLite/MySQL 后端 —— 当前 YAML 存储，数据库后端排 v1.x。
- PlaceholderAPI 对外暴露 `%souldungeon_...%` —— 需 PAPI 依赖，排后续。

---

## 第 6 轮（2026-08-16）—— M6 / v1.0.0 工具与文档

### 本轮已完成

- `/sd doctor <副本>` 配置检查器（`DungeonDoctorService`）：地图模板存在性、脚本/怪物组/任务/交互/障碍组/奖励组/阶段引用完整性、交互参数格式（BLOCK_INTERACT 坐标、WALK/AREA 区域引用、COMMAND 参数）、任务空脚本、阶段条件缺失等，按 ERROR/WARN 输出并定位到文件与节点。
- README 全面重写（0.3.0：全部新系统、命令表、占位符表、开发者 API、编辑器命令）。
- `/sd help` 更新（版本号、新命令分组）。
- 主类启用/停用钩子接入记录服务。

### 本轮验证

- `./gradlew build` 通过，产物 `build/libs/SoulDungeon-1.0.0.jar`。

---

## 第 7 轮（2026-08-16）—— 全量代码审查与修复

对第 1~6 轮实现的全部代码做了系统审查（占位符语义、并发路径、生命周期、边界条件），共发现 8 个需要修复的问题和 3 个优化点，全部处理完毕。

### 修复的 BUG

| # | 严重度 | 问题 | 修复 |
|---|---|---|---|
| A | 高 | **多人副本占位符回归**：动作分发前占位符只按触发者解析一次，`@player` 类动作（`$command`/`$message`/`$title`）里 `<player>` 对所有玩家解析成同一个值（触发者为空时全部清空） | 占位符分两阶段：全局头（dungeon/data/random/area/mob/team/if）分发前解析一次；玩家头（player/self/item）在 message/title/command 逐玩家执行时解析。`DungeonPlaceholder` 接口新增 `playerScoped` 标记 |
| B | 高 | **组队异步进本两个缺陷**：① 判断"是否仍在等待"只看第一个成员，第一个成员 `/sd leave` 会误回收其他成员正在等待的实例世界；② 已取消准备的成员在实例就绪后仍会被传送进本 | `stillPending` 改为检查任一成员仍映射到该 pending；进本名单过滤 `pending.leavers` 与离线成员 |
| C | 高 | **`handleQuit` 提前 return 跳过队伍清理**：pending 分支在队伍清理之前返回，导致退服玩家的队伍关系不释放 | 队伍清理移到 pending 判断之前 |
| D | 中 | **ENTITY_DEATH 交互永不触发于非玩家死因**：实体死亡交互被包在"击杀者存在且在副本内"的分支里，怪物被岩浆/摔落杀死时不触发 | KILL 与 ENTITY_DEATH 拆开判定：KILL 要求玩家击杀者在实例内，ENTITY_DEATH 无死因要求 |
| E | 中 | **WALK 交互驻留重复触发**：玩家站在触发点每 10 tick 刷一次脚本（除非配 `first: true`） | 改为边沿触发：进入范围触发一次，离开后重置（`walkStates` 状态表） |
| F | 中 | **TIMING 任务结束后仍判定"运行中"**：全部时间点触发后 `activeTasks` 不清理，`taskcontain` 永远为真 | 最后一个时间点触发后移除任务运行状态 |
| G | 中 | **编辑标记残留**：编辑模式下用 `/sd leave`（而非 `/sd editor exit`）离开后编辑标记不清除，之后进普通副本会被放行破坏方块 | `leave()`/`handleQuit()`/`closeInstance()` 统一调用 `DungeonEditorService.clearEditing(uuid)` |
| H | 低 | **选区工具取玩家脚下坐标**：点击高处/远处方块选点不准 | 优先取被点击方块坐标，点空气时回退玩家位置 |

### 优化

| # | 优化 | 效果 |
|---|---|---|
| 1 | 击杀热路径：`handleMobDeath` 原来每次怪物死亡都复制整个运行实例列表（`runningInstances.toList()`）再查找 | 新增 `findInstanceTracking` 直接遍历查找，零拷贝 |
| 2 | 占位符快路径：`parseLegacy` 无 `<` 时直接返回；`withPlaceholders` 参数值都不含 `<` 时跳过整表 mapValues 复制 | 每个动作参数减少 4 次字符串替换与一次 Map 分配 |
| 3 | 交互轮询任务空转：全部 WALK/AREA/ENTITY_AREA 交互停止后仍每 10 tick 空轮询 | 新增 `releaseWatcherIfIdle`，空闲即取消任务并清理状态表；顺带清理 `walkStates` 防泄漏 |

### 审查后评估为"不改"的项（记录理由）

- **`daily-limit` 计数语义**：当前按"通关次数"计（完成才 +1），而非"开本次数"。若改为开本计数会破坏 `daily=true` 奖励判定（首通当天会被误跳过）。保持现状，语义已在配置注释说明。
- **编辑器保存后重载**：编辑中的实例仍持有旧 definition，保存的区域对当前实例不生效——符合"保存→重开编辑实例验证"工作流，不改。
- **`<if:>` 表达式含空格**：` *` 既是参数分隔符，表达式内空格会破坏解析——文档格式如此（DungeonPlus 同款限制），不改。
- **`handleDeath` 延迟判负任务未加锁**：Bukkit 任务与命令都在主线程执行，无实际并发，不加锁。

### 本轮验证

- `./gradlew build` 通过，无新增告警；产物 `build/libs/SoulDungeon-1.0.0.jar`。
- 静态扫描占位符调用点：全局阶段 1 处、逐玩家阶段 5 处（message/title×2/command×2），无遗漏。

---

## 第 8 轮（2026-08-21）—— 配置体系简化重构

针对"配置过于繁琐"的反馈做了一次结构级简化。目标：减少需要手写的文件与概念数量，把最繁琐的坐标采集交给游戏内编辑器。

### 配置结构变化

| 项 | 重构前 | 重构后 |
|---|---|---|
| 副本目录文件 | `option.yml`、`monster.yml`、`task.yml`、`obstacle.yml`、`reward.yml`、`interacts/*.yml` | `option.yml`、`stages.yml`、`task.yml`、`interacts/*.yml` |
| 流程机制 | 阶段（每秒轮询）与怪物组（击杀事件驱动）两套并行调度器 | 只有阶段：副本同时一个活跃阶段，串行链推进 |
| 刷怪位置 | `monster.yml` 的 `groups.<ID>.spawn` | `stages.yml` 的 `<阶段>.spawn` |
| 击杀条件作用域 | 怪物组内计数；`$condition kill` 读副本累计 | `$kill`/`$kill-any` 默认统计当前阶段（`scope=stage`），`scope=dungeon` 读副本累计 |
| 障碍与奖励 | 各自的独立文件 | 并入 `option.yml` 的 `obstacles` / `rewards` |
| 顶层脚本组 | `monster.yml` 的 `scripts` | `option.yml` 的 `scripts` |
| 实例池配置项 | 7 个（含 4 个内部调优项） | 3 个（`enable`/`min-idle`/`max-idle`），内部调优项固定为代码常量 |

### 删除的概念与动作

- 删除 `monster.yml`、`obstacle.yml`、`reward.yml` 三个文件，以及 `DungeonMonsterConfigLoader`。
- 删除 `DungeonMonsterGroupDefinition`、`DungeonMonsterKillCondition`、`MonsterConfigResult`。
- 删除脚本动作 `$monstergroup`、`$remove-monstergroup`，改用 `$stage{next=...;clear-mobs=stage|all}`。
- 删除命令 `/sd group start|stop`，改为 `/sd stage enter|list`。
- 删除 `DungeonInstance` 的 `activeMonsterGroups`、`completedMonsterGroups`；`groupKillCounts` 改名 `stageKillCounts`；`DungeonTrackedMob.groupId` 改名 `ownerStageId`。
- `DungeonMonsterConfigLoader` 由 `DungeonSpawnRuleParser` 取代，只负责把 `$mob` 解析为刷怪规则。
- 本轮不提供旧格式兼容层，旧配置无法加载。

### 编辑器增强（`/sd editor`）

| 命令 | 作用 |
|---|---|
| `stage create <ID> [下一阶段]`、`stage list`、`stage remove <ID>` | 阶段骨架的增删查 |
| `mob add <阶段> <VANILLA\|MYTHIC> <怪物名> [数量]` | 把当前站位写成该阶段的刷怪点 |
| `mob list <阶段>`、`mob remove <阶段> <序号>` | 刷怪点查看与删除 |
| `interact create <ID> <TYPE>` | 按注视的方块（`BLOCK_INTERACT`）或站位生成 `interacts/<ID>.yml` |
| `interact list` | 交互列表 |
| `visualize <all\|off\|areas,obstacles,spawns>` | 粒子可视化区域/障碍/刷怪点（`DungeonVisualizeService`），进入编辑模式默认显示刷怪点 |

粒子通过 `Player#spawnParticle` 只发给编辑者本人，不生成实体，因此退出编辑模式或离开实例时只需取消任务。

### 其他修复

- 消除 `config.yml` 与 `SoulDungeonSettings` 的默认值漂移（`chunk-preload.radius` 0/1、`min-idle` 2/1、`max-idle` 4/3），统一到发布值。
- doctor 增加阶段 `spawn` 校验（MYTHIC 在 hook 关闭时报错、刷怪点高度范围告警）与 `$kill` 的 `scope` 取值校验。
- doctor 的 `$stage.next` 校验改为接受 `complete`/`fail`，并校验 `clear-mobs` 取值。

### 已知行为变化

- 阶段完成后由下一次轮询（每秒一次）触发跳转，最多 1 秒延迟；此前怪物组是击杀瞬间完成判定。
- 副本同时只能有一个活跃阶段，"两个区域同时刷怪"需要改写为阶段链，或并入同一阶段的 `spawn`。
- 编辑器写入配置走 YAML 序列化，会重排 `option.yml` / `stages.yml` 并丢失手写注释；建议用编辑器搭骨架后再手写补充脚本。

### 本轮验证

- `./gradlew build` 通过。
- 未在测试服实测（无服务端环境）：阶段链推进、`scope=stage` 击杀计数、编辑器新命令与粒子可视化均需实测。

---

## 总结：与 SPEC.md 对标矩阵的最终状态

| SPEC # | 功能 | 状态 |
|---|---|---|
| 1-4 | 实例/实例池/阶段内刷怪/击杀条件 | ✅ |
| 5-7 | 脚本系统（25+ 动作）、执行类型、脚本组 | ✅（@init/@self/@system 语义补全） |
| 8-9 | 区域系统、~[区域] 限制 | ✅ |
| 10 | 任务系统 TIMING/CYCLE + $task | ✅（COUNTDOWN/ASYNC 未做） |
| 11 | 交互系统 11+1 种类型 + $interact | ✅ |
| 12 | 障碍组 + $obstacle/$block | ✅ |
| 13 | 复活与全员死亡判定 | ✅ |
| 14 | 队伍系统 + team-condition | ✅（队伍聊天未做） |
| 15 | 占位符系统（12 头 + 注册 API） | ✅（placeholder/PAPI 头未做） |
| 16 | 副本变量 Data | ✅ |
| 17 | 启动参数 | ✅ |
| 18 | NPC | ❌ 外部依赖阻塞（无 Citizens jar） |
| 19 | 在线编辑器 + 选区工具 | ✅（含阶段/刷怪点/交互写入与粒子可视化；GUI 编辑未做） |
| 20 | 开发者事件 API | ✅（9 个事件全部实现） |
| 21 | 奖励系统 | ✅（COMMAND/ITEM/MONEY/EXP/FIRST/DAILY；RANDOM 池未做） |
| 22 | 每日挑战限制 | ✅ |
| 23 | 通关记录/排行榜 | ✅ 记录（排行榜界面未做） |
| 24 | Kether | ❌ 未实现 |
| 25 | PAPI/Vault | ✅ Vault 反射对接；PAPI 未做 |
| 26-28 | 跨服/全息/UI 组队 | ❌ v1.x+ |
| 29 | 阶段系统 stages（副本唯一流程单元，含刷怪） | ✅ |
| 30 | /sd doctor | ✅ |

### 遗留未完成清单（后续版本）

1. **外部依赖阻塞**：NPC（Citizens）、Kether、PlaceholderAPI 对外占位符 —— libs/ 中无对应 jar。
2. **扩展模式**：COUNTDOWN/ASYNC 任务模式、随机奖励池类型、排行榜 GUI。
3. **编辑器增强**：剩余部分是怪物/交互的 GUI 菜单式编辑；粒子边界、刷怪点可视化与命令式阶段/刷怪点/交互写入已在第 8 轮完成。
4. **队伍聊天**（team-prefix 频道与全局符号切换）。
5. **数据后端**：SQLite/MySQL、跨服同步。
6. **长期**：BC 跨服副本、全息交互、UI 组队界面。
7. **运行时验证**：全部功能仅通过编译验证，需在测试服实测（地图导入→开本→波次→交互→通关→记录链路）。
8. **git 工作区**：docs/ 删除未提交、libs/ 未跟踪，待用户决定提交策略。
