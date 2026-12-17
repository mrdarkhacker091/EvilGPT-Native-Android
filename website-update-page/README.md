# Evil GPT Android update page deployment

## Files to upload to your website's public/static root

Copy the contents of this `public` folder into the website's public folder:

- `update/index.html` -> `/update`
- `update/version.json` -> `/update/version.json`
- `assets/evilgpt-christmas-logo.png` -> `/assets/evilgpt-christmas-logo.png`

Upload the built release APK to the website public root as:

- `evilgpt.apk` -> `https://www.evilgpt.cv/evilgpt.apk`

The APK is not included because it must be built and signed by your Android/GitHub Actions workflow.

## Releasing a new mandatory version

1. Increase `versionCode` and `versionName` in `app/build.gradle.kts`.
2. Build and sign the new APK.
3. Upload/replace `public/evilgpt.apk`.
4. Update `public/update/version.json`:
   - `latestVersionName`: displayed version label
   - `latestVersionCode`: newest build number
   - `minimumVersionCode`: minimum build allowed to run
   - `apkUrl`: direct APK URL
   - `releaseNotes`: short release message
5. Deploy the website.

For a mandatory update, set `minimumVersionCode` to the new APK's `versionCode`. The app checks this JSON at launch. If the server cannot be reached temporarily, the app allows normal use rather than locking users out.

Android will download the APK in the background with a notification. The user must open the downloaded file and approve installation; Android does not permit silent installation for ordinary apps.
