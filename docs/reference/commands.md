# 命令列表

主命令：

```text
/sd
/souldungeon
```

## 玩家命令

| 命令 | 权限 | 说明 |
|---|---|---|
| `/sd help` | `souldungeon.user` | 查看命令帮助。 |
| `/sd list` | `souldungeon.user` | 查看已加载副本。 |
| `/sd info <副本>` | `souldungeon.user` | 查看副本信息。 |
| `/sd start <副本>` | `souldungeon.start` | 开始挑战副本。 |
| `/sd leave` | `souldungeon.leave` | 离开当前副本。 |

管理员拥有 `souldungeon.admin` 时可绕过普通权限检查。

## 管理员命令

| 命令 | 说明 |
|---|---|
| `/sd reload` | 重载主配置、副本配置和怪物配置。 |
| `/sd import <世界名>` | 将世界导入为地图模板。 |
| `/sd instances` | 查看运行中的副本实例。 |
| `/sd stop <实例>` | 停止指定运行实例。 |
| `/sd complete` | 将当前所在副本判定为通关。 |
| `/sd fail` | 将当前所在副本判定为失败。 |
| `/sd group start <怪物组>` | 在当前副本中手动启动怪物组。 |
| `/sd group stop <怪物组>` | 在当前副本中手动停止怪物组。 |
| `/sd mobs` | 查看当前副本怪物状态。 |
| `/sd bench <map|load|runtime>` | 执行性能调试命令。 |

## 怪物调试流程

进入副本后可按以下顺序检查怪物状态：

```text
/sd mobs
/sd group start wave_1
/sd mobs
/sd group stop wave_1
```

`/sd mobs` 会显示：

- 追踪怪物数量
- 激活怪物组
- 完成怪物组
- 击杀条件进度
