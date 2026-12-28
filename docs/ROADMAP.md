# LumaFIN priorities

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
