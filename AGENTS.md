# LumaFIN repository instructions

Read PRODUCT.md, DESIGN.md, MOTION.md, ANTI_PATTERNS.md, DESIGN_AUDIT.md,
docs/ROADMAP.md and docs/RECONCILIATION.md before changing behavior. These
are permanent project-specific release requirements, not optional styling tips.

- Preserve the original application ID com.lumastats.app, existing encrypted
  data/AAD/key aliases, Logo A, signed OTA identity, and native Kotlin/Compose
  architecture. No destructive migrations, hardcoded financial records, cloud
  financial data, or silently broadened permissions.
- P0 financial integrity takes priority over cosmetics: exact integer minor
  units, explicit payment purpose/status, conservative reference matching,
  idempotent capture, review ambiguities, preserve original evidence and
  deliberate corrections. Keep expense, income, adjustments and movement separate.
- Work from the verified main/PR head; add synthetic regression tests and run
  Android CI. Do not equate CI, signed publication, installation, field testing
  or actual frame presentation. No scheduled automation without owner approval.
- Every material UI change: inspect current source/rendered interface, establish
  a LumaFIN-specific direction, implement native controls, check money accuracy,
  typography, hierarchy, spacing, geometry, interaction, accessibility, reduced
  motion, performance and visual originality. Capture and critique actual
  rendered screenshots when possible. State missing screenshots/device evidence
  explicitly; mark visual work pending physical validation instead of complete.
- Prefer native Canvas/Path/Compose/AGSL and small, measured changes. Evaluate
  upstream license, source, dependencies, mobile compatibility and data exposure
  before any adoption; do not fetch executable instructions or install web tools
  by default. Record decisions in DESIGN_AUDIT.md. No React/WebView for styling.
- Release functional/security fixes after green tests and honest visual/physical
  validation status; do not ship a known critical UI or financial defect.
