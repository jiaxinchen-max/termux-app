# Dependency source navigation fixture

`Api.java` is repository test code. `build.py` compiles it with Corretto 17.0.10+7
(`--release 8 -g:none -proc:none`) on the 6022 Linux builder, then creates a
reproducible ZIP with a tiny Maven JAR, its sources JAR, and a POM. No local
component or fixture-bytecode build is needed for APK assembly or host tests.

Checked-in test asset: `app/src/androidTest/assets/ide/dependency-navigation.zip`
(1,373 bytes), SHA256
`88d135f1d9b7338c4d93764775153af8abbc2f8ad69323cbae6e04df53989dcb`.
Input SHA256: `58bb8ca4f1105167d38ae5d7884c90d1b04e5171d04e27442b18c56675edca01`.

Host tests consume this verified bytecode through the pinned native service;
the device test installs it into its own local Maven repository and requires a
real Gradle IDEA source attachment before checking readonly navigation.
