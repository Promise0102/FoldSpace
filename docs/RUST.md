# FoldSpace 0.7.2 的 Rust 实现

`foldspace/rust` 是一个 Cargo 工程，生成名为 `foldspace` 的动态库。应用与分区服务分别加载库，各自持有状态。分区服务默认通过 Shizuku 运行，也可选择 libsu RootService。

| 模块 | Rust 负责的行为 | Android 侧 |
| --- | --- | --- |
| [posture.rs](../foldspace/rust/src/posture.rs) | 110°–140°连续 3 秒进入，范围外连续 3 秒退出，横向手势识别，方向确认及超时 | 传感器、时钟、触摸事件和 Activity 方向请求 |
| [overlay.rs](../foldspace/rust/src/overlay.rs) | 决定何时查询前台、展示、取消、收起和等待退出，处理锁屏与过期事件 | 读取权限和屏幕状态，接收广播，创建、移除悬浮窗 |
| [workspace.rs](../foldspace/rust/src/workspace.rs) | 分类、推荐、配对、翻页、上下分区及贴边栏布局 | 应用图标、中文排序、偏好存取、View 和动画 |
| [client.rs](../foldspace/rust/src/client.rs) | 授权方式选择和按钮状态、自动监测启用与恢复、两区共享授权请求、连接和释放顺序 | 权限窗口、Shizuku 或 libsu 绑定、串行 Binder 请求 |
| [host.rs](../foldspace/rust/src/host.rs) | 显示会话路由、任务选择、后台事务顺序与清理、播放恢复判断及坐标 | 调用者身份检查、系统任务、VirtualDisplay、MediaSession 和输入事件 |
| [render.rs](../foldspace/rust/src/render.rs) | 采样节流、缩略图界限、玻璃参数、触控和拖动几何 | 原 AGSL、Canvas、RenderNode、TextureView 和 Matrix |

## 进程与生命周期

每个窗口或会话在 Java 侧保存独立的数值状态。事件进入 Rust 后，状态机返回下一状态和待执行的动作。Java 先保存状态再执行动作，因此系统同步回调也能看到最新状态。跨进程通信继续使用 Binder，Rust 不在两个进程之间传递指针。触控区仅把尺寸交给 Rust 计算，屏幕内容和 Android 对象仍由所属线程管理。

应用进程通过 `System.loadLibrary` 加载。分区服务从 PackageManager 获取本应用的 `nativeLibraryDir`，按绝对路径加载系统安装的库。Manifest 显式启用原生库提取，服务版本提升至 12。两个进程都检查 JNI 接口版本。后台归还时，Rust 通过一次调用内的 Java 桥接对象操作系统事务，只有确认临时容器为空才删除。

分区协议 v2 在显示区 ID 外附带所属控制器的 Binder。每个分区用独立的串行队列维护启动、输入、调整尺寸、退出顺序。已启动的触控请求不再排在另一分区的启动任务后面。连续移动积压时保留首个和最新移动样本，按下、抬起、多指增减、返回和尺寸变化都中止合并。服务仅向仍属于当前控制器的临时显示区发送触控。退出时先取消未完成手势，再归还任务。

主界面和悬停服务共享传感器注册，各自保留连续计时状态。应用列表和图标分开加载，目录只保留当前页和直接相邻页的视图。静态背景复用绘制结果。实时玻璃从下方游戏 Surface 异步获取最长边 480 像素的缩略图，旧尺寸、已关闭窗口和轻量模式会丢弃未完成的请求结果。

RootAccess 只从设置按钮发起连接。应用用一次临时 shell 启动 libsu 的非守护服务，通过单次 Binder 回调检查系统提供的 UID 为 0，核对服务版本，再保存选择并关闭临时 shell。ShellHostService 校验调用方为本应用的完整 UID。HostBinding 固定每个客户端的连接方式，切换时等待旧会话释放。后台只复用当前已验证的连接。

## 构建与检查

按 [README](../README.md) 配置工具链后，从仓库根目录运行以下命令。

```powershell
pwsh -File ./scripts/Test-FoldSpaceControls.ps1
pwsh -File ./scripts/Build-FoldSpace.ps1
```

测试脚本顺序执行 Rust 单测、桌面动态库编译、Java 适配器编译和独立 JVM 测试。服务加载测试使用空的库搜索目录，再按绝对路径加载桌面库。该测试无法验证 Android 进程的链接器命名空间和设备的系统策略。

构建脚本使用 Cargo.lock 和 NDK clang，为 ARM64、ARMv7、x86_64 和 x86 编译 Android API 30 动态库。应用最低 Android 11。签名前从 APK 中读取各个库，核对 ELF 架构、加载段对齐、SONAME 和 javac 头文件中的全部 JNI 方法名。签名后检查 APK 对齐和签名。构建详情和各库的 SHA-256 在 APK 旁的 `.build.json` 中。

Windows GNU 链接器对中文路径的支持有限。脚本默认把 Cargo 编译缓存放在 `%LOCALAPPDATA%\FoldSpace\rust-target`，可用 `CARGO_TARGET_DIR` 覆盖。若使用独立安装的 Rust，请将工具链放在英文路径。脚本优先使用 PATH 中的 Cargo，也支持本机的 FoldSpace 独立工具链。

## Find N2 验收

1. 覆盖安装并打开应用，确认旧偏好仍可读取。开启 Shizuku、悬浮窗和自动悬停，确认服务可以加载原生库。
2. 从桌面和正在运行的抖音分别测试。保持在 110°–140° 三秒，观察目录或当前应用。离开范围三秒，观察后台归还。中途跨界后应重新计时。
3. 普通选择只启动一个应用。单开视频时用下半区切换抖音视频，再点击“游戏双开”，确认下半区接收游戏触控。上半区左右滑动每次只切换一个视频应用。
4. 展开并收起右侧工具栏，测试横屏、还原、锁屏、快速退出与重新进入。观察原系统旋转开关、视频重播、音频和游戏焦点。

0.7.2 已完成桌面和 Android 模拟测试。还需在设备上检查 Shizuku、游戏多指操作、切换期间的输入与动画、息屏唤醒和系统省电模式。Root 模式另需已取得 Root 的设备。详见 [验证记录](VALIDATION.md)。
