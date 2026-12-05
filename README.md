# ES2UniPlugin

以太物语 ES² 统一服务端插件（ECOS Terminal） / unified Paper plugin for EtherStories.

Paper 1.21 · Java 21 · `/es2` / `/ecos`

## License

All Rights Reserved. See [LICENSE](LICENSE).

源码可看、可借鉴。不能直接使用、不能商用。

## ECOS 9.5.0

服务端：Paper 1.21.1 / Java 21。配套客户端：[EcosClientUI](https://github.com/EVGA2048/EcosClientUI/tree/ecos-9.5.0-ui) 0.7.0（NeoForge 1.21.1）。

构建：`mvn package`。产物：`target/ES2UniPlugin-1.20.91.jar`。替换旧插件后重启服务器，不同时加载多个版本。

## 界面与协议

`terminal.ui-mode: auto`、`terminal.client-ui.enabled: true` 启用客户端界面，通信协议为 1。
`plugins/ES2UniPlugin/ui.json` 定义布局、主题、动画、音乐和通知；`/ecos uireload` 重新下发配置。
旧版定义自动备份并迁移。无模组客户端使用箱子或书页界面。服务端验证操作、权限与数据。

主页为个人工作区，包含玩家模型、个人信息及 mcMMO 总等级（插件可用时）。
左侧书签为功能入口；子页面保留路由历史。好友、邮件、同步通知交由客户端原版 Toast 队列。

## 音乐

AllMusic 负责播放、费用及队列管理。ECOS 同步曲目、封面、歌词和进度；菜单搜索异步调用 AllMusic API，分页结果通过 SCREEN 下发，点歌请求沿用原有命令校验。未安装新版客户端时保留原输入方式。

## 保险

`municipal.insurance.claim-cooldown-minutes` 默认 1440。保障范围内且符合领取条件的死亡掉落将托管至领取，不再生成同一批掉落物。剩余背包容量不足时允许分次领取，全部领取后结算赔付及冷却。保留原有历史备份与历史待处理申请。
保险记录存储于 `insurance.yml`。维护时应同时备份玩家数据、经济数据和保险记录。
