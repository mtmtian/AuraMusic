# AuraMusic 投影版改造

坐在沙发上，只用方向键、确认和返回，能找到歌、开始播放、查看歌词、调整队列，再回到刚才选歌的位置。用户应该始终看得清正在播哪首、遥控器选中了什么、按返回会去哪里。

本文说明这个 fork 的电视端目标和检查方法。设计原型用于比较交互，原生应用的验证结果另记。约束与取舍见 [架构决策记录](adr/README.md)，重复出现的缺陷见 [review.md](../../review.md)。

## 起点与边界

从 [上游基线](https://github.com/TeamAuraMusic/AuraMusic/commit/b71ede11e88c24e42c73038e88b91b1632dc1d76) 开始。原版已有独立电视入口、方向键导航、搜索、媒体库和播放器。改造集中在大屏可读性、操作路径与状态恢复。首要兼容目标为 Android 9、32 位 ARM、无 Google Play 服务的电视设备，常用画幅为 16:9。

保留已有数据源、播放能力、账户与本地化资源。手机端、桌面端、系统桌面和硬件设置不在改造范围。测试包须能和原版共存，保留原版数据和启动入口。两份应用各自保存本地数据，不假定登录态和歌单缓存互通。

## 从代码哪里开始看

| 要改的行为 | 基线入口 | 需要一起检查 |
| --- | --- | --- |
| 启动、设备兼容与共存 | [构建变体](../../app/build.gradle.kts)、[电视清单](../../app/src/tv/AndroidManifest.xml) | 合并后的清单、应用标识、内容提供方、电视启动入口、更新目标 |
| 首页、搜索、音乐库和迷你播放器 | [TvApp](../../app/src/tv/kotlin/com/auramusic/app/ui/tv/TvApp.kt)、[TvComponents](../../app/src/tv/kotlin/com/auramusic/app/ui/tv/TvComponents.kt) | 异步刷新、焦点反馈、标题截断、播放中标记 |
| 详情、设置和返回 | [TvNavigation](../../app/src/tv/kotlin/com/auramusic/app/ui/tv/TvNavigation.kt)、[详情](../../app/src/tv/kotlin/com/auramusic/app/ui/tv/TvDetailScreens.kt)、[设置](../../app/src/tv/kotlin/com/auramusic/app/ui/tv/TvSettingsScreens.kt) | 顶层切换、弹窗、滚动位置和来源条目 |
| 播放、歌词和队列 | [TvPlayer](../../app/src/tv/kotlin/com/auramusic/app/ui/tv/TvPlayer.kt)、[TvPlayback](../../app/src/tv/kotlin/com/auramusic/app/ui/tv/TvPlayback.kt) | 播放状态、当前曲目、进度、媒体键和返回顺序 |

## 设计如何取舍

比较两种方向。一种把大封面和逐行歌词放在中心，另一种借鉴 [Spotify 电视端](https://newsroom.spotify.com/2023-11-09/find-your-favorite-audio-more-easily-with-the-redesigned-spotify-on-tv-experience/) 的常听入口与待播队列。用相同曲目、历史记录、画幅和起始焦点分别执行下表，记下按键次数、误触和找不到焦点的步骤。没有历史记录时再走一遍。先排除无法完成任务的方案，再比较操作成本和远距离辨识度。最终选择和放弃的理由记入 ADR。

## 验收路径

| 场景 | 遥控器操作 | 通过条件 |
| --- | --- | --- |
| 启动和刷新 | 冷启动，内容加载时移到另一行，长按横向移动再松开 | 首个操作有明确落点，刷新不抢焦点，松开后不持续跳动，边缘焦点框完整 |
| 找歌和返回 | 进入非首行歌单，选中非首曲播放，打开队列，逐层返回 | 先关闭最上层面板，最终回到来源歌单和同一首歌，首页原卡片与滚动位置可恢复 |
| 搜索 | 输入关键词，返回收键盘，打开结果，再返回 | 收键盘不会退出搜索，原关键词和选中结果保留，无结果时能继续编辑 |
| 播放控制 | 暂停、恢复，移动到进度条调整位置，再选择下一首 | 每次确认只执行一次，调进度不误切歌，迷你播放器和全屏曲目信息一致 |
| 歌词和队列 | 从有歌词曲目切至无歌词曲目，打开队列，选另一首 | 旧歌词及时消失，仍可操作播放与队列，浏览焦点与当前曲目各自清晰 |
| 容错和恢复 | 测试长标题、空库、断网重试、关闭弹窗及后台返回 | 控件可达、文字不遮挡，恢复后无重复启动或错误跳转，失效条目有可见的替代焦点 |

## 验证与回退

每轮记录基线和改版提交、构建变体、系统版本、架构、分辨率、数据来源、按键顺序与实际结果。按“通过、失败、未测”标注，并链接可复查的测试或脱敏证据。原型、原生模拟器、真机分别记录。模拟数据不能证明在线音源可用，进度条移动也不能单独证明有声播放。已有的 [Android TV 实验环境](../implementation/ANDROID_TV_LAB.md) 记录了特定主机的配置，使用前先核实环境差异。

安装前核对签名、应用标识和所有内容提供方，检查测试包的更新入口不会误装原版。若不满足共存要求，停止分发该包。若已并装且需要回退，切回原版即可。卸载测试版会清除它自己的本地数据，需先确认数据可以舍弃。出现回归时，保留复现条件，修复后复跑失败路径和相邻路径。

## 第一期构建与复测

在工作树根目录运行。相邻的 `../work` 保存本轮独立的 JDK 21、Gradle 9.4.1 缓存、镜像 init script 和测试脚本。构建脚本保留仓库的依赖版本，并把 Gradle JVM 限制到 4 GiB。逐项执行构建，避免多个变体的 Kotlin 编译或 R8 同时占用内存。

```sh
(cd ../wt-base && ../work/with-signing ../work/gradle-local \
  :app:assembleFossTvArm64Debug :app:processFossTvArm64ReleaseMainManifest \
  :app:testFossTvArm64DebugUnitTest)
../work/with-signing ../work/gradle-local :app:assembleFossTvArm64Projector
../work/with-signing ../work/gradle-local :app:assembleFossTvArmeabiProjector
../work/with-signing ../work/gradle-local :app:testFossTvArm64DebugUnitTest
```

投影版使用应用标识 `com.auramusic.app.projector`，启动名称为 AuraMusic Projector。它使用 FOSS TV 源码和 release 的 R8 设定。签名从 `AURAMUSIC_PROJECTOR_KEYSTORE` 与 `AURAMUSIC_PROJECTOR_STORE_PASSWORD` 读取，别名为 `projector`。签名材料存放在独立工作区的 `../keys`。基线工作树仍是 `b71ede11`，本地 init script 给基线 debug APK 指定测试签名。基线 release 的合并清单用于核对正式包身份。

运行测试前，用本地 `apksigner verify --print-certs`、`aapt dump badging` 和清单对照检查包名、签名、ABI 与权限。投影版去掉了安装外部 APK 的权限和上游更新入口，保留用于音频会话的系统 intent。其提供方 authority 和 AndroidX 签名权限随应用标识隔离。

```sh
work="$(cd ../work && pwd)"
ANDROID_AVD_HOME="$work/avd" ANDROID_USER_HOME="$work/android-user" \
  "$ANDROID_HOME/emulator/emulator" -avd aura28 -port 5570 \
  -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader_indirect
```

使用 `../work/tv-adb` 操作独立模拟器。该脚本只接受 `emulator-5570` 与 `emulator-5572`。在 1920×1080、320 dpi 下运行了无 Google Play 服务的 API 28 默认 ARM64 镜像，以及系统自带 Google Play 服务的 API 31 Android TV ARM64 镜像。系统在这个分辨率下报告 960×540dp，电视 Activity 沿用上游的应用内宽度归一化。下载记录保存官方元数据的校验和。ARM64 模拟器用于原生交互，32 位 ARM APK 用清单、签名和 ELF 静态核对。

```sh
../work/tv-adb install app/build/outputs/apk/fossTvArm64/projector/app-foss-tv-arm64-projector.apk
../work/tv-adb shell am start -W -n com.auramusic.app.projector/com.auramusic.app.TvMainActivity
python3 ../work/remote.py ../evidence/p1/projector home-search \
  observe KEYCODE_DPAD_RIGHT KEYCODE_DPAD_RIGHT KEYCODE_DPAD_CENTER
../work/tv-adb shell dumpsys media_session
../work/tv-adb shell dumpsys audio
```

每轮用 `../work/remote.py` 记录按键后的焦点节点和原生截图。播放以媒体会话状态与 AudioTrack 状态为证据。基线截图、逐键日志、构建日志和清单差异位于 `../evidence/p1`。已覆盖与待测场景以当轮记录为准。
