<p align="center">
  <img src="zsmth-logo.png" alt="zSMTH" width="200">
</p>

# RzSMTH-Android

水木社区 BBS 第三方 Android 客户端，基于 [zfdang/zSMTH-Android](https://github.com/zfdang/zSMTH-Android) 修改的个人使用版本，显示名为 **RzSMTH**。

## 相对上游的改动

1. 登录流程改为桌面版页面，移除腾讯验证码
2. 修复登录后仍显示「点击登录」
3. 修正图片 CDN 域名
4. 附件图片强制走主站
5. 调整字体档位
6. 新增「屏蔽设置」
7. 应用改名
8. 主界面改为底部四栏导航
9. 新增「我的」页面
10. 版面主题排序方式
11. 图片分享
12. 信息流

## 版本更新

完整的版本变更记录见 [ChangeLog.md](ChangeLog.md)。

## 上游与致谢

本项目全部基础功能来自 [zfdang/zSMTH-Android](https://github.com/zfdang/zSMTH-Android)，包括 RxJava + Retrofit2 + OkHttp3 的网络层、Fresco 图片加载、Jsoup 页面解析等。感谢原作者 zfdang 及所有贡献者。

上游项目地址：<http://zsmth.zfdang.com/>

## 免责声明

本仓库为个人学习与自用目的的修改版本，与水木社区官方无关。请遵守论坛规则，合理使用。

## 本地构建与签名

用 `./gradlew :app:assembleDebug` 构建调试版。运行 `./gradlew :app:assembleRelease` 时，Gradle 从当前用户的 `~/.android/rzsmth/` 目录读取以下文件。

- `release.jks` 存放自己的签名密钥。
- `signing.properties` 包含 `storePassword`、`keyAlias` 和 `keyPassword` 三个属性，每行一个 `名称=值`。

配置齐全时生成 `RzSMTH-release.apk`。缺少配置时生成 `RzSMTH-release-unsigned.apk`，需签名后才能安装。请在仓库外单独备份密钥和密码。
