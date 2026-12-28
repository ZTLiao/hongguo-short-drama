# 贡献指南（Contributing）

感谢你愿意参与 `hongguo-short-drama`！这是一个面向**协议分析与安全研究**的开源项目。请先阅读下面的约定再动手。

## 行为准则

- 尊重他人，就事论事，不进行人身攻击或歧视性言论；
- 讨论技术，不传播可被用于非法访问、绕过风控或侵犯他人隐私的内容；
- 不提交任何真实的账号凭据、他人设备信息或未授权获取的数据。

## 可以贡献什么

- 算法/协议的**纯算法**实现改进（更准确的字段、更好的兼容性、更清晰的结构）；
- 网页端（`src/main/resources/static`）体验与可访问性改进；
- 测试用例、离线对拍工具（`tools/`）、文档与学术内容勘误；
- Bug 修复与性能优化。

## 不可接受的内容

- 任何绕过官方验证码、风控、付费或访问控制的能力；
- 真实 Cookie / `x-tt-token` / 设备标识 / 手机号 / 用户数据（请先脱敏）；
- 任何方式采集的他人账号数据、第三方闭源二进制、或侵权的资料；
- 与项目目标无关的大体积二进制资源。

## 开发流程

1. Fork 仓库并新建分支：`git checkout -b feat/your-feature`
2. 本地构建与测试（JDK 11+、Maven 3.6+）：

   ```bash
   mvn -B -o test
   ```

   - 需要真实网络与设备画像的用例（`GatewaySmokeTest`、`LoginGatewayTest`）在无环境时会失败或跳过；
   - 真机抓包夹具不入库，缺失时 `RealDeviceOracleTest` 自动跳过。

3. 遵守代码风格：
   - Java 11，4 空格缩进，类/方法保留中文 Javadoc（与现有代码一致）；
   - 前端为原生 HTML/CSS/JS（无第三方依赖、无构建步骤），ES5 语法风格，新增函数需转义用户输入；
   - 新增配置项同步更新 `application.properties`、`config/*.example.json` 与本 README。

4. 提交前请确认：
   - 不新增任何运行期外部进程/模拟器/Frida 依赖；
   - 不伪造签名头与业务数据——缺失的数据请返回 `null` 或 `available=false`；
   - logs/ 与 config 中的真实数据没有进入提交（见 `.gitignore`）。

5. 提交信息建议使用 Conventional Commits 风格：

   ```text
   feat(sign): ...
   fix(login): ...
   docs(research): ...
   ```

6. 发起 Pull Request，说明变更目的、验证方式与影响范围。

## 安全披露

发现安全问题请**不要**直接开公开 Issue，请按 [`SECURITY.md`](SECURITY.md) 的流程私下沟通。

## 许可

提交贡献即表示你同意以 **GPL-3.0** 许可发布你的贡献（与项目当前许可保持一致）。
