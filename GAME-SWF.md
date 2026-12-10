# 关于 game.swf（必读）

这个仓库**不含游戏本体**。`game.swf` 是 4399《黄金矿工》中文版的 Flash 游戏文件，
版权归原作者 / 4399 所有，所以不随仓库分发。

## 构建前需要准备两个文件

| 文件 | 位置 | 说明 |
|---|---|---|
| 原版 `game.swf` | 自行保存一份（不入库） | 未修改的原版游戏，仅作备份和对照 |
| 补丁版 `game.swf` | `app/src/main/assets/game.swf` | 打过结算重玩补丁的版本，APK 实际加载的是这一个 |

## 原版 SWF 从哪来

自行从 4399 黄金矿工中文版页面提取 `game.swf`（2005 年的 Flash 老游戏，
0.11 MB 左右，SWF v6、550×400、302 帧）。不要从不明第三方下载来路不明的 SWF。

## 补丁版 SWF 怎么做

补丁只改结算帧 frame 169：

1. 用 FFDec（26.6.0）导出原版 SWF 的脚本；
2. 只替换 `frame_169/DoAction.as` 为本仓库 `replay-patch/frame_169_DoAction.as`
   的内容（结算画面按 ↓/OK 直接重开一局：listener 自删、`gotoAndPlay(15)`、
   并把 `minerStrength/total/time/goalAddOn/goal/level/stick/score/levelDis`
   重置为新开一局的值）；
3. 用 FFDec CLI 导回，得到补丁版 `game.swf`，放到 `app/src/main/assets/`。

补丁版的 SHA256 应为 `e536ad42b3eea317836022eb9ca6b9c76a5572d2c837e98241a2216e2ce9792d`
（117,653 字节）。对不上说明补丁步骤有出入，请核对 FFDec 导出/导回过程。

## 其他说明

- `build-manual/debug.keystore` 也不在仓库里。`build-manual.sh` 构建时如果没有
  keystore 会自动生成一个新的 debug keystore（密码 android）；用自己的 key
  打出来的 APK 无法直接覆盖安装别人签名的版本，卸载重装即可。
- 每次重新打包，zip 时间戳不同，APK SHA 也会变，这是正常的；构建脚本结束时
  会打印本次的 SHA。
- 构建方法：`bash build-manual.sh`（需要 JDK 17 + Android SDK，见脚本内说明）。
- `app/src/main/assets/swf2js.js` 已是打过补丁的版本（SHA256
  `d644d72423092cbb0652083e668636f67174411cdbf0ee7ac1bbbce318aa80f0`），
  相对原版 swf2js 0.7.24 的 diff 见 `swf2js-patch/patch.diff`，一般不需要重打。
