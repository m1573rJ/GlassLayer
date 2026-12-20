<p align="center">
  <img src="assets/banner.png" alt="Glass Layer for One UI" width="100%">
</p>

# Glass Layer for One UI

Live liquid glass for Samsung One UI 8.5. This is a fork of [Glass Layer](https://github.com/Mahmud0808/GlassLayer) by DrDisagree, rebuilt where One UI draws its own interface.

Upstream targets Pixel and AOSP. On One UI most of its hooks find nothing to attach to, because Samsung replaced the quick panel, volume popup, lock screen and power menu with its own code. This fork adds hooks for those Samsung surfaces and keeps everything else from upstream.

## Before you install

- **Unofficial and experimental.** Root modules that hook System UI can make it restart in a loop. Glass Layer has a safe mode that turns hooks off after repeated crashes, but keep a way to recover.
- **Tested on one phone:** Galaxy S23 FE (SM-S711B), One UI 8.5, Android 16, Vector 2.2 on Zygisk Next with KernelSU. Other Galaxy models on One UI 8.5 should be close, but class names can change between builds.
- **Not affiliated** with Samsung, Apple or the upstream author.

## What turns into glass

| Surface | Status |
| --- | --- |
| Quick panel tiles (big and round) | Tested |
| Quick panel brightness and volume bars | Tested |
| Volume popup (hardware keys) | Tested |
| Notifications and heads-up | Tested (upstream hook, works on One UI) |
| Quick panel media player, folders, detail popups, context menu | Needs testing |
| Expanded volume panel | Needs testing |
| Lock screen shortcuts, PIN keys and clock | Needs testing |
| Power menu | Needs testing |
| Samsung Settings switches and sliders | Needs testing |
| Samsung Keyboard and Gboard | Needs testing |

**Not covered:** One UI Home (dock, folders, icons), Edge Panel, and lock screen clock styles that draw digits as images or animations.

## Clear to tinted

Like the Liquid Glass slider in iOS 27, **Glass style → Clear to tinted** scales the tint of every surface at once. 100% keeps each surface's own tint, lower is clearer, higher is more tinted. Per-surface tints still work on top of it.

## Requirements

- One UI 8.5 (Android 16)
- Root: KernelSU, Magisk or APatch
- Zygisk (Zygisk Next, ReZygisk or NeoZygisk)
- An Xposed framework with libxposed API 101+ (Vector or LSPosed)

## Install

1. If upstream Glass Layer is installed, uninstall it first. The signatures differ.
2. Install the APK, then open your Xposed manager and enable **Glass Layer**.
3. In the module scope, check **System UI**. Settings, Samsung Keyboard, Gboard and Package installer are optional.
4. Open Glass Layer, grant root, then tap **Restart SystemUI**.
5. Open **Status** in the app. The One UI entries should show hooks. Zero means that surface didn't match your build.

## If nothing changes

Check these in order:

1. **Zygisk Next "Enforce DenyList".** With KernelSU, apps set to *unmount modules* (the default for apps without root) are skipped. System UI then never gets the module. Turn enforcement off, or turn off *unmount modules* for System UI in KernelSU's app profile.
2. **Module disabled after reinstall.** Reinstalling with a different signature can leave the module disabled or its scope empty. Re-enable it, re-check System UI, then soft reboot.
3. **Still nothing?** In the app, open **Status → Something not working?**, save a report and open an issue with it.

## Build

The repo builds on GitHub Actions: **Actions → Build Release APK → Run workflow**, set the ref to the branch you want, then download the APK from **Artifacts**. Without signing secrets, the APK uses a debug key.

Locally, open the project in Android Studio and run `./gradlew assembleRelease`.

## Credits

- [Glass Layer](https://github.com/Mahmud0808/GlassLayer) by DrDisagree, the base of this fork
- [AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass) by Kyant (Apache 2.0)
- [Roboto Flex](https://github.com/googlefonts/roboto-flex) (OFL 1.1)
- The Android robot is reproduced or modified from work created and shared by Google and used according to terms described in the [Creative Commons 3.0 Attribution License](https://creativecommons.org/licenses/by/3.0/).

## License

GPL-3.0, same as upstream. See [LICENSE](LICENSE).

## Support

One UI fork by m1573rJ: [Buy me a coffee](https://www.buymeacoffee.com/JMARTINS)

Upstream author: [Buy me a coffee](https://buymeacoffee.com/drdisagree)
