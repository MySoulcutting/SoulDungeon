# 快速开始

本页说明如何准备一个最小可运行的 SoulDungeon 副本。

## 1. 构建插件

在项目根目录执行：

```bash
./gradlew build
```

构建成功后，从 `build/libs` 获取插件 jar。

## 2. 安装到服务器

将插件 jar 放入服务器的 `plugins` 目录，然后启动服务器。

首次启动后会释放默认配置：

```text
plugins/SoulDungeon/config.yml
plugins/SoulDungeon/dungeons/example/option.yml
plugins/SoulDungeon/dungeons/example/monster.yml
```

## 3. 导入地图模板

进入服务器后，使用管理员命令导入地图模板：

```text
/sd import <世界名>
```

例如：

```text
/sd import world
```

导入后会在插件目录下生成地图模板：

```text
plugins/SoulDungeon/maps/world
```

## 4. 检查副本配置

副本配置位于：

```text
plugins/SoulDungeon/dungeons/<副本ID>/option.yml
```

怪物波次配置位于：

```text
plugins/SoulDungeon/dungeons/<副本ID>/monster.yml
```

修改配置后执行：

```text
/sd reload
```

## 5. 开始副本

玩家执行：

```text
/sd start <副本ID>
```

示例：

```text
/sd start example
```

## 6. 调试运行状态

常用调试命令：

```text
/sd instances
/sd mobs
/sd group start <怪物组>
/sd group stop <怪物组>
```

更多命令见 [命令列表](/reference/commands)。
