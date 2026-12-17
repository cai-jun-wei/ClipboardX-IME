**ClipboardX 输入法** is a fork of [CyIME](https://github.com/Cyletix/CyIME) (GPL-3.0) with a bridge to the [ClipboardX](https://github.com/cai-jun-wei/ClipboardX) app.

- Installs beside stock CyIME (package `com.cai.clipboardx.ime`).
- As the default keyboard it hands every text you copy to ClipboardX, which syncs it end-to-end encrypted to your other devices. It works in the background on Android 10+.
- Items from your other devices appear in the clipboard panel under the new 「ClipboardX」 tab (and in 全部). Tap one to type it.
- Needs ClipboardX **v0.4.11 or later**, signed with the same key (both official GitHub releases are).
- Everything else (Wubi 86/98, Rime, voice input, themes) is CyIME as of the version in the file name.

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
