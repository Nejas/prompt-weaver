This is a Kotlin Multiplatform project targeting Android, iOS.

* [/iosApp](./iosApp/iosApp) contains an iOS application. Even if you’re sharing your UI with Compose Multiplatform,
  you need this entry point for your iOS app. This is also where you should add SwiftUI code for your project.

* [/shared](./shared/src) is for code that will be shared across your Compose Multiplatform applications.
  It contains several subfolders:
  - [commonMain](./shared/src/commonMain/kotlin) is for code that’s common for all targets.
  - Other folders are for Kotlin code that will be compiled for only the platform indicated in the folder name.
    For example, if you want to use Apple’s CoreCrypto for the iOS part of your Kotlin app,
    the [iosMain](./shared/src/iosMain/kotlin) folder would be the right place for such calls.
    Similarly, if you want to edit the Desktop (JVM) specific part, the [jvmMain](./shared/src/jvmMain/kotlin)
    folder is the appropriate location.

### Running the apps

Use the run configurations provided by the run widget in your IDE's toolbar. You can also use these commands and options:

- Android app: `./gradlew :androidApp:assembleDebug`
- iOS app: open the [/iosApp](./iosApp) directory in Xcode and run it from there.

### Connecting an Android device to the local backend

For the Android emulator, the default Gateway address is `http://10.0.2.2:8000/`. For a physical device, create or update the ignored `local.properties` file in this folder:

```properties
gatewayBaseUrl=http://<computer-lan-ip>:8000/
```

The phone and computer must be on the same Wi-Fi network. In `backend/.env`, set `GATEWAY_BIND_ADDRESS` to the same computer IP before starting Docker Compose; this exposes Gateway only on that interface. The debug Android build permits local HTTP traffic; do not use this configuration for a production backend.

For iOS, set `GATEWAY_BASE_URL` in the Xcode build settings or `iosApp/Configuration/Config.xcconfig`. The default localhost address is suitable for the simulator; on a physical device use the computer's reachable LAN address. The debug configuration permits local HTTP networking; production should use HTTPS.

### Chat and template instructions

The chat sends messages through Gateway without requiring a template. To add an instruction, select a local template and press the apply arrow. Its instruction is sent as `local_prompt`, separately from the message draft. The applied template is shown above the conversation; use “Убрать шаблон” to return to plain chat.

For a server template, open its parameter form, compose the prompt and apply it to chat. Generation sends the version ID and parameters so Gateway assembles the instruction itself. Local and server instructions replace one another rather than being combined. Generation requires a signed-in session; the model and provider credentials remain server-side. Requests currently contain one user message, without automatically including earlier conversation messages.

### Running tests

Use the run button in your IDE's editor gutter, or run tests using Gradle tasks:

- Android tests: `./gradlew :shared:testAndroidHostTest`
- iOS tests: `./gradlew :shared:iosSimulatorArm64Test`

---

Learn more about [Kotlin Multiplatform](https://www.jetbrains.com/help/kotlin-multiplatform-dev/get-started.html)…
