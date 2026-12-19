# Install DinoSocial on your iPhone

Use the **SecMessage** scheme in Debug. It already points to `http://193.36.73.174/`. Only use disposable accounts. HTTP exposes passwords, tokens and media to the network. Use a separate test account on each phone to avoid moving the active messaging key from one phone to another.

## Prepare the Mac

1. Install Xcode with iOS support and open it once to finish installing components. Use a version that supports your iPhone's installed iOS version. This project targets iOS 16 or newer. A physical phone uses arm64. Simulator tests require an Apple silicon Mac.
2. Install a [Temurin 21 JDK](https://adoptium.net/temurin/releases/?version=21) using the macOS package for your processor. Reopen Terminal. No separate Gradle or CocoaPods installation is needed.
3. If you have Android Studio installed, keep its SDK in the default location under `~/Library/Android/sdk`. If Gradle asks for an SDK, use Android Studio's SDK Manager to install Android SDK Platform 37.1 and Platform Tools. For a custom path, set `sdk.dir=/absolute/path/to/sdk` in the repository's untracked `local.properties`. Never copy another computer's local.properties.
4. Open Terminal and run the following for a new checkout. The first build downloads Gradle, Kotlin/Native and dependencies. Keep the Mac online.

```bash
git clone https://github.com/mahdiy2/Dino_app.git
cd Dino_app
./scripts/check-iphone.sh
open iosApp/SecMessage.xcodeproj
```

If you already have the repository, open Terminal in its root, run `git pull --ff-only origin main`, then run the last two commands. The check builds for a real iPhone without signing and verifies the embedded backend address and transport setting. It does not install the app.

## Sign and install

1. In Xcode settings, open **Apple Accounts** and sign in with your Apple Account.
2. Connect and unlock your iPhone. Trust the Mac when asked. Enable **Settings → Privacy & Security → Developer Mode** on the phone if prompted, then restart and confirm. If Developer Mode is missing, pair the device in Xcode first.
3. In the project navigator select the blue **SecMessage** project, then **Targets → SecMessage → Signing & Capabilities**. Select **Debug**, enable automatic signing and choose your team. A Personal Team can use this Debug build without Push Notifications. If the bundle identifier is unavailable, choose a unique one such as `com.yourname.dinosocial.test123`. Keep that identifier on subsequent installs to retain app data.
4. Select the **SecMessage** scheme and your connected iPhone as the destination. Use **Product → Run** or press **⌘R**. If iOS asks you to trust the developer, open **Settings → General → VPN & Device Management**, trust your developer profile, then run again.
5. Check that you can register, reopen the app, upload a small image and exchange messages with another disposable account. Debug skips APNs registration. In-app messages use the active network connection. Release requires a separate HTTPS backend URL and push-capable signing.

## If something goes wrong

- **Xcode points to Command Line Tools** — select the installed Xcode under **Xcode → Settings → Locations → Command Line Tools** and run `xcodebuild -version` again.
- **Java error** — check `/usr/libexec/java_home -v 21`. If JAVA_HOME points at another JDK, run `export JAVA_HOME="$(/usr/libexec/java_home -v 21)"` and rerun the check.
- **Missing SecMessageKit** — open the first failure under **Build Kotlin framework** in Xcode's Report navigator. Resolve Java, SDK or dependency download errors first. Run the Terminal check again, then **Product → Clean Build Folder** and retry.
- **Provisioning error** — check the app target's Debug team, unique identifier, automatic signing and device trust. Do not add Push Notifications to a Personal Team. If the signing profile later expires, reconnect and run the same target again.
- **No connection** — open `http://193.36.73.174/privacy` in Safari on the phone. Check the network and server if unreachable. Confirm **Edit Scheme → Run → Debug** and the target's **APP_BASE_URL**. The temporary transport exception applies only to this address.
- **Build still fails** — run `./scripts/check-iphone.sh 2>&1 | tee iphone-build.log` and inspect the first error. Avoid publishing logs with personal paths or signing details.

See Apple's [device installation instructions](https://developer.apple.com/documentation/xcode/running-your-app-in-simulator-or-on-a-device) and [Developer Mode instructions](https://developer.apple.com/documentation/xcode/enabling-developer-mode-on-a-device).

## Optional simulator checks

On an Apple silicon Mac with an iPhone simulator runtime installed, run `./gradlew :composeApp:iosSimulatorArm64Test` for the Kotlin tests. Run `./scripts/check-ios-launch.sh` to open the login screen on an available iPhone simulator. Use a simulator without a signed-in user for the launch test. The script does not reset simulator data or create an account. Other UI tests require the local fixtures described in the README.

macOS uses Google Maven, Maven Central and the Gradle Plugin Portal by default. If your network requires the Myket mirror, add `useMyketMirror=true` to `~/.gradle/gradle.properties` and retry. Remove that line to switch back.
