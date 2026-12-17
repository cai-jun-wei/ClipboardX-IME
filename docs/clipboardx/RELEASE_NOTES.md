**ClipboardX 输入法** is a fork of [CyIME](https://github.com/Cyletix/CyIME) (GPL-3.0) with a bridge to the [ClipboardX](https://github.com/cai-jun-wei/ClipboardX) app.

- Installs beside stock CyIME (package `com.cai.clipboardx.ime`).
- As the default keyboard it hands every text you copy to ClipboardX, which syncs it end-to-end encrypted to your other devices. It works in the background on Android 10+.
- Items from your other devices appear in the clipboard panel under the new 「ClipboardX」 tab (and in 全部). Tap one to type it.
- Needs ClipboardX **v0.4.11 or later**, signed with the same key (both official GitHub releases are).
- Everything else (Wubi 86/98, Rime, voice input, themes) is CyIME as of the version in the file name.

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
