# medusa-v5-ref（外部参考实现，仅作算法对照）

本目录是来自开源社区的 V5 签名参考实现（Kotlin，**GPL-3.0-only**）的留档，仅用于算法对照与测试夹具：

- `Signer.kt` / `SignerV5Test.kt` / `V5Constants.kt` / `VendorConstants.kt` / `AesV3.kt` / `Bytes.kt`
- `SIGNING_V5.md` / `signing-v5-playback-envelope.json`

本项目的 `sign/MedusaV5FullEnvelope.java` 从中移植了 `SM3` / `hashF13` / `xmxor` / `AesV3V5` / `helios` 等纯算法原语
（Java 重写），按 GPL-3.0 授权，详见根目录 `LICENSE`。

> 这些文件不是本项目的运行期依赖；保留它们是为了可追溯性。
