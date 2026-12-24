# SimpleRemoteControll

Control your Windows PC from an Android phone and see its main screen.

## Get the apps
1. Fork this repository.
2. Open **Actions**, enable workflows, select **build**, and click **Run workflow**.
3. When it turns green, download **windows-exe** and **android-apk**, then unzip them.

## Set up
1. **PC:** put the .exe in a permanent folder and run it. Allow it through the firewall on private networks. It sits in the tray and starts with Windows.
2. **Phone:** install the APK (you may need to allow installs from unknown sources).
3. **Connect:** type the PC's IP, tap **Connect**, and click **Yes** on the PC the first time.

## Which IP?
- **Same Wi-Fi:** run `ipconfig` on the PC and use the IPv4 Address.
- **Away from home:** install Tailscale on both devices, sign in to the same account, and use the PC's `100.` address.

## Controls
- One finger: move the mouse, tap to left-click
- Two fingers: zoom and pan
- Three-finger tap: right-click
- Buttons below the screen: clicks, scroll, typing and keys

## Safety
The app has no encryption of its own. Never port-forward port 5050. Only click **Yes** for your own phone.

## Limits
No file transfer, and no control of the phone from the PC.
