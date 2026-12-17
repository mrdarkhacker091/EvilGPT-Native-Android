# EvilGPT Android

This is a native Android shell (Kotlin + Android Gradle Plugin) that opens the existing
EvilGPT website at `https://www.evilgpt.cv/chat` in Android WebView.
It deliberately reuses the live website so its existing HTML/CSS/JavaScript, icons,
buttons, routes, Supabase authentication and chat UI remain the source of truth.

## Build automatically with GitHub Actions

1. Create a new GitHub repository.
2. Upload **the contents of this folder** to the repository root (not the ZIP wrapper).
3. Commit to `main` (or `master`).
4. Open the repository's **Actions** tab.
5. Open **Build EvilGPT Android APK**. Wait for the run to finish.
6. Open the completed run and download the `EvilGPT-Android-APKs` artifact.
   It contains:
   - `app-debug.apk` — for testing.
   - `app-release-unsigned.apk` — unsigned release build.

Every push to `main` or `master` triggers a new build. You can also run it manually
from Actions → Build EvilGPT Android APK → Run workflow.

## Important

- The app is a website-backed WebView wrapper, not a rewrite of the website as native
  Android screens. This is the approach that preserves the website's existing UI and
  behavior most faithfully.
- Website updates deployed to the same website URL appear in the app automatically.
- The provided Supabase SQL is backend setup; it is not embedded in the Android app.
  Never put a Supabase `service_role` key or private AI-provider keys in Android code.
- Push notifications delivered through the website's service worker may not work in
  Android WebView. Native Firebase push support would need a separate server-side setup.
- The release APK produced here is unsigned. To distribute it broadly or publish it,
  configure signing secrets and a signing step in GitHub Actions.
- Google sign-in/OAuth providers may open an external browser depending on provider
  redirect configuration. Email/password flows remain inside the site where supported.

## App identity

- Name: EvilGPT
- Application ID: `com.evilgpt.app`
- Minimum Android: 6.0 (API 23)
- Compile SDK: 35
- Target SDK: 35

## Native welcome and app menu

- The app checks the existing `/chat` route first. If the website redirects an unauthenticated session to `/auth`, the native Evil GPT welcome screen is shown. A saved authenticated WebView session that remains on `/chat` opens directly into chat.
- The welcome screen uses the existing Evil GPT launcher emblem and a black/turquoise visual palette. It offers **Log in or Sign up** only; it does not add a Google sign-in button.
- The welcome footer links to Privacy Policy, Terms of Service, Cookie Policy and Contact.
- A native menu button opens app settings with appearance, account, billing, legal, contact and selected general comparison-guide links.
- The native appearance toggle changes the Android shell and system-bar appearance. The live website's own chat appearance remains controlled by the website's own appearance setting.
- General product-comparison and model-information links are included. Adult-content and safety-bypass guide links are intentionally not included.

The Android project source is provided; a full Gradle build/device test must still be run in GitHub Actions or Android Studio.


## Mandatory version check and website update page

The app checks `https://www.evilgpt.cv/update/version.json` on launch. If
`minimumVersionCode` is greater than the installed app version, it shows a
full-screen update-required screen and keeps the old app features locked.
On subsequent launches, a five-second reminder says: "Dude.... Just upgrade".

The companion website page is included in `website-update-page/public/`.
Deploy its contents to the website's public/static directory and upload the
signed release APK to the website root as `evilgpt.apk`. See
`website-update-page/README.md` for the release steps.

The app uses Android DownloadManager to download the APK with a system
notification. Android still requires the user to approve installation; an
ordinary app cannot silently replace itself.
