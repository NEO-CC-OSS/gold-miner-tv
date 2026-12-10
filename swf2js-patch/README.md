# swf2js.js 补丁：字符串路径 hitTest + reset() 语义守卫

本目录的 `patch.diff` 是相对**原版 swf2js 0.7.24**（ienaga/swf2js）的改动，
163 行。仓库里的 `app/src/main/assets/swf2js.js` 已经是打好补丁的版本，
一般不需要重打；下面说明补丁是为什么、改了什么、怎么复现。

## 原版来源与校验

- 原版：ienaga/swf2js 0.7.24，`swf2js.js`，803,927 字节，
  SHA256 `0c82d9d4941f1f870f9bb1c2d5e557be39e1b5af08ab50d1be40cd29e99f389f`
- 打好补丁后：SHA256 `d644d72423092cbb0652083e668636f67174411cdbf0ee7ac1bbbce318aa80f0`
- 复现（已验证，`patch -p1` 能干净应用并得到同一 SHA）：

```bash
# 取原版 swf2js.js 放到当前目录，核对 SHA 是 0c82d9d4…
patch -p1 < patch.diff
sha256sum swf2js.js   # 应为 d644d724…
node --check swf2js.js
```

## 为什么要打这个补丁

不打补丁，这个游戏在 swf2js 下**钩子永远抓不到东西**；只修第一处又会
**一抓就卡死页面**。两处缺一不可。

### 1. hitTest 不认字符串路径（钩子穿物而过）

游戏的抓取循环（FFDec 反编译，Sprite 288 frame 2，另两份相同拷贝在
281/282 frame 1）是：

```as2
onClipEvent(enterFrame){
   x = 1;
   while(eval("/:things") >= x) {
      if(this.hitTest("_root.T" + x + ".ob.box") && _parent.busy == 0) {
         _parent.busy = 1;
         _parent.price = eval("_root.T" + x + ".ob.price");
         _parent.object = eval("_root.T" + x + ".ob.object");
         _parent.weight = eval("_root.T" + x + ".ob.weight");
         _parent.claw.gotoAndStop(_parent.object);
         _root.miner.gotoAndStop("up");
         eval("_root.T" + x).gotoAndStop(2);
         _parent.gotoAndPlay("up" + _parent.up);
      }
      x++;
   }
}
```

原版 `MovieClip.prototype.hitTest` 只处理 `targetMc instanceof MovieClip`，
字符串参数会掉进坐标分支（`x = "_root.T1.ob.box"`，`y = undefined`，
`if (!x || !y) return false`），恒返回 false。补丁：字符串先经
`DisplayObject.prototype.getDisplayObject` 解析成 clip，再做 AABB 比较，
每次调用都返回真实结果（无锁存；每次 true 打一条 console 日志，
页面卡死时 console 是唯一通道）。

### 2. reset() 在 handler 中途清空 clip 变量（抓到就死循环）

`x` 没有 `var` 声明，存在 box 自身的变量表里。循环体内
`_parent.gotoAndPlay("up" + _parent.up)` 会同步 reset 掉正在执行循环的
box 自身；`MovieClip.prototype.reset` 末尾的 `_this.variables = {};`
把 `x` 清掉 → 下一行 `x++` 读到 undefined → `+undefined` 是 NaN →
`while` 头 `things < NaN` 恒为 false → 循环永不退出，单次
`ActionScript.execute` 饿死 rAF，页面卡死（CDP 暂停抓到的栈底与
此完全一致：`Stage.nextFrame → Stage.executeAction → 帧脚本 →
ActionScript.execute`，每次暂停都在"读变量 + 调 hitTest"这一层）。

真实 Flash 里跳帧是下一帧才生效，绝不在 handler 中途清空 clip 变量——
这是 swf2js 的解释器 bug，不是游戏逻辑问题。补丁只守卫 `reset()` 里
清空 variables 的那一行：

- `ActionScript.prototype.execute` 入口给正在执行的 clip 记数
  `__asDepth`（计数器而非布尔值，嵌套 execute 能正确嵌套），try/finally
  包住解释器循环；
- `reset()` 里如果 `__asDepth` 非零，跳过本次清空并记 `__varsPendingClear`；
- 最外层 execute 返回时（finally 里）执行被延后的清空，终态与原来一致，
  无泄漏。`reset()` 其余部分（play/setCurrentFrame(1)/clear/initParams）
  原样执行。

诊断计数器（`window.__guardStats`）：`resetSkipped` /
`resetDeferredCleared` / `resetImmediate` / `maxAsDepth`。不变量：
静止时刻 `resetSkipped == resetDeferredCleared`（pending = 0），即每一次
被延后的清空最终都执行了。

### 3. `__hitLog` 上限 500 → 2000（测试用改动，随补丁一起进）

早期测试里一次 true 的记录被 500 条上限顶掉导致记账丢失；改后配合
探测中途 collect，不再丢 true。`__hitLog` 有界，无泄漏。

## 验证

- `node --check` 通过；另用 `node:vm` 编译通过。
- 桌面 headless Chrome：32/32 抓取、57 trues、0 卡死（第三阶段）；
  耐力跑 87 trues / 119,639 次 hitTest 调用、0 卡死（第四阶段）；
  生产壳全流程 11 次真实抓取、0 卡死。累计 **98 次真实抓取加分、0 卡死**，
  跨约 20 万次 hitTest 调用。守卫不变量每次都成立（17/17、31/31、47/47，
  pending 0，maxAsDepth 1）。
- 深处物体扔炸药已证实会炸掉被抓的物体（2 发有效扔炸药均为 +0，
  对照组同位置 +500 到账）；浅处物体扔后仍到账是时机问题（收绳约 2 秒，
  炸药生效前已送达），不是机制偏差。
