# ifiks Patches

Independent Android application patches compatible with Morphe. This project is not affiliated with Morphe or the original app developers.

## Add source

Add https://github.com/ifiks-skrlls/ifiks-patches in Morphe Manager after the first successful release. For development releases, enable pre-releases in the source settings.

<a href="https://morphe.software/add-source?github=ifiks-skrlls/ifiks-patches">
  <img src=".github/assets/add-to-morphe.svg" alt="Add to Morphe" height="48">
</a>

## Current development milestone: 0.0.2

The initial patch is an optional visual smoke test for HD SMTH 11.6.0 (version code 10049). It changes the app and folder activity labels to `HD SMTH (ifiks test)`. It is experimental and disabled by default. It does not change app data, security, ads, or folder behavior. The APK must be supplied separately by the user.

**Safety:** APK patching changes the signing certificate. Do not uninstall an existing vault app or install over it without first exporting and verifying all hidden files. Use a spare device or separate Android profile with disposable files for tests.

## Patches list

<!-- PATCHES_START -->
> **[v1.0.0-dev.10](https://github.com/ifiks-skrlls/ifiks-patches/releases/tag/v1.0.0-dev.10)**&nbsp;&nbsp;&middot;&nbsp;&nbsp;`dev`&nbsp;&nbsp;&middot;&nbsp;&nbsp;**3 patches** across **1 app**&nbsp;&nbsp;&middot;&nbsp;&nbsp;[Full details](PATCHES.md)

| # | App | Patches | Version | Package |
|---|---|---|---|---|
| 1 | [**HD SMTH**](PATCHES.md#hd-smth-comcolureappprivacygallery) | 3 | `experimental 11.6.0` | [`com.colure.app.privacygallery`](https://play.google.com/store/apps/details?id=com.colure.app.privacygallery) |
<!-- PATCHES_END -->

## Development

- Work on `dev`; use a merge commit to integrate into `main` only after tests pass.
- Build locally using Java 21 and `./gradlew :patches:buildAndroid` (Windows: `gradlew.bat :patches:buildAndroid`).
- The official release workflow generates the MPP, patch list and bundle metadata. Do not edit generated metadata manually.
- Semantic release controls the actual published version; milestone numbers are planning labels, not release tags.
- Automatic AI issue triage is disabled; no OpenRouter key is required.
- See [upstream patch development documentation](https://github.com/MorpheApp/morphe-documentation/blob/main/docs/morphe-development/README.md).

## License

GPL-3.0. See [LICENSE](LICENSE) and [NOTICE](NOTICE). Based on the official Morphe patches template; distributed under independent branding.
