# Installing Photon with Obtainium

[Obtainium](https://github.com/ImranR98/Obtainium) is a free, open-source app that installs apps from their GitHub releases and tells you when there's a new version. It's one of two ways to keep Photon up to date: the other is [BrightMarket](https://brightmarket.gzl.dev), an app store for the Light Phone III, which is simpler to set up. Use Obtainium if you already have it or want Photon's test versions.

Already have Obtainium? Add this address and skip to [Add Photon](#2-add-photon):

```
https://github.com/joshkarlin/photon
```

You need a Light Phone III. Menu names below can differ a little between LightOS and Obtainium versions.

## 1. Put Obtainium on the phone

Use a computer, or the phone's own browser if it has one.

### With a computer

1. On the phone, open Android's Settings › About phone and tap **Build number** seven times. That turns on Developer options.
2. Open Settings › System › **Developer options** and turn on **USB debugging**. If there's an **External tools** setting there, choose **All tools**, or LightOS may not open apps you install yourself.
3. On the computer, install `adb`, which comes with Google's [platform-tools](https://developer.android.com/tools/releases/platform-tools).
4. Download `app-arm64-v8a-release.apk` from [Obtainium's latest release](https://github.com/ImranR98/Obtainium/releases/latest).
5. Connect the phone by USB and accept its question about trusting the computer.
6. In a terminal, go to the folder you downloaded to and check that the phone is listed as `device`:

   ```bash
   adb devices
   ```

7. Install Obtainium:

   ```bash
   adb install -r app-arm64-v8a-release.apk
   ```

You can turn USB debugging off again afterwards. Updates don't need it.

### On the phone

1. In the phone's browser, open `github.com/ImranR98/Obtainium/releases/latest`.
2. Under Assets, tap `app-arm64-v8a-release.apk`.
3. When it has downloaded, open it from the notification or from Downloads.
4. Android asks whether the browser may install apps. Allow it, go back and tap **Install**. If you missed the question, it's in Settings › Apps › Special access › **Install unknown apps**.

## 2. Add Photon

1. Open Obtainium and go to **Add app**.
2. In **App source URL**, enter `https://github.com/joshkarlin/photon`.
3. Tap **Add**.
4. Open Photon in Obtainium's list of apps and tap **Install**.
5. The first time, Android asks whether Obtainium may install apps. Allow it, go back, and confirm the install.
6. Wait until Android says it's installed before leaving the page. Then open Photon and follow [Set up](../README.md#set-up).

## Updating

Obtainium looks for new versions by itself and shows Photon with an update. LightOS doesn't show other apps' notifications, so open Obtainium now and then to check. Tap **Update** and confirm.

An update keeps your chats and links. Don't uninstall Photon to update it: that deletes its messages and unlinks WhatsApp and Signal from this phone. What changed is in the [changelog](../CHANGELOG.md).

## Test versions

Release candidates such as `0.8.1-rc.4` come out before a full release and are less tested. To get them, turn on **Include prereleases** in Photon's options in Obtainium, either as you add it or later from its page. Turn it off to go back to full releases only: you stay on the version you have until a newer full release is out. An older version can't be installed over a newer one.

## If something goes wrong

- **Obtainium says Photon is up to date, but it isn't.** The install didn't finish. Settings › About in Photon shows the version you really have. In Obtainium, open Photon's page. If it has a **Reset install status** button, tap it. Then install again, and wait for Android to finish.
- **"App not installed", or a message about a conflicting package or signature.** The Photon on the phone wasn't signed with the release key, for example because it was built from source. It has to be uninstalled first, which deletes its messages and links.
- **Obtainium can't check for updates.** GitHub limits how often it can be asked. Wait an hour and try again.
- **Photon is installed but LightOS doesn't list it.** Look for the **External tools** setting in step 1 and choose **All tools**.

## Checking what you installed

Obtainium's package is `dev.imranr.obtainium`, and its README lists its signing certificate. Each [Photon release](https://github.com/joshkarlin/photon/releases) lists the SHA-256 of its APK.
