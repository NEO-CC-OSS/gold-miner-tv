# 关于 game.swf（必读）

这个仓库**不含游戏本体**。`game.swf` 是 4399《黄金矿工》中文版的 Flash 游戏文件，
版权归原作者 / 4399 所有，所以不随仓库分发。

## 构建前需要准备两个文件

| 文件 | 位置 | 说明 |
|---|---|---|
| 原版 `game.swf` | `game/game.swf` | 未修改的原版游戏，仅作备份和对照 |
| 补丁版 `game.swf` | `app/src/main/assets/game.swf` | 打过结算重玩补丁的版本，APK 实际加载的是这一个 |

## 原版 SWF 从哪来

自行从 4399 黄金矿工中文版页面提取 `game.swf`（2005 年的 Flash 老游戏，
0.11 MB 左右，SWF v6、550×400、302 帧）。不要从不明第三方下载来路不明的 SWF。

## 补丁版 SWF 怎么做

补丁只改结算帧 frame 169，方法见 `README-REPLAY.md` 的“补丁复现”一节：

1. 用 FFDec（26.6.0）导出原版 SWF 的脚本；
2. 只替换 `frame_169/DoAction.as` 为本仓库 `replay-patch/frame_169_DoAction.as`
   的内容（结算画面按 ↓/OK 直接重开一局）；
3. 用 FFDec CLI 导回，得到补丁版 `game.swf`，放到 `app/src/main/assets/`。

## 其他说明

- `build-manual/debug.keystore` 也不在仓库里。`build-manual.sh` 构建时如果没有
  keystore 会自动生成一个新的 debug keystore（密码 android）；用自己的 key
  打出来的 APK 无法直接覆盖安装别人签名的版本，卸载重装即可。
- `README-REPLAY.md` 里提到的 APK SHA 是另一位 AI 构建产物的哈希，不是本仓库构建产物的哈希
  （每次重新打包，zip 时间戳不同，SHA 也会变）。
- 构建方法：`bash build-manual.sh`（需要 JDK 17 + Android SDK，见脚本内说明）。
