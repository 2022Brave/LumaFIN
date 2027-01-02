# LumaFIN motion contract

Precision Motion v0.25 is the native foundation: FinMotion and PrecisionMotion
own timing/easing, not unrelated screen-local curves. Retain native predictive
back with editor discard constraints. Default Luma ease cubic Bézier
(0.22, 1, 0.36, 1); durations from the actual tokens:
page enter 280ms, exit 180ms, selection 180ms, chart emphasis 360ms, digit preview 255ms,
stagger max 96ms. Quick feedback 100ms, disclosure 220ms. Damped placement spring (0.9/560), critically damped settle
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


For recorded financial charts, bars, rings and progress indicators, render
the current fraction immediately. Animate selection tint and a sweep of
emphasis over an already-visible exact path, not its height, magnitude,
or prior values. The six-month inspector also replaces the selected amount
atomically. Chart geometry uses actual elapsed bucket duration and a zero
baseline. Continue respecting platform reduced motion. These tokens are
a proposal until validated on actual devices.


Forecast scenario marker now directly represents the current estimate rather than animating a previous position against new labels. Model explanation and replay use the existing disclosure timing. Window intended-vsync timestamp cadence is a separate diagnostic from Compose frame-clock cadence, render duration, OS mode and actual display presentation. Manual interaction timestamps include idle gaps; coarse battery levels are not energy measurements.
