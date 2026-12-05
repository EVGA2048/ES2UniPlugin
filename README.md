# ES2UniPlugin

以太物语 ES² 统一服务端插件（ECOS Terminal） / unified Paper plugin for EtherStories.

Paper 1.21 · Java 21 · `/es2` / `/ecos`

## License

All Rights Reserved. See [LICENSE](LICENSE).

源码可看、可借鉴。不能直接使用、不能商用。

## ECOS 9.5.0 · UI preview

配套客户端：[EcosClientUI](https://github.com/EVGA2048/EcosClientUI/tree/ecos-9.5.0-ui) 0.5.0。
服务端构建：`mvn -DskipTests package`，产物
`target/ES2UniPlugin-1.20.89-ecos-preview.jar`。测试服替换旧插件 JAR（不要同时保留两个版本），重启。
客户端使用 NeoForge 1.21.1，仅安装 0.5.0 客户端 JAR。

- `terminal.ui-mode: auto`，`terminal.client-ui.enabled: true`，protocol 1。
- `plugins/ES2UniPlugin/ui.json` 是服务端界面文档，schema 2；首次读取 schema 1 会备份为
  `ui.schema1.json.bak`（已有不同备份则另存时间戳文件）并安装新版默认定义。
- 修改 ui.json 后执行管理员命令 `/ecos uireload`，无需重启服或更换客户端 JAR；在线客户端立即更新定义。
- 错误 JSON / 不支持的 schema / 超过 500000 字节会保留上一有效定义；首次启动读取失败使用内置定义。
- 服务端继续生成 SCREEN 数据并验证 ACTION，不允许文档定义任意客户端命令。
- 无客户端模组、强制 plugin 模式或渲染失败继续使用原有箱子/书页视图。

测试清单：有模组与无模组分别进服；/ecos；切页与滚动；ESC/关闭；签到、邮件、转账等原有操作；
打开终端后修改 accent、navigation、columns、motion.page 并 /ecos uireload；
尝试错误 JSON 后恢复；切换 plugin 模式；验证客户端 GUI scale 2/3/4。
实际测试服联机与视觉验证由测试机完成。


### 系统层级 / layout revision 2

首页（应用启动器）、收件箱（邮件、公告）、账户（签名、状态、连接、帮助）是全局入口。
其余应用是独立路由：通讯录、位置、钱包、资产、公共服务、音乐、日历与奖励、装备、探索、互通（ESLink 启用时）、管理控制台（管理员）。
公共服务中直接进入委托、保险、回收与清理投票；交通入口放入位置，PVE 工具移入管理。
旧 overview/social/travel/city/play ID 仅保留兼容映射。
`SCREEN` 新增 trail/root/back，页签可带 count；`app:<id>` 仅能从服务端当前页公布的入口打开，`nav.back` 统一回退。
全局入口重置当前栈；嵌套进入维护最多 32 层，回退恢复分页，重新进入栈内路由会收起中间层。
旧 schema 2 布局首次加载自动备份，保留 theme/motion/window，替换旧分类模板。
业务管理器、数据存储与权限不变；历史导航与旧的临时 GUI 上下文需要测试服联机验证。

### Etharia HUD / visual revision 1

客户端 0.5.0 在 HELLO 声明 hud 能力；旧客户端不受影响。
服务端每 20 tick 读取地区（RegionManager district）、未读邮件数及 ping；
状态变化发送 HUD_STATE，好友上线/离线发送 HUD_EVENT。HUD_CLEAR 清除状态。
好友消息仅发给真实好友且可见该玩家；不支持 HUD 或禁用好友通知时回退聊天。
地区只读取行政地区，不公开私人领地。未读增加触发邮件提醒；不是逐封邮件投递事件。
ui.json 的 hud.enabled/region/friends/mail/sync 可热更新；duration、regionDuration、motion、maxVisible、
margin、labels 控制提示时长、动效和文案。icons 为 action ID 到原版物品注册表 ID 的映射。
旧布局文档备份后增补 hud/icons/visualRevision，不覆盖已有自定义主题与模板。
测试：不开终端跨地区、好友上线/离线、邮件新增、F1、切换世界、退出重进、插件模式、旧客户端；
打开终端观察原版物品图标、未读计数和延迟，修改 hud 配置并 /ecos uireload。


### Window motion

客户端 0.5.0 默认使用分阶段开窗动效：基准线、窗口展开、内容显现；关闭反向播放。
新安装的 ui.json 默认 motion.open=340、motion.close=180、motion.openStyle=sequence。
旧配置保留原本的时长，缺少 openStyle 时仍使用 sequence；可通过 /ecos uireload 调整。
openStyle=simple 为简化展开，open=0/close=0 关闭相应动画。

### Personal workspace and bookmarks

Client 0.5.0 advertises workspace support in HELLO. SCREEN then contains the full permitted bookmark list and, on the home page, a profile with name, signature and ordered field rows. Old clients and vanilla fallback retain their original three global entries and application launcher actions. Bookmarks open existing server routes directly, while nested pages maintain their route history. Admin and ESLink entries are gated on permission and feature availability.
The server document configures shell.navigation=bookmarks, railWidth, bookmarkPull, motion.bookmark, workspace.modelWidth/modelHeight/followMouse/fields. The home template uses the workspace block. Old schema 2 documents are backed up before migrating to this layout. Default opening is simplified to 240 ms.
Personal profile is a snapshot on SCREEN; the client HUD updates unread count, ping and region while the screen is visible. The native entity preview and health bar use the local player entity.


### ECOS AllMusic
The optional MUSIC_STATE packet mirrors song identity, artist, album, artwork URL, requester, queue count, lyrics and playback timing every five ticks. AllMusic remains responsible for audio and existing actions. New clients receive the music block; existing installations migrate the music template and append a compact home block with a configuration backup. AllMusic 4.1.8 source was used as the compatibility target; in-game testing is required.
