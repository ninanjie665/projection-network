# 技术调查与架构报告

rc.3 增量实现与配方查看器支持边界见 [COMPATIBILITY.md](COMPATIBILITY.md)。主面板改为按自身宽度居中；物品操作说明已从悬停移除，完整库存使用80%字号浅灰文字，格子内按k/M/G等缩写。吸收器取消每轮64实体截断，遍历设定范围内全部有效掉落物，继续使用原有组件校验与库存事务。

调查/验证日期：2026-10-21 至 2026-10-22，Windows 11，工程 E:/mymod/projection-network。

## 版本确认

用户指定 Minecraft 26.3、Fabric Loader 0.20.1、Fabric API 0.164.0+26.3。使用本机已安装26.3实例及 Mojang 版本元数据确认 javaVersion.majorVersion=25，client SHA-1=e877b6a07acd633fb3bb475002175cec036e7b87。以Java25编译并实际启动对应客户端和服务端，不能将其他版本启动结果替代验证。

Fabric API与26.3类签名通过已安装对应版本JAR、Gradle依赖和javap核对。26.3使用已公开名称，无Yarn映射步骤；GUI使用 GuiGraphicsExtractor/extractRenderState、Identifier、ValueInput/ValueOutput。鼠标事件使用SDL编号：左键1、右键3；沿用旧版GLFW左键0会使原版按钮不响应，实机回归已经发现并修正。

使用Loom1.17.21和Gradle9.5.0；尝试较新Loom所需Gradle分发下载受当前网络限制，因此未盲目追最新插件。对应构建、服务端生产JAR加载、客户端测试均有日志。Wrapper含官方分发SHA-256：553c78f50dafcd54d65b9a444649057857469edf836431389695608536d6b746。

参考入口：
- https://piston-meta.mojang.com/mc/game/version_manifest_v2.json
- https://maven.fabricmc.net/net/fabricmc/fabric-loader/0.20.1/
- https://maven.fabricmc.net/net/fabricmc/fabric-api/fabric-api/0.164.0%2B26.3/
- https://docs.fabricmc.net/
- https://downloads.gradle.org/distributions/gradle-9.5.0-bin.zip.sha256

以上是核查入口；版本兼容结论以本次实际构建和运行证据为准，不声称所有在线文档都成功抓取。

## 指定参考仓库的调查边界

| 仓库 | 本次访问结果 | 分支/许可证/构建/实现程度 |
|---|---|---|
| https://github.com/Frostbite-time/BeyondDimensions | GitHub API、raw、归档和替代入口访问失败或超时；本次再次请求API仍超时 | **未核实** |
| https://github.com/Dehowy/BeyondDimensions-Fabric | 同上 | **未核实** |

因此不能编造这两个项目的许可证、当前分支、源码路径或Fabric移植完成度；未复制其代码。按任务允许的降级方式，继续使用实际版本Fabric API独立开发。UUID网络、世界级仓库、客户端分页、自动化事务等是本工程自行选择的架构，不能冒充从未读取的参考源码得出的结论。完整参考仓库源码调查仍未完成。

## 本工程职责与源码位置

| 模块 | 源码 | 关键约束 |
|---|---|---|
| 注册/核心/生命周期 | src/main/java/dev/projectionnetwork/ProjectionNetwork.java | 核心创建/重绑个人网络；世界保存事件；退出后清除异常关闭标记 |
| 权威数量账本 | core/Ledger.java | BigInteger、修订号、事务覆盖层、冲突拒绝、checkpoint回滚 |
| 持久化/授权 | storage/NetworkRepository.java | 每server一份；UUID/owner/binding；版本化JSON；原子替换、备份、异常保护 |
| 类型与组件 | storage/ItemKeys.java | 规范化ItemStack.CODEC，数量归一为1，排序JSON键，编解码同组件验证 |
| 玩家存取 | storage/InventoryService.java | 存活/非旁观/关闭其他菜单；36格真实堆叠容量；只交付实际数量 |
| 鼠标交互 | storage/ContainerInteraction.java | 原版carried stack与PICKUP；物品数量/组件摘要拒绝过期点击；关闭/断连/死亡结算 |
| 机器 | machine/MachineBlock.java / MachineEntity.java | 局部有界轮询；目标区块检查；Fabric ItemStorage事务；过滤/方向/权限 |
| 协议 | network/Protocol.java / QueryOptions.java | 服务端归属验证、递增序号、每20tick最多40请求、分页/缓存/排序 |
| 机器配置 | network/MachineProtocol.java / client/MachineScreen.java | 开窗令牌、递增序号、20请求/20tick；所有者/存活/非旁观/同维度/8格/原实体校验 |
| 客户端 | client/ProjectionClient.java / NetworkScreen.java | N键，9×6库存、3×3模板、背包、名称/数量排序；等比缩放输入 |
| 递归合成 | crafting/CraftingService.java | 当前实际RecipeManager；材料选择/递归/循环防护/批次回滚/剩余物 |
| 特殊配方工作台 | crafting/GridCraftingService.java | 精确3×3输入匹配、assemble、getRemainingItems；结果直接入库 |
| 测试 | src/test / src/gametest | 数量/事务/排序JUnit，真实原版服务器GameTest，真实客户端UI操作 |

所有列中相对Java路径均以 src/main/java/dev/projectionnetwork 为基准（首行给出完整路径）。库存不位于机器、玩家物品NBT或单维度方块中；跨维度访问通过同一MinecraftServer仓库实例完成。

## 提交边界与不能承诺的内容

普通存取、吸收与合成在服务端线程串行执行。账本修改按修订号原子提交；合成失败不提交。输出器先用Fabric目标事务尝试insert，按实际accepted扣网络，提交目标；外部commit抛异常时尝试恢复账本。对已验证原版容器成立，不承诺任意第三方事务实现/回调异常都能跨系统回滚。

最新UI采用按需补货：InventoryService.fulfill先模拟背包容量、预留现货，再调用CraftingService.ensureAvailable/ensureGridAvailable补足实际可交付缺口。账本扣料、产物/余量、目标交付准备共享一次事务；全部目标成功后提交并更新背包。UI不暴露手动合成/预览/递归开关和数量输入框。ContainerInteraction按鼠标手势决定一次交付件数，直接使用原版inventoryMenu的carried stack；背包拿放调用原版PICKUP，Shift存入账本。取到鼠标时也先预留现货、补齐缺口，在同一事务后更新持物。关闭包独立于请求限速，关闭、断连、停服以及死亡前会结算本界面活动持物；满包按原版掉落。库存搜索可包含0现货的真实配方产物，查询/查看不扣材料。

文件保存原子替换只保证网络文件自身写入边界，不保证playerdata、区块、实体、网络JSON共同提交。新增session-active标记在异常重启时拒绝继续访问，保留数据等待完整世界恢复，**没有实现自动无损跨文件恢复**。参见RECOVERY.md。

查询缓存按玩家、网络UUID、库存revision、查询/排序参数和RecipeManager实例失效；库存变化仍会重新扫描。客户端只解码当前页图标。单物品组件/消息长度有显式支持边界，无人为库存种类/数量/总量上限。

## 不适用的旧实现假设

- 不引入NeoForge注册、Capabilities、网络或事件API。
- 不使用旧Yarn名字、render方法、旧NBT签名、旧鼠标编号。
- 不用int/long累计网络数量；不将固定槽位容器当成无限仓库。
- 不把单人和mock-player测试解释为真实多人安全认证。
- 不用参考模组的容量概念、终端依赖或维度副本替代本任务要求。

## rc.2配置与资源

机器配置写入方块实体ValueOutput/ValueInput；旧存档默认启用、范围4、每轮64，加载时范围限制在1..8、数量限制在1..64。改变方向写入原版BlockState。过滤由服务器读取真实背包槽位生成精确组件键，客户端不提交物品键，也不消费过滤模板物品。会话在关闭、断连或停服时清除，超过60秒无请求失效。

创造分类使用FabricCreativeModeTab，收录六种方块和物品。1.1.2 的 JSON 模型关联 16×16 像素贴图，方块图标使用同一模型；资源定义由tools/Generate-Resources.ps1重建，像素画由tools/Generate-Art.py（Python和Pillow）重建。没有使用第三方图标或付费图片生成服务。

仓库面板184×304，底部结束于快捷栏下方。成功存取结果和网络编号不再绘制，重复相同错误不会持续刷聊天；服务器暂停保护仍有效。恢复说明参见RECOVERY.md。
