# FuckPGSH · 胖乖生活第三方ios版（苹果系统版）

**FuckPGSH 是面向胖乖生活用户的非官方 ios 手机客户端。** 使用胖乖生活账号登录，即可扫码洗浴、查看最近使用的设备、收藏常用设备。**我也只是想洗个澡。**

## 说明

1. 本项目由个人独立开发（由“大毛同学”的安卓版开发而来），与胖乖生活及其运营方无隶属关系。设备服务、计费和订单均由胖乖生活平台处理。
2. 本软件基本功能与官方“胖乖生活” 一致，可理解为绿色、纯净、无广告版的胖乖生活！
3. 本软件仅适用于ios系统（苹果系统），如果你是安卓用户可移步至 [胖乖生活第三方安卓版](https://github.com/maobenda/fuckpgsh/releases/latest)，查看并下载。
4. 由于上架苹果软件商店（APP Store）需要花费**688元人民币/年**，本人无力上架，请有需要的同学自行侧载安装哦（侧载一次可免费使用7天，到期要自行续签）。


## 下载与安装

1. [下载最新版 APK](https://github.com/itongxu/fuckpgsh/releases/latest) 。
2. 使用侧载的方式，装入你的iPhone手机。侧载教程很多，大家可自行搜索。

## 问题反馈

有问题可联系**小艾同学**，发邮件到 [jianphp@163.com](mailto:jianphp@163.com)或添加微信 `xtay_wvfp`，提交问题。请注明应用版本、出错步骤。

登录凭证只在本机加密保存。平台明确提示登录失效时，应用会移除旧凭证并提示重新登录。网络异常和限流不会清除凭证。如有进行中的洗浴，请先在设备上确认状态。


## 构建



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
