# نسختان (Two Copies)

تطبيق أندرويد بسيط يشغّل نسختين من التطبيق الواحد، مثل محفظتين بحسابين مختلفين. بدون إعلانات. النسخة الثانية تتصل بالإنترنت بصلاحيتها الخاصة كالمعتاد، أما هذا التطبيق نفسه فلا يحتاج الإنترنت ولا يطلبه.

An Android 8+ app that runs a second copy of an app inside a Work Profile, with large
buttons and plain wording. No ads. Copied apps use the internet as usual through their own
permission; this app itself neither needs nor requests it.

## Based on Shelter

This is a modified version of [Shelter](https://github.com/PeterCxy/Shelter) by Peter Cai,
taken from commit `0afac87b2dc34e58652d6bb3cebb61b1baaf1b98` and changed in December 2026.
It is not endorsed by the Shelter project, nor by any bank or wallet company.

Main changes:

- New Arabic and English interface (`ui/MainActivity`, `ui/SetupWizardActivity`).
- Removed app freezing, File Shuttle, the NFC payment stub, widgets and the settings screen,
  together with the storage, overlay, usage-stats and NFC permissions they needed.
- Removed the SetupWizardLibrary dependency and support for Android 7.
- New application ID (`app.nuskhatan`), name and icon.

## Build

Needs JDK 17 or later and Android SDK 35.

    ./gradlew assembleRelease

To sign the release, create `keystore.properties` (ignored by git) next to this file with
`storeFile`, `storePassword`, `keyAlias` and `keyPassword`. Updates must be signed with the
same key as the installed version, or Android will refuse them.

## License

GNU General Public License v3, the same as Shelter. See [LICENSE](LICENSE). Anyone who receives
the APK is entitled to this source code.
