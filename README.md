## 结算画面 OK 直接重玩（1.6-webgl3-replay）

- `app/src/main/assets/game.swf` 是打过补丁的 SWF：失败结算帧 frame 169 加了 ↓ 键监听，
  按 OK（App 映射为 ↓）直接重开第 1 关。`game/game.swf` 是原始文件备份。
- 启动 URL 带 `?v=<versionName>`，`game.swf` / `buttons.json` 也带同一版本串，
  非 wasm 资源 `Cache-Control: no-store`，避免 WebView 缓存旧 SWF。
- 详细说明见项目根目录 `README-REPLAY.md`。
- **构建只用 `build-manual.sh`**。`build-webgl3.sh` 是上一个 AI 在 webgl5 工程里的旧脚本，
  路径指向旧工程，已改成“提示并退出”的停用版；源码包里也不包含它。

# 黄金矿工 TV 版（个人自用移植）

底子：4399《黄金矿工中文版》（2005 年 Flash 原版，SWF v6 / AS2），模拟器：Ruffle 0.8.0
（WebAssembly，离线打包进 APK，不走 CDN、不登录、不联网）。

## 成品

- `gold-miner-tv-webgl3-replay.apk`（约 9.7 MB，包名 `com.xuxiake.goldminer.tv`，versionCode 7 / 1.6-webgl3-replay）
  SHA256：每次重新打包会变，构建脚本结束时会打印。
- 打开即是游戏：全屏横屏 1920×1080，Leanback 启动，声明不需要触屏，
  应用内无登录、无额外菜单。

## 安装到电视（侧载）

```bash
adb connect <电视IP>:5555        # 电视需开启“开发者选项 → USB 调试 / 网络调试”
adb install -r gold-miner-tv-webgl3-replay.apk
```

也可以用 U 盘把 APK 拷到电视上安装。最低 Android 5.0（API 21），目标 API 34。

## 遥控器操作

- 菜单画面（开始 / 商店 / 结算）：方向键在按钮之间移动焦点（黄色框提示，
  只画在画面上方的一层描边，不改游戏本身），OK = 点击。
- 游戏进行中：OK 或 ↓ = 放钩，↑ = 扔炸药。
- 返回：游戏中按返回 → 切回菜单焦点模式（默认到商店组）；菜单模式下按
  返回 → 回开始画面组；在开始画面组再按返回 → 退出应用。
- 菜单键（Menu）：在菜单模式下切换画面组（开始 → 商店 → 过关 → 结束）。
- 点“开始游戏 / 下一关”后自动切到游戏操作模式。

## 调按钮坐标（重要）

游戏内按钮坐标在 `app/src/main/assets/buttons.json`，只改这一个文件。
坐标单位是 SWF 舞台坐标（550×400），程序自动换算到全屏。

- 已实测的两个坐标（静态解析 SWF 时间轴得到）：
  - 主时间轴第 9 帧按钮 29：(121.9, 116.2)
  - 第 1 关右上角按钮 192：(428.2, 27.0)
- 其余开始 / 商店 / 结算按钮是 AS2 代码运行时动态挂载的，静态解析拿不到
  坐标，文件里标了 `TBD` 占位值，**必须在真机上看着画面实测后填入**。
- 改完重新打包：`bash build-manual.sh`（见下）。

## 重新编译

```bash
bash build-manual.sh     # 只用这个：aapt2 + javac + d8 + zipalign + apksigner，不用 Gradle
```

只需要 JDK 17 + Android SDK（build-tools + platforms/android-34）。脚本会优先用
`JAVA_HOME` / `ANDROID_HOME`，找不到时自动探测常见路径（Windows Git Bash 的
`$HOME/AppData/Local/Android/Sdk`、`/d/jdk-17.0.1` 等）。

- **不要用 `build-webgl3.sh`**：它是上一个 AI 在 webgl5 工程里的旧脚本，路径指向旧工程，仓库里没有它。
- `build.sh` 是原 Gradle 方式，需要额外的 `tools/` 和 `android-sdk/`，本仓库未包含，一般不用。

签名用 `build-manual/debug.keystore`（没有时脚本自动生成新的，密码 android，标准 debug 签名）。

## 已验证 / 未验证（实话）

> 注：本节是原始移植阶段的记录。本次 `1.6-webgl3-replay` 已在桌面 Ruffle 0.8.0 上
> 完整验证（开始 → 关卡 → 结算 → OK 重开），详见 `README-REPLAY.md`；2026-12-07 已在
> 电视（Honor Smart Screen）上实测通过，结算画面按 OK 直接重开。

- 已验证：APK 打包、签名（v1/v2/v3）、`aapt2 dump badging`（Leanback 可启动、横屏、不需要触屏）全部通过；APK 内含全部离线资源（ruffle.js、两个 wasm、补丁版 game.swf、index.html、buttons.json）；桌面 Ruffle 0.8.0 完整流程（开始 → 关卡 → 结算 → OK 重开）通过；电视实测通过。
- **未验证**：声音未确认；第二次启动仍慢（wasm 编译时间）；`level_clear` 坐标仍是 TBD。
  旧的 4399 积分上报接口（score.4399.com / bluecat）离线时会失败，
  Ruffle 默认不联网，不影响游戏本身。

## 文件一览

- `app/`：安卓工程源码与资源（`MainActivity.java`、`index.html`、`buttons.json`、Ruffle 0.8.0 网页版 + 两个 wasm）
- `replay-patch/frame_169_DoAction.as`：结算帧补丁脚本（FFDec 导入用）
- `test/index.html`：桌面浏览器测试页（需自行准备 `game.swf`，见 `GAME-SWF.md`）
- `GAME-SWF.md`：游戏本体为什么不入库、从哪弄原版 SWF、怎么复现补丁版
- `build-manual.sh`：打包脚本（aapt2 + javac + d8 + zipalign + apksigner，不用 Gradle）
- `game.swf` 不在仓库里（版权原因），见 `GAME-SWF.md`
