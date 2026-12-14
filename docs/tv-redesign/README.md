# YTmusic 电视端改造

坐在沙发上，只用方向键、确认和返回，能找到歌、开始播放、查看歌词、调整队列，再回到刚才选歌的位置。用户应该始终看得清正在播哪首、遥控器选中了什么、按返回会去哪里。

本文说明这个 fork 的电视端目标和检查方法。设计原型用于比较交互，原生应用的验证结果另记。约束与取舍见 [架构决策记录](adr/README.md)，重复出现的缺陷见 [review.md](../../review.md)。

**2026-12-14 播放排查**　[从 TV-008 交接记录接手](playback-handoff.md)。日用版能恢复队列，专辑播放仍未通过。先核对源码版本和首个播放请求。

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
| 内容切换 | [TvPlayerPresentation](../../app/src/tv/kotlin/com/auramusic/app/ui/tv/TvPlayerPresentation.kt)、[TvPlayerMedia](../../app/src/tv/kotlin/com/auramusic/app/ui/tv/TvPlayerMedia.kt) | 按曲目隔离媒体请求，保留手动选择，确认首帧后显示视频 |

## 设计如何取舍

沿用 [ADR 0003](adr/0003-top-navigation-and-player-panels.md) 的顶部导航、大封面和浏览页快捷队列。[首次确认直接进入播放器](adr/0007-tv-feedback.md)，浏览详情只打开对应内容。详情与浏览页返回沿用条目焦点书签。

打开播放页或更换曲目时，已确认且能播放的 MV 全屏等比显示。没有可用 MV 时，同步歌词或普通歌词自动全屏，无需再按确认。两者都没有时居中显示封面，队列按需打开。中文歌词采用思源宋体 Bold，英文采用 Manrope 600/450。后续调整见 [内容与焦点](adr/0009-tv-playback-navigation.md)。详见 [播放内容选择](adr/0005-player-content.md) 和 [顶栏与歌词排版](adr/0006-tv-typography.md)。

## 验收路径

| 场景 | 遥控器操作 | 通过条件 |
| --- | --- | --- |
| 启动和刷新 | 有保存队列时冷启动，目录加载时把焦点移到另一个页签，长按横向移动再松开 | 空闲冷启动落在可打开或播放的卡片，已选中的页签不被后来数据抢焦点，松开后不持续跳动，边缘焦点框完整 |
| 找歌和返回 | 进入非首行歌单，选中非首曲播放，打开队列，逐层返回 | 先关闭最上层面板，最终回到来源歌单和同一首歌，首页原卡片与滚动位置可恢复 |
| 搜索 | 输入关键词，返回收键盘，打开结果，再返回 | 收键盘不会退出搜索，原关键词和选中结果保留，无结果时能继续编辑 |
| 播放控制 | 暂停、恢复，移动到进度条调整位置，再选择下一首 | 每次确认只执行一次，调进度不误切歌，迷你播放器和全屏曲目信息一致 |
| 歌词和队列 | 从非当前搜索结果只按一次确认进播放器，松手观察，退出全屏，选择队列并换曲 | 无 MV 有词自动全屏，手动回到分栏后保持，换曲后按新内容重新判断 |
| 播放失败 | 音源持续报错时按播放位上的重试按钮，再按返回 | 可重新请求音源和离开播放页，音源是否恢复单独记录 |
| MV 与手动选择 | 快进、切换队列和歌词，连续换曲，模拟视频请求失败 | 画面等比、播控可唤回，单音轨，不重播；旧请求不改变手动选择或下一首画面 |
| 歌手与 MV | 在分栏、封面、全屏从上一首向左到歌手，选人再返回。搜索切视频，打开有 MV 标的项目 | 同一曲目进度继续，焦点回歌手，缺失频道仅进入姓名搜索。片头、错版和非官方视频不误挂 |
| 仅用方向键编辑 | 收键盘，左右定位，下到退格并确认，再唤出键盘插入 | 后文保留，移动光标不重搜，输入法组合中不抢方向键 |
| 沉浸显示 | 打开快捷队列、关闭输入法或弹窗、返回前台 | 无常驻系统栏，临时手势可用，焦点留在原入口 |
| 容错和恢复 | 测试长标题、空库、断网重试、关闭弹窗及后台返回 | 控件可达、文字不遮挡，恢复后无重复启动或错误跳转，失效条目有可见的替代焦点 |

| 音乐库焦点 | 先选专辑，再左、确认到艺人，继续左、确认到歌单；快速切换、长按、等待数据和返回 | 记录按下前、抬起后、内容稳定后的焦点、选中标记和内容，三者一致。聚焦且选中时用深绿圆点，失焦后用底线 |
| 首页和收藏 | 匿名、合成登录、测试账号分开验证，换频道、退出、关闭同步、分页中断再重试 | 首屏和续页遵循偏好，重名栏目保留，旧账号结果不回流，不删本地内容 |
| 静置 | 全屏歌词播放超过系统休眠时间，暂停、切后台、回前台。手动退出全屏，等 6 秒。回首页等 25 秒 | 核对窗口保亮与媒体进度、首尾歌词、长标题、按键唤回，搜索和菜单不被打断 |

## 验证与回退

每轮记录基线和改版提交、构建变体、系统版本、架构、分辨率、数据来源、按键顺序与实际结果。按“通过、失败、未测”标注，并链接可复查的测试或脱敏证据。原型、原生模拟器、真机分别记录。模拟数据不能证明在线音源可用，进度条移动也不能单独证明有声播放。已有的 [Android TV 实验环境](../implementation/ANDROID_TV_LAB.md) 记录了特定主机的配置，使用前先核实环境差异。

安装前核对签名、应用标识和所有内容提供方，检查测试包的更新入口不会误装原版。若不满足共存要求，停止分发该包。若已并装且需要回退，切回原版即可。卸载测试版会清除它自己的本地数据，需先确认数据可以舍弃。出现回归时，保留复现条件，修复后复跑失败路径和相邻路径。

## 第一期构建与复测

在工作树根目录运行。相邻的 `../work` 保存本轮独立的 JDK 21、Gradle 9.4.1 缓存、镜像 init script 和测试脚本。构建脚本保留仓库的依赖版本，并把 Gradle JVM 限制到 4 GiB。逐项执行构建，避免多个变体的 Kotlin 编译或 R8 同时占用内存。

二期原生布局以 1920×1080、320 dpi 时的 960×540dp 为参考尺寸。进入对照或复测前核对两侧 APK 的分辨率、曲目和界面状态。

```sh
(cd ../wt-base && ../work/with-signing ../work/gradle-local \
  :app:assembleFossTvArm64Debug :app:processFossTvArm64ReleaseMainManifest \
  :app:testFossTvArm64DebugUnitTest)
../work/with-signing ../work/gradle-local :app:assembleFossTvArm64Projector
../work/with-signing ../work/gradle-local :app:assembleFossTvArmeabiProjector
../work/with-signing ../work/gradle-local :app:testFossTvArm64DebugUnitTest
../work/with-signing ../work/gradle-local \
  :app:assembleFossTvArm64Debug :app:assembleFossTvArm64DebugAndroidTest
```

投影版所有语言使用同一个显示名称 **YTmusic**。应用标识为 `com.auramusic.app.projector`，关于页面继续署名上游 AuraMusic 项目及 GPL-3.0 许可证。显示名称、横幅和原版身份的边界见 [ADR 0004](adr/0004-projector-display-name.md)。它使用 FOSS TV 源码和 release 的 R8 设定。签名从 `AURAMUSIC_PROJECTOR_KEYSTORE` 与 `AURAMUSIC_PROJECTOR_STORE_PASSWORD` 读取，别名为 `projector`。签名材料存放在独立工作区的 `../keys`。基线工作树仍是 `b71ede11`，本地 init script 给基线 debug APK 指定测试签名。基线 release 的合并清单用于核对正式包身份。

运行测试前，用本地 `apksigner verify --print-certs`、`aapt dump badging` 和清单对照检查包名、签名、ABI 与权限。投影版去掉了安装外部 APK 的权限和上游更新入口，保留用于音频会话的系统 intent。其提供方 authority 和 AndroidX 签名权限随应用标识隔离。

```sh
work="$(cd ../work && pwd)"
ANDROID_AVD_HOME="$work/avd" ANDROID_USER_HOME="$work/android-user" \
  "$ANDROID_HOME/emulator/emulator" -avd aura28 -port 5570 \
  -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader_indirect
```

使用 `../work/tv-adb` 操作独立模拟器。该脚本只接受 `emulator-5570` 与 `emulator-5572`。API 28 默认 ARM64 镜像无 Google Play 服务，API 31 Android TV ARM64 镜像自带服务。电视 Activity 按 960dp 参考宽度归一化，保留应用内界面大小偏好。下载记录保存官方元数据校验和。ARM64 模拟器用于原生交互，32 位 ARM APK 用清单、签名和 ELF 静态核对。

```sh
../work/tv-adb install app/build/outputs/apk/fossTvArm64/projector/app-foss-tv-arm64-projector.apk
../work/tv-adb shell am start -W -n com.auramusic.app.projector/com.auramusic.app.TvMainActivity
python3 ../work/remote.py ../evidence/p1/projector home-search \
  observe KEYCODE_DPAD_RIGHT KEYCODE_DPAD_RIGHT KEYCODE_DPAD_CENTER
../work/tv-adb shell dumpsys media_session
../work/tv-adb shell dumpsys audio
```

每轮用 `../work/remote.py` 记录按键后的焦点节点和原生截图。播放以媒体会话状态与 AudioTrack 状态为证据。基线截图、逐键日志、构建日志和清单差异位于 `../evidence/p1`。已覆盖与待测场景以当轮记录为准。

## 第二期证据

整合版在两套 ARM64 模拟器上按键复测。每套设备用同一签名包，检查已安装文件的 SHA-256。另装开发版执行本地音频和播放列表仪器测试。对应日志在 `../evidence/p2/integration/` 与各设备的逐键目录。上一轮 108 项 JVM 检查通过，含 102 项电视用例。API 28 的 11 项仪器测试用于检查播放逻辑、定时、随机和源替换。抽屉开关、系统栏与真实播放需另外核查，详见 [重复问题](../../review.md)。

- 模拟器的逐项遥控器结果、构建日志与前后截图见 `../evidence/p2`，签名包和校验和见 `../evidence/apk`。二期使用 `../work/p2-drive.py` 对每次按键保存焦点节点、坐标和截图，逐项结果见 `../work/p2-out/report.md`。测试 APK 用 `am instrument -w com.auramusic.app.debug.test/androidx.test.runner.AndroidJUnitRunner` 运行，网络播放记录和本地音频测试结果分别记录。
- 两架构、各语言的包标签对照见 `../evidence/p2/label-compare.md`。系统桌面截图和应用内部截图分别留档。
- 真机上的 32 位 ARM 播放、遥控器连发速率和实际投影清晰度尚未验证。

## 全屏歌词复测

先运行 `./gradlew :app:testFossTvArm64DebugUnitTest`，检查同步与普通歌词、视频首帧和失败、迟到结果、手动分栏与重复条目。用同一首歌在两套模拟器各录一次旧版和新版。从非当前曲目的第一次确认起，先不按任何键，核对全屏画面、媒体会话进度和活动音轨。随后单独测试退出全屏、队列、切歌与恢复焦点。旧数据和独立测试数据分开保留，重试按钮生效与实际恢复播放须分别验证。复测记录和双架构校验文件保存在独立的 `../evidence/tv-feedback/engineering/` 目录。
