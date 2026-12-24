# React Native and Expo apps

Read this only when `package.json` lists `react-native` or `expo`.

## Use the React Native skills

[awesome-react-native-skills](https://github.com/maikotrindade/awesome-react-native-skills) covers the framework itself. If its skills are installed, load the ones you need by name. If not, read them at the links, and offer the user the install commands from its README.

| When you need | Skill |
|---|---|
| Selector strategy, `testID`, test data, flakiness | [react-native-e2e-testing](https://github.com/maikotrindade/awesome-react-native-skills/tree/main/skills/react-native-e2e-testing) |
| Screens, navigation, state, deep links | [react-native-ecosystem](https://github.com/maikotrindade/awesome-react-native-skills/tree/main/skills/react-native-ecosystem) |
| Expo Router, builds, dev client | [react-native-expo](https://github.com/maikotrindade/awesome-react-native-skills/tree/main/skills/react-native-expo) |
| Core components, accessibility props, keyboard | [react-native-core](https://github.com/maikotrindade/awesome-react-native-skills/tree/main/skills/react-native-core) |
| Translated labels | [react-native-i18n](https://github.com/maikotrindade/awesome-react-native-skills/tree/main/skills/react-native-i18n) |
| What belongs in component tests instead | [react-native-testing](https://github.com/maikotrindade/awesome-react-native-skills/tree/main/skills/react-native-testing) |

Its E2E skill targets Maestro. Take its advice on selectors, data, and stability, but write scenarios in this project's JSON format, not Maestro YAML.

## Test the right build

Prefer a **release-like build with the bundle embedded**. A debug build needs Metro (`adb reverse tcp:8081 tcp:8081`), and LogBox, the dev menu, or the Expo dev launcher can cover the app. A red LogBox screen often contains the word `Error`, which also blinds the agent.

Expo Go is not a valid target: its application id is Expo's, not the app's. Use a development or release build. The id is `expo.android.package` in the app config, or `applicationId` in `android/app/build.gradle`.

## Labels

- `testID` becomes `resource-id`. `accessibilityLabel` becomes `content-desc`.
- A parent with `accessible={true}` (every `Pressable` and `Touchable`) may merge its children: look for the label on the parent.
- Icon-only buttons need an `accessibilityLabel` or `testID`. Suggest adding one if it is missing.
- Virtualized lists (`FlatList`, `FlashList`) only render rows near the viewport. Off-screen rows do not exist until scrolled to.

Always confirm with `e2e.py screen`; it shows what the agent will see.

## Common traps

- The splash screen can still be up when the launch is reported as done. Start step 1 with `Wait until '<first label>' is visible`.
- JavaScript-driven looping animations can stop the screen from being read.
- An OTA update can change the app between two runs. Record the version you tested.
