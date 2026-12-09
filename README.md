# Safari26

An Android browser that recreates the look and behaviour of Safari on iOS 26, written in Kotlin + Jetpack Compose,
using Mozilla GeckoView (the Firefox engine) for its privacy controls.

Builds run on GitHub Actions; the newest APK is attached to the **latest** release.

## Third-party code
- `app/src/main/assets/extensions/readerview/` — Firefox reader view extension from Mozilla android-components (MPL 2.0).
- `BasicGeckoViewPrompt.java` — from Mozilla's GeckoView example app (MPL 2.0), with a save-password question and login picker added.
