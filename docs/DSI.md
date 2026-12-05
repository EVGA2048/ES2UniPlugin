# ECOS Definition Sync ID (DSI)

DSI 是 ECOS 界面定义同步标识，用于通过截图快速判断客户端应用了哪一次服务端界面定义发布，以及何时完成更新。它不是客户端 MOD 版本、服务端插件版本或传输校验哈希。

## 1. 显示格式

```text
ECOS v0.9.7 / DSI 061226.1025.0512
                   DDMMYY.N.DDMM
```

| 字段 | 示例 | 含义 | 来源 |
| --- | --- | --- | --- |
| DDMMYY | 061226 | 客户端于 2026-12-06 成功应用定义 | 客户端本地日期 |
| N | 1025 | 服务端累计界面定义发布序号 | 服务端持久化计数 |
| DDMM | 0512 | 该定义于 12 月 5 日发布 | 服务端发布记录 |

日期必须保留前导零。N 为正整数，不补零、不截断、不按日、月或年归零。完整发布日期保留四位年份并在协议中使用 ISO 8601 日期（YYYY-MM-DD），只在底栏省略年份。示例编号不是实际生产版本。

客户端 MOD 版本始终独立显示。中间 N 是 definition revision；整个三段式编号统一称 DSI（Definition Sync ID），不再称 UIR。

## 2. 服务端发布规则

- 初次建立发布记录时 N=1。不根据 Git 提交数量、历史 MOD 版本或其他统计虚构过去的发布次数。
- 成功加载与上次发布内容不同的有效 UI 定义时，N 增加 1，记录服务端本地发布日期。
- 当前实现以最终下发字节的哈希判断内容是否变化；仅调整 JSON 格式或空白也可能产生新版本。
- 相同定义的重复同步、玩家登录、服务器重新启动不增加 N，不更新原发布日期。
- 回滚到不同于当前发布的旧定义属于一次新发布，N 继续增加，发布日期为本次回滚发布日期。
- 定义读取或发布记录写入失败时不得把失败的候选定义标为成功发布。运行中保留上次有效定义。首次启动无有效定义时，现有桥接逻辑尝试发布内置定义。
- 实时业务数据（余额、在线人数、滚动播报的数值、音乐播放进度等）不属于定义发布，不增加 N。仅修改插件业务代码但最终 UI 定义未变化，也不增加 N。

发布记录文件：`plugins/ES2UniPlugin/ui-revision.properties`。

```properties
hash=0123456789abcdef
date=2026-12-05
count=1025
```

以上为示例。文件由 UiRevision 原子替换写入（文件系统不支持原子移动时使用替换移动）。应与 ui.json 一起备份和迁移，不能在正常升级时清空或重建计数。不同服务器各自维护发布序列；不能跨服务器直接比较 N。如果丢失历史发布记录，现有实现无法恢复原计数，不应擅自伪造历史。

## 3. 协议约定

现有协议保持 Protocol 1，UI Schema 2。DSI 不替代协议版本和内容完整性校验。

| 数据包 | 字段 | 用途 |
| --- | --- | --- |
| HELLO | uiVersion | 客户端缓存定义哈希 |
| HELLO_OK | uiVersion | 当前服务端定义哈希 |
| HELLO_OK | revision | 当前发布序号，十进制字符串 |
| HELLO_OK | publicationDate | 当前发布完整 ISO 日期 |
| DEF_BEGIN | version | 此次传输的定义哈希 |
| DEF_BEGIN | revision | 与此次定义对应的发布序号 |
| DEF_BEGIN | publicationDate | 与此次定义对应的完整发布日期 |
| DEF_BEGIN | encodedLength | Base64 传输字符总数，用于真实下载进度 |
| DEF_APPLIED | version | 客户端成功应用定义后的哈希确认（definitionAck 能力） |
| DEF_CHUNK / DEF_END | transfer | 与本次定义传输对应的标识 |

哈希采用 SHA-256 的前 8 字节（16 位十六进制），继续用于缓存比对和内容校验。revision 不应改成 DSI 字符串；publicationDate 不应改成只有四位的日期。三段式 DSI 由客户端组合显示。

示例 DEF_BEGIN 元数据（节选）：

```json
{
  "t": "DEF_BEGIN",
  "version": "0123456789abcdef",
  "revision": "1025",
  "publicationDate": "2026-12-05"
}
```

新客户端通过 HELLO 的 definitionAck 标识支持应用确认；服务端仅在已确认哈希与当前定义不同时重新发送定义。旧客户端使用兼容发送记录。

## 4. 客户端应用规则

- 完整接收、校验并解析定义后，保存定义哈希、服务端序号、完整发布日期及客户端实际应用的本地日期。
- 当 HELLO_OK 的哈希与已缓存定义一致时，可以复用已验证的本地定义并同步发布元数据，不必重新下载全部定义。
- 相同哈希及相同序号重复同步时，保留原应用日期。哈希或序号变化时，记录本次应用日期。
- 客户端缓存按服务器地址隔离，保存在 config/ecos-ui-cache/ 下。不能从其他服务器的缓存推断本服务器的应用日期。
- 接收失败、校验失败的定义不能覆盖当前应用记录。不要以当前系统日期代替每次登录的应用日期。
- 服务端未提供有效序号时显示 `DSI —`；旧服务端仅提供序号、没有有效发布日期时显示 `DSI DDMMYY.N.----`。不得猜测发布日期。
- 已知序号及发布日期应随缓存保存，即使跨年也不得把发布日期年份替换成客户端当前年份。底栏仅展示日月，不能单靠末四位判断跨年时的完整发布日期。

## 5. 诊断示例

| DSI | 解释 |
| --- | --- |
| 051226.1025.0512 | 12 月 5 日应用第 1025 次发布，该版于 12 月 5 日发布 |
| 061226.1025.0512 | 同一版本，另一客户端于 12 月 6 日应用 |
| 071226.1026.0712 | 12 月 7 日应用第 1026 次发布，当日发布 |
| 020127.1027.3112 | 2027 年 1 月 2 日应用第 1027 次发布，服务端发布日期为 12 月 31 日；具体年份以完整发布记录为准 |

同一服务器上，优先比较 N 判断定义发布是否一致，再比较首段判断客户端实际应用日期。首段日期不同不代表定义内容不同。需要严格核对实际下发内容时，再比较定义哈希。

## 6. 开发维护入口

服务端 ES2UniPlugin：

- `src/main/java/com/etherstories/escore/gui/terminal/UiRevision.java`：发布序号及日期的持久化。
- `src/main/java/com/etherstories/escore/gui/terminal/ClientUiBridge.java`：定义加载、发布和协议字段。
- `src/main/java/com/etherstories/escore/commands/ES2UniCommand.java`：`/ecos uireload` 的服务端反馈。
- `src/main/resources/ui.json`：内置界面定义。

客户端 [EcosClientUI](https://github.com/EVGA2048/EcosClientUI/tree/ecos-9.5.0-ui)，在 `src/main/java/com/etherstories/ecosui/client/`：

- `DefinitionRevision.java`：日期和 DSI 格式化。
- `UiCache.java`：按服务器地址保存定义及应用记录。
- `UiClient.java`：握手、传输校验和应用。
- `EcosUiScreen.java`：底栏显示。

Agent 修改 DSI 或同步协议时，必须同时检查两端的兼容性。已有字段不可擅自改变类型或语义。仅调整 ui.json 时通过 `/ecos uireload` 下发，无需更换客户端；修改 Java 渲染或协议实现则需要对应端的新构建。

## 7. 回归检查

至少覆盖以下情况：首次发布、重复下发、跨日登录、重启后计数延续、同日多次发布、回滚后计数递增、旧客户端兼容、旧服务端缺少发布日期、跨年日期格式、传输校验失败不应用候选定义、不同服务器缓存隔离。

服务端构建：`mvn -o -q package`，导航检查：`scripts/test-terminal-session.sh`。
客户端构建与格式检查：`./gradlew build --offline --console=plain -PuiDefinition=../ES2UniPlugin/src/main/resources/ui.json`。客户端已有 UiRuntimeSmoke 格式测试；完整登录及热更新行为仍需游戏内验证。
