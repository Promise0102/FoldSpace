<p align="center">
  <img src="docs/images/foldspace.png" width="100%" alt="FoldSpace 折境空间 · 上屏看视频，下屏操控或玩游戏">
</p>

<p align="center">
  <strong>Android 11+</strong>　·　Shizuku　·　无需 Root
</p>

<p align="center">
  <a href="https://github.com/Promise0102/FoldSpace/releases/download/v0.7.2/foldspace-0.7.2-signed.apk"><img src="docs/images/download.png" width="224" alt="下载折境空间 v0.7.2 签名 APK"></a>
</p>

<p align="center">
  <a href="https://github.com/Promise0102/FoldSpace/releases/tag/v0.7.2">发布说明</a> · <a href="https://github.com/Promise0102/FoldSpace/releases/download/v0.7.2/SHA256SUMS">校验文件</a> · <a href="docs/CHANGELOG.md">更新记录</a> · <a href="https://github.com/Promise0102/FoldSpace/issues">反馈问题</a>
</p>

把手机折到 **110°–140°**，保持 **3 秒**。开启自动悬停后，**FoldSpace 折境空间**会尝试把当前视频移到上半屏。刷抖音时，在下半屏上下滑动就能换视频，手指不会挡住画面。想边看边玩，点「游戏双开」选一款游戏。

> [!IMPORTANT]
> **作者的 OPPO Find N2 没有 Root。** v0.7.2 已通过桌面和 Android 模拟测试，尚未在真机上运行。Root 模式为实验功能，实际授权和分区触控仍待验证。[查看测试范围](docs/VALIDATION.md)

## 界面预览

<p align="center">
  <a href="docs/images/inner-home.png"><img src="docs/images/inner-home.png" width="49%" alt="内屏应用目录，上方是常用应用，下方是视频四宫格"></a>
  <a href="docs/images/inner-settings.png"><img src="docs/images/inner-settings.png" width="49%" alt="内屏双列设置，左侧是悬停角度与权限，右侧是授权方式和操作选项"></a>
</p>

<p align="center"><strong>应用目录</strong>　·　<strong>双列设置</strong><br><sub>Android 14 模拟界面与占位图标，点图可放大。</sub></p>

<details>
<summary>查看外屏布局、手势和玻璃效果设置</summary>

<p align="center">
  <a href="docs/images/cover-home.png"><img src="docs/images/cover-home.png" width="37%" alt="外屏应用目录与底栏"></a>
  <a href="docs/images/controls.png"><img src="docs/images/controls.png" width="37%" alt="设置中的上屏横滑切应用和轻量玻璃开关"></a>
</p>

</details>

## 开始使用

1. **安装应用。** 下载 [v0.7.2 签名 APK](https://github.com/Promise0102/FoldSpace/releases/download/v0.7.2/foldspace-0.7.2-signed.apk)。从本仓库的 0.7.1 升级可直接覆盖安装，更新后打开一次折境空间。
2. **连接 Shizuku。** 安装并启动 [Shizuku](https://shizuku.rikka.app/)，回到「折境空间 → 设置 → 授权方式」完成授权。此时就可以从四宫格手动打开应用。
3. **开启自动悬停。** 在设置中打开「自动悬停」，允许悬浮窗。保持亮屏解锁，回到桌面或打开想看的视频，再折起手机。

| 手机姿态 | 折境空间的动作 |
| --- | --- |
| **110°–140°**，连续 **3 秒** | 尝试接入前台应用。视频在上，游戏在下。从桌面进入时显示应用目录。 |
| 离开该范围，连续 **3 秒** | 收起悬停界面，尝试将分区中的应用放回主屏后台。 |
| 中途跨过角度边界，或熄屏后解锁 | 重新计时。熄屏期间暂停监测。 |

自动悬停需要系统提供铰链角度传感器。设备没有这项传感器时，仍可手动使用目录。自动进入不会额外启动上次搭配的游戏。

<details>
<summary><strong>已 Root 的设备</strong> · 使用独立授权方式</summary>

仅适用于已有超级用户管理器、可使用 `su` 的 Android 主用户。折境空间不会为手机获取 Root。超级用户权限范围很大，请只向可信安装包授权。

1. 进入「设置 → 授权方式 → Root」，点「授权并使用 Root」，在超级用户管理器中确认。浏览选项或在后台监测时不会发起请求。
2. 显示「Root · 已连接」后，无需启动 Shizuku。切换成功会收起原分区，失败则保留原方式。自动悬停仍需悬浮窗权限和铰链传感器。
3. 服务断开或进程重启后，点「重新连接 Root」。也可以选择「Shizuku → 切换到 Shizuku」。若要撤销系统记住的授权，请在超级用户管理器中操作。

</details>

## 手势和双开

| 想做什么 | 怎么操作 |
| --- | --- |
| 换一条视频 | 单开视频时，在下半屏上下滑动。轻点和滑动都会传给上方应用。 |
| 换一个视频应用 | 在上半屏左滑到下一个，右滑到上一个。每次手势只切换一个应用。 |
| 回到目录 | 单开视频时长按「返回」。轻点「返回」会让上方应用返回上一级。 |
| 上屏视频、下屏游戏 | 在播放页点「游戏双开」选游戏，或在目录点「双开」使用最近搭配。普通点击只打开所选应用。 |
| 只保留视频 | 点右侧边缘的 **‹** 展开侧栏，选择「单屏」。也可以分别操作「上返回」和「下返回」。 |
| 切换横屏 | 点「横屏」，再点「还原」或退出。不会修改系统自动旋转开关。 |

「双开」指两个不同应用同时运行，不复制账号或应用数据。折境空间独立运行，不修改 OPPO 系统组件或第三方应用。下半屏可用于触控或运行游戏，暂不支持单独显示评论区。

## v0.7.2 有什么变化

**两个新开关**都在设置页，修改后直接生效。

| 选项 | 默认 | 适用场景 |
| --- | --- | --- |
| 上屏横滑切应用 | 开 | 经常拖动进度条或翻图集时可以关闭，让上方应用直接接收左右滑动。下屏换视频不受影响。 |
| 轻量玻璃 | 关 | 保留深蓝渐变与高光，关闭实时折射和游戏背景取样。系统省电模式会临时开启，退出后恢复个人选择。 |

- **目录按需加载。** 只创建当前页和相邻页，视频、游戏分别保留页码。用 48 个模拟应用测试，首屏网格视图从 157 个降至 27 个。
- **双开共用连接。** 更换视频时保留下方游戏的 Shizuku 连接。打开目录或设置后，点击由当前面板接收，避免误触下方游戏。
- **后台减少重复工作。** 主界面和悬停服务共用铰链监听。移除每秒授权轮询和持续写入的角度、分区诊断文件。

[完整更新记录](docs/CHANGELOG.md) · [测试方法与结果](docs/VALIDATION.md) · [对比 v0.7.1](https://github.com/Promise0102/FoldSpace/compare/v0.7.1...v0.7.2)

## 常见问题

**为什么抖音切屏后又从头播放？**

应用可能在显示区域或窗口尺寸变化后重建页面。折境空间会尝试恢复可用的播放进度，但无法保证续播。触控后会停止后续恢复尝试。

**为什么有些游戏暂停，或者视频黑屏？**

部分应用限制辅助显示、失去焦点时暂停，或独占音频。受保护的视频也可能黑屏。遇到兼容问题时，可先单独打开该应用测试。

**点应用后进入授权页怎么办？**

先检查所选授权方式是否已连接。Shizuku 停止后需要重新启动。Root 服务断开时要手动重连。连接超时后可点按错误提示重试。

提交 [Issue](https://github.com/Promise0102/FoldSpace/issues/new) 时，请附上机型、系统版本、授权方式、目标应用版本和复现步骤。截图请遮挡通知、账号等个人信息。

<details>
<summary><strong>权限与本地数据</strong></summary>

- 悬浮窗用于显示半展开界面。自动监测使用前台服务，不申请通知展示权限。系统仍可能显示前台服务提示。
- Shizuku 或 Root 服务用于读取前台任务、创建临时显示区、移动应用、传递触控及读取可用的播放状态。部分系统限制后台归还操作，退出时可能短暂切换前台。
- 应用不申请联网权限。最近使用、应用搭配和设置均保存在本机。玻璃效果使用的游戏缩略图只保留在内存中。旧版本留下的诊断文件不会自动删除。

</details>

## 开发与构建

[Rust 核心](docs/RUST.md) 负责折叠计时、应用配对、手势和分区状态。Java 负责 Android 界面、传感器、Binder、Shizuku 和 libsu。液态玻璃使用 AGSL 着色器。

<details>
<summary><strong>在 Windows 上构建 APK</strong> · PowerShell 7，无需 Gradle</summary>

准备 JDK 17+、Rust 1.90+ 和 Cargo。Android SDK 需要 API 37、Build Tools 36.0.0 和 NDK 28.2.13676358。设置 `JAVA_HOME` 和 `ANDROID_HOME` 或 `ANDROID_SDK_ROOT`，在仓库根目录运行以下命令。

```powershell
rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android i686-linux-android
pwsh -File ./scripts/Test-FoldSpaceControls.ps1
pwsh -File ./scripts/Build-FoldSpace.ps1
```

构建脚本校验[固定依赖](foldspace/libs/dependencies.json)，首次构建在 `signing/` 生成本地密钥，输出到 `output/`。请妥善保留自己的密钥。自行签名的包无法覆盖使用不同证书的正式发布包。

默认拒绝覆盖同名输出。用 `-OutputDirectory ./build-output` 可更换目录。可通过 `-BuildToolsVersion`、`-AndroidPlatform` 和 `-Ndk` 指定工具链。版本号须与 AndroidManifest.xml 和 Cargo.toml 一致。

</details>

<details>
<summary><strong>校验下载的安装包</strong></summary>

包名为 `com.mkf.foldspace`，版本码为 `16`。同一安装包支持 arm64-v8a、armeabi-v7a、x86_64 和 x86。在下载目录执行以下命令，将结果与 [SHA256SUMS](https://github.com/Promise0102/FoldSpace/releases/download/v0.7.2/SHA256SUMS) 中的值比较。

```powershell
Get-FileHash ./foldspace-0.7.2-signed.apk -Algorithm SHA256
```

</details>

---

<p align="center">
  <a href="docs/RUST.md">Rust 实现</a>　·　<a href="docs/VALIDATION.md">验证记录</a>　·　<a href="THIRD_PARTY_NOTICES.md">第三方许可</a>　·　<a href="LICENSE">MIT License</a>
  <br><sub>FoldSpace · 折境空间　© 2026 Promise0102</sub>
</p>
