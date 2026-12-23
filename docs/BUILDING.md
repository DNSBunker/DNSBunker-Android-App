# Building DNSBunker for Android

[Back to the README](../README.md)

Required toolchain (exact versions keep the build reproducible):

| Component | Version |
|---|---|
| JDK | 17 or 21 |
| Android SDK platform / build tools | 36 / 36.0.0 |
| Android NDK | r30 (30.0.16248370) |
| Go | 1.27.5 |

```sh
export ANDROID_HOME=/path/to/android-sdk
export ANDROID_NDK_HOME=/path/to/android-ndk-r30
./gradlew :app:assembleRelease
```

Gradle compiles the native QUIC and network stack library (`native/quic`) from source for arm64-v8a, armeabi-v7a, x86 and x86_64 before packaging; no prebuilt binaries are committed. Go modules are pinned and verified through `native/quic/go.mod` and `go.sum`.

Release builds are signed only when `DNSBUNKER_KEYSTORE`, `DNSBUNKER_STORE_PASSWORD`, `DNSBUNKER_KEY_PASSWORD` and optionally `DNSBUNKER_KEY_ALIAS` are set; otherwise an unsigned APK is produced.

## Tests

```sh
./gradlew :app:testDebugUnitTest :app:lintDebug
(cd native/quic && go test ./...)
```

Set `STRESS=8` to run the stress tests eight times as long and with new random values.

Instrumented tests in `app/src/androidTest` need a device or emulator with VPN consent already granted. Live VPN tests run only with `-Pandroid.testInstrumentationRunnerArguments.liveVpn=true`. The `networkprobe` module is a separate test-only app used by the system network tests.
