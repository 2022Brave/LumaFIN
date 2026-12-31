# LumaFIN native design system

## Identity
Financial ledger first, not automotive cockpit. Preserve selected Logo A and
current ambient palette preferences. Default Luma Lime (#C0FF15) against
deep charcoal (#0A1014), muted mint secondary, warm warning, ivory text.
AMOLED/near-black space is a deliberate resting surface, not a canvas for
unrelated neon gradients. Accent identifies the primary action or selection,
not the importance of arbitrary cards. Existing ambient colors are choices,
not separate themes; don't restore rejected OEM or car-brand schemes.

## Typography and layout
Use FinanceTypography and system-scaled SansSerif with tabular numerals.
Display 34–48sp for one primary exact monetary value; titles 19–26sp; body
14–16sp; secondary 13sp; 11–12sp only for compact noncritical labels. Support
font scaling, long currency formatting, screen-reader reading order and
meaningful statuses. Currency, amount, status and date must be readable
together. No truncation of money to fit a card.
Use 8dp rhythm, 16dp screen/surface inset, 8–12dp row spacing and 24dp
section separation; adjust for insets, landscape and larger text. Minimum
48dp interactive targets. Prefer flat, aligned rows, separators and one
primary surface per logical group. Geometry: 8dp small tags, 14–18dp controls,
24–26dp only for focal grouped surfaces. Avoid repeating the hero shape.
Keep navigation consistent, use custom Lucide-like outline glyphs plus
accessible text; labels are more important than decorative glyphs.

## Information architecture
Home: salary cycle/range, exact net spending, contextual trend, budget
pressure. Activity: amount, party, date, type; readable aligned ledger rows.
Review: unresolved first, explain why, offer explicit correction/link/dismiss,
never turn contradiction into one-tap spending. Add: progressive labels,
source fields only when available. Vehicle: distance/consumption coverage and
fuel record provenance. Settings: collapsible sections and opt-in controls,
including capture, security, ambient color, refresh, updater/changelog.
Receipt images stay encrypted and are not used as UI decoration.

## Charts and material
Show currency/unit, dates, actual values, selected point, and unknowns. Preserve
zero, actual values, refunds, sign, category labels and meaningful baselines.
Use bounded interpolation for shape, not invented points; forecasts labeled
as forecasts with range/limitations. No ornamental relationship graph until
it makes reconciliation easier.
Shared panels may use lightweight translucency only when helpful to hierarchy
and legibility. Restrict true shader work to a measured focal region.
Current hero samples the shared ambient scene, not arbitrary UI behind the
app; do not advertise app-wide backdrop refraction. Do not capture private
financial text for shader input. When unsupported, disabled, hot or conserving
power, use stable opaque surfaces. Preserve contrast (4.5:1 target for normal
text, 3:1 for large text/meaningful icons), validate on both physical phones.
