# 副本配置

副本基础配置文件为：

```text
plugins/SoulDungeon/dungeons/<副本ID>/option.yml
```

## 最小示例

```yaml
display-name: "示例副本"
description:
  - "&7这是一个示例副本。"

map:
  mode: INSTANCE
  world: "world"

spawn: "world,0,80,0,0,0"
leave-location: "world,0,80,0,0,0"
```

## 节点说明

| 节点 | 必填 | 说明 |
|---|---:|---|
| `display-name` | 否 | 副本显示名，用于命令提示和消息展示。 |
| `description` | 否 | 副本介绍文本，`/sd info` 会逐行显示。 |
| `map.mode` | 否 | 地图模式。当前推荐使用 `INSTANCE`。 |
| `map.world` | 否 | 地图模板世界名，对应 `plugins/SoulDungeon/maps/<世界名>`。 |
| `spawn` | 是 | 副本出生点，格式为 `world,x,y,z,yaw,pitch`。 |
| `leave-location` | 否 | 固定离开位置。未配置时返回玩家进入副本前的位置。 |

## 地图模式

### INSTANCE

`INSTANCE` 表示每次挑战都会基于地图模板创建独立实例世界。

```yaml
map:
  mode: INSTANCE
  world: "world"
```

地图模板目录：

```text
plugins/SoulDungeon/maps/world
```

进入副本后，`spawn` 中的世界会替换为本次副本实例世界。

## 通关命令

通关后的奖励或公告命令建议写在 `monster.yml` 的怪物组 `end-script` 中，使用 `$command` 脚本动作实现：

```yaml
groups:
  boss:
    end-script:
      - "$command{sender=console;command=give <player> diamond 1} @player"
      - "$command{sender=console;command=say <player> 用时 <time> 秒完成了 <dungeon:name>} @player"
      - "$end{type=COMPLETE;delay=60} @dungeon"
```

`$command` 支持 `<player>`、`<player:uuid>`、`<dungeon>`、`<instance>`、`<time>` 等占位符，详见 [脚本动作](./scripts#command-执行命令)。
