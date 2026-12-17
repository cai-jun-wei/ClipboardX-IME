**ClipboardX 输入法** is a fork of [CyIME](https://github.com/Cyletix/CyIME) (GPL-3.0) with a bridge to the [ClipboardX](https://github.com/cai-jun-wei/ClipboardX) app.

- Installs beside stock CyIME (package `com.cai.clipboardx.ime`).
- As the default keyboard it hands every text you copy to ClipboardX, which syncs it end-to-end encrypted to your other devices. It works in the background on Android 10+.
- Items from your other devices appear in the clipboard panel under the new 「ClipboardX」 tab (and in 全部). Tap one to type it.
- Needs ClipboardX **v0.4.11 or later**, signed with the same key (both official GitHub releases are).
- Everything else (Wubi 86/98, Rime, voice input, themes) is CyIME as of the version in the file name.

### v0.2.3 新功能：特效铺满整块键盘

设置 → 按键效果 → 键盘背景特效。按你的反馈「特效要覆盖到整个键盘」改了：

- 每次点按，颜色都从手指处一直扩散到键盘最远的角：候选栏、所有按键、底部一行（空格、符号、123、发送）全部覆盖，圆角边缘也一起。点候选栏也会触发。
- 按键本身会被染色：颜色叠在按键底色上、文字下面，白色、浅灰按键也能明显看到颜色，文字和候选字始终清楚。
- 颜料迸溅：一团多色水彩柔光从手指处晕开并铺满整块键盘，色点溅到各处，约 1.2 秒淡去。
- RGB 光流：一道渐变彩光从手指处扫到最远的角，扫过的按键保留一层彩光，约 1.15 秒。
- 水波纹：三圈柔光波纹一直漫到键盘边缘，约 1.25 秒。
- 新增「强度」：柔和 / 标准（默认）/ 强烈，取代原来的「键帽上也显示」开关。之前关掉了那个开关的，升级后是「柔和」。深色按键会自动减弱一些，保证白字可读。
- 连续快速打字时，新的一次最亮，之前的会自动变淡，不会糊成一片；最多同时 6 个效果，空闲时不占用绘制。
- 对所有键盘页生效：五笔/拼音字母键盘、符号、数字、九键等；手写时不触发。
- 仍然：系统关闭动画或省电模式时不播放，中配/低配性能预设会关掉它。可在「检查更新」里直接升级。

### v0.2.2 新功能：键盘背景特效重做，更接近三星 Keys Cafe 的高级感

设置 → 按键效果 → 键盘背景特效。三种效果保留，画法全部重做：

- 不再是硬边的实心圆点和圆环，全部改成柔和的渐变光（中心亮、边缘自然消失），颜色主要从键缝里透出来，像三星键盘那样发光而不刺眼。
- 节奏更利落：0.8–0.95 秒，快速淡入、缓慢淡出，连续打字不会糊成一片。
- 颜料迸溅：手指处晕开一团双色水彩柔光，7 滴颜料轻轻溅出并减速（原来是 14 滴硬边色点）。
- RGB 光流：一圈宽而柔的渐变光环扫过整块键盘，颜色取自所选配色并缓慢旋转（原来是细彩虹环 + 每个键一块 LED 色）。
- 水波纹：两圈柔光波纹荡开，圈内带一层淡淡的水光（原来是 3 圈细线）。
- 新配色：极光（默认）、霓虹、日落、海洋、糖果、彩虹、跟随主题，在设置里以色块选择。原来的「缤纷四色」改为更柔和的「彩虹」。升级后配色会统一回到「极光」，可随时改。
- 「键帽上也显示」仍默认开，但只在键帽上叠一层很淡的光（强度从 50% 降到 36%），按键和文字保持干净。
- 仍然：系统关闭动画或省电模式时不播放，中配/低配性能预设会关掉它，最多同时 8 个效果，空闲时不占用绘制。
- 可在 v0.2.1 的「检查更新」里直接升级到本版本。

### v0.2.1 新功能：应用内检查更新

设置 → 系统 → 关于 CyIME → 版本更新 → 「检查更新」。

- 只检查本仓库（github.com/cai-jun-wei/ClipboardX-IME）的 Releases，不会拿上游 CyIME 的安装包覆盖本应用。
- 有新版时先显示更新内容，可选「更新」「稍后」「跳过此版本」；下载显示进度，可暂停续传，下载后核对 SHA-256、包名和签名，再交给系统安装程序。
- 第一次安装时系统会要求允许「安装未知应用」，允许后回来再点一次「检查更新」。
- 「自动检查更新」开关（默认开）：打开设置时最多每天查一次，只提示不自动下载。
- 没网或 GitHub 限流时给出中文提示，不影响打字。
- 版本按本分支的版本号（如 0.2.1）比较，与上游 CyIME 的版本号无关。
- 从 v0.2.0 或更早版本需手动安装一次 v0.2.1；之后的更新都可以在应用内完成。

### New in v0.2.0: 键盘背景特效 (Keys Cafe-style tap effects)

设置 → 按键效果 → 键盘背景特效：关闭（默认）/ 颜料迸溅 / RGB 光流 / 水波纹。

- 颜料迸溅: multi-colour paint bursts from your finger and splatters across the keyboard, then fades (~1 s).
- RGB 光流: a rotating rainbow band flows from your finger across the whole keyboard like gaming-keyboard LEDs (~1.1 s).
- 水波纹: three coloured ripples spread out from your finger (~1.2 s).
- Plays behind the keys at the exact touch point; labels stay sharp. Several fast taps overlap (up to 8 at once).
- Colours: 缤纷四色 (default) or 跟随主题. Option 「键帽上也显示」 (on by default) also washes the keycaps under their labels.
- Off when system animations are off or battery saver is on; the 中配/低配 performance presets switch it off.
- Live preview in the settings page. Works on the 26-key/main layouts and the common symbol board.
- Effect ideas credit: [GboardSamsung](https://github.com/vortexnode/GboardSamsung) (GPL-3.0) Keys Cafe engine.

Only `arm64-v8a` is built.
