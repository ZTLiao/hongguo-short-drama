# 红果七神头统一分析规格（游客态先行）

> **归档说明（2026-12-27 21:25）**：unidbg / Unicorn2 已从项目彻底移除，生产签名后端为纯算法
> `pure-algorithm-v04.10.03`（`PureMetasecV5Signer` + `MedusaV5FullEnvelope`），最终结论见 §6.22
> 与 `docs/ARCHITECTURE.md`。下文保留逆向过程台账，仅供算法溯源，不再作为运行期架构依据。

> 版本：2026-12-27（红果 7.4.9.32 / versionCode 74932 / MuMu v1 Android 12）
> 方法参考：`taobao-search-unidbg/docs/algorithms/FOUR_HEADERS_SPEC.md` 与 `FOUR_HEADERS_RESEARCH_JOURNEY.md`
> 唯一验收判据：`HTTP 200 ∧ code=0 ∧ 真实业务条目数>0 ∧ 本进程 unidbg 现场签名 ∧ 运行期不依赖 MuMu/frida-server/红果 App`
> 分层顺序：**先游客态（`loggedIn=false`）全接口 PASS，后登录态（cookie/sessionid 叠加）**；两层不得混用判据。
> 架构基准：**以 `armeabi-v7a`（红果 7.4.9.32 唯一原生 ABI）为准**；MuMu x86_64 只是当前无 ARM 真机时的临时取证/测试台，其 ARM→x86 转译与 Intel CPU 指纹不进入最终签名真值与 PASS 判据（见 §0）。

## 0. 架构基准：armeabi-v7a 为准，x86 仅临时测试

| 维度 | 权威基准（armeabi-v7a / 7.4.9.32） | 临时测试台（MuMu x86_64） |
|---|---|---|
| 目标 so | `C:/projects/rea-projects/hongguo-re/libs/armeabi-v7a/libmetasec_ml.so`（APK 唯一 ABI，`RegisterNatives(ms/bd/c/m, a(...), +0x1cd499)`） | 仅用于抓包、A/B、真机签名对照 |
| 签名现场 | `tools/Hg32Probe.java`（`for32Bit()` + Unicorn2）：`0x4000001` init → `0x3000001` 产出新版七神头 | 不把 x86 转译下的 CPU/设备态当真值 |
| 硬件宿主 | 理想为 arm64 真机（原生执行 32 位 ARM 兼容进程，跑的仍是同一 `armeabi-v7a` so） | x86_64 为 ARM→x86 二进制转译，CPU 指纹 `12th Gen Intel(R) Core(TM) i5-12400F` |
| arm64-v8a 资产 | `libs/arm64/`（7.2.5.32）、`src/main/resources/native/arm64-v8a/`（番茄海外跨 app 生产签名器 `MetasecJni`）仅作历史版本对照与跨 app 兜底，**不是 7.4.9.32 七神头基准** | 不混用偏移（`0x27d288` / `0x168c80` 在 7.4.9.32 上崩溃） |
| 设备态真值 | 7.4.9.32 `.msp/.mss/.msf3`、license、`MS.b` 回调表；现有 `capture/msstate_v1/`、`capture/msb_callbacks_v74932.json` 为 MuMu v1 临时样本，待 ARM 真机复核 | 不得升格为最终标准 |

**结论**：七神头现场复现、设备态解密与 PASS 验收一律以 `armeabi-v7a` + 7.4.9.32 为准；`tools/dump_msb_callbacks.py` 等 x86 取证脚本仅作过渡手段。

## 1. 核心结论（对标淘宝「四头 = 同一现场」）

红果 metasec 的「七神头」实际为 8 个安全头：`X-Argus / X-Gorgon / X-Ladon / X-Khronos / X-Helios / X-Medusa / X-Neptune / X-Soter`。它们**不是 8 个独立算法**，而是同一次 `metasec` 签名现场在**同一设备态、同一 URL、同一请求头输入**下同步产出的组合：

```text
url + flatHeaders[]  ──►  ms.bd.c.k3.a(0x3000001, 0, lv, url, flatHeaders[])
                                  │  (同一设备态 .msp/.mss/.msf3 + license)
                                  ▼
          [X-Argus, v, X-Gorgon, v, X-Helios, v, X-Khronos, v, X-Ladon, v, X-Medusa, v]
```

- **事后逐头替换无效**：真机五头组合 A/B 与淘宝「APPENDED→c434→x-sign」耦合结论一致——换一个头就破坏现场自洽，必须现场同源重算。
- **同源原则**：`baseQueryRaw` 的 `aid/device_id/iid/cdid/klink_egdi`、UA、签名输入头、HTTP 实际发送头必须来自同一份 `config/session.json`。
- **输出写出点反推**：不猜算法名，先 hook 写出点。红果 7.4.9.32 的写出点已实测锁定（见 §3）。

## 2. 逐头规格（游客态真机 ground truth）

样本来源：新 MuMu v1（22041211A / Redmi / Android 12）红果 7.4.9.32 自然播放抓包 `capture/mumu1-capture.log`、`capture/vm_replay.sh`。

| 头 | 真机长度 | 形态 / 前缀 | 角色 | 番茄海外 6.8.1.32 跨 app 产出 | `video_model` 门禁 |
|---|---|---|---|---|---|
| `X-Argus` | 8（base64，4B） | `dW4waw==` / `59QN+g==` / `i3Qwaw==` | 短会话 token（新版协议） | 240（旧版长 Argus） | **必需** |
| `X-Ladon` | 8（base64，4B） | `59QN+g==` / `aOKT+g==` | 短签名 token（新版协议） | 48（旧版长 Ladon） | **必需** |
| `X-Gorgon` | 52 | `0404...` | 请求摘要签名 | 52（长度一致，内容不同） | **必需** |
| `X-Helios` | 48 | base64 | 请求/设备摘要 | 48（长度一致，内容不同） | **必需** |
| `X-Medusa` | 1240（视输入） | `cG4wa1gl...` 含 `f6` 标记 | 设备态/请求高熵 blob（新版更长） | 880（旧版） | **必需** |
| `X-Khronos` | 10 | 秒级时间戳 | 时间窗 | 10 | 不敏感（跨 app 可用） |
| `X-Neptune` | 0 | 不发送 | 附加诊断 | 12 | 不敏感 |
| `X-Soter` | 0 | 不发送 | 附加诊断 | 120 | 不敏感 |

**格式差异是决定性的**：7.4.9.32 真机使用 4B 短 `X-Argus/X-Ladon` + 加长 `X-Medusa` 的新版 metasec 协议；番茄海外 6.8.1.32 是旧版 240/48/880 格式。身份切换实验（`tools/probe_identity_ab.py` 把 harness 身份改为 `com.phoenix.read / 74932 / 7.4.9.32 / uid=10041`）产出长度与格式完全不变，证明**门禁在协议版本，不在身份参数、设备画像、gzip/stub 或传输层**。

## 3. 现场写出点契约（7.4.9.32 实测）

真机 `ms.bd.c.k3.a` 与 unidbg 内 `ms/bd/c/m.a` 均为单 native 分发器：

```text
a(IIJLjava/lang/String;Ljava/lang/Object;)Ljava/lang/Object;
  op    = 分发号
  op2   = 子参数
  lv    = 32 位句柄（同一次启动内稳定，如 2814607824）
  s     = 字符串入参（URL 或 JSON 配置）
  obj   = Object 入参（扁平 String[] 头数组 / null）
```

已实测 opcode：

| op | 输入 | 输出 | 作用 |
|---|---|---|---|
| `0x1000000e` | 无 | `Long` 当前毫秒 | 时间回调 |
| `0x10003` | 无 | `/data/user/0/com.phoenix.read/files/.msdata` | 状态目录 |
| `0x1000001` | 6 位哈希键 | 系统属性字符串（`http` / `plugged` / `level` 等） | 环境采集 |
| `0x200000d` | 子号 1/2/3 | 布尔/整数 | 能力开关 |
| `0x3000001` | `s=URL`, `obj=扁平头数组 [k0,v0,k1,v1,...]` | `扁平签名头数组 [X-Argus,v,...]` | **七神头现场写出点** |
| `0x3000003` | `lv` | 设备态数值 | 设备身份 |
| `0x4000001` | `s=license JSON` | `Boolean` / null | SDK init（打开 `.msp` 设备态） |

unidbg 32 位加载红果 7.4.9.32 `libmetasec_ml.so` 已验证：`JNI_OnLoad` 返回 `0x10006`，`RegisterNatives(ms/bd/c/m, a(...), fnPtr=libmetasec_ml.so+0x1cd499)`；补上 `java/lang/Boolean->valueOf(Z)` 与 `MS.b` 全量回调真值后，`0x4000001` init 已返回 `true`。旧版偏移 `0x27d288` / `0x168c80` 在 7.4.9.32 上均崩溃，不可混用。

arm64 侧 `tools/Hg64Probe.java` 已加载 7.2.5.32 `lib/arm64-v8a/libmetasec_ml.so`（md5 `a2b9619c...` 与设备真身一致），`RegisterNatives(ms/bd/c/m, a(...), fnPtr=+0x26e684)`；缺少 7.2.5.32 真机 license/设备态时 `0x27d288` 惰性签名返回 null，属预期缺口，待 arm64 真机采集补齐。

## 4. 逐头 A/B 矩阵（`video_model` 游客态）

基线：新 v1 真机签名严格重放 → `HTTP 200 len 69092`（含 `video_model` / `main_url` / `encrypt_info.spade_a`），证明服务端对该设备不门控。

| 替换组合（在跨 app 8 头基线上） | 响应 |
|---|---|
| 仅 `X-Argus` / `X-Ladon` / `X-Gorgon` / `X-Helios` / `X-Medusa` 单个 | `len 0` |
| `X-Argus+X-Ladon` | `len 0` |
| `X-Argus+X-Ladon+X-Gorgon+X-Helios+X-Medusa` | `len 69493` ✅ 直链 |
| `X-Neptune+X-Soter` | `len 0` |
| 跨 app 8 头原样（含身份切换实验） | `len 0` |

结论与淘宝一致：**必须同一现场同源产出五头组合**，不能事后拼装。

## 5. 游客态实现状态（当前阶段）

`config/session.json` 当前为 `loggedIn=false` 游客态画像（新 MuMu v1）。停止 frida-server 后的纯服务端验收：

| API | 来源 | 签名 | 结果 |
|---|---|---|---|
| `/api/health` | 本地 | 8 头自检 | ✅ |
| `/api/search` | `search/suggest/v` | unidbg 跨 app | ✅ 真实剧集（`search/tab/v` 触发官方滑块 `101144`，不绕过） |
| `/api/rank` | `bookmall/cell/change/v` | 免签 | ✅ 10 条 |
| `/api/recommend` | `bookmall/tab/v` | 免签 | ✅ 6 条 |
| `/api/playlist` | `multi_video_detail/v1/` | unidbg 跨 app + gzip | ✅ 200 集 |
| `/api/playlist/tracks` | `multi_video_model/player/v1` | unidbg 跨 app | ⚠️ 空体，`available=false`（诚实降级） |

`mvn -B test` 6/6 通过。游客态剩余缺口：`video_model` 直链需要红果原生新版七神头。

## 6. 游客态剩余攻关路径（设备态墙）

unidbg 32 位已走通到与参考文档 `zhangbaio/hongguo` 相同的前沿：

1. 真 license（从 `op=0x4000001` 现场捕获）驱动 init → metasec 拼出 bootstrap store 路径 `.msp_f06eb8f4a39e34a99b5513faa6b4527d2e18c498`（= `SHA1("8662")`）；
2. 注入设备 `.msp_092fde7a...` 别名后，metasec 继续读取设备态 `.msp_092fde7a` / `.mss` / `.msf3`，但 `0x4000001` 仍返回 null；
3. 设备态 `.msp` 按未逆出的设备上下文哈希与密钥加密，别名不可直接解密。

两条收口路线：
- **A（离线复刻设备态）**：逆出设备态 hash 输入与 `.msp` 解密上下文，使 unidbg 加载现有设备 `.msp`，现场调用 `0x3000001` 产出新版七神头。
- **B（复刻 `mssdk.zijieapi.com/sdi/get_token` 自举）**：在 unidbg 内把 fresh bootstrap 阶段的 `get_token` 换证桥接到真实响应，自举写出 `.msp` 后再签（参考文档 §11–§12 已定位端点与时序）。

### 6.1 单变量 A/B 台账（armeabi-v7a / `tools/Hg32Probe.java`）

| 变量 | 结果 | 判定 |
|---|---|---|
| 补 `java/lang/Boolean->valueOf(Z)` | `0x4000001` 由 null → `true` | 关键 JNI 缺口，已修 |
| guest inode 由猜测 `655781/655864` → 真机 `4325646/4325814/4326147/4326149` | init 阶段新增 `MS.b(0x1000022)` 两次与 `0x2000001/2` 回调 | **inode 参与密钥/派生**，按 `unidbg-native-emulation` §5 对齐 |
| `MS.b(0x1000022)` 由时序回放 → 按 `obj` 命名空间精确映射（254 条回调全量抓包 `capture/msb_callbacks_v74932.json`） | `8662-0-167774bf...`→`6a944028376361ed`、`8662-0-sdi`→`3e52ee00...`、`de9ecbee...`→`60ca69e9...`、`ftm`/`fst`/`cb_value` 各自稳定 | 0x1000022 是 `(seed, namespace) -> hash` 确定性映射，非时序随机 |
| 移除 `.msp_f06eb8f4...` bootstrap 别名，只喂 native 精确请求的 `.msp_092fde7a...` | native 继续读 `.mss_1f149f2d...`、`.msf3_6c818dea...`、`.msf3_860ee5b3...`，比别名模式多走一整段设备态链 | bootstrap 别名会截断设备态流程，验证态目录必须干净 |
| `0x30001` 响应反射读取修复 | `get_token` 76B protobuf `08a48c90...`（4 次稳定捕获）、`/ri/report` 56B | 路线 B 喂料样本就绪 |

> **勘误（2026-12-27 11:15）**：下文把 `0x9ccca660` 解释为「JNI_OnLoad 写入的 VM 上下文指针」是**错误定性**。精确核对后 `0x9ccca660 = 2630657632` 正是 `tools/Hg32Probe.java` 中 `dispatchSign` 默认传入的**假 `lv` 参数**（`-Dlv` 未指定时）。`+0x2013b0` / `+0x11275c` 的未映射读即 native 直接解引用调用方传入的 `lv`（`[lv+8]`、`[lv+0x18]`），不是 hook 注入污染。正确结论见 §6.2。

**当前精确卡点（历史记录，已由 §6.2 修正）**：`0x4000001` init 稳定返回 `true`，但 `0x3000001` 在 `libmetasec_ml.so+0x2013b0`（Thumb，`0x20315c` 调用）读取 `r1=0x9ccca660` 的 `[r1+8]` 时 `UC_ERR_READ_UNMAPPED`；`0x9ccca660` 不在 so 与任何已捕获 `.msp/.mss/.msf3` 中，说明是未正确初始化/解密的 VM 上下文指针（同一 bad pointer 在 ARM 模式 `+0x11275c` 处也出现）。

定点追踪与因果注入结果：
- 调用链：`+0x118d44 (blx ip, trampoline)` → `+0x2030a4(r2=0x9ccca660)` → `+0x20315c(mov r1, r5)` → `+0x2013b0(ldr r0,[r1,#8])`；`r2` 来自 trampoline 结构 `[r4+8]`。
- WriteHook 对 `0x9ccca660` 的首次写入发生在 JNI_OnLoad 时段（`pcOff=0x1cd4c8` → 栈 `0xe4fff710`），随后经 VM handler（`+0x11275c`、`+0x116fe8`、`+0x10e3bc`、`+0x11330c`）一路传播到 `+0x203514` 与 `+0x2013b0`。
- 诊断 A/B（`-Dpatchptr=0x9ccca660` 把 `+0x2030a4` 入口 `r2` 换成 16KB 零填充堆缓冲）：崩溃从 `+0x2013b0` 读 `[r1+8]` 前移到 `+0x2013c8: ldrb r0,[r0,#0x18]` 读地址 `0x18`（`[[r1+8]]` 为 0）。证明坏值不是单一标量，而是一个**含多层嵌套指针的 VM 上下文对象**，必须由原生设备态初始化路径（`.msp` 解密 / `get_token` 自举）构造，不能靠单点替换伪造。

按 `unidbg-native-emulation` §4「密钥来源优先于解释器怀疑」与 `avmp-vm-execution`「运行 VM + 最小定点注入」，下一步沿 `.msp` 解密入口与 `get_token` 桥接构造该上下文，而非继续猜 VM 分支。

### 6.2 `lv` 句柄来源闭环（2026-12-27 11:15 实测修正）

#### 6.2.1 Java 侧完整交付链（jadx 反编译确认）

```
com.bytedance.mobsec.metasec.ml.MSManagerUtils.init(ctx, MSConfig)
  -> ms.bd.c.i3.c(ctx, u2)                      [classes4.dex]
       -> i3.b(ctx, "metasec_ml")
            -> k3.a(0x1000003, 0, 0, null, applicationContext)
       -> k3.a(0x4000001, 0, 0, u2.toNativeValue(), null)  => true
ms.bd.c.b3 静态单例: a = new ms.bd.c.h5(), b = new ms.bd.c.l2()
ms.bd.c.h5.a(long j): this.a = j; NetworkParams.setAddSecurityFactorProcessCallback(new g5(this))
com.bytedance.frameworks.baselib.network.http.NetworkParams.tryAddSecurityFactor(url, map)
  -> g5Var = sAddSecurityFactorProcessCallback
  -> k3.a(0x3000001, 0, g5Var.a.a, url, flatHeaders[])  => [X-Argus,v,...]
```

`lv` 即 `ms.bd.c.b3.a.a`（`h5.a`），由 native 通过 JNI 回调 `h5.a(J)V`（`a3.b(J)V`）交付的**多层 native 上下文指针**，不是可任意替换的标量。`ms.bd.c.b3.b.b`（`l2.b`）是 Retrofit 拦截器侧的第二个句柄，`0x4000002` 返回的是 `MSManager` 实例句柄（与 `lv` 不同）。

#### 6.2.2 真机 A/B 证据（`tools/probe_lv0_ab.py`）

| 步骤 | 观察 | 判定 |
|---|---|---|
| attach 读取 `b3.a.a` | `2639424352`（每次冷启动变化，位于 `[anon:scudo:primary]`） | native 分配的堆上下文对象 |
| 直接调 `NetworkParams.tryAddSecurityFactor(video_model, map)` | `k3.a(0x3000001, 0, lv=2639424352, ...)` 返回 12 项扁平头数组（真机新版 8 字符短 `X-Argus` / `X-Ladon`） | 现场契约成立 |
| `b3.a.a = 0` 后再调 `tryAddSecurityFactor` | `k3.a` 入口 `lv` 恢复为 `2639424352`，产出同源 12 项头 | **native 在签名路径上自行重建并回调 `h5.a(lv)`** |
| `k3.a(0x3000001, 0, 0, url, headers)` 直接调用 | 立即返回 null | `lv=0` 不被签名入口接受 |
| attach 重置 `i3.d=false` / `i3.e.clear()` 后重跑 `i3.b` + `i3.c` | `i3.c=true`，但 `b3.a.a` 仍为 0；`0x3000003` 返回指针、`0x4000002` 返回 `MSManager` 句柄 | `lv` 交付不在 `i3.b/i3.c` 同步路径内 |

侧证：Frida 17 spawn 模式在这台 MuMu x86_64 上即使不加载任何脚本也会在 `disk_thread` 崩溃（`SIGSEGV fault addr 0x9a71c`），因此无法用 spawn 抓冷启动 `h5.a` 调用栈；改用 attach + 主动重初始化 / `tryAddSecurityFactor` A/B 取证。

#### 6.2.3 unidbg 侧 A/B（`tools/Hg32Probe.java`）

| 变量 | 结果 | 判定 |
|---|---|---|
| 修正 `init_config_v74932.json` 末尾混入的 ` obj=null` | `0x4000001` 仍 `true`，`0x4000002`/`0x3000003` 仍 null | 配置 JSON 不是当前卡点 |
| `-Dinitseq` 补 `0x1000003(MockContext)` + `-Dwarmup` 重复 init | `0x1000003` 仅 `GetMethodID(getPackageName)` 后返回 null；`deliveredLv` 始终 0 | 未触发 native 上下文交付 |
| `-Dgetctx` 调 `0x4000002` / `-Dcallop=0x3000003` | 均返回 null（真机分别返回 `MSManager` 句柄与上下文指针） | native 侧前置状态未建立 |
| `-Dreplayseq` 按真机 254 条回调原始顺序回放 | `0x3000003` 仍 null，`0x3000001` 仍读假 `lv` 崩溃 | 仅回放 `MS.b` 回调不足以自举设备态 |
| `-Dlv=0` | `0x3000001` 立即返回 null、无崩溃 | 与真机一致，证实 `lv` 必填 |

**当前精确定性**：`0x9ccca660` 崩溃是探针喂假 `lv` 的直接后果；真正要解决的是让 unidbg 内 `libmetasec_ml.so` 在初始化/签名路径上原生构造出 `lv` 并回调 `h5.a(J)V`。这条路等价于路线 A（离线复刻 `.msp` 解密与设备态上下文）或路线 B（桥接 `get_token` 自举写 `.msp`），二者都必须在 guest 内产出 native 对象图，不能靠 Java 侧填标量或单点 patch 绕过。

## 7. 登录态分层（2026-12-28 已启动并实测通过，仍不混入游客态判据）

- **真机登录**：红果 7.4.9.32 登录页输入手机号 → `security.snssdk.com /passport/mobile/send_code/v1/` 下发短信 → 输入验证码登录成功（昵称已脱敏，红果号 2259****0390、uid 1246****6640）。
- **凭据落地**：从真机 cookieStore（`/data/data/com.phoenix.read/shared_prefs/cookieStore.xml`）提取 fqnovel.com 域 cookie（sessionid/sid_tt/uid_tt/sid_guard/odin_tt/passport_csrf_token/session_tlb_tag/...），`token_shared_preference.xml` 取 `X-Tt-Token`，经 `POST /api/login` BYO 导入，持久化到未入库的 `config/login.json`。
- **同源要求不变**：登录态与游客态用同一份 profile、同一签名器；登录态只改变 HTTP 实际头（`cookie` + `x-tt-token`）与可调用的接口集合，不污染 `config/session.json`。
- **登录态附加前缀**（`LoginService.LOGIN_PREFIXES`）：`/reading/bookapi/search/`、`/reading/bookapi/bookmall/`、`/reading/bookapi/read_history/`、`/reading/bookapi/bookshelf/`、`/reading/user/`、`/reading/ugc/person/`、`/novel/commentapi/user/`；播放 `/novel/player/*` 保持游客态。
- **登录后专属接口**（游客调用直接 400）：`/api/me`（`/reading/user/info/v`，`uid=req_id` 必须等于登录 uid）、`/api/bookshelf`（`/reading/bookapi/bookshelf/video/list/v`）、`/api/subscribe`（`/reading/user/subscribe/list/v0/`）、`/api/history`（`/reading/bookapi/read_history/list/v`）、`/api/wallet`（`/reading/user/wallet/account/info/v`）。
- **登录态 PASS 判据**：`LoginGatewayTest`（`config/login.json` 存在才跑，否则 Assumptions 跳过）断言 `uidMatches=true` + 昵称非空 + 书架/追更/历史/钱包 `code=0`；同一 `/reading/user/info/v` 登录前后对照：游客 `req_id=374954124252313`、`has_set_avatar=false`、`has_set_username=false`；登录后 `req_id=1246****6640`、`has_set_avatar=true`、`has_set_username=true`、`active_days_7d=7`。

## 8. 脱敏与安全纪律

- 真 license、cookie、device_id/iid/cdid/klink_egdi 均不写入本规格；真值仅存于未入库的 `capture/init_config_v74932.json` 与 `config/session.json`。
- 官方滑块验证码（`101144`）、`get_token` 换证仅限自有设备自有账号的协议复现，不绕过风控、不批量伪造设备。

### 6.3 `lv` 对象图移植诊断（2026-12-27 11:32）

为区分「`lv` 上下文缺失」与「其余签名链缺失」，新增真机现场取证与 unidbg 地址重映射实验：

- `tools/dump_lv_graph.py`：attach 模式 BFS 抓 `b3.a.a` 指向的 native 对象图（400 节点，`capture/lv_graph_v74932.json`）；需绕过 Frida 17 两处 API 变化（`Memory.readByteArray` → `ptr.readByteArray`、`Process.enumerateRangesSync` → `Process.enumerateRanges`），并用 `Java.use('ms.bd.c.b3')` 反射读 `lv`，so 基址由 `adb shell cat /proc/<pid>/maps` 提供（Frida 模块枚举看不到 32 位 so）。
- `tools/dump_lv_at_sign.py`：在 `k3.a(0x3000001)` 现场同步抓「`lv` 图 1200 节点 + 同一次调用的 URL/28 个输入头/12 个输出头」到 `capture/lv_sign_graph.json` 与 `capture/lv_sign_oracle.json`。
- `tools/Hg32Probe.java` 新增 `-Dlvgraph` / `-Doracle` / `-Dtailtrace` / `-Dyield`，把图中 `libmetasec_ml.so` 指针重定位到 guest `module.base`、堆指针重定位到 guest 分配块后送入 `0x3000001`。

结果：
| 变量 | 结果 | 判定 |
|---|---|---|
| 假 `lv=0x9ccca660` | `+0x2013b0` 读 `[lv+8]` 崩溃 | 非法标量 |
| 真机 `lv` 对象图移植（400 节点，10 头 oracle） | 不崩溃，完整跑过 URL 与全部 10 个输入头的 JNI 解析（`+0x203573`/`+0x203587`/`+0x2035ab`/`+0x2035cf`），最终返回 null | `lv` 结构足以通过解引用与输入头采集 |
| 签名现场 `lv` 图移植（1200 节点，28 头 oracle） | 完整跑过 28 个输入头解析（`+0x1ce1d1`/`+0x1ce1e7`），进入 VM 循环（`+0x1ce2xx` 928 blocks）后返回 null | 签名核心已执行，但缺少全局设备态/密钥 |
| 叠加 `-Dreplayseq` 顺序回调回放 | `+0x1d8f94` 读 `0x0` | 顺序回放与移植上下文不匹配，不采用 |
| `-Dyield=200000` 让出 guest 线程 | 无 `get_token` 回调、`deliveredLv=0` | 后台自举线程未在 unidbg 中启动 |

`lv_sign_graph.json` 中仍有 10156 个高地址引用落在 1640 个 1MB 桶内、超出 1200 节点 BFS 覆盖（含其它 so 映射与更深层堆对象），无法逐字重建。结合 `0x4000001` 已 `true` 但 `0x3000003`/`0x4000002` 为 null，可确定：**除 `lv` 外，metasec 全局设备态（`.msp` 解密密钥 / `get_token` 会话态）同样必须在 guest 内原生自举**。路线 A/B 不变，移植图仅作定点诊断，不作为生产路径。

### 6.4 全量 maps 指针重定位 → 7.4.9.32 armeabi-v7a 原生新版七神头产出（2026-12-27 12:04）

- 升级 `tools/dump_lv_at_sign.py` / `tools/dump_lv_at_vm.py` 在签名现场同步写入 `/proc/<pid>/maps` 全量映射（4010 / 6259 条，覆盖 348 个 so），并升级 `tools/Hg32Probe.java` 的 `transplantGraph`：按 so 基址把 `lv` 图中所有已映射 so 指针重定位到 guest 对应模块，堆指针按 1200 节点范围与 4KB 页双级映射。
- **首次产出**：`0x3000001` 在 unidbg 中产出 7.4.9.32 armeabi-v7a 原生 12 项（6 头）新版格式：
  `X-Argus`（base64 8 字符短 token）、`X-Gorgon`（48 hex）、`X-Helios`（48 base64）、`X-Khronos`、`X-Ladon`（8 字符）、`X-Medusa`（加长 base64）。
- **服务端实测**：用任意新 URL（`getnewmsggroupcount/v`）签名后请求，返回 `HTTP 200 code=0 len=203`，证明签名是通用且被服务端接受的，不只是 oracle 重放。
- **单实例稳定性**：`tools/Hg32BatchTest.java` 同一 unidbg guest 连续 8 次签名 `8/8` 成功，约 530ms/次；启动期 guest 内存布局有随机性，通过启动自检重试（不调用 `emulator.close()`，Unicorn2 `nativeDestroy` 在同 JVM 多 emulator 下会 `EXCEPTION_ACCESS_VIOLATION`）解决。
- **生产化**：新增 `src/main/java/com/hongguo/drama/sign/Metasec32Signer.java`，资产内聚到 `src/main/resources/native/armeabi-v7a/`（so + msstate）与 `config/metasec32/`（254 条回调、init_config、lv_vm_graph），`HongguoApiClient` 默认优先使用 armeabi-v7a 原生现场签名，跨 app arm64 仅作降级。`mvn -B test` 6/6 通过，`/api/health` 显示 `unidbg-native-armeabi-v7a`、`newFormatArgus=true`。

#### video_model 播放直链的单变量 A/B 与当前边界

在真机 `mumu1-capture.log` 的 `multi_video_model/player/v1` 原始 URL/14 头/gzip body 上（`x-ss-stub` 完全一致，真机签名重放 `len=72448`），仅把安全头替换为 armeabi-v7a 现场产出（`tools/ab_32_headers.py`）：

| 单头替换 | 响应长度 | 判定 |
|---|---|---|
| `X-Argus` | 72450 | 已通过 |
| `X-Gorgon` | 72533 | 已通过 |
| `X-Ladon` | 72183 | 已通过 |
| `X-Helios` | 0 | **门禁头** |
| `X-Medusa` | 0 | **门禁头** |
| 六头全替换 | 0 | 未通过 |

对比真机与 unidbg32 的 `X-Medusa`：前 20 字节中每个 4 字节字的低字节异或恒为 `0xF1`，其余 3 字节完全一致，说明静态设备密钥正确，但会话掩码不同。64B `get_token` 响应中的 32B 会话令牌在 1200 节点 `lv` 图中不存在，仅存于 native 全局态。unidbg 中 `0x4000001` 未触发 `MS.b(0x30001)` `get_token`（删除 `.msp_*` 与 `-Dinitseq -Dloose -Dwarmup -Dyield` 均未触发），因此路线 B 原生自举仍是解锁 `video_model` 直链的必要一步；`/api/playlist/tracks` 继续保持 `available=false` 诚实降级，不伪造直链。

### 6.5 `X-Helios` / `X-Medusa` 门禁根因的定量化定位（2026-12-27 12:40）

按「同版本真机 ground truth + 单变量 A/B + 因果注入量级」继续攻最后两道门禁，得到以下**证伪与定量结论**：

1. **同会话同步抓取仍不一致**：`tools/dump_lv_at_vm.py` 在同一 `video_model` 签名现场同步抓 1200 节点 `lv` 图 + `/proc/<pid>/maps` + oracle，并同步 `adb pull` 真机 `.msp/.mss` 到 `capture/msstate_sync/.msdata/mssdk/ml/`（`Hg32Probe.resolve()` 要求 `<msRoot>/.msdata/mssdk/ml/` 层级，拉平会读不到任何状态）。用完全同现场的图 + store + 输入头签名，6 头仍与真机不同；`X-Argus` 与 `X-Medusa` 前 20B 的异或掩码为 `4f000000` 周期（仅每 4B 字首字节不同）。
2. **决定性阴性对照：guest 自身两次签名也不一致**：同 guest 配置、同图、同 store、同 URL/头连续运行两次，`X-Argus/X-Ladon/X-Gorgon/X-Helios/X-Medusa` 全部不同，`X-Medusa` 前 20B 异或掩码为 `07000000` 周期，与「真机 vs guest」的 `4f000000`/`66000000`/`42ff0000` 周期**同构**。⇒ 该掩码不是算法实现错误，而是**每进程会话密钥/令牌派生值**；真机由服务端 `get_token` 下发，guest 未做 `get_token` 因而使用自身随机值，服务端无法解密 `X-Helios`/`X-Medusa`，故 `video_model` 返回 `len=0`。
3. **`get_token` 取证与落点**：`tools/probe_token_landing.py`（attach 模式 hook `MS.b(0x30001)`）稳定抓到每次启动的 76B protobuf 响应（`08a48c90810410022802 32 40 <64B token> ...`），`tools/probe_get_token_lr.py` 抓到 native backtrace；但 64B 令牌在回调返回瞬间**不出现在 `.msp/.mss` 文件、不出现在 `libmetasec_ml.so` rw- 段、也不出现在全量 rw- 内存扫描命中**，说明 native 立即消费并派生会话态。
4. **两个因果注入均为阴性**：
   - `tools/dump_lv_at_vm.py` 扩展转储 `libmetasec_ml.so` rw- 全局段（`soData`，401408B）并在 `Hg32Probe.transplantGraph` 中重定位写回 guest `module.base + 0x2cd000`：与 guest 自身 rw- 段差分后仅 120 个语义差异（多为 ART 指针），未发现 64B 令牌；全量注入后 `0x3000001` 返回 null（真实 ART 指针破坏 guest 态），改用 `-Dnosodata` 保留诊断能力。
   - `Hg32Probe -Dinjectgt=true` 在 `0x1000022|...-sdi` 回调点喂入 76B `get_token` 响应数组：触发 `[INJECT_GT]` 后签名返回 null（该回调期望 String 哈希，非 `Object[]`）。
   - 空 store（`/tmp/ms_empty`）+ `-Dinitseq -Dloose/-Dwarmup/-Dreplayseq` 均未触发 `MS.b(0x30001)`：guest 中 `get_token` 由 native 后台自举线程驱动，不在同步 `0x4000001` 路径上。
5. **结论与边界**：`X-Helios` / `X-Medusa` 的**生成算法已由红果 7.4.9.32 `armeabi-v7a` 原生 `0x3000001` 现场完整复现**（与其余 4 头同源产出，6 头均在线）；尚差的是把服务端 `get_token` 下发的 64B 令牌注入 guest 会话态（路线 B 的原生自举/定点注入），使 guest 与服务端共享同一会话密钥。在此之前 `/api/playlist/tracks` 继续 `available=false`，不伪造直链。

### 6.6 时间戳耦合与 X-Medusa 长度缺口（2026-12-27 13:00）

1. **掩码定量分解**：固定 guest 配置连续采样，`X-Argus` 首字节恒等于 `X-Khronos & 0xff`（`argus0 ^ (khronos & 0xff) == 0x00`），`X-Medusa` 前 20B 每 4B 字首字节恒为 `(khronos & 0xff) ^ 0x05`；真机 vs guest 的 `4f000000` / `7d000000` / `07000000` 周期异或掩码全部等于双方 `X-Khronos` 低字节异或。⇒ 此前观察到的「会话掩码」至少包含一个**每秒递增的时间戳分量**，不是纯随机会话密钥。
2. **确定性时间控制**：`Hg32Probe` 新增 `-Dfaketime=<unix_sec>`，通过 `FakeTimeEmulator` / `FakeTimeSyscallHandler` 覆写 `currentTimeMillis()` 与 `clock_gettime(CLOCK_REALTIME)`（注意 `createSyscallHandler` 在 `super()` 构造期间调用，必须用静态字段传参）；native 实际走 `so+0x1cfa30` 的内联 `svc #0`（`__NR_gettimeofday=78`）。
3. **单变量结论**：仅对齐时间戳不能解锁 `video_model`——把 `X-Khronos` 纳入旧抓包替换集、或构造当前时刻全新请求，均仍返回 `len=0`。真机 `X-Medusa` 长度稳定 928–951B，guest 稳定 818–823B，**跨会话恒定差 110–130B**，与 64B `get_token` 令牌 + 加密封装开销量级一致；`-Dreplayseq` 回调顺序回放不改变长度（819/823B），排除回调顺序因素。
4. **收窄后的根因**：`X-Helios`/`X-Medusa` 的生成算法已由原生 `0x3000001` 现场完整复现，时间分量已量化；剩余缺口是 64B `get_token` 会话令牌对应的 ~120B 状态块未进入 guest。路线 B 的最终落点仍是把该 76B 响应交付给 native 会话态写入点。`/api/playlist/tracks` 保持 `available=false`。

### 6.7 全局会话态定性与 `get_token` 消费链（2026-12-27 13:20）

1. **`-Dfullinit` 阴性**：按 `i3.c()` 顺序在 guest 内主动调用 `0x1000003 → 0x2000001(reportHost) → 0x4000001`，前两者均返回 `null`、`0x4000001` 仍为 `true`，未出现 `MS.b(0x30001)`。syscall 全量统计确认 `JNI_OnLoad` 期确有 3 次 `bionic_clone` 原生线程创建，随后阻塞在 `futex`，但从未走到 `get_token` 请求。
2. **原生栈回溯修正**：`Hg32Probe -Dcallstack` 在 `MS.b` 回调处读取 guest SP 向前 512B 扫描模块地址，得到真实 JNI 调用链 `so+0x1cd5e3 → so+0x1cd5e3` 上游帧（`0x1000000e` 来自 `so+0x1d6b79` 线程入口）；此前 `-Dcallertrace` 的 `lr=so+0x1cd661` 是 JNIEnv stub 的误导性返回地址。反汇编 `0x1cd50c`/`0x1cd640`/`0x1cd65e` 确认为 JNI 调用 wrapper。
3. **X-Medusa 全局恒长与分块结构**：真机 `mumu1-capture.log` 全部接口（含 `app_log`、`video_model`、`client_report`）的 `X-Medusa` 解码长度恒为 **925–929B**，与具体业务接口无关 ⇒ 它是**全局会话/risk blob**，不是请求相关签名。对比真机 951B 与 guest 823B：前 24B（6 个 4B 字）的低 2B 完全一致，高 2B 异或恒为 `eb 05` 周期；第 24B（word 6）起密文完全发散，尾帧同构（`??ff ??ff`）。⇒ 缺失的 ~102–128B 在 word 6 之后的加密会话载荷区。
4. **64B token 不在静态资产中**：`get_token` 76B protobuf 的 `32 40 <64B>` 令牌及其 SHA256/MD5/SHA1 在 `lv_vm_graph.json` 的 1200 节点 + 401408B `soData` 中均无命中；真机 `probe_get_token_consumer.py` 的 ACCURATE backtrace 全部落在 MuMu `libndk_translation` 的 JIT 匿名段（`[anon:Mem_0x20000000]`），无法直接映射到 ARM32 so 偏移。
5. **soData 与扩展图注入均为阴性**：`Hg32Probe -Dstrictsodata`（只搬运可验证重定位指针与纯标量，未知指针保留 guest 原值）与 4000 节点全种子图（`tools/dump_lv_at_vm_full.py`，以 `libmetasec_ml.so` rw- 段全局指针为额外 BFS 种子，抓到 4000 节点 + 952B oracle）在 guest 中仍返回 `null`。`-Dfaketime` 对齐 oracle `X-Khronos` 也导致 `X-Neptune` 错误/签名失败。
6. **当前边界**：`X-Helios` / `X-Medusa` 算法已在线，剩余缺口是真实的会话密钥/令牌状态注入，不是时间或回调顺序。生产服务 `mvn -B test` 6/6 通过（NO_FRIDA），`/api/playlist/tracks` 继续保持 `available=false`。

### 6.8 `X-Helios` / `X-Medusa` 精确头部公式与 `0x30001` 消费链（2026-12-27 13:40）

对 `mumu1-capture.log` 全部 66 条真机签名 + guest 同现场签名做逐字节统计，得到**已证实的精确结构**：

1. **`X-Argus`（4B）**：`le32(K)`（4B base64），其中 `K = X-Khronos`。
   > **2026-12-28 真机修正**：本节原记录 `[K & 0xff, (K >> 8) & 0xff, 0x30, 0x6b]` 是对 MuMu 样本时间戳第 3 字节恰为 `0x30` 的过拟合；Android 13 真机（K=`0x6b3203aa`）抓包 `X-Argus` 解码为 `aa 03 32 6b` = `le32(K)`。生产 `argus74932()` 已改为 `le32(ts)`，`RealDeviceOracleTest` 固化。
2. **`X-Medusa` 前 24B（6 个 4B 字，真机 66/66 与 guest 逐字节一致）**：
   - 字 `i=0..4` 的低 16 位 = `(K & 0xffff) ^ C_i`，高 16 位 = 常量 `TAG_i`：
     `C = [0x0005, 0x4b2d, 0x7549, 0xb53f, 0x6d22]`，
     `TAG = [0x306b, 0x7fa1, 0x3d28, 0x9e47, 0xfc3d]`（小端字节序 `30 6b / 7f a1 / 3d 28 / 9e 47 / fc 3d`）。
   - 字 5 = 2B 每请求随机值 + 常量 `0x0001`。
   - 因此 `X-Medusa[0] = X-Argus[0] ^ 0x05`，且 5 个时间戳字共享 `K & 0xffff`；此前记录的「前 20B 高 2B 异或 `eb 05` 周期 / 低 2B 一致」是上述公式在两时间戳差下的特例。
3. **`X-Helios`（36B）**：66 个真机样本 36 个位置均无恒定字节、同一 `X-Khronos` 下 4–5 个请求产出 4–5 个不同值 ⇒ 每请求独立加密令牌；guest 原生 `0x3000001` 产出同为 36B，长度/随机性一致。
4. **`X-Medusa` 载荷**：真机 923–929B（字 6 起 899–905B 加密载荷），guest 818–824B（字 6 起 794–800B）；恒定差 ~104B 全部位于加密会话载荷区。单文件 A/B 用最新 `.mss_4426...`（33620B→105362B 安装应用风险列表）替换稳定 store，guest 长度仍为 822/823B ⇒ **排除风险列表增长为长度差来源**，确认缺口是 `get_token` 会话态。
5. **`MS.b(0x30001)` 原生 HTTP 构造/消费链（静态反汇编定位）**：
   - `0x1cc7fc ldr r0, [pc,#0x1d8]` 加载字面量 `0x30001`（位于 `0x1cc9d8`），`0x1cc804 bl #0x1cd50c` 调用 native→Java `MS.b(0x30001,0,0,0,0)`；
   - `0x1cc600` 是该链唯一包含 `0x30001` 的函数，其唯一调用者为 `0x1c248c`（`0x1c23a0` 的 fallback 分支）；`0x1c23a0` 共有 7 个上层调用者（通用 HTTP 入口）；
   - `0x1cc7fc` 之前由 `0x1cc9e8`（从 `[cfg+8]` 激活固定 `mssdk.bytedance.com` URL 前缀）与 `0x1cc7a4..0x1cc7f6` 的 vtable 调用构造请求；`0x1cc814` 通过 vtable `[r0+0x2ac]` 消费 `MS.b` 返回的 `Object[]{200, byte[76], 0}` 会话令牌；
   - guest 中 `0x1c23a0 / 0x1cc600 / 0x1cc7fc` 在初始化与签名期间 **0 次命中**（`-Dtraceaddr` 证实），`-Dfullinit` 的 3 个 `bionic_clone` 线程阻塞在 futex。
6. **主动自举诊断**：`Hg32Probe` 新增 `-Dcallgt`（合成 libc++ SSO std::string + `Config{+4=1,+8=1}` 调用 `0x1c23a0`）与 `-Dgtinject`（在 `handleMS` 对 `op=0x30001,s=null` 返回 `msb_callbacks_v74932.json` 第 102 条 76B protobuf）。实测可推进到 `0x1cc744`（HTTP 请求对象已创建），但在 `0x1ce5d4 → 0x1ce512` 的 vtable 调用处因合成上下文返回 -1，尚未抵达 `0x1cc7fc`。
7. **配对快照阴性对照**：`tools/dump_lv_at_vm_paired.py` 在 `0x3000001` 现场同时抓 3500 节点图 + oracle + 真机 msstate，guest 仍 `[SIGN] null`；新版 msstate 与稳定 `config/metasec32/lv_vm_graph.json` 不兼容。

**结论**：`X-Helios` 与 `X-Medusa` 的**头部格式、时间戳公式与原生现场已完整逆出**；剩余唯一缺口是让 guest 原生 `0x1cc600 → MS.b(0x30001)` 链真实运行并消费 76B 令牌，以取得与服务端一致的会话密钥。`/api/playlist/tracks` 继续 `available=false`，不伪造直链。

### 6.9 路线 B 原生 `get_token` 链闭环与同会话匹配对因果 A/B（2026-12-27 14:38）

**1. ByteDance 字符串句柄布局勘误（突破 `-Dcallgt` 卡点）**

反汇编 `0x1ee2a0` 的 `ldr r0,[r5]; ldrd r2,r1,[r0,#8]` 证实句柄缓冲布局为：
- `buf[0]` bit7=1 → 长串路径；
- `[buf+8]` = **长度**（进 `r2`），`[buf+12]` = **C 字符串指针**（进 `r1`），随后 `0x2a113e(r0=dest, r1=cstr, r2=len)`。
此前 `allocStdString` 将 `[+8]` / `[+12]` 写反，导致 `r1=0x1b` 被当作指针解引用（`UC_ERR_READ_UNMAPPED`）。修正后控制流顺利越过 `0x1cc75a`、`0x1cc77e`。

**2. `0x1cc600` 合成上下文的两个硬约束**

- `0x1c248c` 传入 `stack0` 经 `0x13d9c0` 拷贝为 `sb`，`[sb]` 在 `0x1cc788` 被当作 ByteDance 字符串句柄读取 ⇒ `stack0[0]=s0`（合法 gtUrl 句柄），且 **`stack0[4]` 必须为 0**（`0x13d9e8` 若非 0 会 `ldr r1,[stack0[4]]` 当引用计数指针，触发未映射读）。
- `callGtNetwork` 的 `cfg{+4=1,+8=1}` 与 `s1/s2/s3` 字符串句柄用于 `0x1cc9e8` 激活固定 `https://mssdk.bytedance.com` 前缀分支。

**3. guest 原生 `get_token` 链首次完整执行**

```text
0x1c23a0(lv, s1="https://mssdk.bytedance.com", s2="8662-0-sdi", s3="7.4.9.32", stack0[0]=s0)
  └─ 0x1c248c → 0x1cc600
       ├─ 0x1cc9e8(sb, lv)              // 激活 mssdk.bytedance.com 前缀
       ├─ 0x1cc75a / 0x1cc77e / 0x1cc796 // 构造 URL
       ├─ 0x1cc7fc ldr r0,=0x30001
       ├─ 0x1cc804 bl 0x1cd50c          // MS.b(0x30001,0,0,s="https://mssdk.bytedance.com",obj=[10B"8662-0-sdi",gtUrl,"t=0;n=0"])
       ├─ 0x1cc814 vtable[0x2ac]        // 消费 Object[]{200, byte[76], 0} => 3
       └─ 0x1cc838 vtable[0x2b4]        // 解析 76B 响应 => 200
⇒ [MS_DISPATCH] r0=0x30001, [CALLGT] ret=200
```
`Hg32Probe` 新增 `-Dgtpair=<json>`：把同会话 `get_token` 请求体（964B）与响应（76B）作为**匹配对**同时写入 `obj[0]` 与 `MS.b` 返回值；`-Dgtinject` 放宽为所有 `op=0x30001` 生效并打印 `[GT_OP]`/`[GT_OP_ITEM]`。

**4. 严格同会话四元组与因果 A/B**

`tools/dump_lv_at_vm_paired.py` 升级为同时 hook `MS.b(0x30001)` 与 `k3.a(0x3000001)`，在 `get_token` 76B 落盘后以同一 `lv` 合成 `video_model` 签名并同步拉取 `.msp/.mss`，得到严格同会话四元组：
- `lv_vm_paired_graph.json`（`lv=0xa95ffb50`, 1200 节点, 5523 maps）
- `lv_vm_paired_oracle.json`（video_model URL + 28 输入头 + 12 输出头，`X-Medusa` **933B**）
- `lv_vm_paired_gt.json`（`req=964B`, `resp=76B`）
- `msstate_paired/`（同刻状态）

因果注入结果（guest armeabi-v7a 原生 `0x3000001`）：
| 组合 | X-Medusa 长度 |
|---|---|
| `msstate_v1 + lv_vm_graph.json` 基线 | 820–824B |
| 基线 + 10:20 旧 76B token（`-Dgtinject`） | 823–824B |
| 基线 + 14:27 同会话匹配对（964B req + 76B resp, `-Dgtpair`） | 820B |
| `msstate_paired + lv_vm_graph.json` + 同会话匹配对 | 824B |
| 同会话 `lv_vm_paired_graph.json + msstate_paired + 匹配对` | `[SIGN] null`（8/8） |

**结论**：同会话匹配 `get_token` 请求/响应已经被 guest 原生链完整消费并返回 200，但 `X-Medusa` 仍停在 820–824B、未出现真机 933B 的 ~104B 额外载荷 ⇒ **缺失的不是 76B 令牌载荷本身，而是设备/TEE 绑定的原生会话密钥态**（或由原生后台线程累积并写入 `libmetasec_ml.so` rw- 全局区的风险态；真机 soData 注入因含 x86_64 ART/heap 指针会破坏 guest，不可直接搬运）。已排除时间戳、回调顺序、风险列表、令牌载荷四项变量。

游客态 6/6 PASS 不受影响；`/api/playlist/tracks` 继续 `available=false`，不伪造直链；登录态继续后置。

### 6.10 14:48 断点续作：同会话 64B 令牌真实落点闭环与 ~104B 缺口终判（2026-12-27 14:55）

上次会话在 14:48 给 `tools/Hg32Probe.java` 加 `-Dlvpatch` / `locateToken` / `wrtrack` 时留下未实现方法 `pickGtCallback(String)` 导致 `javac` 失败，实验链中断。本次补齐并修正三处探针缺陷后闭环：

1. **探针修复**：
   - 新增 `pickGtCallback(s)`：按 `MS.b(0x30001)` 的 `s` 在 254 条回调中精确匹配 `get_token` 样本（#102），用于 `-Dgtinject` 无 `-Dgtpair` 时的回退；
   - `-Dgtpair` 优先于 `cbByKey`：此前 `-Dcallgt` 命中 `cbByKey` 的旧会话 76B（32B token）响应，导致 14:27 同会话 64B token 从未真正进入 guest；修正后 `[GT_INJECT] op=0x30001 -> paired get_token 76B`；
   - `locateToken()` 由 1MB 整块 `mem_read` 改为 4KB 逐页扫描（跨未映射页时原实现整块跳过），并用 `gtPairResp[12..20]`（64B token 首 8B）优先匹配，修复 `[LOCTOK] not found`。
2. **落点实测**：同会话 `lv_vm_paired_gt.json` 的 76B 响应（`08a48c90810410022802324054cae4ba...`）逐字节落到 guest 堆 `0x128c9190`，ByteDance 字符串句柄 `tokHolder=0x121a25a0`（`[buf+8]=76, [buf+12]=0x128c9190`），`[TOKPTR]` 捕获 2 处引用，原生 `0x1cc838` 消费返回 200。
3. **因果 A/B（全部阴性）**：
   | 组合 | X-Medusa 解码长度 |
   |---|---|
   | 基线 `msstate_v1 + lv_vm_graph.json` | 818–824B |
   | `callgt + gtpair + gtinject`（64B 令牌真实落点，不 patch） | 821–825B |
   | `+ -Dlvpatch=14:HOLDER`（旧会话 32B token 句柄） | 823B |
   | `+ -Dlvpatch=14:HOLDER`（同会话 64B token 句柄） | 2/2 null / X-Neptune |
   | `lv_vm_paired_graph.json + msstate_paired + 匹配对 + lvpatch=14:0,18:0` | 3/3 null |
   | 端到端新鲜 `video_model` POST（`tools/probe_gt_videomodel.py`） | `HTTP 200 len=0` |
4. **终判**：~104B 缺口既不是 76B/64B 令牌载荷，也不是令牌句柄在 `lv+0x14` 的指针、时间戳、回调顺序或风险列表；剩余唯一解释是 guest 无法复现的真机后台线程/TEE 绑定原生会话密钥态。`X-Helios` / `X-Medusa` 头部格式与原生现场已闭环，但 `/api/playlist/tracks` 继续 `available=false`，不伪造直链。
5. **稳定性治理**：`Metasec32Signer` 新增 `hongguo.sign32.max-signs-per-guest`（默认 300）与 `retiredGuests` / `guestSignCount` 观测，在 Unicorn2 `exec.c:837` 映射段断言前轮转 guest（不显式 `close()`）；新增 `tools/run_server_supervised.sh` 做进程级异常退出自动重启。

### 6.11 16:20 续作：三个新候选假说证伪与进程级轮转缺陷修复（2026-12-27 16:26）

**1. 新增阴性对照（均不构成 ~104B 缺口根因）**
| 假说 | 实验（单变量） | 观测 | 结论 |
|---|---|---|---|
| H5：回调表 #205 的 112B 令牌（`/pilvinen/v1/sseelfk/haku`，含 100B 载荷）才是决定 Medusa 长度的会话令牌 | `-Dgtpair=gt_pair_205_112B.json -Dcallgt -Dgtinject` 替换 76B `get_token` 匹配对 | `[CALLGT] ret=200` 但 3/3 `X-Neptune -10` / `[SIGN] null` | 证伪：112B 属不同子协议，与 `0x1cc600` 链不兼容 |
| H6：稳定基线 `lv_vm_graph.json` 缺 `soData`（native rw- 全局段），补入真机 401408B `soData` 可带会话密钥态 | `capture/lv_vm_graph.json`（1200 节点 + soData）三模式 `-Dnosodata` / `-Dstrictsodata` / 默认全量 | 三模式均 `[SIGN] null` | 证伪：该图自身在 guest 不可用，无法验证 soData 增益 |
| H7：两份真机 `soData` 差分中的非常量字节为随机会话密钥 | 差分 `capture/lv_vm_graph.json` 与 `lv_vm_full_graph.json` 的 401408B `soData` | 17660 差异字节集中于 24 个连续区，全部为 ASLR 指针高位漂移（`0x06..`→`0x07..`），无独立密钥块 | 证伪：真机会话密钥不在 so rw- 段 |

**2. 发现并修复既有稳定性治理的真实缺陷（实质性工程修复）**
- 新增 `tools/RotationSmokeTest.java` 对 14:55 实现的「单 guest 300 次轮转」做压测（`maxSignsPerGuest=10`，25 次签名）：前 10 次全部有效（Medusa 817–828B），第 10 次触发轮转后，**同 JVM 内新建 guest 的 `openStableGuest` 8/8 自检失败**（`0x3000001` 返回 `ret=0`），进程随后永久失效。
- 根因：Unicorn2 禁止显式 `emulator.close()`（`nativeDestroy` 在同 JVM 崩溃），旧 emulator 无法释放；共存的旧实例污染 Unicorn2 全局 JIT，导致新 guest 全部产出空签名。因此「同 JVM 轮转 guest」不可行，轮转必须发生在**进程级**。
- 修复：`Metasec32Signer` 达到 `maxSignsPerGuest` 时置 `ready=false`、以 `rc=2` 结束进程（看护脚本 3s 后拉起干净 JVM）；连续失败 8 次以 `rc=3` 退出；新增 `hongguo.sign32.restart-on-rotation=true` 与 `consecutiveFailures` 观测，`init-retries` 默认 8→4 以减少启动期废弃 emulator 累积。`tools/run_server_supervised.sh` 注释同步。
- 实测验收：3 轮 × 10 次签名全部有效（Medusa 817–828B），每轮第 10 次干净退出 `rc=2`；`mvn -B test` 6/6 PASS；看护脚本重启生产服务后 `/api/health` 为 `unidbg-native-armeabi-v7a`、`restartOnRotation=true`、`initAttempts=2`；5 项 REST PASS，`/api/playlist/tracks` 继续 `available=false`。

### 6.12 16:40 输出写点倒推：`X-Medusa` 生成函数区间与 112B 长度寄存器定位（2026-12-27 16:42）

首次按 `app-algorithm-triage` 方法从**输出写点**倒推（而非继续输入侧盲 A/B），在 `tools/Hg32Probe.java` 新增 `-Dwrdump` / `-Dmedusawatch` / `-Dwrreg` 写事件转储与写点寄存器采样，闭环如下：

1. **输出缓冲区与五段构造**：`X-Medusa` 输出缓冲为 `0x1346ba80`（本 guest 布局），由 5 个 PC 顺序构造（写事件存 `capture/wr_sign2.txt`）：
   | 阶段 | PC | 写事件 | 作用 |
   |---|---|---|---|
   | ① | `0x120a1884`（libc memset） | 206×4B，+0..+820 | 输出缓冲清零 822B（**非拷贝密文**） |
   | ② | `0x12370942` | 1B，+821 | 尾字节 |
   | ③ | `so+0x29ee80` (`0x1245ee80`) | 8B+8B+4B，+0..+19；8B+8B+4B+1B，+800..+820 | 写 5 个 TAG 头字与尾部 |
   | ④ | `so+0x29ee90` (`0x1245ee90`) | 2B+1B+1B+1B，+20..+24 | 2B 每请求随机 + `0x0001` |
   | ⑤ | `so+0x29f290` (`0x1245f290`) | 99×8B，+25..+800 | 将源缓冲密文拷入载荷区 |
2. **长度寄存器与源缓冲实测**（`-Dwrtrack -Dwrreg=0x1245f290`，日志 `capture/wrreg_src2.log`）：循环首次命中 `r0=0x1346ba99`（输出 +25）、`r1=0x1346b704`（源缓冲）、**`r2=0x318`（792B 剩余长度，每步减 4）**、`r7=0x3f9c91`、`r8=0x404`、`r9=0x19`、`lr=so+0x1e0d91`。源缓冲 dump 显示 `+0x0..+0x318` 为完整高熵密文，`+0x318..+0x340` 衰减，`+0x340..+0x380` 全零，`+0x380` 起即输出缓冲的 TAG 头字；源缓冲是 guest 现场新分配堆页（位于 `guestLv=0x12c24000` 的 1200 节点图和 1663 野页范围之外），**不在真机 `lv` 图中**。
3. **112B 缺口精确收敛**：真机 `X-Medusa` 933B vs guest 821B 差 112B = **14×8B**，对应源缓冲 904B vs 792B（循环初值 `r2` 应为 `0x388` vs `0x318`）。缺口不是输出格式、不是长度参数被截断、也不是真机 `lv` 图搬运丢失，而是 `so+0x29ee80..0x29f308` 区段在 VM 现场生成源缓冲时就短了 112B；源缓冲长度由 guest 无法复现的设备/TEE 会话密钥态决定。`-CodeHook` 直接挂该区段会因 Unicorn2 TB 缓存扰动导致签名失效（`X-Neptune`/null），故寄存器采样必须走 `-Dwrreg` 写 hook。
4. **后续唯一坐标**：若要继续攻关，应在 `so+0x29ee80..0x29f308` 上游追踪 `r2=0x318` 与源缓冲 792B 的分配/生成写点，而非继续替换令牌或 store 文件。`/api/playlist/tracks` 仍保持 `available=false`，不伪造直链。

### 6.13 16:55 上游写点闭环：ARM 模式 NEON memcpy、198→226 个 4B 词表与 ABI 证伪（2026-12-27 16:55）

**1. 反汇编架构修正**：`so+0x29ee80..0x29f308` 为 **ARM 模式**（非 Thumb；此前按 Thumb 反汇编得乱码；运行期 dump `capture/rt_so_sign.bin` 与磁盘镜像在 0x29ee40..0x29f400 完全一致，不存在运行期解密）。真实指令：
- `0x29ee80`: `vld1.8 {d0},[r1]!; vst1.8 {d0},[ip]!` ×4（32B TAG 头字拷贝）；
- `0x29ee90`: `tst r2,#4; ldrne r3,[r1],#4; strne r3,[ip],#4`（尾部）；
- `0x29f290`: `pld [r1]; pld [r1,#0x40]; pld [r1,#0x80]` 起的 NEON 64B 块拷贝循环；
- `0x29f2ec`: `vst1.8 {d0,d1,d2,d3},[ip:0x40]!; vld1.8 {d0,d1,d2,d3},[r1]!; vst1.8 {d4,d5,d6,d7},[ip:0x40]!`；
- `0x29f308`: 8B 尾块 + `ands r2,r2,#0x3f; pop {sl}`。
`r2` 每 8 次 8B 写减 0x40，与初值 `0x318 (792)` / 99×8B 写精确吻合。

**2. 上游源缓冲生成链（按 `capture/wr_sign2.txt` 写事件时序）**：
| 缓冲 | 地址 | 长度 | 写入 PC |
|---|---|---|---|
| 上游会话 blob | `0x1346b047` | 721B 高熵密文 + 0x2d5..0x338 零/`Jarcq0` + 0x339 URL | `0x122d2ec4`（VM 分发器 1B 写，721 次）；`0x120a1884` memset |
| 序列化词表（源） | `0x1346b704` | 792B = 198×4B | `0x120a1884` memset 198×4B + `0x122d330c` 61×4B + `0x1245f2ec` 88×8B（`-Dwrreg=0x1245f2ec` 实测 `r1=0x1346b047, r2=0x28e(654)`）+ `0x1245f308` 8×8B + `0x1245ee88/90` + `0x12370942` |
| X-Medusa 输出 | `0x1346ba80` | 821B | `0x120a1884` memset + `0x1245ee80/ee90` TAG/随机 + `0x1245f290` 99×8B（`-Dwrreg=0x1245f290` 实测 `r1=0x1346b704, r2=0x318`） |

词表中 `0x122d330c` 的 4B 值与 `0x1245f2ec` 的 8B 值交错构成 4B 对齐序列化表；词表非简单 memcpy，而是 VM 字节码对 `0x1346b047` 会话 blob 的序列化变换。

**3. 112B 差额的词表解释与 ABI 证伪**：
- guest 源表 198×4B（792B）→ 真机 904B = **226×4B**，即 VM 现场多序列化 **28 个 4B 词 = 14 个 8B 对**；上游 `0x1346b047` blob 相应应由 721B 增至 833B（同为 +112B）。
- 证伪「x86 模拟器与 armeabi-v7a so 构建差异」：设备 APK 仅含 `lib/armeabi-v7a/libmetasec_ml.so`（3,306,768B，与本地 so 逐字节同尺寸），真机经 libhoudini 运行同一二进制产出 933B，unidbg 同二进制产出 821B ⇒ 112B 确为 guest 会话态差异，非 ABI 分支。

**4. 真机同源源缓冲取证现状**：新增 `tools/forensic_medusa_source.js` / `forensic_medusa_scan.js` 及两个 runner；当前设备 `127.0.0.1:16416` 上 x86_64 frida-server 仅能注入但 Java 桥不可用（attach 时 `typeof Java === 'undefined'`），spawn 模式在 `disk_thread`/`libbytehook` 触发 SIGSEGV `0x9a71c`；Java-free TAG 模式并发扫描 30+ 轮（真机确有 `multi_video_model/player/v1` 请求）因输出缓冲瞬态未命中。故真机 904B 源缓冲的直接对照需在 14:36 那台 Java 桥可用的取证设备（PGBM10 / `127.0.0.1:16384`，当前离线）重跑；生产服务保持纯服务端、零取证依赖。

### 6.14 17:05 指纹假说排查：上游 blob 精确 112B 零槽与因果注入证伪（2026-12-27 17:05）

用户提出「112B 可能是指纹」后，按结构定位 + 因果注入两步排查：

1. **结构证据（强支持）**：`capture/fp_inject_wr.txt` 写事件重建上游 blob `0x1346b047` 精确布局为
   `0x000..0x2c9` = **714B 高熵密文**（`0x122d2ec4` 逐字节写，末字节 `0x1346b310`）、
   `0x2ca..0x338` = **111B 全零**、URL `"http"` 起于 `0x339`（`0x1346b380`）。
   即密文与 URL 之间存在**恰好 112B 的全零保留槽**（URL 前 0x6f 字节，4B 对齐 28 词），
   与真机 904B vs guest 792B 的 **+112B = +28×4B 词** 在字节数与词数上完全吻合；
   状态文件（`.msp_589c...` 119B、`.msf3_42e4...` 124B、`klink_egdi` 解码 42B）、
   回调表（#205 112B）、各 lv 图 112B 句柄均排查，无匹配的 112B 指纹实体。
2. **因果注入（否定「填槽即可」）**：`Hg32Probe` 新增 `-Dfpinject=<hex>`，在末字节加密写点
   `pc=0x122d2ec4, addr=0x1346b310` 动态向 `0x1346b311` 写入 112B 高熵指纹候选；
   实测 `[FPINJECT] wrote 112B at 0x1346b311`，注入发生在词表序列化（`idx 962767..963316`）
   **之前**，但 `X-Medusa` 仍为 **823B**（基线 821–825B），注入特征字节 `0a0b0c0d` 在后续
   写事件与最终 Medusa 中均零命中。
3. **结论**：112B 零槽确实是上游 blob 中的精确 112B 保留字段，与指纹量级吻合；但 guest 的
   VM 序列化器按固定 198×4B 词表读出，不读取该槽，故「仅填充 112B 指纹内容」不足以把
   `X-Medusa` 从 821B 推到 933B。真机侧 +28 词由**独立的 VM 会话态字段/计数**决定，
   指纹内容与使能标志需同时具备；在 Java 桥可用的真机设备上直接抓 904B 源缓冲仍是唯一
   字节级对照路径。
4. **真机取证补充**：修复 `forensic_medusa_scan.js` 的 Frida 17 API（`Memory.readByteArray` →
   `addr.readByteArray`）与 XOR TAG 校验（`low[i]^C[i]==K&0xffff`），排除静态常量模板误报；
   新增 `forensic_medusa_hook.js`（确认 houdini 下 `Process.arch=ia32`、so 不在模块表，无法
   ARM 级 native hook）。设备 16416 上 spawn 模式仍稳定在 `disk_thread`/libbytehook 崩溃，
   attach 模式 Java 桥不可用，取证进程与 frida-server 已全部停止。

### 6.15 17:20 上游缓冲区尺寸与 112B 保留槽的写点寄存器闭环

`Hg32Probe` 新增只读采样开关 `-Drdsamp=<pc>`（PC 条件读寄存器，基于稳定 ReadHook）与
`-Dwraddr=<addr>`（指定写地址命中时输出寄存器与 SP 栈），对 `capture/fp_inject_wr.txt`
逐字节重建的 `0x1346b000..0x1346b3a0` 做因果定位，修正 §6.12/§6.13 中「721B blob」的起点误差：

| 项目 | 精确实测值 | 写点证据 |
|---|---|---|
| 上游会话 blob 缓冲 | `0x1346b000`，固定 **896B (`0x380`)**，前 **832B (`0x340`)** 由 `0x120a1884` memset 清零 | `-Dwraddr=0x1346b000` hit=1：`r2=0x340, r3=0x1346b000, r9=0x380, lr=0x120e1787` |
| 有效高熵密文 | `0x1346b000..0x1346b312` = **787B (`0x313`)**，`0x122d2ec4` 逐字节写 | hit=3：`r2=0x1346b000, r1=0x11`；memset hit=2：`r2=0x2d3, r5=0x313` |
| 保留零槽 | `0x1346b313..0x1346b37f` = **109B 全零**（与 112B 指纹量级吻合，余 3B 为对齐/终止） | 写事件重建 16B 行 `w=0/16`，`0x380` 起 `68747470` = `"http"` |
| URL/字符串段 | `0x1346b380..0x1346b69b`，`0x120a1608` ARM NEON memcpy 103 次写 | `fp_inject_wr.txt` PC 分组 |
| 序列化词表缓冲 | `0x1346b700`，分配 **798B (`0x31e`)**，数据 792B = 198×4B | `-Dwraddr=0x1346b700` hit=1：`r2=0x2de, r5=0x31e, r3=0x1346b700, lr=0x12370943` |
| VM 词序列化器 | `0x122d330c`（4B 写，`lr=0x122cd40c` VM 分发器，`r8=0x1f, r10=0x9`） | `-Dwraddr=0x1346b700` hit=3 |
| 最终输出拷贝 | `0x1245f290`，`r1=0x1346b704, r2=0x318(792)` → `0x1346ba99..0x1346bd98` | `-Dwrreg=0x1245f290` |

**逻辑闭环**：787B 密文 + 109B 零槽 = 896B (`0x380`) 固定上游缓冲，紧接 URL 段；
词表按 **198×4B = 792B**（缓冲 798B）由 VM 分发器 `0x122cd40c → 0x122d330c` 现场序列化，
而非 memcpy 读取上游零槽。这解释了 `-Dfpinject` 注入 112B 后 `X-Medusa` 仍 823B 且注入字节零传播：
**零槽与 +28 词是同一缺失 VM 会话态（约 112B 指纹/设备态字段）的两个并行输出**，
填输出侧槽位不会改变 VM 的序列化词数。两份 lv 图资产（`config/metasec32/lv_vm_graph.json`
与 `capture/lv_vm_paired_graph.json`）均为 1200×128B 页节点，无 112B/28 词指纹实体，
故指纹来源仍在设备原生/TEE 会话态。

### 6.16 17:35 长度因果注入三组阴性对照（`-Dlenpatch`）

`Hg32Probe` 新增 `-Dlenpatch=<112B hex>`，在词表缓冲尾部补写 112B 候选指纹并尝试三处长度修补，
实测 `X-Medusa` 始终 822–824B、候选标记字节零传播：

| 实验 | 修补点 | 观察 | 结论 |
|---|---|---|---|
| A | 词表 `std::string` 对象 `[0xe4ffd840+4/+8]`：797→909 / 798→910 | `0x1245f290` 的 `r2` 仍 0x315(789) | 下游拷贝长度不取自该 `std::string` 头 |
| B | VM 序列化器 `0x122d330c` 写栈 `0xe4ffd648` 的密文长度字 `0x313(787)→899` | `r2` 仍 0x318(792) | 0x313 是上游 blob 长度，非词表长度 |
| C | 同一栈槽的最终词表长度字 `0x31e(798)→910`（`mem_read` 自证已写入 0x38f） | `r2` 仍 0x317–0x318(791–792) | 拷贝长度由独立 VM 状态对象/计数决定 |

实验 A 的 `[WR_SRC] @0x1346b704` 中确实出现补写的 `0a0b0c0d...` 112B 特征，证明
词表缓冲尾部可写且空间足够；但三组长度修补均未改变 `0x1245f290`（`so+0x29f290`）
的 `r2` 与最终 `X-Medusa` 长度。⇒ **+28 词并非单一长度字段开关，而是由上游 VM 状态对象
（设备/TEE 绑定的 112B 指纹态）驱动**，「只改长度寄存器即可复现 933B」同样被证伪。

### 6.17 工程收敛：不再叠加开关，直接修复生产代码

- 移除 `Hg32Probe` 的一次性注入/寄存器采样开关（`-Dfpinject/-Dlenpatch/-Drdsamp/-Dwraddr/-Dwrreg`），避免探针继续膨胀。
- `Metasec32Signer.transplantGraph()` 逐页 `malloc` 1200 节点 + 1518 兜底页，产生约 2718 个 Unicorn2 memory section，是 `exec.c:837 map->sections_nb` 断言崩溃的直接根因；改为节点与兜底各一块连续分配，section 数降至 2，压测 18 次崩溃 → 66 次连续签名零失败。
- `SessionService.status()` 改为反映真实 32 位原生签名引擎状态；生产功能维持搜索/榜单/推荐/播放详情 4 项 PASS 与 `video_model` 诚实降级，不伪造直链。

### 6.18 video_model 离线穷尽性复核与生产链路清理

- 输入头集合核对：`lv_vm_paired_oracle.json` 的 14 项输入头与生产 `HongguoApiClient.buildHeaders()` 产出的 14 项完全一致，排除 `X-Medusa` 长度差来自输入头编码。
- 图 × store 全组合（`fullmat_*`）与仅换 store（`state_only_*`）均已穷举：跨会话组合为 null，同图换 store 稳定 820–824B；离线 `.mss` 为文本、`.msp` 为 224/244B 加密 bootstrap，均无 112B 指纹实体。
- 生产侧移除到番茄海外 6.8.1.32 跨 app 签名器的无效降级，网关仅使用红果 7.4.9.32 原生头；`tracks` 补参数校验与负缓存，`session/update` 清缓存。

### 6.19 18:15 `MS.b(0x30001)` URL 精确分派与 `video_model` 解析器修复

1. **回调分派缺陷修复（生产真实 bug）**：`msb_callbacks_v74932.json` 的 4 条 `0x30001` 原生 HTTP 回调分别是 `#102 get_token → 76B`、`#127/#189 ri/report → 56B`、`#205 pilvinen/v1/sseelfk/haku → 112B`（100B token 的 protobuf）。原 `Metasec32Signer.cbKey()` / `Hg32Probe.cbKey()` 将所有非 `get_token` 的 `0x30001` 折叠为 `report`，导致 `haku` 的 112B 风险响应永不进入 guest（始终命中 56B）。现已按 URL 精确分派 `get_token|haku|report`。
2. **因果验证（阴性）**：guest 签名期间仅调用 6 次 `MS.b`（`0x10003`、`0x1000022`×2、`0x2000001`、`0x2000002`、`0x1000011`），并不触发 `0x30001|haku`；以 `-Dcallgt` 原生调用 `0x1c23a0` 传入真机 `haku` URL（`gtscope=8662-0-haku`）返回 `ret=-1` 且未触发 `0x30001`，签名 `X-Medusa` 仍 825B（真机 925–929B）。⇒ 112B `haku` 响应剂量与 112B 长度缺口吻合，但 guest 侧缺失触发原生 `haku` 构建/消费的设备态入口，不能通过简单补回调键闭环；`/api/playlist/tracks` 继续 `available=false`。
3. **解析器真实 bug 修复**：真机 `vm_mumu1_oracle.json` 的 `video_model` 是 **JSON 编码字符串**，内部 `video_list[]` 才含 `main_url`/`backup_url`/`encrypt_info.spade_a`；原 `PlaylistService.tracks()` 只在 `video_model` 顶层找 `main_url`，即使网关放行也会返回 `mainUrl=null`。已抽出 `parseTrack()` 兼容字符串/对象与 `video_list[]`，新增 `PlaylistTrackParserTest` 2 项回归，`mvn -B test` 8/8 通过。


### 6.20 18:35 方向纠正：104B 缺口 = SDI token 的 base64 文本，可纯服务端在线获取

**纠正 §6.19 与 §22 的「112B haku / TEE 指纹」归因**：重新按解码字节统计，真机 `video_model` 8 条 `X-Medusa` 为 **925/927/928B**，同会话 oracle 为 **933B**；guest 为 **818–825B**，实际恒定差 **104B**（真机与 guest 各自都有 ±4B 浮动），不是 112B。把 `haku` 112B 响应与 104B 强行对齐属量级巧合，已在公开资料与定量口径上被推翻。

**新证据链（资料 + 定量）**：
1. 看雪《AI逆向某视频签名算法X-Medusa全过程》：`X-Medusa` = 标准 base64(raw packet)，明文 `src_a` 是 protobuf-like 消息，packet 长度随 `src_a` 线性变化。
2. 看雪《python纯协议实现亿级短视频app的直播间弹幕采集》明文 protobuf 字段表：**字段 16 = SDI token 文本；空值不编码**；字段 23/24 为设备子消息与环境 JSON。
3. 《某音App风控参数分析》(2026-11-27)：`get_token` 下发 **SDI token**（短周期采集凭证，需按周期刷新），`sec_device_token`/SDI token 参与 Medusa 上下文；「声明与证明不符是比算错签名更常见的风控命中原因」。
4. **定量精确吻合**：`get_token` 响应为 **76B** protobuf（`08a48c90810410022802 32 40 <64B token>`），其标准 base64 文本恰好 **104 字符**（`ceil(76/3)*4 = 104`），与 `X-Medusa` 解码差 104B 完全一致。guest 在 `0x4000001` init 期从未触发 `MS.b(0x30001|get_token)`，故字段 16 为空、不编码。

**纯服务端在线取 token 已闭环（零真机/Frida）**：用同会话 964B 加密请求体 POST `https://mssdk.bytedance.com/sdi/get_token`（`content-type: application/octet-stream`、`user-agent: ByteDance-MSSDK`、`x-ss-stub=MD5(body)`），HTTP 200 稳定返回**每次不同的新鲜 76B SDI token**。新增 `tools/fetch_sdi_token.py`；生产 `Metasec32Signer.Guest.refreshSdiToken()` 在启动加载回调表时在线刷新 `0x30001|get_token` 响应（2.5s/3s 超时，失败回退录制样本），看护日志已确认 `在线刷新 SDI token 成功（76B，base64 104 字符）`。

**本节历史结论已由 §6.21 推翻**：`Hg32Probe.callGtNetwork()` 修复了 `0x1c23a0` 的 `r1` 参数错位（`r1` 应为完整 `gtUrl` 句柄 `s0`），但基于「104B = SDI token / 字段 16」的后续推断不成立；`X-Medusa` 长度差与 SDI token 无关，真实门禁见 §6.21（`f5` + `f15.f2`）。

### 6.21 20:10 决定性闭环：X-Medusa 明文逐字节解密 + 单变量 A/B 定位真实门禁（推翻 §6.19/§6.20）

**关键纠偏**：先前「112B haku/TEE」和「104B = SDI token base64 文本」两个归因均错误。用 `tools/decrypt_medusa_v5.py` 对公开夹具与真机样本做逐字节加解密往返（fixture `653B/609B`、真机 `933B/889B`、`EXACT_ROUNDTRIP=True`）后，得到决定性证据：

1. **`X-Helios` 完全不是门禁**：`tools/verify_helios.py` 按 GPL `Signer.kt` 算法（license `646637794`、aid `8662`）对真机与 24+ 份 guest 样本逐一验证，**36B `X-Helios` 100% 精确匹配**，它只是 `ts + random` 的纯函数，不与设备态/Medusa 绑定。此前「Helios 绑定会话」判断错误。
2. **固定已放行真机 URL/输入头/gzip body/时间戳**（`mumu1-capture.log`，`REAL_ALL` 稳定 `len≈72499, code=0`），仅替换 `X-Medusa` 明文（`tools/ab_same_request_74932.py`、`tools/ab_medusa_fields.py`）：
   - guest 完整明文在真机密钥下重封装 → `len=0`；
   - 真机明文逐字段换成 guest 值：仅 `f5`、`f12`、`f13`、`f15`、`f17` 触发 `len=0`；`f23`（env device）、`f24`（环境 JSON）**完全不影响放行**。
3. **拆穿伪相关**：全部 24 份样本满足 `f12 = f17 = 2 × X-Khronos` 精确恒等式；`f13` 是绑定 `query/body/ts` 的 `hashF13` 摘要。因此 `f12/f13/f17` 的单变量失败仅因跨时间戳移植（10h 差），并非结构缺口，且 guest 原生现场本来就自洽生成三者。
4. **真实硬门禁只有两处**（`tools/ab_f15_probe.py`、`tools/ab_f15_minimal.py`）：
   - `f5` 必须与 URL `device_id` 逐字符一致（任何改动/缺失 → `len=0`）； guest 原生态未写 `f5`。
   - `f15` 计数器子块 `f2` 不得为 guest 未初始化哨兵 `1388734`（`0xbee154` varint）；改为 `12` 或任意非哨兵值即放行，空 `f15` 亦可放行。
   - `f10`/外层 `flags` 置零同样放行（与 `SIGNING_V5.md` issue #179 一致），`4480000000000000` 不是必需。
   - 104B 长度差 = `f5`(+20B) + `f23`(+46B) + `f24`(+38B) 之和，与 SDI token 无关；其中仅 `f5` 参与服务端门禁。
5. **最小严格补丁**：`MedusaEnvelopeUpgrader.patchMinimal(medusa, khronos, deviceId)` 解密 guest 原生 `X-Medusa`，仅写 `f5=device_id`、把 `f15.f2==1388734` 纠正为 `12`，保留 `flags/nonce/randWord/checkWord/f12/f13/f14/f17/f23/f24` 原样重封装；Java 与 Python 实现逐字节一致。
6. **业务层二次确认**：补丁后 `200/0B` 变为 `code=101000 服务异常`（签名已过，仅因测试 body 使用过期剧集 ID）；改用 `/api/playlist` 实时剧集 ID 即 `code=0`、3 集 × 5 档真实 `main_url`/`backup_url`/`spade_a`（`tools/verify_playback_e2e.py`）。

**生产落地**：`HongguoApiClient.api()` 对 `video_model` 路径在原生七头产出后调用 `patchMinimal`；新增 `MedusaMinimalPatchTest` 回归；`mvn -B test` 8/8 PASS + JUnitCore 5/5 PASS；重启 `:9091` 后 `/api/playlist/tracks?seriesId=7705347789412125721&limit=2` 返回 `available=true` 与真实播放直链。全链路纯服务端、零 MuMu/Frida 运行期依赖。

### 6.22 20:47 去 unidbg 生产化：`v04.10.03 / field21=369` 纯算法 V5 签名与登录态按路径携带

**方向再纠偏（相对 §6.21 的 7.4.9.32 原生链路）**：7.4.9.32 的 `hashF13` 原生分支为 `branch_raw=4`（`tools/HashF13Check.java`、`tools/Hg32Probe -Dhashhook/-Df13watch` 证实控制流扁平化，且 `ab_f13_synthetic.py` 中公开 branch 12/全零/随机 `f13` 均导致 `200 len=0`）。但红果网关对 Android 端生态的强依赖并不在 `X-Argus/X-Gorgon/X-Ladon`：采用公开 `N3urda/hongguoTV` 的 **`v04.10.03` / `field21=369`** 设备画像，仅用 `X-Khronos`/`X-Helios`/`X-Medusa`（并同步 `x-ss-stub`/`x-ss-req-ticket`）即可在真实网关 `code=0` 放行，因此无需高成本还原 7.4.9.32 branch 4 常量，也无需 unidbg/模拟器。

**算法与分支命中**：`MedusaV5FullEnvelope.medusaV5()` 构造完整 V5 设备 protobuf-like 信封（`SM3`、`hashF13`、`xmxor`、`AesV3V5`、`proto()`），`raw=683B`（base64 912 字符）；`branch()` 判据为 `(iv(SM3(query), bodyMd5, ts) & 15) == 12`。`PureMetasecV5Signer.sign()` 对 `_rticket` 做最多 1024 次 `+1` 抖动命中 mobileV5 branch 12，并把命中的 ticket 同步写回 `x-ss-req-ticket`，body MD5 同步写回 `x-ss-stub`；`X-Helios = helios(ts)` 仍是 GPL `Signer.helios(ts)` 纯函数。

**真实网关决定性验证（零 unidbg）**：
- `tools/test_pure_v5_gateway.py`（`video_model`）：`status=200 len=49704 code=0`，`raw=683B`；
- `tools/test_pure_v5_all.py`：`SEARCH_SUGGEST status=200 len=16677 code=0`、`DETAIL_STR status=200 len=215739 code=0`；`search/tab/v` 的 `code=101 ALL_CONTENT_SHOWN` 是上游业务「已展示全部」而非签名门禁；`DETAIL` 的 `series_id` 必须为字符串，数值触发 `InvalidRequest`；
- `X-Argus/X-Gorgon/X-Ladon` 在 search/suggest、multi_video_detail、multi_video_model 上均非硬门禁。

**生产落地**：
- 新增 `sign/PureMetasecV5Signer.java` 为 `@Component` 主签名器，`HongguoApiClient` / `HongguoController` / `SessionService` 全部切换；签名后回写抖动 URL（`sig.url`）；
- `application.properties` 设 `hongguo.sign32.enabled=false`，`Metasec32Signer` / `MetasecSigner` / `DebugSignController` 加 `@ConditionalOnProperty` 默认不装配，历史 unidbg 与 `patchMinimal` 代码与测试保留供对照；
- 新增 `service/LoginService.java` 与 `/api/login/status`、`POST /api/login`、`POST /api/login/logout`：导入/持久化真实 `cookie`/`x-tt-token`（`config/login.json`），支持 `expiresAt` 过期自动失效，**仅**对 `/reading/bookapi/search/*`、`bookmall/cell/change/v`（榜单）、`bookmall/tab/v`（推荐）附加登录头，播放相关接口保持游客态；不伪造登录态，SMS/OAuth 自动登录不在范围内；
- `SearchService` / `PlaylistService` 的 `source` 由 `unidbg:` 改为 `pure-v5:`；`docs/ARCHITECTURE.md` 全量同步；`.gitignore` 增加 `config/login.json`，新增 `config/login.example.json`。

**验收口径**：`mvn -B test` 8/8 PASS、JUnitCore 9/9 PASS；`/api/health` = `pure-algorithm-v04.10.03`、`signatureValid=true`、`medusaRawBytes=683`、`consecutiveFailures=0`；全接口真值（搜索/榜单/推荐/播放详情/播放直链）通过；`tools/soak_test.py --rounds 10 --workers 8` 70/70 PASS，90s 持续并发压测见 §25。运行期零 unidbg / 零 MuMu / 零 Frida。

### 6.23 经典三头纯算法补齐与 Neptune/Soter 边界（2026-12-27 21:45）

- 移除 unidbg 后，`sign/MetasecClassicHeaders.java` 按公开 `Signer.kt` 纯算法补齐 `X-Argus`（`le32(ts)`，2026-12-28 真机抓包修正，见 §6.8 注）、`X-Ladon`（V5 `be32(ts)`；真机实测每请求随机，非硬门禁）、`X-Gorgon`（52 hex，MD5+S-box 变换，与独立 Python 参考向量逐字节对拍；真机为 `0404…` 新版格式）；`PureMetasecV5Signer` 默认输出 6 个安全头 + `x-ss-stub`/`x-ss-req-ticket`，真实网关全接口 `code=0` 放行。
- `X-Neptune` / `X-Soter` 在 7.4.9.32 真机不发送（§1 实测表：0 长度；旧版 6.8.1.32 为 12/120 字符诊断头），且无公开生成算法；不伪造输出，`/api/health` 明确返回 `not-emitted-in-74932`。
- passport 短信登录闭环实测确认：`POST /passport/mobile/send_code/`（form `mobile`，返回 `mobile_ticket`）→ `POST /passport/mobile/sms_login/`（form `mobile/code/mobile_ticket`），服务端返回业务错误码 1003/1204/1203/7 证明接口契约成立；实际账号登录需用户自有手机号验证码。

### 6.24 2026-12-28 15:00–15:50 真机登录态落地：passport 真实域名/参数 + 登录后专属接口

**真机登录链路（红果 7.4.9.32）**
- logcat `FeatureInterceptor` 显示真机短信登录走独立域名：`host = security.snssdk.com`，`path = /passport/mobile/send_code/v1/`（不是业务 apiHost）；后续 `POST /passport/mobile/sms_login/`。
- 反编译 account SDK（classes26.dex）：`mi1.d.a(path)` 硬编码 `https://security.snssdk.com` + path；`lj1.g.o()` 的 send_code 表单含 `mobile/type/unbind_exist`（`StringUtils.encryptWithXor` = UTF-8 字节逐字节 XOR 5 → 小写 hex）、`mix_mode=1`、`check_register`、`auto_read`；`c.i()` 的 sms_login 表单含 `mobile/code`（同样 XOR5 hex）+ `mix_mode=1` + `captcha`(=ticket)。
- 服务端 `LoginService` 已同步：passport 主域名 `security.snssdk.com`、`/passport/mobile/send_code/v1/`、`/passport/mobile/sms_login/`、XOR5 hex 编码、`mix_mode=1`、passport 请求同样过纯算法 V5 签名（真机该请求也走 `tryAddRequestFeature`，diff=1），并带 `passport-sdk-version=5051455` / `sdk-version=2` / `x-tt-request-tag: t=0;n=0` 与画像 sessionHeaders。
- **已知边界（诚实记录）**：服务端直发 `/api/login/sms/send` 仍返回 passport 网关 `HTTP 403` 空响应（未签名与已签名、security.snssdk.com 与 apiHost、带/不带 cookie、纯 mobile 与 XOR mobile 均 403）。说明 passport 还需 SDK 私有公共参数/头（`com.bytedance.sdk.account.impl.x.c()` 1374 条指令未反编译出），未伪造。短信登录目前以「真机完成 → `/api/login` BYO 导入凭据」为主链路（已实测通过）。

**登录凭据与画像**
- 真机登录成功（昵称已脱敏，红果号 2259****0390、uid 1246****6640）；从 `cookieStore.xml` 取 fqnovel.com 域 cookie（sessionid/sid_tt/uid_tt/sid_guard/odin_tt/passport_csrf_token/session_tlb_tag/sessionid_ss/d_ticket/n_mh/store-region/...），`token_shared_preference.xml` 取 `X-Tt-Token`，`/api/login` 导入后 `loggedIn=true`。
- 登录后真机请求头（spawn 抓包 `/reading/bookapi/bookmall/tab/v`）与游客态完全相同（`tryAddSecurityFactor` 入参不含 cookie；cookie/x-tt-token 由更后置的拦截器追加），登录态不改变签名输入头集。

**登录态附加路径（LoginService.LOGIN_PREFIXES）**
`/reading/bookapi/search/`、`/reading/bookapi/bookmall/`、`/reading/bookapi/read_history/`、`/reading/bookapi/bookshelf/`、`/reading/user/`、`/reading/ugc/person/`、`/novel/commentapi/user/`；播放 `/novel/player/*` 保持游客态（`LoginServiceTest` 断言）。

**登录后专属接口（新，游客调用 400）**
- `/api/me` → `/reading/user/info/v`：返回 uid(=`req_id`)、`uidMatches`、昵称、红果号 `biz_user_id`、头像、`active_days_7d` 等；
- `/api/bookshelf` → `/reading/bookapi/bookshelf/video/list/v`：真机「收藏成功」后该接口返回 `video_shelf_info[{series_id}]`（实测 1 条）；
- `/api/subscribe` → `/reading/user/subscribe/list/v0/`（追更，实测空列表）；
- `/api/history` → `/reading/bookapi/read_history/list/v`（浏览历史，实测空）；
- `/api/wallet` → `/reading/user/wallet/account/info/v`（钱包）。
- 游客/登录对照（同一 `/reading/user/info/v`）：游客 `req_id=374954124252313`、`has_set_avatar=false`、`has_set_username=false`；登录后 `req_id=1246****6640`、`has_set_avatar=true`、`has_set_username=true`、`active_days_7d=7` → 故以 `req_id == 登录 uid` 作为登录态生效判据。

**验收**：`mvn -B -o test` **24/24 PASS**（新增 `LoginGatewayTest` 2 项、`LoginServiceTest` 3 项含 XOR5 向量与游客拒绝）；真实网关 `/api/me`(uidMatches=true)/`/api/bookshelf`(count=1)/`/api/search`/`/api/rank`/`/api/recommend`/`/api/playlist`/`/api/playlist/tracks`(available=true) 全 `code=0`；`tools/soak_test.py --rounds 6 --workers 6` **42/42 PASS**；`/api/health` `signatureValid=true`、`medusaRawBytes=719`、`consecutiveFailures=0`。


### 6.25 2026-12-28 16:00 修复 passport 403：公共参数进 POST body + check_register=0

- 反编译 `com.bytedance.sdk.account.impl.x.c()`（`--show-bad-code`）确认 POST 分支真实请求形状：
  - URL：`https://security.snssdk.com/passport/mobile/send_code/v1/?passport-sdk-version=5051455`（`x.d(url)` → `kk1.h`）；
  - body：业务 form + `account_sdk_source=app` + `passport_support_flow=` + `NetworkParams.putCommonParams(map,true)` 设备公共参数（取自 `profile.getBaseQuery()`，剔除 `_rticket`）；
  - 响应为 gzip；header 由 `x.b(url, list)` 追加 `x-tt-passport-csrf-token`（有 csrf cookie 时）+ 交框架。
- 之前把设备 query 放 URL 的写法被 passport 网关 403 空响应拒绝；把公共参数挪进 POST body 后恢复为 200 JSON。
- 参数探测：`type=1 & check_register=0` 成功（`data.mobile_ticket`、`retry_time=60`）；`check_register=1` → 1001 换绑分支；`type=0` → 1204；`type=2/4/5/6` → 3052。
- 实测：`POST /api/login/sms/send {"mobile":"188****3560"}` → `ok=true code=0 mobileTicketReady=true`；`/api/login/sms/verify` 错码 → `1203 错误次数过多或验证码过期`（sms_login 契约通过）。
