# 配方查看器兼容（rc.3）

目标环境：Minecraft26.3、Fabric Loader0.20.1、Fabric API0.164.0+26.3、Java25。

JEI31.16.0.89与MezzConfig0.6.8自动接入，不需要本模组配置开关。正式包不嵌入或强制依赖JEI；JEI通过`jei_mod_plugin`入口加载适配类，没有JEI时不解析这些类。

`NetworkScreen`使用客户端专用`NetworkViewMenu`提供容器界面入口。该句柄不会替换玩家服务器真实`inventoryMenu`，所有物品存取继续通过原有服务器协议。主面板与左工具栏分别向JEI提供缩放后的边界及排除区域；保留原版`extractCarriedItem`渲染钩子供JEI绘制侧栏，真实鼠标持物仍来自玩家库存。

JEI工作台配方的“＋”只提交服务器配方ID。服务器检查权限、序号和实际配方，按形状填写九格，优先选用整个网络中现有的候选材料并保留其组件。这个动作不修改库存。拿取结果仍使用原有服务端按需合成事务；缺料不会部分交付。烧炼、超过3×3及不能由placementInfo排列的动态特殊配方不自动填入。

测试命令：`./tools/Build.ps1 -Tasks @('runClientGameTest','-PtestJei')`。测试依赖从JEI官方Maven仓库解析，普通构建只使用compileOnly API。客户端测试经实际鼠标输入点击JEI配方“＋”，检查返回界面、库存替代材料、材料数量、结果交付、缺料拒绝、关闭持物结算及两种窗口尺寸。另运行不含JEI的客户端回归和生产服务器JAR测试。

截至2026-10-22，EMI官方Modrinth发布列表没有26.3版本（最新Fabric主线为1.21.1）。本版**未实现EMI适配器**，不能用旧版本API编译成功冒充26.3运行兼容。需要26.3对应发行版与API后再实现和实测。

核查来源：

- https://maven.blamejared.com/mezz/jei/jei-26.3-fabric-api/31.16.0.89/
- https://github.com/mezz/JustEnoughItems
- https://api.modrinth.com/v2/project/emi/version
- https://github.com/emilyploszaj/emi

已观察到JEI31.16.0.89在测试世界退出时记录`Cannot encode unpacked recipe`查询历史保存错误；发生于JEI自身历史配置编码，未导致测试或游戏退出失败。投影网络库存与配方转移断言均独立验证通过。
