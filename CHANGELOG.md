# 更新日志（CHANGELOG）

格式参照 [Keep a Changelog](https://keepachangelog.com/zh-CN/1.1.0/)，版本号遵循语义化版本。
本项目按研究阶段记录变更，日期为北京时间。

## [1.0.0] — 2026-12-28

首个完整版本：纯算法签名 + 全接口 + 网页端 + 登录态闭环。

### 新增 Added

- **网页端**（`src/main/resources/static`）：推荐 / 榜单 / 搜索 / 剧集详情 / 在线播放 / 短信登录 / 我的（个人中心、收藏、追更、历史、钱包），原生 HTML/CSS/JS，无第三方依赖。
- **同源视频流代理** `GET /api/video/stream`：白名单 `*.qznovelvod.com`，透传 Range → 200/206，支持进度条拖动。
- **登录态闭环**：`/api/login/sms/send`、`/api/login/sms/verify`、`/api/login`（BYO 导入）、`/api/login/status`、`/api/login/refresh`、`/api/login/logout`。
- **登录后专属接口**：`/api/me`、`/api/bookshelf`、`/api/subscribe`、`/api/history`、`/api/wallet`（游客调用返回 400）。
- **passport 短信登录纯服务端实现**：`security.snssdk.com/passport/mobile/send_code/v1/?passport-sdk-version=5051455`，表单 XOR(5) hex + 设备公共参数进 POST body，gzip 响应解压；`check_register=0` 才是验证码登录分支。
- **真机对拍测试** `RealDeviceOracleTest`（夹具缺失时自动跳过）与 `LoginGatewayTest`。
- **GitHub 开源规范文档**：`README.md`、`LICENSE`（GPL-3.0）、`CONTRIBUTING.md`、`SECURITY.md`、`CHANGELOG.md`、本文件与截图资产。
- **学术研究论文** `docs/research/ACADEMIC_PAPER.md`。

### 变更 Changed

- `X-Argus` 公式修正为 `base64(le32(X-Khronos))`（此前的 `[K&0xff,(K>>8)&0xff,0x30,0x6b]` 是 MuMu 样本时间戳过拟合）。
- 登录态附加路径扩展为：`search/`、`bookmall/`、`read_history/`、`bookshelf/`、`/reading/user/`、`ugc/person/`、`commentapi/user/`；播放路径保持游客态。
- 文档清理：移除文末无关的生成标记，统一链接与目录结构。

### 修复 Fixed

- **passport 403**：URL 只带 `passport-sdk-version=5051455`（不再把设备 query 拼到 URL），设备公共参数移入 POST body；`check_register` 1 → 0（原先走“换绑手机号”分支返回 1001）。
- 登录页显示账号昵称（原先刷新时序导致显示“当前账号”）。

### 移除 Removed

- 清理运行期无用资产：Frida 客户端/脚本、jadx 反编译产物、设备截图、临时文件等（`logs/` 目录已整体忽略）。

## [0.9.0] — 2026-12-27

- 从 unidbg/Unicorn2 迁移到**纯算法 V5 签名**（`signBackend=pure-algorithm-v04.10.03`），移除运行期原生依赖。
- 新增 `MedusaV5FullEnvelope`（SM3 / hashF13 / xmxor / AesV3V5 / Helios）与 `MetasecClassicHeaders`（X-Argus / X-Gorgon / X-Ladon）。
- 实现 搜索 / 榜单 / 推荐 / 剧集列表 / 播放直链（`multi_video_model`）全链路 `code=0`。
- 设备画像池 `DeviceProfileRegistry`（自注册、轮换、验证标记）。
- 压测脚本 `tools/soak_test.py`，长稳压测 388/388 PASS。

## [0.1.0] — 2026-12-26

- 项目初始化：Spring Boot 骨架、X-Medusa 离线解密工具、PASS 谓词定义与调研台账。
