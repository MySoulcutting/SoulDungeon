import { defineConfig } from 'vitepress'

export default defineConfig({
  lang: 'zh-CN',
  title: 'SoulDungeon',
  description: 'Minecraft 副本 / 地牢插件文档',
  cleanUrls: true,
  lastUpdated: true,
  markdown: {
    lineNumbers: true
  },
  themeConfig: {
    siteTitle: 'SoulDungeon',
    search: {
      provider: 'local'
    },
    nav: [
      { text: '指南', link: '/guide/getting-started' },
      { text: '配置', link: '/config/dungeon' },
      { text: '命令', link: '/reference/commands' }
    ],
    sidebar: [
      {
        text: '开始使用',
        items: [
          { text: '项目介绍', link: '/' },
          { text: '快速开始', link: '/guide/getting-started' }
        ]
      },
      {
        text: '配置说明',
        items: [
          { text: '副本配置', link: '/config/dungeon' },
          { text: '脚本动作', link: '/config/scripts' }
        ]
      },
      {
        text: '参考',
        items: [
          { text: '命令列表', link: '/reference/commands' }
        ]
      }
    ],
    outline: {
      level: [2, 3],
      label: '本页目录'
    },
    docFooter: {
      prev: '上一页',
      next: '下一页'
    },
    lastUpdated: {
      text: '最后更新',
      formatOptions: {
        dateStyle: 'short',
        timeStyle: 'medium'
      }
    },
    footer: {
      message: '基于 VitePress 构建',
      copyright: 'Copyright © 2026 SoulDungeon'
    }
  }
})
