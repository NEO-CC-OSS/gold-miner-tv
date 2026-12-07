# 黄金矿工 TV — 结算画面 OK 直接重玩（webgl3 基础版）

## 成品

- `gold-miner-tv-webgl3-replay.apk`
  - 包名 `com.xuxiake.goldminer.tv`，versionCode **7**，versionName **1.6-webgl3-replay**
  - 大小约 9.7 MB
  - 本次交付包 SHA256：`6b66b2172d1562515980f69b75f05f6387a6d13501ca493c16ea0553db27d5ff`
  - 注意：仓库不含 `build-manual/debug.keystore`，从源码重新打包会生成新的 debug keystore，签名与上面这个交付包不同；要覆盖安装已装的旧版，需先卸载。
- 源码包解压后的目录：`gold-miner-tv-webgl3-replay/`（顶层就是 `app/`、`build-manual.sh`）
- 补丁素材：`replay-patch/`（修改后的 frame 169 脚本 + 打完补丁的 game.swf）

## 行为

未达到过关分数 → 结算画面（重玩 / 提交分数）出现后，**按一下 OK（或 ↓）直接开始新一局**：
回到第 1 关，金钱清零、时间 60 秒、目标 $650，不需要先按方向键选中「重玩」。
「提交分数」在遥控器上不再可达（离线直载 game.swf，提交分数本来就没有实际作用）。

## 实现方式（为什么这次不靠像素检测）

前两版（webgl4/webgl5）在 JS 里用像素采样识别结算画面，再切焦点模式、模拟点击「重玩」。
电视上失败的原因无法只靠代码确认，而且像素判定/焦点模式/点击任何一环出问题都会失效。

这一版换了一个更直接、可离线验证的思路：**给 SWF 的结算帧加一个键盘监听**。

- 用 FFDec 26.6.0 反编译 `game.swf`，定位到失败结算帧 **frame 169**（`frame_90` 里
  `score >= goal` 为假时 `gotoAndPlay(140)`，动画到 169 停下并挂出「重玩/提交分数」对话框）。
- 在 `frame_169/DoAction.as` 的 `stop();` 后面加一个 `Key.addListener`：
  - 只在 `_root._currentframe == 169` 时响应方向键 ↓（Key.getCode()==40）；
  - 命中后先移除监听，再执行和「开始游戏」按钮完全相同的重置：
    `gotoAndPlay(15)` + `minerStrength=10`、`total=10`、`time=60`、`goalAddOn=0`、
    `goal=375`、`level=0`、`stick=0`、`score=0`、`levelDis=0`；
  - 不在结算帧时按任何键都会自动移除监听，不会影响关卡内放钩。
- App 侧原本在 play 模式就把 OK 映射成 ArrowDown（`tvKey('ok') → sendGameKey('ArrowDown')`），
  所以 **index.html 的按键逻辑一行都不用改**；游戏内收到 ↓ 后由 SWF 监听直接重开。

这样避开了：像素采样、结算画面识别、焦点模式切换、AndroidBridge 点击坐标、点击时序——
这些正是 webgl4/webgl5 在电视上可能断掉的环节。

## 缓存问题（必须一起修）

WebView 的 HTTP 缓存存在应用数据目录里，覆盖安装 APK 也不会清。如果 `game.swf` 的 URL
不变，电视可能继续用缓存里的旧 SWF，补丁就等于没装。所以同时做了：

1. `MainActivity` 启动 URL 改为 `index.html?v=<versionName>`（本次 `1.6-webgl3-replay`）；
2. `index.html` 里 `player.load('game.swf' + window.location.search)`、
   `fetch('buttons.json' + window.location.search)`，SWF/按钮配置也带同一个版本串；
3. 两路资源服务（本机 AssetServer + 虚拟域拦截）的非 wasm 资源 `Cache-Control` 改为
   `no-store`；wasm 保持 `max-age=31536000, immutable`（内容没变，不影响编译缓存）。

## 验证（桌面 Ruffle 0.8.0 + 本机 Chrome/Edge，实际跑了完整流程）

- 原始 SWF：开始 → 第 1 关 → 60 秒超时 → 结算画面 → 鼠标点「重玩」→ 回到开始画面（坐标正确）。
- 补丁 SWF：开始 → 第 1 关 → 60 秒超时 → 结算画面 → 按 ↓ → **直接回到第 1 关，目标 $650、时间 60、金钱 $0**。
- 用 App 的真实 `window.tvKey('ok')` 路径（play 模式 → sendGameKey('ArrowDown')）在
  `index.html?v=1.6-webgl3-replay` 页面上复测：结算画面按 OK 直接重开，模式保持 play，焦点圈不显示。
- 重开后按 ↓ 正常放钩（绳子下放），说明结算帧的键盘监听已正确移除，没有影响关卡内操作。
- `game.swf?v=1.6-webgl3-replay`、`buttons.json?v=1.6-webgl3-replay` 的实际请求 URL 已用
  `performance.getEntriesByType('resource')` 确认。

未上 Android TV 模拟器（TCG 软模拟编译 wasm 要 20–30 分钟，且之前用户明确说太慢）；
以上桌面验证覆盖了 SWF 补丁 + App 按键链路 + 缓存 URL；2026-12-07 已在电视
（Honor Smart Screen）上实测通过，结算画面按 OK 直接重开。

## 重新构建

构建只用 `build-manual.sh`。**不要用 `build-webgl3.sh`**：它是上一个 AI 在 webgl5 工程里的旧脚本，
`PROJ`/`ORIG` 指向别的机器上的旧工程路径，在别的机器上会失败或打到旧工程的包。本仓库不包含它。

先进入**含 `app/` 和 `build-manual.sh` 的那一层目录**（克隆仓库后：`cd gold-miner-tv`）：

然后：

```bash
bash build-manual.sh
```

脚本会优先用 `JAVA_HOME` / `ANDROID_HOME`，找不到时自动探测常见路径（Windows Git Bash 的
`$HOME/AppData/Local/Android/Sdk`、`/d/jdk-17.0.1` 等）。输出 `gold-miner-tv-webgl3-replay.apk`。

## 补丁复现

`replay-patch/frame_169_DoAction.as` 是替换后的完整脚本。用 FFDec CLI 重新导入：

```bash
java -jar ffdec-cli.jar -importScript 原game.swf 新game.swf 导出脚本目录
```

导出脚本目录里只改 `frame_169/DoAction.as`，其余保持 FFDec 原样导出。
