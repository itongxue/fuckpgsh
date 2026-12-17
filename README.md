# FuckPGSH · 胖乖生活第三方 iOS 版

**FuckPGSH 是面向胖乖生活用户的非官方 iOS 客户端。** 使用胖乖生活账号登录，即可扫码洗浴、查看最近使用的设备、收藏常用设备。

**我也只是想洗个澡。**

## 说明

1. 本项目由个人独立开发（由“大毛同学”的安卓版开发而来），与胖乖生活及其运营方无隶属关系。设备服务、计费和订单均由胖乖生活平台处理。
2. 本软件基本功能与官方“胖乖生活”一致，可理解为绿色、纯净、无广告版的胖乖生活。
3. 本仓库为 iOS（SwiftUI）工程，源码在 `FuckPGSH/`；安卓用户请移步 [胖乖生活第三方安卓版](https://github.com/maobenda/fuckpgsh/releases/latest)。
4. 本软件不上架 App Store，请自行侧载安装：免费 Apple ID 签名一次可用 7 天，到期需续签。

## 环境要求

- macOS，Xcode 16 及以上（旧版 Xcode 用 `brew install xcodegen && xcodegen generate` 生成工程）
- iPhone，iOS 16.0 及以上
- 免费 Apple ID 即可签名

## 安装到 iPhone

1. 打开 `FuckPGSH.xcodeproj`。
2. 在 TARGETS 中选择 `FuckPGSH` → Signing & Capabilities：勾选 **Automatically manage signing**，选择你的 Team。Bundle Identifier 冲突时改为 `cn.dmtx.fuckpgsh.ios.<你的名字>`（使用同一 Bundle ID 续签可保留本机数据）。
3. 用数据线连接 iPhone，解锁并信任电脑，在 Xcode 顶部选择你的设备，点击 **Run**。
4. 首次运行会被系统拦截：前往 设置 → 通用 → VPN与设备管理 → 信任开发者证书。
5. 每 7 天重新 Run 一次续签，或使用 AltStore / Sideloadly 自动续签。

打包 ipa：Product → Archive → Organizer → Distribute App 导出。

## 功能

- 手机号验证码登录，登录失效后校验原账号
- 扫码（AVFoundation）解析 `https://h5.qiekj.com/skip?SN=<15位数字>`
- 最近设备、收藏、设备核对（60 秒确认期）
- 启动出水，开始计费后每 3 秒轮询，失败按 3/6/9/12/15 秒退避
- 同步状态机：WAIT / SETTLE / VERIFY，账单查询、重试、归档、离开核对
- 本机订单最多 80 条、单条刷新、退出清空

## 接口

Base：`https://userapi.qiekj.com/`，全部为 `POST x-www-form-urlencoded`。

公共请求头：`timestamp`（毫秒）、`Version: 1.59.3`、`channel`、`phoneBrand: Apple`；登录后追加 `token`、`Authorization` 头，`token` 同时放入表单。

| 功能    | 路径                                       |
| ----- | ---------------------------------------- |
| 发送验证码 | `common/sms/sendCode`                    |
| 登录    | `user/reg`                               |
| 最近设备  | `goods/latestUsed`                       |
| 扫码解析  | `goods/scan/v2`                          |
| 计费规格  | `goods/normal/skus`                      |
| 设备详情  | `goods/normal/details`                   |
| 风控    | `userIntegral/checkUserIsRisk`           |
| 后付渠道  | `payChannelRoute/addUserAfterPayChannel` |
| 位置校验  | `orderRisk/isCheckLocation`              |
| 启动出水  | `goods/water/unlock`                     |
| 同步状态  | `goods/water/sync`                       |
| 生成账单  | `order/afterPay/creating`                |
| 账单详情  | `order/detail`                           |

## 代码导览

- `FuckPGSHApp.swift`：入口
- `Models.swift`：数据模型与 AppState
- `Rules.swift`：设备类型、金额、同步动作、时长规则
- `PlatformError.swift`：错误码 → 本地文案 / 登录失效 / 需签约
- `Platform.swift`：接口与 JSON 解析
- `Vault.swift`：Keychain 存储与账号哈希
- `QRCode.swift`：二维码 URL 解析
- `AppModel.swift`：全局状态机（登录、扫码、启动、轮询、账单、历史刷新）
- `Theme.swift`：配色与通用组件
- `Views/`：主页、订单、我的、弹窗、扫码

```
FuckPGSHiOS/
├─ FuckPGSH.xcodeproj/
├─ project.yml             XcodeGen 备用配置
├─ README.md
└─ FuckPGSH/               Swift 源码与 Assets.xcassets
```

## 存储

状态 JSON 存于系统 Keychain，仅本机、首次解锁后可访问；账号归属用 `Base64(SHA256(手机号))` 校验。本机记录不自动上传。

## 问题反馈

有问题可联系 **小艾同学**，发邮件到 <jianphp@163.com> 或添加微信 `xtay_wvfp`，提交问题。请注明应用版本、出错步骤。

登录凭证只在本机加密保存。平台明确提示登录失效时，应用会移除旧凭证并提示重新登录。网络异常和限流不会清除凭证。如有进行中的洗浴，请先在设备上确认状态。

## 开源许可

项目源码采用 [MIT 许可](LICENSE)。设备流程参考 [qiekj-android](https://github.com/wzs0512/qiekj-android) 和 [Jianxi](https://github.com/xiyuchengxu/jianxi)，本工程未包含这两个仓库或其签名材料。

## 免责声明

非官方第三方客户端，与胖乖生活及其运营方无隶属关系；不修改计费规则、不代收费用，实际账单以原平台为准。
