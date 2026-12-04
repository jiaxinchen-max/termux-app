# Self-owned resource-only AAR test fixture

These XML sources form app/src/androidTest/assets/ide/dependency-resources.aar (908 bytes). It has no classes, native libraries or executable payload. AGP 8.6.1 SDK tasks generate the manifest and R.txt; the raw res tree plus those outputs form the standard resource-only AAR. The fixture tests actual Gradle AAR transforms, cache root admission, cross-library includes and color references against an APK built on the device. SHA256 and input hashes are recorded in dependency-resource-aar-fixture.json. No test AAR is included in the product APK.
