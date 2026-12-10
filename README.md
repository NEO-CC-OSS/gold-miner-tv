# 黄金矿工 TV 版（swf2js 版，个人自用移植）

底子：4399《黄金矿工中文版》（2005 年 Flash 原版，SWF v6 / AS2），模拟器：ienaga/swf2js 0.7.24
（纯 JavaScript + canvas 2D，离线打包进 APK，不走 CDN、不登录、不联网）。
打开即是游戏：全屏横屏，Leanback 启动，声明不需要触屏，应用内无登录、无额外菜单。

> 本仓库只含壳子，**不含游戏本体 `game.swf`**（版权文件，需自备，见 `GAME-SWF.md`）。

## 为什么换成 swf2js

之前用的是 Ruffle 0.8.0（WebAssembly）版，见 git 历史 commit `ec4054d`。
它在电视上每次冷启动要 **50 秒左右**：12.5 MB wasm 每次都要完整重编译。
电视 WebView 是 Chrome 70，而 Chrome 的 wasm 代码缓存要 Chrome 75 才有，
IndexedDB 存编译好的 `WebAssembly.Module` 也被 Chromium 拒绝，所以冷启动
快不起来。swf2js 是纯 JS，没有 wasm 编译这一步，桌面实测加载 600–1000ms，
真机实测启动"很快"（见下"已验证"）。

代价：swf2js 的 AS2 兼容不如 Ruffle 完整，本仓库的 `swf2js.js` 是打过两个
补丁的版本（见 `swf2js-patch/`），只为把这个游戏跑通。

## 成品

- `gold-miner-tv-webgl3-swf2js.apk`（约 273 KB，包名 `com.xuxiake.goldminer.tv`，
  versionCode 12 / 1.3-ui-fix）
  SHA256：每次重新打包会变（zip 时间戳不同），构建脚本结束时会打印。
- 版本以 `app/src/main/AndroidManifest.xml` 为准（`app/build.gradle` 里的
  versionCode/versionName 与它保持一致）。

## 安装到电视（侧载）

```bash
adb connect <电视IP>:5555        # 电视需开启"开发者选项 → USB 调试 / 网络调试"
adb install -r gold-miner-tv-webgl3-swf2js.apk
```

也可以用 U 盘把 APK 拷到电视上安装。最低 Android 5.0（API 21），目标 API 34。

## 遥控器操作

- 菜单画面（开始 / 商店 / 结算）：方向键在按钮之间移动焦点（黄色圆点提示，
  只画在画面上方的一层，不改游戏本身），OK = 点击。
- 游戏进行中：OK 或 ↓ = 放钩，↑ = 扔炸药。
- 返回：游戏中双击返回退出应用；开始画面按返回直接退出。
- 菜单键（Menu）：在菜单模式下切换画面组（开始 → 商店 → 结算）。

## 关键修复（这个版本为什么能跑）

### 1. hitTest 字符串路径 + reset() 守卫（`swf2js-patch/`）

游戏抓取时调 `box.hitTest("_root.T1.ob.box")` 这种**字符串路径**参数，
原版 swf2js 的 `hitTest` 只处理 `MovieClip` 参数，字符串会掉进坐标分支
直接返回 false，钩子永远抓不到东西。补丁先用 `getDisplayObject` 解析
字符串路径，再做 AABB 比较，每次调用都返回真实结果。

修完这个又暴露了第二个 bug：抓取循环里 `_parent.gotoAndPlay(...)` 会同步
reset 掉正在执行循环的 box 自身，而 swf2js 的 `reset()` 会把该 clip 的
变量表整个清空——循环变量 `x` 被清掉，`x++` 读到 undefined 变成 NaN，
`while (things >= x)` 永不退出，页面直接卡死。真实 Flash 里跳帧是下一帧
才生效，绝不在 handler 中途清空 clip 变量。补丁只守卫 `reset()` 里清空
variables 的那一行：clip 正在执行 ActionScript 时跳过清空并记一笔，
最外层 execute 返回时再执行（终态与原来一致，无泄漏）。

桌面 headless Chrome 验证：98 次真实抓取加分、0 卡死、约 20 万次 hitTest 调用。

### 2. 点按要乘 devicePixelRatio

`AndroidBridge.tap` 要的是**物理像素**，而 `stageToScreen` 给的是 CSS 像素。
dpr=2 的电视上不乘会点到目标一半的位置，表现为"OK 点开始没反应"。
`clickAtStage` 里乘了 `window.devicePixelRatio`。

### 3. Chrome 70 下 `getBoundingClientRect` 被 CSS zoom 骗了 2 倍（1.3 修的真机 bug）

swf2js 给画布加了 CSS zoom（`100/dpr%`）。电视 WebView（Chrome 70 一档）
的 `getBoundingClientRect()` 返回的是**未缩放**尺寸（正好 2 倍），于是焦点
圆点被算到屏幕正中、注入的点按也偏一倍。1.2 在模拟器上正常、真机上就是
这个症状。1.3 改成：真实 CSS 尺寸 = 画布属性宽（backing px）/ dpr；
位置优先用舞台容器 div 的 rect（它没有 zoom），div 的 rect 尺寸和算出来
的对不上时，退回 swf2js 的布局规则（top 0、水平居中）。加载后 2 秒还打一
行 `geom:` 诊断日志进 logcat（画布尺寸、rect、圆点位置），方便定位。

### 4. UA 覆盖成桌面 Chrome 70

swf2js 只在 UA 不含 `Android` 时才注册 window keydown 监听，否则遥控器
按键到不了游戏。壳把 WebView 的 UA 覆盖成桌面 Chrome 70，遥控器走
Java `onKeyDown → window.tvKey(...)`，与 UA 无关；UA 只影响 swf2js 内部
的 Android 分支判断。代价是 swf2js 内部的 Android workaround（如 alpha
混合检测）会被跳过，真机画面需实测（目前看颜色正常）。

## 结算画面 OK 直接重玩

`game.swf` 是打过补丁的版本：失败结算帧 frame 169 加了 ↓ 键监听，
按 OK（App 映射为 ↓）直接重开第 1 关。补丁做法见 `GAME-SWF.md`，
脚本原文在 `replay-patch/frame_169_DoAction.as`。

## 商店

商店物品和价格每次来都随机，`buttons.json` 里的价格只是参考。
商店焦点列表由页面运行时像素探测实际有货的槽位生成。

## 重新编译

```bash
bash build-manual.sh     # 只用这个：aapt2 + javac + d8 + zipalign + apksigner，不用 Gradle
```

只需要 JDK 17 + Android SDK（build-tools 34 + platforms/android-34）。脚本会优先用
`JAVA_HOME` / `ANDROID_HOME`，找不到时自动探测常见路径（Windows Git Bash 的
`$HOME/AppData/Local/Android/Sdk`、`/d/jdk-17.0.1` 等）。

- **不要用 `build.sh`**：它是原 Gradle 方式，需要额外的 `tools/` 和 `android-sdk/`，
  本仓库未包含，一般不用。
- 签名用 `build-manual/debug.keystore`（没有时脚本自动生成新的，密码 android，
  标准 debug 签名）。用自己的 key 打出来的 APK 无法直接覆盖安装别人签名的版本，
  卸载重装即可。

## 已验证 / 未验证（实话）

- 桌面 headless Chrome 全流程通过：加载 600–1000ms、开始、11 次真实抓取加分
  （50/500/11/100 四种分值）、第 1 关真实过关 650/650、商店自动检测、买炸药
  $33（$650→$617）、下一关、第 2 关 3 次抓取并过关 1217/1195、扔炸药 stick 1→0、
  结算自动检测 + OK 重开 + 重开后再开始、双击返回退出、60fps、60 秒挂机无卡死。
  深处物体扔炸药已证实会炸掉被抓的物体（2 发有效扔炸药均为 +0，对照组同位置
  +500 到账）；浅处物体扔后仍到账是时机问题（收绳约 2 秒，炸药生效前已送达）。
- 电视实测（Honor Smart Screen OSCA-550A，WebView Chrome 70）：2026-12-10 用户
  实测 1.3-ui-fix，工作正常、启动很快。
- **未验证**：声音未确认；长时间游玩稳定性未验证；`level_clear` 坐标 TBD。
  旧的 4399 积分上报接口（score.4399.com / bluecat）离线时会失败，swf2js
  不联网，不影响游戏本身。

## 文件一览

| 文件 | 说明 |
|---|---|
| `app/src/main/assets/index.html` | 电视壳页面：swf2js 加载、焦点模式、商店/结算像素检测、点按与发键 |
| `app/src/main/assets/swf2js.js` | swf2js 0.7.24 + 补丁（hitTest AABB + reset 守卫，见 `swf2js-patch/`） |
| `app/src/main/assets/buttons.json` | 按钮坐标（SWF 舞台坐标 550×400），商店价格仅作参考 |
| `app/src/main/java/.../MainActivity.java` | WebView、本地资源服务、遥控器按键转发、真实触摸注入 |
| `app/src/main/AndroidManifest.xml` | 包名与版本（versionCode 12 / 1.3-ui-fix） |
| `replay-patch/frame_169_DoAction.as` | 结算重玩补丁脚本原文 |
| `swf2js-patch/patch.diff` | swf2js.js 补丁（相对原版 0.7.24） |
| `build-manual.sh` | 构建脚本（aapt2 + javac + d8 + zipalign + apksigner） |
| `GAME-SWF.md` | 游戏本体 `game.swf` 的来源与补丁做法 |
