# LumaSTATS priorities

1. **Signed in-app updates (0.3.0)**: public release discovery, background download, APK and signer validation, persistent download state, Android confirmation. Permanent signing secrets and device upgrade validation are release gates.
2. Receipt/screenshot import with offline OCR, explicit review, existing-payment linkage and no duplicate expense.
3. Authenticated LumaOS sync over internet and Bluetooth/adjacent-device transport, idempotent record IDs, conflicts, explicit pairing and privacy-preserving payloads.
4. Premium analytics inspired by supplied recordings: time-series line charts with point values, cumulative/stacked category series, sparklines, spending heatmap, max-five-segment donut with Other, stable semantic category colours, softer dark palette, subtle grids and direct labels.
5. Premium search: one-tap clear, inline filter chips, ranked local suggestions, typo suggestions only (not silent reinterpretation), keyboard-safe results, helpful empty states.
6. Native card expansion, shared receipt/detail transitions, quick-review bottom sheets, low-cost motion modes and reduced-motion support. No heavy blur on Blaupunkt; Android-native profiling on Samsung and OPPO.
7. Better merchant classification and trip reports (fuel, tolls, stay, food), reconciliation regressions and safe export/restore.

No cloud telemetry, uploaded financial data or paid SDK without an explicit decision. Test all changes against the credit-card settlement, duplicate evidence, refund, pending/failed and mixed-currency rules.
