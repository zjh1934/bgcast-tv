# 后台投屏 · 电视端 (bgcast-tv)

和手机端 [bgcast-phone](../bgcast-phone) 配套使用：手机上选一个 App，**在手机后台的虚拟屏幕里运行**，
画面和声音实时推到这台电视上；手机前台照常使用，互不影响。

- 包名固定：`com.bgcast.tv`（签名也固定，CI 每次构建都能直接覆盖安装）
- 体积很小（几百 KB）、纯系统 API、H.264 硬解码，适合性能一般的电视
- 待机界面显示本机 IP 和 6 位配对码；手机第一次连接时输入一次即可
- 自带前台服务常驻监听：手机一发起投屏，电视会自动跳到投屏画面，结束后自动退回

兼容范围：支持 **Android 4.4（API 19）及以上**的老电视/老盒子；H.264 解码自动适配新老系统（API19 用 getInputBuffers，API21+ 用 getInputBuffer）。

## 下载安装

GitHub Actions 每次推送都会构建，并发布到固定地址（仓库需为 public）：

```
https://github.com/zjh1934/bgcast-tv/releases/download/latest/bgcast-tv.apk
```

安装到电视的几种办法（任选）：

1. U 盘：把 `bgcast-tv.apk` 拷进 U 盘，插电视，用电视自带文件管理器安装；
2. 手机 Termux：`pkg install android-tools`，电视开启「网络调试/ADB 调试」后  
   `adb connect 电视IP:5555 && adb install -r bgcast-tv.apk`；
3. 电视浏览器 / 当贝等应用市场直接下载上面的链接。

之后升级：重新执行同样的安装即可（覆盖安装，配对码和设置都保留）。

## 使用

1. 电视和手机连同一个 Wi-Fi/局域网，打开电视端「后台投屏」，看到 IP 和配对码；
2. 手机端选择这台电视（会自动发现），首次输入配对码；
3. 在手机端点一个 App，电视就开始显示。遥控器：方向键/确定/返回会转发到手机虚拟屏里的 App；  
   **长按返回键约 1 秒 = 结束投屏**；音量键、主页键仍由电视系统处理。

## 协议

两端用 TCP 45888（视频/音频/按键）+ UDP 45889（发现）通信，协议见 `Proto.java`。
