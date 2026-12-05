# ES2UniPlugin

以太物语 ES² 统一服务端插件（ECOS Terminal） / unified Paper plugin for EtherStories.

Paper 1.21 · Java 21 · `/es2` / `/ecos`

## License

All Rights Reserved. See [LICENSE](LICENSE).

源码可看、可借鉴。不能直接使用、不能商用。

## ECOS 9.5.0

服务端：Paper 1.21.1 / Java 21。配套客户端：[EcosClientUI](https://github.com/EVGA2048/EcosClientUI/tree/ecos-9.5.0-ui) 0.9.6（NeoForge 1.21.1）。

构建：`mvn package`。产物：`target/ES2UniPlugin-1.20.97.jar`。替换旧插件后重启服务器，不同时加载多个版本。

## 界面与协议

`terminal.ui-mode: auto`、`terminal.client-ui.enabled: true` 启用客户端界面，通信协议为 1。
`plugins/ES2UniPlugin/ui.json` 定义布局、主题、动画、音乐和通知；`/ecos uireload` 重新下发配置。
旧版定义自动备份并迁移。无模组客户端使用箱子或书页界面。服务端验证操作、权限与数据。

主页为个人工作区，包含玩家模型、个人信息及 mcMMO 总等级（插件可用时）。
左侧书签为功能入口；子页面保留路由历史。好友、邮件、同步通知交由客户端原版 Toast 队列。

## 音乐

AllMusic 负责播放、费用及队列管理。ECOS 同步曲目、封面、歌词和进度；菜单搜索异步调用 AllMusic API，分页结果通过 SCREEN 下发，点歌请求沿用原有命令校验。未安装新版客户端时保留原输入方式。

## 资产恢复

保险用于整合包升级后玩家背包数据覆盖，不改变死亡掉落规则。
更新前停止玩家交易和物品转移，备份完整世界、玩家数据、经济数据及插件数据；执行 `/ecos insurance prepare <batch>` 固定最新历史备份。更新后执行 `/ecos insurance open <batch>` 开放自助恢复，结束后执行 `/ecos insurance close <batch>`。
每份快照仅可恢复一次；恢复要求当前背包无其他物品（ECOS 接入道具除外），默认冷却 1440 分钟。恢复申请、拒绝、频繁申请和结算均写入审计日志。遗留待处理申请及旧版托管物品记录保留在 insurance.yml。

## 审计日志

管理员书签“审计日志”支持最近七个自然日的日期切换、分页及刷新。超过七日的日志自动清理。文件位于 `plugins/ES2UniPlugin/audit/audit-YYYY-MM-DD.log`。
`audit.enabled: true` 启用常规审计；资产恢复审计不受该开关限制。在线管理员通过原版通知或聊天接收申请及频繁申请提醒。


## 地区管理

地区采用 X/Z 多边形，支持 3–128 个顶点及凹多边形；旧矩形地区与领地数据继续有效。管理员从管理控制台进入地区管理，创建或编辑选区后领取测绘工具。右键方块添加顶点，左键撤销，潜行右键闭合，潜行左键清除。ECOS 支持拖动顶点并由服务端校验。传送点从管理员当前位置设置，必须在地区内；公开后玩家可在位置页查看并传送。
命令：`/ecos region begin`、`tool`、`edit <名称>`、`add`、`undo`、`close`、`save <名称>`、`spawn <名称>`、`visible <名称>`、`cancel`。数据保存至 regions.yml，地区操作记录至审计日志。

主页按客户端当地时间显示问候；顶部滚动播报交易额、商店交易额、税收、在线人数与未读邮件。签到采用月历，资产恢复提供只读备份物品槽预览。QuickShop 成交事件实际税额纳入交易日报，不重复估算附加税。

补签券及幸运次数发放支持在线玩家选择、离线玩家名称查询、数量设置与二次确认，发放记录进入审计日志。地区保存时自动闭合并校验多边形；普通背包操作不受终端文本输入状态限制。

UIR 采用 DDMMYY.N.DDMM 格式。N 为界面定义累计发布次数，首次发布为 1，定义内容变更后递增。前六位日期取各客户端成功应用定义时的本地日期，末四位为该定义的服务端发布日期（日月），完整 ISO 日期随步进号下发并持久化。重复下发及重启不递增；回滚到旧内容视为一次新发布。保留 ui-revision.properties 以延续计数，传输哈希独立用于校验。
