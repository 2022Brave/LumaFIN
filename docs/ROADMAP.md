# LumaFIN development roadmap

## Verified baseline — 31 December 2026

- PR #18 merged to main `e6765eef`; production build #61 passed, v0.25.0
  signed APK and update.json published. Build #59 passed previously.
- PR #19 initial `df08a20b`: v0.26 capture/glass, CI build #62 passed,
  not merged at audit. Follow-up integrity/authenticity changes require fresh CI.
- Physical installation of v0.25 or v0.26 not confirmed. Prior device recordings
  and QA observations are documented in this repository, not newly examined.

| Priority | Status | Evidence and remaining work |
|---|---|---|
| P0 SMS/notification capture | Partially implemented; integrity regression addressed in candidate | BankSms, SmsIngress, PaymentNotification, SharedText, PaymentDetails: approved sources, localized digits/phrases, exact INR, timestamps, refs, filtered notices, review queue. New signed/parenthesized/range guards, notification unresolved retention; real CRED/Paytm/Amazon/HDFC variants and delivery permissions pending device verification. |
| P0 dedup/reconcile | Implemented core; partially implemented | Ledger exact evidence keys, strong reference and review, separate settlement/movement, linked limited refunds, editable audit history. Candidate preflights conflicting refs and statuses, blocks quick-sort. Unverified transfers and unknown debits reviewed; actual wallet/refund/reversal scenarios and complete account journal pending. |
| P1 receipts | Partially implemented | Secure original, bundled on-device ML Kit OCR, multiple passes, reference matching, edit and retry; unresolved preserved. OCR confidence representation and non-Latin physical receipt accuracy pending. Taar inspected, no GPL code imported. |
| P2 reporting | Implemented core; pending refinement | Salary day, inclusive range/custom range, category budgets, alerts, optional sorting reminder, merchant correction, local learning, exports, forecast ranges. Not reconciled total net worth or bank cash flow; forecast calibration post device data. |
| P3 Vehicle/LumaOS | Pending physical validation / blocked | Existing versioned Bluetooth CarLink, recorded trips, fuel purchase and measured coverage, retries; verify both app protocol and actual encrypted fuel storage before changes. OBD support depends on hardware/PIDs; no device connected. Internet sync pending implementation with owner-controlled opt-in and authenticated transport. |
| P4 Privacy/security | Implemented core; pending validation | Local Keystore AES-GCM atomic snapshot, encrypted receipts, backup/restore, biometrics, allowlisted permissions, signed OTA. No schema/key/package changes. Validate upgrade from actual installed older version, backup recovery, malformed payload/permissions; no destructive migration. |
| P5 motion / glass | Precision Motion implemented; visual regression addressed | Native timings, prediction/back, chart geometry, preview digit rolls. Candidate actual values atomic. Ambient-only shared-scene refraction, not app-wide; investigate render layers without sampling sensitive text. |
| P6 premium native UI | Partially implemented | Brand/palettes, dashboard, activity, vehicle, collapsible settings, updater. Permanent PRODUCT/DESIGN/MOTION/ANTI_PATTERNS/DESIGN_AUDIT/AGENTS. Source-only audit; deliberate flattening and full screenshot critique pending. |
| P7 performance | Pending physical validation | Frame timing instrumentation, refresh policy and thermal/power fallback; actual S24+ 120 Hz / OPPO 144 Hz, jank, memory, battery and thermal not yet measured. No emulator or attached phone. |

## Next reviewable batches

1. Land v0.26 integrity candidates only after fresh successful tests; verify
   signed main build/OTA separately. Reconcile real alerts and receipt screenshots
   locally on both phones; preserve exact existing totals and receipt count.
2. Expand anonymized fixtures and robust amount-role/status parsing, pending /
   reversal lifecycle, user-confirmed transfer identity, OCR confidence. Add
   upgrade/restore test coverage and optional permission-denial checks.
3. Coordinate LumaOS encrypted fuel schema and completed-trip protocol with
   matching release; test physical OBD/Bluetooth read-only, interruption/retry,
   then opt-in fuel. Define internet architecture only after explicit controls.
4. Native screenshot-based audit and refinement of dashboard, ledger and Review;
   validate accessibility/device scaling before wider visual redesign. Measure
   frame timing, memory, battery and thermal. Pursue actual backdrop layer only
   if secure, supported and measurably performant.

See DESIGN_AUDIT.md and docs/v0.24-hardware-validation.md for release gates.
Do not restart scheduled automation.

## Historical roadmap and earlier release notes

1. **Signed in-app updates (0.3.1)**: public release discovery, background download, APK and signer validation, persistent download state, Android confirmation. Permanent signing secrets and device upgrade validation are release gates.
2. Receipt/screenshot import with offline OCR, explicit review, existing-payment linkage and no duplicate expense.
3. Authenticated LumaOS sync over internet and Bluetooth/adjacent-device transport, idempotent record IDs, conflicts, explicit pairing and privacy-preserving payloads.
4. Premium analytics inspired by supplied recordings: time-series line charts with point values, cumulative/stacked category series, sparklines, spending heatmap, max-five-segment donut with Other, stable semantic category colours, softer dark palette, subtle grids and direct labels.
5. Premium search: one-tap clear, inline filter chips, ranked local suggestions, typo suggestions only (not silent reinterpretation), keyboard-safe results, helpful empty states.
6. Native card expansion, shared receipt/detail transitions, quick-review bottom sheets, low-cost motion modes and reduced-motion support. No heavy blur on Blaupunkt; Android-native profiling on Samsung and OPPO.
7. Better merchant classification and trip reports (fuel, tolls, stay, food), reconciliation regressions and safe export/restore.

No cloud telemetry, uploaded financial data or paid SDK without an explicit decision. Test all changes against the credit-card settlement, duplicate evidence, refund, pending/failed and mixed-currency rules.

## v0.4: receipt and vehicle foundation
- Native adaptive Luma Trend launcher icon (owner-selected).
- Dashboard compact states, pending attention, explicit settled confirmation, cumulative graph.
- ACTION_SEND for receipt text, images and PDFs; direct document picker, bundled offline Latin OCR.
- Keep OCR drafts pending, review fields, exact document hash and same-day/amount ambiguity review.
- Vehicle trip storage and dedicated Vehicle tab, paired secure RFCOMM pull contract, manual measurements.
- Next: matching LumaOS exporter with actual OBD/GPS measurement provenance; online synchronization,
  multi-receipt batches, receipts with Hindi text, source preview and detailed analytics.
- Physical tests: Samsung Galaxy S24+ permission allowlist, share from UPI/bank apps, PDF and screenshot
  recognition, signed OTA over v0.3.1, phone/head-unit pairing with compatible LumaOS exporter.

## v0.5: capture and vehicle exchange
- Opt-in payment notification listener with explicit app package allowlist, secret/notice filtering,
  normalized review candidates only; do not circumvent Android restricted permissions.
- Conservative labelled merchant/date/category/fuel-volume receipt suggestions, editable before posting;
  explicit purchased litres distinct from OBD consumption.
- Daily spending calendar, selected day, spending-day count and average/day; linked refunds stay on
  original purchase date, money movement remains separate.
- Named-trip fuel snapshot export with user confirmation, refund-aware totals, no non-fuel data;
  v1 read-only trip pull remains supported. LumaOS companion v2 exporter is required.
- Manual linking of imported journey to ledger trip. Physical testing and background/internet sync remain pending.

## Reconciled v0.5.1 candidate
- Incorporate the existing PIN-authenticated live car-link implementation for LumaOS PR #81,
  keeping v0.5.0 notification capture, receipt hints, fuel quantity, spending calendar and trip labels.
- Explicit optional per-session INR fuel sharing; read-only OBD is the default.
- Completed trip pull remains separate, with overlap protection against live recordings.
- Do not merge until Android CI passes; still requires LumaOS releases and on-device validation.

## v0.6.1 integration candidate
- Reconcile the v0.6.0 design overhaul and receipt parser improvements with the existing live
  car link branch. Preserve application identity and all live/completed journey safeguards.
- Require successful CI and paired-device testing before production publication.

### v0.10.0 — D3Motion-inspired native interactions
- Finite touch springs, animated selection/disclosure, exact amount transitions and responsive chart/budget progress.
- Calendar week alignment and tap-to-inspect day; uses canonical ledger totals (linked returns, scope and exclusions unchanged).
- Native encrypted receipt carousel with bounded lazy previews; image/PDF first-page previews and extracted text; no HTML/WebView dependency.
- Real reading, saving, matched, duplicate, review, failure status; receipt imports serialized to avoid contradictory status.
- Price per litre derived from entered fuel purchase amount and litres; never substitutes for measured consumption.
- Real CarLink and backup state indicators. Existing adaptive display refresh and Android animation-scale policy remain in control.
- Physical testing remains: Samsung S24+ and OPPO Find X10, 60/120/144 Hz where exposed, rapid taps, RTL/large text, secure screen locking, actual receipt shares, OBD link and signed OTA.

### v0.11.0 — Focused native analytics
- Four native analytics views, cached palette-aware gradients, equal-period comparison and real budget ring with explicit overspend.
- Typed transaction filters and separate receipt search that includes corrected log details.
- Build on v0.10.0's receipt gallery, ledger safeguards, protection, and adaptive refresh without changing the package, schema or signing setup.

### v0.12.0 — Batch receipt capture
- Native multi-document picker and Android multiple-share. Sequential, bounded per-document validation and encrypted reconciliation with real completed-count progress.
- Independent recorded, matched, duplicate, review and failed outcomes; one navigation to receipt gallery when batch finishes.
- Preserve automatic single receipt, SMS, bill-payment and refund accounting. Physical share-provider testing remains pending.

### v0.13.0 — Recognition, forecast, and connected-device diagnostics
- Strict INR amount grouping and currency guards, suffix INR and Devanagari digits in extracted/shared text, explicit own-account movement and card repayments; generic debits remain review.
- Strict labelled payment timestamps including date-first and 24-hour layouts; unknown/invalid dates remain unknown. Bundled OCR is still Latin script.
- Independent category pace forecasts and projected monthly budget exposure with sparse-history exclusions.
- Read-only CarLink session counters and freshness diagnostics; wire contract unchanged. Throttled interaction refresh preference, battery saver and severe thermal fallback.
- LumaOS PR #89 includes the identical CarLinkProtocol blob, but LumaOS main lacks the server. Do not claim physical sync or merge the unrelated stacked LumaOS candidate chain here.

### Recording-driven v0.26 follow-up (candidate)
P0: corroborate numeric receipt amounts with strict written rupees/paise, preserve printed
timestamps over re-OCR, surface retained legacy contradictions without rewriting data,
explicit Verify/Categorize/Reconcile queues, colored Scaffold foreground. P1: bounded
merchant extraction, compact activity, shared selection transitions and exact chart scale.
P5/P6: prototype native recorded nonfinancial graphics layer for focal glass surfaces;
no SDK bump or web dependencies. Actual dark palette/contrast, glass optics, 120/144 Hz
cadence, OTA upgrade, Bluetooth/OBD remain pending physical validation. Further premium
screens, comprehensive SMS fixtures, forecasts and sync work remain on roadmap.

### v0.27 candidate — 1 January 2027
Verified v0.26.0 PR #19 merged at b53f8954; #64 dev and #65 main passed.
Signed APK and update.json published. Installation/testing in progress by owner,
not independently verified. Next: strict whole-token amounts, explicit
negation/future status handling, malformed OCR label/alternate pass guard,
wallet and bounded inline-merchant recognition, observed-only salary-cycle
charts/comparison and synthetic regression tests. Pending: full reconciliation
journal and reversal lifecycle, receipt confidence, broader format fixtures,
larger design/motion pass, actual app-content refraction, physical device
upgrade/backup, OBD CarLink, performance and visual verification. No scheduled
automation and no new dependency.

### v0.28 candidate — reconciliation and original purchase selection
v0.27.0 production #68 passed; main e93c69d7, signed APK and update.json
published. Add typed pending-to-settled review evidence linking only for
unique compatible UPI reference; retain canonical confirmed timestamp, category
and totals. Contradictory same-reference merchant/account/card fields block
batch auto-post; explicit own-account transfer legs remain movement. Reversal
with explicit returned-credit evidence is a refund review, not automatic
deletion or spending. Search eligible original purchases by date or merchant,
show exact remaining refundable value, exclude exhausted and foreign currency
rows, restore own allocation when editing. Same original-reference collision
must be explicitly corrected rather than reused as refund ID. Regression tests
for pending lifecycle, conflict ordering, refunds and transfers. Remaining:
original/refund dual-reference metadata, account journal, robust refund
lifecycle, receipt confidence, wider premium UI and motion, app-wide backdrop
research, physical encrypted upgrade/backup, CarLink and device performance.


### v0.28.1 candidate — receipt and printed-time integrity
Production v0.28 build #70 passed. Silk redesign PR #22 build #71 passed;
visual/device validation remains pending and its changes are isolated.
This functional candidate requires independent CI and signed-release
verification. Compare bounded on-device OCR passes for explicit status,
purpose, amount, reference, merchant, card/account and timestamp conflicts.
Do not collapse multiple financial PDF pages or use a share caption to
supply missing settlement proof or change financial identity. Store the
encrypted original and a review reason; unresolved conflict markers
survive automatic retry. Receipt quality describes evidence completeness
rather than a guessed OCR confidence percentage. SMS/notification time
conflicts retain a minimal review marker, not a fabricated payment date.
Absent time still retains source-labelled capture time. No data migration,
permission, dependency, signing or remote OCR changes. Synthetic tests
cover these guardrails. Physical receipt layouts, large PDF timing,
device time zones and upgrade/restore remain pending.


## v0.29 — Silk ledger / precision emphasis candidate
Baseline v0.28 main e36a0d48, production CI #70 successful. Proposed native
visual refinement and chart correctness only; keep transaction processing,
security, OTA and vehicle implementation intact. UI source review and
synthetic chart regression tests; CI and physical screenshot/interaction
checks must pass. Further priorities: receipt confidence and real Indian
payment fixtures, complete account/reconciliation journal, physical paired
LumaOS/OBD tests, upgrade/restore, secure forward-compatible sync, actual
120/144Hz performance and app-wide backdrop research. No scheduled automation.

### Integration checkpoint — 1 January 2027
Production v0.28.1 merged at b706a71e; build #74 successful, signed OTA
publication step successful. Receipt timezone replay fix and stricter
conflict gate retained in the v0.29 candidate; versionCode advanced to 36.
Integrated CI and physical design/accessibility/upgrade validation required.
Do not release the draft UI solely from a green build.

### Visual QA checkpoint
Integrated Silk build #75 passed. Produce an independently installable
LumaFIN Preview artifact for synthetic data testing, with separate package
and reduced permissions; preserve signed production identity. CI must
verify the compiled APK before providing it to the owner. Actual co-install,
visual review and physical device measurements remain pending.


### Build #76 owner recording follow-up — 1 January 2027

Preview physical recording reviewed on Find X10. P0 receipt OCR disagreement
remains a blocker: persist bounded alternatives for manual review without
clearing sticky conflicts or auto-posting, preserve evidence provenance and
verification. P1 native selection and date/time controls plus ranked categories
and less repetitive period labeling. CI required; no production merge until
reviewed. Pending physical validation: receipt layouts, screen-reader, font
scale, glass A/B run, actual frame presentation and device energy/thermals.
Full account journal, live SMS and physical OBD remain separate pending work.

### Build #77 follow-up — 1 January 2027
Build #77 passed. Next candidate strengthens within-alert identity/time
conflicts and same-reference printed settlement time reconciliation, with
synthetic regression fixtures; add dedicated synthetic same-window,
automatically sequenced flat/glass validation, stricter comparison coverage
and actual version reporting. Physical receipt review from #77, A/B
measurement, real SMS formats and device performance still pending.
No production merge/release or scheduled automation.

### Build #79 follow-up — reference-group quarantine
Build #79 verified green on the isolated draft. P0: when two unresolved
observations disagree on a shared explicit UPI reference, a third alert or
receipt with missing identity fields must not win by being compatible with
each separately. Quarantine all unresolved observations in that group before
automatic posting/linking, even across scans and internal pending/outgoing
reconciliation; retain previously confirmed entries and encrypted originals.
Manual correction/dismissal and compatible pending-to-settled evidence remain
supported. Seven synthetic regression scenarios; Android CI required.
No production merge, release, scheduled automation, or new device claim.
Physical SMS/receipt replay, visual review, secure backup/restore, glass
performance and LumaOS/OBD-II remain outstanding.

### Build #80 follow-up — observed reporting and source identity
Build #80 verified green, isolated PR #22. Apply a read-only local-date
cutoff to observed reporting: upcoming-dated purchases and refunds remain
in Activity and the encrypted ledger, but cannot change spending before
their date. Once a late refund occurs, attribute it to its original
purchase, even outside the selected range. Keep dashboard, drill-down,
six-month history, recurring hints, salary budgets, forecasts and user
CSV/PDF exports consistent; freeze date/zone at export selection. This
is date-based reporting, not historical reconstruction of edit/ingest time.
Vehicle trip financial exports and complete account-journal work remain
separate. Reject conflicting explicitly labelled merchant identities within
an SMS, notification or OCR pass; preserve receipt original and review
marker rather than guessing. Same normalized merchant repeats remain valid.
Five new regression tests plus correction of prior future-refund fixtures.
No package, crypto, schema, signing, external OCR or permission changes.
Android CI and physical review required; no scheduled automation/release.

### Build #81 follow-up — safe actionable conflict review
Build #81 verified green. Group exact-reference review observations, preserve
independent actions and show already-recorded owners separately. Transactional
optimistic concurrency guards reject stale source or related evidence when
correcting and stale review or recorded target when linking/dismissing. Require
an explicit owner verification for conflict corrections. Confirmation resets
on edits; no automatic group dismissal. Six synthetic regression scenarios;
Android CI and installed visual review required. No production release,
new dependencies, storage format or permission changes. Complete immutable
review-correction provenance, physical capture/backup/sync, chart and glass
device validation remain pending. No scheduled automation.

### Build #82 follow-up — portable backup and receipt integrity
Build #82 verified green; keep production unchanged. Validate portable
snapshots before backup and before restore staging: record ownership,
canonical source, unique receipt/review/trip identities, linked returns
and exact currency totals. Reject coercion of fractional/string integer
fields in portable archive decoding. Preserve existing installed-ledger
decoder compatibility, encrypted formats, aliases and signing. Refuse to
interpret interrupted ledger-write artifacts as an empty ledger. Authenticate
and verify receipt identity before reuse, export or restore; bound ciphertext
reads before allocating and allow exact-original reimport to repair damaged
receipt ciphertext. Eight synthetic tests added; Android CI pending.
Physical upgrade, biometric access, wrong-passphrase/tampered archive,
interrupted restore and cross-device restore tests remain pending. Existing
encrypted receipts may survive a failed metadata commit as unreferenced
originals; do not delete originals automatically, and allow validated reuse
on retry. No UI changes, production release or scheduled automation.

### Build #83 follow-up — review decision provenance
Build #83 verified green. Preserve explicit manual correction, quick sorting,
link, separate and dismiss decisions in the encrypted snapshot, including
previous parsed observation, submitted data, reason, candidates, action,
outcome, verification and decision timestamp. Never feed historic evidence
back into matcher or reports. Requeued decisions remain traceable; rejected
and stale actions add no history. Portable backup validation checks duplicate
decision IDs and overlap with active reviews. Existing version-1 archives
decode without the optional history field; avoid downgrade to older readers.
Seven synthetic tests added; Android CI and physical upgrade/backup validation
pending. User-visible audit-history browsing and full automated rescan
provenance remain separate priorities. No changes to UI, encryption/AAD,
signed OTA configuration, production or automation.

### Build #84 follow-up — user-facing decision history
Build #84 verified green. Review now offers a local searchable history action
even when no payments require review. Append order (newest decision first),
not unreliable wall-clock sorting. Original and submitted observations remain
separate; show original review reason, action/outcome at decision time,
explicit conflict confirmation and a labelled current link target when present.
Existing receipt preview available where an original was saved. No live
ledger edits, new permissions, package/schema/crypto or release changes.
Five synthetic search/presentation regressions added. CI and actual screen
review/lock behavior on physical phones pending. Older lost observations
cannot be recovered; full automated rescan history remains pending.

### Build #85 follow-up — receipt recognition and conservative matching
Build #85 verified green. Recognize adjacent explicit amount/currency/value
lines without searching unrelated receipt text, and reject signed, zero or
malformed labelled payment values even alongside other valid amounts.
Conflicting explicit OCR payment apps/modes require review; generic card
may refine to credit/debit. A nonpayment PDF page cannot supply missing
merchant, payment purpose, time or payment metadata for automatic posting.
For a saved outgoing, explicitly successful but unclassified receipt with
no verified reference, offer manual link suggestions only when an existing
settled purchase agrees on exact non-generic merchant, amount, currency,
payment identity and time window. Printed times within a minute; nonprinted
bank alert time within 15 minutes of printed receipt time; otherwise only
existing purchases up to seven days before share. Limit to eight candidates
or leave unranked for review. Do not infer actual payment time from sharing.
Recheck candidate and source ownership at link, retain original receipt
evidence and explicit review decision, leave canonical record unchanged.
New link buttons include actual merchant, time provenance, amount, kind,
status and known payment metadata. Nine synthetic tests added. CI and
physical OCR/share/review testing pending; no cloud, dependency, encryption,
schema or signed-release changes.

### Build #86 follow-up — SMS payment roles and combined-alert safety
Build #86 verified green. Understand explicit balance/available-limit fields
with currency before or after the value, including Avbl/Avail variants.
Keep transaction-subject balances when directly followed by a payment verb;
never use them as a remaining-balance observation. Detect independently
stated amount-bearing payment clauses (even equal amounts or merchants);
retain an unread review marker, not a guessed single payment. Standalone
labelled duplicate amount is not another event. Reject conflicting explicit
card issuer/card class labels on single purchase/unknown-type alerts;
settlements and transfers keep their separate identity safeguards. Recognize
bounded owner-facing outward success with an explicit recipient and merchant
label; generic UPI recipients remain unclassified. No permission, sender
allowlist, schema, crypto, scoring or UI changes. Nine synthetic tests;
CI and physical SMS/notification validation pending. Some combined
notifications need manual review rather than false automation.

### Build #87 follow-up — salary-cycle trends and comparison integrity
Build #87 verified green. Trends now use six consecutive salary windows
when Current/Previous salary is selected, retain calendar months otherwise,
and identify partial windows and periods with no recorded purchases.
Prior salary comparisons align to the same elapsed day from the preceding
salary boundary; suppress comparisons if that preceding cycle is shorter
than the selected elapsed period rather than borrowing dates across cycles.
All amounts use the existing observed ledger, currency/trip filters and
linked original-purchase return attribution. Six synthetic tests added.
No ledger/storage/migrations or permission changes. CI and physical
large-font/chart/date-filter validation pending.

### Build #88 CI correction
Android CI compiled and ran 304 tests; only the older salary comparison
fixture failed because it still asserted the previous cycle's trailing days.
Update the fixture to verify both inclusive start-aligned boundaries and
exclude activity immediately outside them, while retaining future-entry,
refund, settlement, total and chart checks. No application code or release
identity changes. Replacement CI pending.

### Build #89 follow-up — category enrichment after linking
Build #89 verified green. Compatible settled automatic evidence that adds a
merchant identity or confirms a previously pending, uncategorized purchase
can now trigger local category inference from the merged canonical identity.
Preserve explicit user categories, edits, existing classified purchases,
original evidence, measured fuel volumes, status and payment reference rules.
An always-ask merchant preference still suppresses category inference.
Recognize additional explicit Indian merchant descriptions and reject exact
payment-processor labels and normalized handles as category-learning keys.
Eight synthetic tests added. No new permissions, UI or schema modifications.
Android CI and physical SMS/receipt replay validation pending.

### Build #90 follow-up — merchant choice and vehicle wire integrity
Build #90 verified green. Correct receipt category hints that bypass always-ask
preferences or conflicting settled user corrections; pending and movement
records do not teach purchase categories. The paired completed-trip JSON
receiver now rejects fractional, string-coerced and overflowed integer
fields or non-Boolean fuel acknowledgements. Validate repeated/conflicting
trip IDs before import preview and refuse duplicate IDs already stored.
Preserve local labels, unknown fuel, and separate telemetry from spending.
The LumaOS main branch also contains the separate binary CarLink contract;
this batch does not alter its handshake or the existing archive format.
LumaOS main VehicleLedgerStore still reads/writes its local vehicle_ledger
SharedPreferences refuel JSON, so cross-device encrypted storage migration
and live end-to-end sync remain pending. Nine synthetic tests, CI and physical
Bluetooth/receipt capture validation pending.

### Build #91 follow-up — coordinated CarLink, budget pacing and Vehicle
Build #91 verified green on the existing v0.29.0 candidate. LumaOS main now
contains the encrypted per-phone FinanceFuelStore and explicit legacy
assignment/migration; the CarLink protocol, transport and retry-policy blobs
are identical in the two repositories. This reconciles source compatibility,
not physical interoperability. No wire, Android Keystore or archive-format
changes in LumaFIN. Filter future fuel entries/adjustments, reject invalid
eligible snapshots before replacing the receiver's copy, and distinguish a
failed read from a deliberate empty snapshot. Acknowledge only confirmed
receiver saves, retry negative replies after 10 seconds, and recheck on
reconnect. Reject invalid and future-dated telemetry freshness. Add exact
straight-line category budget pacing on the configured recurring cycle;
do not confuse allowance with forecast or balance. Vehicle coverage and hero
use native theme primitives with no new renderer or dependency. CI,
signed main OTA and physical validation remain distinct gates. Physical:
both phones, actual paired HU, legacy fuel assignment, interrupted transfer,
negative acknowledgement, reconnect, two-peer isolation, and supported OBD
PID coverage; visual review/refresh/frame/battery testing remains pending.

## 2 January — receipt-first regression batch

Build #93 v0.29.0 verified released and installed per owner recording. v0.30 candidate: PhonePe layout, status and timestamp correction; original-based review suggestions, reduced UI density, capture settings and editor dirty-state. Synthetic regression fixtures model three PhonePe and one Paytm payment. Existing conflicts remain review-only. Tests, signed OTA, real receipt OCR, SMS input samples, rendered screenshot review, physical CarLink/fuel sync, advanced forecasts and true app-wide glass/refresh measurement remain separate gates. No scheduled automation.

## Build #95 follow-up — v0.30.1

Verified v0.30.0 main CI #95 and APK/update manifest publication. Narrow approved-bank DR/CR grammar and literal standalone security-advisory footer; true credential content and ambiguity remain blocked. Preserve independent consistent receipt reference and app/mode/card metadata in the manual conflict editor, never in automatic evidence or dedup. Synthetic regressions cover both favorable and hostile cases. CI, OTA, actual receipt/SMS validation and real screenshot review remain separate gates. No protocol or storage changes; physical LumaOS sync and high-refresh/refraction checks remain pending.

## v0.31 candidate — forecast transparency, field diagnostics and ambient refraction

Build #96 passed, PR #25 merged; Build #97 tests and signed publication succeeded. Add date-cutoff retrospective replay of at most two eligible completed cycles (not archived forecast accuracy), calculate forecast models off the UI thread, keep exact current values and category scenario risk labels. Receipt diagnostics use fixed flags only, no financial values or raw text; real OCR still needs actual PhonePe/Paytm exports. CarLink request counts distinguish acceptance, rejection, missing replies and local read failures, with same wire and encrypted storage. Verified LumaFIN and LumaOS main protocol/transport blob hashes match; live testing remains pending. Native ambient lens overscan uses bounded local app underlay, not financial content or app-wide refraction. Window intended-vsync timestamp cadence, coarse battery levels and thermal status added to opt-in reports; still not presented FPS or measured energy. See docs/v0.31-field-validation.md. No scheduled automation.
