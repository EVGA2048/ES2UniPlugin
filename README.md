# ES2UniPlugin

以太物语 ES² 统一服务端插件（ECOS Terminal） / unified Paper plugin for EtherStories.

Paper 1.21 · Java 21 · `/es2` / `/ecos`

## License

All Rights Reserved. See [LICENSE](LICENSE).

源码可看、可借鉴。不能直接使用、不能商用。

## ECOS 9.5.0 · UI preview

配套客户端：[EcosClientUI](https://github.com/EVGA2048/EcosClientUI/tree/ecos-9.5.0-ui) 0.2.0。
服务端构建：`mvn -DskipTests package`，产物
`target/ES2UniPlugin-1.20.85-ecos-preview.jar`。测试服替换旧插件 JAR（不要同时保留两个版本），重启。
客户端使用 NeoForge 1.21.1，仅安装 0.2.0 客户端 JAR。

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
