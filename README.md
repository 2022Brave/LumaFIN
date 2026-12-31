# LumaFIN — local-first personal finance and vehicle spending

Native Kotlin / Jetpack Compose Android project for personal-use expense tracking.
Source namespace: `com.lumafin.app`. Stable Android application ID:
`com.lumastats.app` (retained from the previous brand for same-signer upgrades).
Minimum API 26, compile/target API 36. The source release version is declared in
`app/build.gradle.kts`; install only a verified signed APK from GitHub Releases.

## Features

- Exact minor-unit, per-currency ledger. Purchases, money movement, income, card
  settlements, pending/failed payments and linked refunds stay distinct. Source
  and payment-reference reconciliation prevents duplicate expenses; ambiguous
  evidence stays in Review instead of being guessed.
- Approved SMS senders and opt-in notification-package capture, with conservative
  automatic posting only for explicitly supported settled transaction types.
  Local account observations and dated bill notices are not spending.
- Android share target and batch image/PDF import with bounded on-device OCR,
  encrypted originals, confidence checks, editable payment metadata and optional
  receipt location. Unreadable or conflicting receipts remain available for
  manual review. No OTPs or raw SMS bodies are stored.
- Salary-cycle, calendar and custom-date reports, budgets, forecasts, category
  learning from explicit corrections, private reminders and CSV/PDF exports.
- Encrypted local snapshot, protected receipt vault, biometric lock and encrypted
  backup/restore. Optional merchant suggestions remain on-device.
- Customizable dashboard, native Compose motion, adaptive refresh preference,
  and ambient Liquid Glass surfaces. True AGSL refraction is bounded to the
  dashboard's synthetic shared ambient scene, not a capture of live app content.
- Authenticated Bluetooth CarLink with a compatible LumaOS head unit, explicit
  optional fuel sharing, measured PID freshness and gap-safe trip recording.
  Physical OBD and display validation remain necessary; internet CarLink is not
  implemented.
- Signed in-app OTA: background download, durable download ID, checksum, size,
  package/version and signer verification, followed by Android-confirmed install.

See [reconciliation](docs/RECONCILIATION.md),
[CarLink](docs/CAR_LINK.md), [OTA setup](docs/OTA.md), and
[v0.26 field validation](docs/v0.26-capture-glass.md).

## Personal installation and privacy

This app is for personal sideloading, not Play Store distribution. Android can
restrict SMS or notification access depending on the installer/device policy.
Use Android share or manual entry if permission is unavailable; no security
restriction is bypassed. Approve only actual bank sender headers/payment apps.
Sender identity and message text are not proof of authenticity. Public update
metadata and public currency reference lookups do not transmit ledger records.
Location is optional for an individual receipt; no background location tracking.
Do not downgrade an existing encrypted ledger to an earlier app that may not
understand newer fields.

## Build and test

Android Studio or Gradle 8.13, JDK 17/21, Android SDK platform 36 and access
to the standard Gradle/Android repositories are required. Set ANDROID_HOME or
local.properties sdk.dir.

    gradle :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease

CI runs synthetic JVM tests, assembles debug and release APKs and smoke-tests
packaging with a temporary signing key. Only trusted main commits with permanent
configured signing secrets publish the signed APK and update manifest. Debug
keys may vary and cannot be relied on for durable OTA. Never commit credentials.

Build success does not establish real-world automatic capture, thermal
performance, hardware refresh or OBD accuracy. Use the versioned field checklists
in docs/ on the actual device and retain a verified encrypted backup.
