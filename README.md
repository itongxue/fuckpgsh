# fuckpgsh

**我只是想洗个澡。**

开发语言：**Kotlin**

一款免费、无广告的 Android 校园洗浴客户端。支持扫码、最近设备、收藏、解锁计时和订单核对。项目采用 [MIT 许可证](LICENSE)。

第三方 Android 洗浴客户端。应用 ID 为 `cn.dmtx.fuckpgsh`，最低 Android 14（API 34），目标 API 37。仅声明联网和相机权限。

## 当前验证范围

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
- AboutActivity.kt 负责关于页，文案位于 app/src/main/res/values/about.xml
- Glass.kt 包含液态玻璃着色器、矢量水滴与图标
- ScanActivity.kt 和 Codes.kt 负责相机、相册及二维码识别
- Service.kt 负责本机加密和 HTTPS 通信
- Rules.kt 和 ClientTest.kt 包含订单匹配、状态与金额判定及测试

工程采用原生 Kotlin Views。使用 ZXing Core 3.5.3，Apache 2.0 许可见 app/src/main/assets/Zxing.txt。设备流程参考 https://github.com/wzs0512/qiekj-android 与 https://github.com/xiyuchengxu/jianxi 。本工程没有包含这两个仓库或其签名材料。
