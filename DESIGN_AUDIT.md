# LumaFIN design review ledger

## 31 December 2026 — v0.26 candidate, source-only review

Evidence: main e6765eef (v0.25 build 61); PR 19 initial df08a20b (build
62 green, not yet merged at audit). Source examined: FinanceDesign, FinMotion,
PrecisionMotion, MainActivity, GlassBackdrop, AmbientBackdrop, FinanceSettings,
RefreshPolicy, RefreshControl, FinancialBookUi and capture/reconciliation.
Prior screen-recording observations are recorded in docs/VIDEO-REFERENCE-NOTES.md
and prior QA docs; not re-viewed here. No emulator, live phone or new rendered
screenshots available. This is a source review, not a screenshot or visual signoff.

| Finding | Correction / follow-up |
|---|---|
| Old balance/digit animation could show mixed intermediate digits despite exact accessibility value | Real currency/count text now changes atomically; keep digit rolling in the expressly nonfinancial preview. |
| Repeated empty-state decorated card and check icon add no financial information | Review empty state now plain concise text. Preserve labels, explicit status/type and correction actions; display confirmed counterpart amount when conflict has an existing owner. |
| Repeated 24dp Panel and one-pixel borders visually level sections | Retain existing layouts this P0 batch; next screenshot-driven pass flatten ledger rows/settings groups, reserve rounded focal surfaces. |
| v0.26 shared panels and dock translucent; hero bounded AGSL ambient sampling | Not arbitrary live content refraction. Visual legibility, performance, alignment and disable/fallback behavior pending field validation. |
| Dense compact labels and overlapping controls may appear under scaling/landscape | Source token targets in DESIGN.md; check actual S24+/OPPO font scaling, contrast, TalkBack, IME and orientation before UI signoff. |
| Prior financial data and signed upgrade are paramount | No schema, package name, keystore or signing changes; test existing upgrade and restore physically. |

## Reference review and dependency decisions

Reference metadata, license and representative source/instructions inspected
from GitHub on 31 December. No third-party source copied, no external scripts run,
no dependency added. Principles adapted, not a copy of a site's UI.
- Impeccable (Apache-2.0), `.agents/skills/impeccable/SKILL.md`: deliberate art
  direction, critique/audit, persistent rules. DOM detectors cannot establish
  Compose screenshots; use equivalent native source and rendered review.
- Taste Skill (MIT), `skills/taste-skill/SKILL.md`: project-specific hierarchy
  and reference-led critique, not its browser hooks. Unslop Anything (MIT),
  Android and chart reference: native back/navigation, insets, touch targets,
  profile-driven critique. UI Skills (`ibelick/ui-skills`, MIT) registry
  README directs to `ibelick/skills`; adopt concise interaction principles,
  not the web CLI. UI UX Pro Max (MIT) skill guidance: finance chart and
  accessibility checks, do not install scripts.
- d3-shape (ISC), `src/curve/monotone.js`: monotonic interpolation and
  avoiding false extrema. xyflow (MIT), bezier edge utility: defer relationship
  diagram until an actual reconciliation task benefits. Neither runtime needed.
- NumberFlow (MIT), formatter source; Torph (MIT), numeric plugin; Motion
  (MIT), spring generator; Bézier Easing (MIT), algebraic solver; dnd-kit (MIT),
  sortable behavior tests: retain Compose timing/physics and measured numeric
  layout; prefer exact real balances; no JavaScript dependency.
- Paper shaders (Apache-2.0), lens-distortion source: explicit source texture
  plus region distortion. Liquid Glass React (MIT), shader utility uses SDF
  geometry; no DOM filter. LiquidDroid (Apache-2.0), native skill requirements
  compileSdk >=37.1 and minSdk >=31 do not meet current 36/26 baseline. Do not
  raise SDK floor or add its binary; consider native layered scene design after
  actual profiling. Never sample sensitive UI text.
- Taar (GPL-3.0), `core/intel/.../MoneyMessageReader.kt`, `PaymentProof.kt`,
  `core/data/.../OnePayment.kt` and regression tests: on-device SMS classification,
  role-sensitive amount interpretation, status proof, preserved evidence,
  sender corrections. Its fuzzy time/account suppression and reference
  normalization are not suitable for LumaFIN's strict ledger integrity. GPL-3.0
  source not incorporated. Independently strengthen explicit conflict guards,
  terminal status handling and retained minimal review markers.
- Hallmark, Make Interfaces Feel Better, LottieFiles Motion Design Skill,
  D3Motion, GSAP skills, Magic UI, Animate UI, affectUI, React Bits remain
  follow-up source/license verification; abbreviated/ambiguous names are not
  an authorization to install an unverified repository. Existing native
  implementation satisfies core motion needs; review each only when actionable.

## Before declaring redesign complete
Collect actual screenshots/recordings on both phones (dashboard, Activity,
Review with synthetic conflicting refs, Add, Receipt, Vehicle, Settings,
large font and landscape). Evaluate hierarchy, typography, contrast, spacing,
geometry, touch targets, back, motion continuity and no generic AI patterns;
correct critical issues, re-capture. Run paired flat/glass and actual-use
benchmarks from docs/v0.24-hardware-validation.md and verify exact totals and
signed upgrade. Record evidence and signoff here. Pending physical validation.

## v0.26 field-recording correction batch

Evidence: supplied 10:26 v0.25 recording, sampled across its duration plus high-resolution
receipt and transition frames. The actual amount 20 was recognized as 720 and entered the
ledger; the next receipt had the same currency-glyph noise. Retry lost a previously printed
date, several dark-surface labels used near-black foreground, repeated outlined panels and
page crossfades weakened hierarchy. No private receipt, identifiers, or original media are
committed. Synthetic fixtures cover the failure class.

- Receipt words are parsed independently and only corroborate numeric evidence; disagreement
  is unresolved, not an automatically corrected transaction. Preserve verified timestamp
  on same-original retry; contradictory printed timestamps stay in review. Legacy rows
  whose retained written amount disagrees are flagged for human correction, not changed.
- Review separates Verify, Categorize (already confirmed purchases), and Reconcile;
  categorization is no longer the UI path for unclassified payments. Source/amount remain
  visible and uncertain receipts retained. Explicit labelled SMS merchants and bounded
  multiline receipt recipients improve suggestions without inventing payment purpose.
- Scaffold now explicitly supplies on-background foreground. Simplified panel geometry,
  flat ledger entries, restrained underlay, shared moving selection tracks, exact chart
  scale and clear search. Page/analytics entrance delayed behind exit to avoid visual noise.
- AndroidLiquidGlass (Apache-2.0; actual LayerBackdropModifier, Lens, LiquidBottomTabs and
  Gradle sources reviewed): records a graphics layer, aligns coordinates and applies lens
  shader. Upstream kmp branch uses SDK 37.2, Kotlin 2.5.0 and Compose 1.13.0 versus our
  SDK 36/Kotlin 2.2.21/Compose 1.9.4. No direct dependency or toolchain change. Native
  GraphicsLayer prototype records and reuses a single nonfinancial app backdrop for
  hero and navigation; no full-window screenshot, no receipt or private financial text
  in shader input. This is real shared safe-layer sampling, not arbitrary app-wide
  foreground refraction; visual validation, GPU cost and fallback still pending.
- bilalgursen/liquid-glass, 0kzh/glisse, AndrewPrifer/liquid-dom and
  sdegenaar/liquid_glass_widgets (MIT metadata/README examined) supply motion and
  optical references, not Android binaries; no web/Flutter engine installed.
- Source review and synthetic regression tests are not rendered signoff. Capture both
  phones after the build: verify dark labels on all palettes, safe layer alignment,
  glass fallback, review queues, large text, TalkBack, IME, animation scale and frame
  timing. No new rendered screenshots available. Keep release gate open until critical
  visual/financial defects are verified.

## 1 January 2027 — recorded-period and capture integrity candidate v0.27

Source-only review against v0.26.0 main b53f8954 (production build #65
passed; signed release and OTA manifest published). Salary-cycle labels
previously used the full selected cycle even when the comparison was
calculated for elapsed days, and chart/calendar zeros appeared on future
dates. This candidate clips recorded analytics to today, retains the requested
cycle, carries the actual comparison dates, avoids treating movement-only
history as spending evidence, and resets calendar selection with its range.
Exact canonical money and existing native motion remain; selected values are
not tweened. No additional graphical decoration or library dependency.
Malformed currency tokens, negative/future wording, and malformed receipt
labels now veto automatic posting; OCR passes with such conflict require
review. Explicit outgoing wallet or inline merchant payments may classify as
purchase only with settled evidence and exclusion of movement/uncertain terms.
No existing data, signing or permission changes. Rendered source not available
in this environment; visual review, device frame timing, contrast, TalkBack
and actual receipt/SMS/OBD tests remain pending. This is a functional and small
UI correctness batch, not a redesign signoff.

## 1 January 2027 — v0.28 reconciliation and review candidate

Baseline main e93c69d7, production #68 success, signed v0.27.0 and OTA
manifest verified; installation not independently verified. Review source
inspection: a single long original-purchase dropdown offered exhausted
purchases and lacked date/remaining amount; review mixed party and monetary
value in one line and hid source and time. Adopt a native searchable sheet
(like the existing type picker, not another web component) with date,
category, exact original and remaining amounts, explicit selection,
48dp+ targets, and no global styling changes. Only eligible same-currency
settled purchases appear; editing an adjustment restores its own allocation.
The editor explains original-reference reuse versus the refund's own ID.
Review shows distinct exact amount, source, date, status and canonical
counterpart; no tweened money or decorative extra cards. Existing FinMotion,
native sheet and reduced-motion platform policy retained. No new SDK, external
dependency, permissions or persisted schema. No actual rendered screenshots
or hardware available, so layout/large text/TalkBack, sheet transitions,
refresh timing and glass are unvalidated; this is a targeted functional
UI improvement, not visual signoff or wholesale redesign.


## 1 January 2027 — receipt evidence status, v0.28.1 functional candidate
Source inspection found a generic missing-amount label when different OCR
passes disagree on status or timestamp. Keep existing native receipt log
and diagnostic rows. Add concise plain-language evidence quality and a
time-conflict diagnostics count; avoid numerical confidence, pills or
decorative effects. Existing encrypted originals stay available for
manual correction. No new material treatment, animation or layout.
CI verifies source and synthetic tests; rendered screenshots and actual
receipt ingestion latency still need verification on both phones. This
functional correction is independent of draft Silk redesign PR #22.


## 1 January 2027 — Silk ledger and precision emphasis, v0.29 candidate

Verified main e36a0d48, production build #70 succeeded. Source review found
an outlined hero repeating currency treatment, a nested review panel with
unconditional pending action, card-like recent activity and tradeoff between
visible amount and merchant at narrow widths. Six-month selected totals
crossfaded old values; bar/ring/progress geometry animated away from current
figures; cumulative samples were normalized by extrema and equally spaced
even for shorter final buckets. Refine existing code, not a replacement app.

Selected direction from owner-supplied Silk/Acid references: preserve Luma
Lime identity and stored palette names; use near-black green, muted mint,
warm actionable warning, clear typography, flatter ledger lines, one hero
and one review action area. Maintain all existing screens and data paths.
ThinkUI and Animatix were considered through available indexed descriptions;
Taste Skill, Impeccable, Emil design-engineering and curated reference
libraries informed the conceptual plan. These are principles, not imported
web source; no dependency or asset license obligations introduced.

Native implementation uses existing Compose timing and graphics APIs:
atomic amounts (including monthly inspector), stable financial marks with
animated tint and chart emphasis, exact Long minor-unit bucket-end model,
elapsed-day axis and zero anchor. New synthetic tests cover shortened
buckets, zero, malformed ranges and overflow. No change to ingestion,
financial ledger, storage, credentials, logo, permissions or signing.
Visual validation remains pending: no actual installed screenshots,
emulator render or attached hardware. Check dark palette contrast, large
font amount wrapping, review destination/status labels, TalkBack, reduced
motion, first-load/period transitions, graph at partial salary cycle,
and frame timings on S24+ and Find X10. Safe underlay only; no claim of
foreground/app-wide refraction. This is a draft UI candidate, not a visual
release signoff.

Integration: v0.28.1 production build #74 and signed publication succeeded.
The Silk candidate incorporates that exact financial baseline; no visual
validation has been completed by this merge. versionCode 36 avoids OTA
collision with the production build's code 35.

### Preview QA isolation — 1 January 2027

Integrated build #75 succeeded. Source review found a stale installed-version
label and an ordinary debug artifact that shares the production package.
Add a release-style, non-debuggable, separately labelled preview APK, a
plain sample-data notice, real installed-version metadata and current
changelog. Omit sensitive background capabilities in the preview manifest
and prevent backup/restore, incoming shares and OTA checks; explicit
synthetic receipt picking and native manual entry remain for testing.
No change to production package, signing pipeline, encryption or ledger.
The physical checklist is extended, not replaced. Preview CI APK identity
and permission validation, actual co-installation, rendered screenshots,
large text, TalkBack and 120/144 Hz measurement remain unverified.


### Build #76 recording audit — 1 January 2027

Owner-provided isolated-preview recording (~5m35s, Find X10) confirms manual
entry and category aggregation, salary-period selection and palette switching.
Two legible receipts required manual recovery; OCR conflict UI discarded text
and called it unreadable. Narrow dropdowns, keyboard-based date/time inputs,
repeated date labels and a donut duplicating ranked bars reduced readability.
No real receipt values or identifiers are retained in repository fixtures.

Next preview changes: sticky conflict marker with bounded independent OCR
alternatives in existing encrypted receipt text, review-only agreeing fields,
explicit verification before manual posting, retained original and conservative
retry. Handle wrapped INR and reference lines without guessing. Use native
searchable selection sheets, Material date/time controls and ranked category
bars rather than a decorative duplicate donut. Preserve palette, Logo A,
exact amounts, existing financial data and preview isolation. No new web
dependency, permission, schema migration or production release.

Source review complete; actual new UI render, TalkBack, large text, reduced
motion, keyboard, picker accessibility and capture latency are pending.
Recording benchmark: 784 frame samples / 15 s, median 6.78 ms, p95 13.16 ms,
p99 27.52 ms; 639 within 120 Hz budget, 429 within 144 Hz budget. Observed
display refresh 90–120 Hz, not evidence of sustained 144 Hz presentation.
Synthetic reference scene showed refraction; glass A/B run was interrupted,
app-wide backdrop sampling not proven. Next: uninterrupted flat/glass tests,
FrameMetrics/Perfetto, thermal/battery, physical S24+ and Find X10 validation,
live SMS/dedup, signed upgrade/restore and paired LumaOS/OBD separately.

### Build #77 passed — dedicated rendering test and alert integrity

Build #77 (f3a40dcc) passed; no new physical recording was available for its
changed UI. The earlier #76 recording established that the Settings-contained
glass scene was easy to scroll out of view and the run was interrupted.
Move only the diagnostics to a dedicated, same-activity-window screen. Avoid
dialog windows (FrameMetrics would measure a different window), avoid nested
financial cards and use a single primary comparison control, stable synthetic
scene, brief accurate status and explicit cancellation. Keep the manual
scroll/navigation benchmark. Automatically run flat, then glass, each with
the same two-second unmeasured warmup and selected 15/45-second measurement.
Cancel on background, leaving, scene visibility/size change or unavailable
shader; retain completed results; no background restart. Compare only matched
conditions with adequate frame coverage and actual elapsed time; distinguish
frame-clock cadence, window metrics and refresh modes. Copy reports include
the actual installed version, never transaction content. Not app-wide
backdrop validation; use the original synthetic refraction fixture.

P0: explicit extended UPI reference labels, incompatible masked identity
review, compare inline and labelled payment times, and block same-reference
settled times differing by more than 60 seconds. Preserve pending-to-settled
and received-time distinctions, own-account transfers, prior confirmed totals
and original evidence. No broadened permissions, data migrations, signing or
new dependencies. Source review and synthetic tests; CI required. Physical
A/B sequence, 120/144 Hz presentation, interruption, large font, TalkBack
and production alert recognition remain pending.

### Preview checkpoint after build #78 — Activity scope and ledger clarity
Source review: global report period was mutated by opening pending payments;
receipt browsing showed transaction-date controls with no effect. Separate
Home and Activity periods, copy dates on an explicit Home-to-Activity action,
and label the receipt archive as independent of transaction dates. Home recent
activity uses the selected dates through today, with currency and trip scope;
unsettled-only history remains visible without being counted as spending.

Use one native flat ledger row across Home and Activity: merchant, time and
purpose first, exact currency amount, explicit pending/failed exclusion or
movement classification. At narrow widths, higher font scale or long amounts,
place the amount below the merchant rather than compressing columns. No press
scaling of money, no rolling live financial values; crisp disclosure and
evidence transitions use shared precision timings. Replace the scrolling
transaction-type chip rail with the existing native single-choice sheet.
No new theme, logo, dependency, permissions, storage or OTA changes.

Source audit and four synthetic regression scenarios; Android CI and installed
visual review required. Verify back navigation preserves Home dates, receipt
search and transaction filters are independent, large font/long INR values
wrap without clipping, accessible merchant/amount/status/disclosure, reduced
motion, and frame pacing on both target phones. Rendered screenshot evidence
and actual glass/device performance are still pending; do not mark UI complete.

### After build #80 — observed reporting and identity clarity
Source review: “recorded through today” conflicted with applying a future
refund to a prior purchase; the day drill-down and exports could also diverge
from observed reporting. Keep current exact values and layout; use one
read-only date cutoff, explain it in existing report settings and PDF header.
Later confirmed returns still adjust the original purchase. Do not create a
forecast from future records, nor silently delete them. No new decorative
surface, theme, motion or dependency. A conflicting explicit merchant label
now requires review in the existing capture workflow. Screenshot review of
the export text/long PDF header, physical capture accuracy and hardware
validation remain pending; CI cannot establish visual quality.

### After build #81 — actionable reconciliation review
Source review: quarantined alerts previously appeared as separate panels,
with no overview of related unresolved evidence; an already-recorded owner
could repeat on each card. Group only exact labelled UPI references into
one flat section, show any recorded owner once, retain each source's exact
amount/status/time/metadata and independent correction/dismiss controls.
No guessed duplicates, no bulk dismiss. Keep original layout tokens,
existing ledger row and unanimated live financial amounts. Reuse the native
confirmation dialog and explicit confirmation near the final editor action;
reset confirmation on field changes. Disable stale editors, require reload
when evidence changes and reject stale actions transactionally. No automatic
posting from a conflict. Existing receipt originals and source IDs remain;
a complete append-only correction history for unresolved observations is a
separate data-model task (this checkpoint does not claim to implement it).
Six synthetic tests; no rendered screenshots available in this environment.
Check large font, TalkBack, original receipt access, source comparison,
dialog cancellation, editor state and physical animation in preview.

### After build #82 — backup and original-receipt integrity
No visual components changed. Financial and privacy gate: reject inconsistent
portable archives rather than silently modifying data; preserve duplicate
observations legitimately quarantined in review, installed ledger decoding
compatibility, Keystore aliases and portable encryption format. Re-authenticate
existing receipts before reuse and bound encrypted receipt reads. Eight
synthetic regression tests added; CI and physical restore/upgrade validation
pending. No rendered screenshots or device performance claims for this batch.

### After build #83 — explicit review provenance
No visual changes. Keep prior observations and explicit review decisions
in encrypted storage, separate from live posting, matching and reporting.
Preserve existing review controls, currency display and visual hierarchy.
A future history inspector must clearly label original vs corrected evidence
and avoid implying an unresolved outcome was posted. Seven synthetic tests;
CI and installed upgrade/restore validation pending. No screenshot or
device-performance claims.

### After build #84 — accessible decision-history inspector
Source-only audit: the live Review screen is busy with Verify, Categorize
and Reconcile queues; adding another equal tab would blur the primary task.
Add one secondary history action below the existing selector, including
when all queues are empty. Follow the already documented ThinkUI, Taste
and Impeccable principles (task-led hierarchy and flat, deliberate sections);
use the app's existing native receipt dialog and typography, not a cloned
interface. Present a lazy flat ledger of real historical decisions with
explicit outcome, action, decision time and labelled amount. Search using
both original and submitted merchant/reference/category/metadata and the
decision reason, never mutate evidence. Sequential detail blocks support
narrow and large-font layouts; original, submitted and current selected
target are labelled separately. Use unanimated exact amounts, no fake
balances, no extra gradients/cards, 48dp minimum actions and native dialog
back/close; inherit secure-window policy and discard query/selection on
lock. Receipt preview uses existing local decryption. No rendered screenshots
available; check both phones, TalkBack, large font, keyboard, landscape,
cancelled back, lock/unlock and original-receipt access before visual signoff.
Five pure search/presentation regression tests; CI pending.

### After build #85 — receipt matching and clearer link choice
Existing review links showed only transaction type, amount and date; several
equal payments could be visually indistinguishable. Reuse native review
controls rather than add a new card or navigation destination. Expand each
action to show merchant first, exact amount, status, time provenance and
known payment metadata/reference, with standard typography and 48dp minimum
target. Explicitly state that selecting a receipt match preserves the existing
payment. Avoid animation of money or a guessed confidence badge. This
follows the documented Impeccable/Taste/ThinkUI information hierarchy;
no new external assets or code. Source audit only; no rendered screenshots.
Nine synthetic tests, Android CI and physical large-font/TalkBack, receipt
OCR and link verification pending. No actual device recognition claim.

### After build #86 — SMS amount roles and alert grouping
No UI components changed. Preserve existing verification and unread-alert
paths; detect combined payment events and contradictory single-payment
card identity rather than showing a guessed amount or card. Explicit
balance/limit suffix currency improves financial clarity without making
an incidental balance a payment. Nine synthetic tests; Android CI and
physical approved-source/review replay testing pending. No screenshots or
device performance claims.

### After build #87 — salary-cycle reporting
Source audit identified a calendar-only trend under salary filtering and a
comparison aligned to the previous period's tail rather than its start.
Retain the native six-bar chart and precision-motion primitives. When a
salary filter is selected, bars represent salary windows with an exact
selected date range, start-month labels and an explicit partial-period
note. Distinguish a fully refunded purchase from missing recorded activity;
do not present missing data as confirmed zero spending. Keep the existing
currency formatting, scope controls, selection semantics and no new
decorative surfaces. No invented intermediate financial amounts. Suppress
unequal-length comparison rather than imply equivalence. Source review
only; actual rendered screenshots, TalkBack, large-font layout and device
frame measurements pending. Six synthetic regression tests; Android CI
pending.

### After build #89 — linked merchant categorization
No UI changes. Reuse existing category provenance and review/sorting controls.
Only a compatible settled attachment that supplies new merchant/status context
can refine a previously uncategorized, automatically captured purchase.
No new payment inference, visual changes or external dependency. Eight
synthetic tests; CI and physical capture replay pending.

### After build #90 — receipt preference and trip import integrity
No Compose changes. Use current category sorting and vehicle import errors.
Reject malformed telemetry before preview and preserve local labels on repeat
imports. Nine synthetic regressions; full UI, physical Bluetooth, live
receipt and device validation pending.

### After build #91 — vehicle coverage and salary-cycle budget pace
Source review: Vehicle's fixed green gradient did not respect the selected
material/accent and partial fuel coverage was hard to scan. Reuse the existing
native HeroBackdrop, restrained outline, FinAmount typography and FinProgress
with a spoken coverage label. Distinguish a measured zero from unknown fuel.
Budget insight uses one actionable category, exact formatted amounts, and
explicit elapsed/remaining days rather than decorative cards or gradients;
no intermediate synthetic money. Keep existing reduced-motion controls,
navigation/Logo A, and existing native material fallback; no new dependency,
continuous shader or true app-wide backdrop claim. No new animation for
money; existing Precision Motion primitives remain in use. Source validation
only; actual screenshots, large-font and TalkBack checks, physical glass
refraction, 120/144 Hz frame timing, battery and thermal checks pending.

## 2 January 2027 — v0.30 receipt-first candidate

Evidence: owner recording of installed v0.29.0, 10m11s, sampled every five seconds plus targeted receipt/motion frames. Main 6405e54d, CI #93 and v0.29.0 publication verified. Three PhonePe shares failed to populate fields; Paytm recovered core fields but required confirmation. Two manually recorded PhonePe purchases used import timestamps. SMS scan displayed 12 approved messages and zero recognized; actual message contents were not provided. No new live notification, Bluetooth or OBD validation.

- Replace plain-text-only assumption for PhonePe with bounded geometry row reconstruction, distinct payment reference, role-labelled currency and explicit success-header time. Exact benign Banking Name: Not Received is not payment failure; actual failed/pending/competing evidence still blocked. Retain original and review-only alternatives. No OCR glyph guess or automatic classification of personal transfers.
- Home: remove redundant count/comparison filler; new layouts put recent activity first and hide duplicate money activity by default. Saved layout and palette preferences remain intact. Activity: compact review link, right-aligned money at ordinary phone widths, use spatial press feedback; large-font/long-value fallback stays stacked.
- Settings: flat separated rows; display diagnostics behind advanced disclosure. SMS sender IDs collapsed by default. Editor: dirty-state back guard, collapsed optional account/trip details, explicit import-time label; receipt gallery larger with source text collapsed. No dependency changes, no web UI, no changes to application ID, data formats, encryption or signing.
- Visual gate: source review against owner recording only; no new rendered screenshots, accessibility instrumentation, 120/144 Hz frame measurement, thermal profiling or true app-wide refraction verification. Physical validation pending. Existing precision motion tokens reused; no claim of complete redesign. Device checklist: share three anonymized PhonePe variants and Paytm; verify exact time, reference, duplicate reconciliation and one-tap review; check prior saved data after install, all palettes, large fonts, TalkBack, predictive back, dock visibility, receipt preview and actual frame timings.

## 2 January 2027 — v0.30.1 review friction

Build #95 and v0.30.0 publication verified. Source inspection of the v0.30 editor found optional payment metadata cleared even where OCR alternatives agree. Populate independent consistent fields only for manual review; keep existing collapsed payment details and required explicit confirmation. No change to layout geometry, colors, motion tokens, branding or permissions. Existing source review only; rendered screenshot and physical accessibility/refresh/thermal validation pending. Verify conflicting receipts remain unresolved until manual action and that details can be corrected, including clearing a reference. No new dependencies.

## v0.31 — forecast disclosure and bounded ambient lens

Source audit identified long forecast explanations and what-if slider displayed by default, animated forecast marker risking temporary mismatch with exact money, synchronous computation and local pre-clipping of glass input. Keep forecast headline, observed range and concise caveat; move model/what-if/replay behind one native disclosure and present current marker atomically. Explicitly distinguish higher scenario over-budget risk. Use the existing Luma typography, spacing, navigation, FinMotion disclosure and platform scale. Native overscan samples the existing nonfinancial viewport underlay, with hard allocation caps and opaque fallback; it does not claim app-wide content refraction. Physical screenshot/contrast, large-font, TalkBack, reduced motion, glass edge visibility and 120/144 Hz profiling are not verified. No new animation dependencies, palette or branding changes. Source review only; physical validation checklist in docs/v0.31-field-validation.md.
