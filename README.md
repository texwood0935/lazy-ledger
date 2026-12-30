# 懒账本 / やさしい家計簿（LazyLedger）

一款面向 Android 手机的日系家計簿风格**「零摩擦自动记账」**原生应用（Kotlin + Jetpack Compose + Material 3 + Room + DataStore + `NotificationListenerService` + `WorkManager`）。

完全本地优先，无需注册账号；即使不配置任何 AI Key，也能 100% 离线免费使用自动抓单、智能去重、双币汇率、收支净支出统计与 CSV 导出。

---

## 核心特性

- **无感自动抓单（纯本地正则优先）**：
  - 通过 Android `NotificationListenerService` 后台监听 **PayPay、微信支付、支付宝、信用卡/银行 App（三井住友 Vpass、乐天、JCB、招商银行、掌上生活等）、Mobile Suica / PASMO** 付款与收款通知；
  - 自动过滤普通聊天、营销优惠券、优惠省钱提醒（如「优惠已使用，本次节省¥10」）、以及基金定投/理财申购/NISA 等非消费资产变动。
- **智能多源去重 & 伴随订单补全**：
  - **钱包 + 银行卡自动去重**：15 分钟内同币同额（或跨币折算误差 ≤4%）自动保留信息更完整的一笔并归档重复提醒，并发推送加锁防重；
  - **伴随订单通知双向补全**：用美团、饿了么、瑞幸、滴滴、高德打车、淘宝、京东、12306 等下单走微信支付时，自动关联普通下单通知补全商户名与分类（绝不重复记账）；
  - **可选无障碍付款页补全**：系统级限定仅监听微信与支付宝，支持支付确认弹窗预缓存、账单详情安全仅回填与自检诊断日志开关。
- **双向收支 + 双币种精确账本（JPY / CNY）**：
  - 支出、转账/发红包、以及收款/AA回款/退款完整记录；总览页展示**净支出**（总支出 − 收款/AA回款）；
  - JPY（円）与 CNY（分）整数最小单位存储 + `BigDecimal` 折算，内置实时汇率刷新（`open.er-api.com` / `frankfurter.dev`）与手动调汇率；
  - 明细页支持按日分组、搜索筛选、内联改分类、一键清除「模拟」测试账单、SAF 导出带 UTF-8 BOM 的 Excel 无乱码 CSV。
- **截图 AI 识图记账 & AI 顾问（完全可选 BYOK / 自建桥接）**：
  - 支持相册选图或系统截屏后直接点「分享 → 懒账本」识图入账，若 48 小时内已有同额通用记录（如「微信支付商户」）会自动原地补全商户名；
  - 支持 **DeepSeek API / Gemini API（BYOK）** 以及可选的自建云端桥接服务（源码见 `server/lazyledger_bridge.py`）；所有密钥经 Android Keystore (`AES-256-GCM`) 硬件加密保存在本机；
  - 支持 `WorkManager` 后台按「每天 / 每周日 / 每月1日」定时分析并推送系统通知，报告原生渲染 Markdown。

---

## 真机安装与权限配置（Android 13+）

1. 安装 APK 后打开底部 **「抓单」** Tab。
2. 若在系统「通知使用权」列表中 **「懒账本」呈灰色不可点（受限设置）**：
   - 点击页面中的 **「应用详情」** → 右上角 **「⋮」** → **「允许受限设置」**；
   - 返回再点 **「开启通知使用权」** 打开开关即可。
3. （可选）进入 **「AI 顾问」** Tab → **「配置连接」**，填入自己的 DeepSeek / Gemini API Key（或自建桥接服务地址与口令）→ 点击 **「一键测通」**。

---

## 本地编译与测试

需要 JDK 17 与 Android SDK（`compileSdk = 35`）：

```bash
# 运行全部单元测试
./gradlew testDebugUnitTest

# 构建 R8 压缩优化的 Release APK（约 1.56 MiB）
./gradlew assembleRelease
```

产物位于 `app/build/outputs/apk/release/app-release.apk`。

> **隐私与开源说明**：本仓库不包含任何个人服务器地址、API Key、银行卡号或签名私钥；默认 `release` 构建使用本地 debug keystore 方便自测，正式上架请配置你自己的 `signingConfigs`。

---

## 可选自建桥接服务（`server/lazyledger_bridge.py`）

如果你想将自托管服务器上的 CLI（如 `agy` / `codex`）桥接给 App 使用，可参考零依赖的 Python 标准库脚本 `server/lazyledger_bridge.py`：
- 首次启动会自动在同目录生成权限为 `600` 的 `config.json`（含随机 Bearer Token）；
- 建议通过 HTTPS 反向代理或 Cloudflare Tunnel 暴露给手机端，切勿将 `config.json` 提交到版本库。

---

## License

[MIT](./LICENSE)
