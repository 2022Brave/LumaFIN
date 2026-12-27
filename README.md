# LumaSTATS 0.2.0 — spending intelligence + trip budgets

Native Kotlin / Jetpack Compose Android project for local-first personal and trip expense analytics. Application ID: `com.lumastats.app`. Minimum API 26, compile/target API 36. Development checkpoint; Android CI and device testing required before installation with real data.

## Current implementation

- Pure Kotlin ledger distinguishes purchases from credit-card bill payments, transfers, cash withdrawals, wallet recharges, loan principal and income. Linked refunds and reimbursements reduce the original expense. Pending, failed and unknown events do not inflate spending.
- Integer minor units and per-currency totals; category/trip attribution; exact source/reference deduplication and uncertain-match review.
- Native Compose Overview, History, Review, Add and SMS screens. Text share target.
- AES-GCM encrypted local snapshot using Android Keystore and AtomicFile. Process-wide transactional lock prevents a background scan overwriting a newer UI edit. No Internet permission and no logging of financial data.
- Personal-use SMS capture: request READ_SMS/RECEIVE_SMS only from the SMS screen, allow the user to approve exact sender headers, look back 7/30/90 days, and collect recent provider rows when a protected system SMS signal arrives or the app resumes. SMS captures enter Review, not expense totals, until confirmed. Sensitive authentication messages and unrelated notices are skipped; raw SMS bodies are not persisted. Repeated provider rows are ignored even after review/dismissal. No notification access, contacts, call logs, all-files access, OTP collection, or send-SMS permission.
- Overview date ranges (7 days, 30 days, month-to-date, all time); exact totals and prior equal-length comparison; interactive spending timeline, category ring/bar breakdown and top five merchants. All charts use the same currency/trip/date scope; refunds follow the original purchase.
- Named trip budgets persisted in the encrypted snapshot; balance / over-budget status uses all-time net trip spending, independent of the dashboard period. Choose existing trips in the transaction form. Budget records are optional when reading older v1 snapshots. Do not downgrade to an older app that would discard budget metadata on save.
- History has a 220 ms search debounce and bounded 40-item pages; SMS batch scans index source IDs once, instead of repeatedly walking the entire ledger. Native selective chart animations and responsive filter layout; no additional online SDKs.
- 57 synthetic JVM regression tests passed locally (32 ledger, 17 SMS, 8 insights). Device-level permission delivery and UI performance still need physical verification. Sender formats and amount extraction remain intentionally conservative, so unsupported bank formats may be omitted rather than misclassified.

## Personal installation and privacy

This project is for personal sideloading, not Play Store distribution. Android can itself restrict SMS permissions depending on installer/device policy; sideloading is not a guarantee. If unavailable, use the Android share target to enter payment text. No attempt is made to bypass Android security. In SMS, approve only the actual bank sender headers in the messaging app, then enable capture. Recent matching messages are parsed locally; unconfirmed results require review. Bank sender headers and message text are not proof of authenticity. Cross-device sync, receipt OCR and full automatic merchant detection remain future work.

## Build

Use Android Studio or Gradle 8.13, JDK 17/21, Android SDK platform 36 and access to Google Maven, Maven Central and Gradle plugin repositories. Set ANDROID_HOME or local.properties sdk.dir.

    gradle :app:testDebugUnitTest :app:assembleDebug

CI runs the same unit tests and APK build. A successful workflow publishes an installable debug APK artifact, not a signed production update. Debug signing keys may vary across runners; do not use them for durable OTA installation. A dedicated release signing identity and authenticated OTA channel must be configured separately; never commit credentials.

## Standalone tests

With Kotlin 2.2.x, JDK, JUnit 4.13.2 and Hamcrest Core 1.3:

    kotlinc app/src/main/java/com/lumastats/app/ledger/*.kt app/src/test/java/com/lumastats/app/ledger/*.kt -cp junit.jar:hamcrest.jar -include-runtime -d tests.jar
    java -cp tests.jar:junit.jar:hamcrest.jar org.junit.runner.JUnitCore com.lumastats.app.ledger.LedgerTest com.lumastats.app.ledger.BankSmsTest com.lumastats.app.ledger.InsightsTest

See docs/RECONCILIATION.md for accounting behavior, remaining risks and development gates.
