# FuckPGSH · 胖乖生活第三方客户端

**FuckPGSH 是面向胖乖生活用户的非官方 Android 校园洗浴客户端。** 使用胖乖生活账号登录，即可扫码洗浴、查看最近使用的设备、收藏常用设备、记录解锁时长和核对订单。应用免费、无广告。

**我只是想洗个澡。**

本项目由个人独立开发，与胖乖生活及其运营方无隶属关系。设备服务、计费和订单由胖乖生活平台处理。

应用使用 **Kotlin** 开发，最低支持 Android 14（API 34），目标 API 37。应用 ID 为 `cn.dmtx.fuckpgsh`，仅声明联网和相机权限。源码采用 [MIT 许可证](LICENSE)。

## 下载与更新

[下载最新版 APK](https://github.com/maobenda/fuckpgsh/releases/latest) · [GitHub 仓库](https://github.com/maobenda/fuckpgsh)

从 v0.1.6 起，打开「我的」时会静默检查 GitHub 正式版，同一次运行中自动检查间隔为 6 小时。也可以点「检查更新」手动查询。检查时不会向 GitHub 发送登录凭证、设备编号或订单。点击下载后，请打开 APK 按系统提示安装。

发布时使用 `v主版本.次版本.修订号` 标签和对应的 `fuckpgsh-主版本.次版本.修订号.apk`，例如 `v0.1.6` 与 `fuckpgsh-0.1.6.apk`。若没有匹配的安装包，应用会提供发布页链接。

## 问题反馈

遇到问题可联系大毛同学，发邮件到 [mbd@dmtx.cn](mailto:mbd@dmtx.cn)、添加微信 `dmtx_cn`，或在 [GitHub Issues](https://github.com/maobenda/fuckpgsh/issues/new) 提交问题。请注明应用版本、出错步骤和错误码，隐去手机号、验证码、登录凭证和订单号。

登录凭证只在本机加密保存。平台明确提示登录失效时，应用会移除旧凭证并提示重新登录。网络异常和限流不会清除凭证。如有进行中的洗浴，请先在设备上确认状态。

## 当前验证范围

- 支付宝免密协议由胖乖生活引导至支付宝确认。「我的 → 支付宝免密签约」提供官方应用入口。「订单 → 查看官方订单」可前往胖乖生活查询完整历史。
- 首次打开应用时需阅读用户协议至末尾，手动输入确认语并勾选。应用在本机保存已同意的协议版本。
- 平台明确返回需签约时暂停扫码与启动洗浴。用户在官方完成签约后可主动重试，由平台核对后付渠道。未返回签约状态时可继续扫码。

- 本机相机预览和系统相册选图，二维码仅解析指定域名与路径的 15 位 SN。不会打开二维码中的网址。
- 已在 Android 16 真机上核对一台类别 08 的联网后付淋浴设备，并观察到应用进入洗浴中页面。两个入口没有分别做付费测试。出水、停止和实付结果请以现场设备和平台订单为准。
- 点“确认并开始计费用水”会向真实平台请求后付渠道并尝试启动设备，可能产生实际费用。扫码和收藏不会启动。仅在本人有权使用的设备旁操作。
- 前台查询设备状态。退到后台会暂停轮询，重新打开后恢复核对。结束请按设备上的实体结束键。若启动或结算结果未知，先在原应用检查，不自动重发启动或创建后付订单请求。
- 解锁成功后按经过时间计时，包含暂停。平台提供有效起止时间时用其校正时长。它不能代表实际出水时间。
- 支付状态与金额分别核对，优先读取 payPrice，结合支付时间、支付方式和订单状态判断。在 Android 16 真机上验证了一笔已有订单的金额与时长显示。本机保留最近 80 条，退出登录会清空。启动自动补查最多 3 条缺少金额或时长且有订单 ID 的历史记录，订单页刷新最近 8 条，单笔也可刷新。
- 设备已结束且订单号匹配时，账单查询最多尝试 3 次。零金额、无订单 ID 且查询不到详情时返回首页，保留“暂无账单”记录。暂查不到账单不代表免单。其他查询异常保留待核实记录。确认机器已停止后也可以手动退出本次，退出不会关闭设备、取消订单或停止计费。
- 模拟器用离线示例验证正常付款、零金额查无账单自动退出及手动退出。未用本版发起真实扣款测试。
- 登录凭证及订单用 Android Keystore 对应的 AES-GCM 密钥加密保存。源码包不含账号、真实二维码、签名密钥、构建缓存或设备截图。

## 构建

使用 JDK 21、Android SDK Platform 37、Build Tools 36.0.0 和工程内的 Gradle Wrapper。设置 ANDROID_HOME，或用 Android Studio 打开根目录。

Windows PowerShell

```powershell
.\gradlew.bat assemblePreview testDebugUnitTest
```

生成文件位于 `app/build/outputs/apk/preview/app-preview.apk`。preview 关闭调试，使用构建机的开发签名。其他机器的开发签名可能不同，请勿直接用于正式分发。

## 代码导览

- MainActivity.kt 包含页面、登录、设备确认和订单恢复逻辑
- AboutActivity.kt 负责关于页与第三方开源许可，文案位于 app/src/main/res/values/about.xml
- Updates.kt 与 ReleaseTest.kt 负责 GitHub 版本检查、安装包匹配与测试
- Glass.kt 包含液态玻璃着色器、矢量水滴与图标
- ScanActivity.kt 和 Codes.kt 负责相机、相册及二维码识别
- Service.kt 负责本机加密和 HTTPS 通信
- Rules.kt 和 ClientTest.kt 包含订单匹配、状态与金额判定及测试

## 开源许可

项目源码采用 [MIT 许可](LICENSE)。[ZXing Core 3.5.3](https://github.com/zxing/zxing)、[Kotlin 标准库 2.2.10](https://github.com/JetBrains/kotlin) 和 [JetBrains Annotations 13.0](https://github.com/JetBrains/java-annotations) 采用 [Apache License 2.0](app/src/main/assets/Zxing.txt)。应用内可在「我的 → 关于 FuckPGSH → 第三方开源许可」离线阅读。

设备流程参考 [qiekj-android](https://github.com/wzs0512/qiekj-android) 和 [Jianxi](https://github.com/xiyuchengxu/jianxi)。本工程没有包含这两个仓库或其签名材料。
