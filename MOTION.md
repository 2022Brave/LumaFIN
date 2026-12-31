# LumaFIN motion contract

Precision Motion v0.25 is the native foundation: FinMotion and PrecisionMotion
own timing/easing, not unrelated screen-local curves. Retain native predictive
back with editor discard constraints. Default Luma ease cubic Bézier
(0.22, 1, 0.36, 1); durations from the actual tokens:
page enter 285ms, exit 180ms, selection 200ms, chart 440ms, digit preview 255ms,
stagger max 96ms. Damped placement spring (0.9/560), critically damped settle
(1/500). No gratuitous bounce or delayed financial confirmation.

Animate spatial transitions, chart geometry, disclosure arrows, press feedback,
filter changes, loading/reconciliation progress only when truthful. Use draw
phase for rapidly changing geometry and cache paths. Keep decimal/currency
separators and measured digit alignment in the synthetic preview. Real financial
values must render atomically immediately: no old balance crossfade, mixed
digits, arithmetic tween or fake incremental numbers. Chart motion is a
presentation of current data, never a ledger write or a source of chart labels.

Respect Android animator duration scale, gesture cancellation and insets.
Adaptive high refresh is a foreground preference: only supported same-resolution
modes, no forced constant maximum. Release preference on inactivity, background,
battery saver or thermal restriction, and disable costly glass in restricted
conditions. Report frame-clock cadence, render times and display mode separately;
actual presented-frame rate, jank, battery and thermal measurements need phones.
