# LumaFIN reconciliation design and release gates

## Definition
A purchase is an expense when a settled economic consumption event occurs. A transfer, deposit, liability settlement or wallet loading is not consumption. A payment alert, receipt and sync replay are evidence; they do not automatically represent separate purchases. Multiple accounts, balances, transaction dates, liabilities and cash flows need an eventual double-entry journal. This first checkpoint classifies events and calculates spending, not reconciled account balances or actual net cash flow. The “money movement” subtotal sums classified settled non-expense events — it is neither cash outflow nor account balance.

### Core invariant
500 INR credit card purchase and 500 INR bill payment => gross and net spending 500 INR; movement 500 INR. If the prior purchase is absent, settlement alone counts zero, with missing-history warning planned. Interest or service fee is a separate expense. Credit-card settlement never has to be matched amount-for-amount to the individual purchase.

## Behavior and test cases
| Event | Treatment now / next |
| --- | --- |
| Credit card purchase and later bill | implemented expense vs non-expense settlement; full and partial bills excluded when classified |
| Own account transfer, opposite legs | non-expense; verified same reference and type can link; account ownership verification and double-entry journal next |
| ATM withdrawal/deposit | classified movement; subsequent cash purchase expense; balances and cash reconciliation next |
| FASTag/wallet top-up vs actual toll | recharge is movement; toll is expense; reconcile opening/closing balance next |
| Merchant refund / chargeback | link verified original; subtract settled refunds from original category/trip/date, cap combined adjustments; reversal rules and dispute lifecycle next |
| Reimbursement / shared spending | explicitly linked reimbursement reduces personal share only; split-party receivables next |
| Pending / failed | excluded; strong reference can promote pending to settled; conflicting settled/failed goes to review |
| SMS + receipt / statement | verified same namespaced ID and compatible fields supply one event, with audit records; fuzzy same merchant/date/amount only suggests match |
| Repeated sync | stable evidence IDs support idempotency of reimport at ledger level; transport, replicated identifiers, tombstones, conflicts, account identity and revisions next |
| Two real purchases of same amount | separate verified IDs kept; weak matching review provides “Separate payment” |
| Duplicate reference but conflicting amounts/type/currency | review, never silently overwrite |
| EMI/loan principal | classified settlement and disbursement non-expense; fees/interest counted separately; loan and amortization schedule required before automatic EMI decomposition |
| Refundable security deposit | classified movement; later forfeiture should become expense; deposit account/release reconciliation next |
| Salary | separate confirmed income |
| Taxes / discounts / tips | one final settled total, line items not summed again; receipt item allocation next |
| Currency | no mixed-currency totals; exact minor units; FX rate and settled INR amount linkage next |
| Unknown amount/status/type | no background logging; shared text requires review; balance and available credit are not payment amount |
| Merchant aliases, split tender, partial payment | do not merge solely by amount; allocate payment legs to receipt and validate totals before chart inclusion; next |
| Hotel/fuel authorization hold | pending is excluded; capture with new ID, tip adjustment, released hold reconciliation next |
| Subscription renewal vs repeated alerts | actual separate settlements count separately; recurring due reminders not spending |
| Cashback/reward points/gift card | distinguish spendable cash, reward credits, top-ups and genuine consumption; next |
| Savings, investment purchase/redemption | transfers between asset accounts rather than consumption/income; next |
| P2P transfers | destination ownership and actual purpose must be verified; never assume every P2P transfer is an expense or own-account move |
| Bill includes principal/interest/fee | break down explicitly; unmapped components require review; next |
| Prior-month refund or prior-trip refund | net spending attributed to original purchase date/trip; separate refund-date cash flow and as-of reporting next |
| Unmatched refund before original arrives | hold in review; link when original arrives |
| Device clocks / time zones | explicit local date; store epoch; robust original timestamps, timezone and import time separate next |
| Changes/deletions/device reconnections | correction/dismissal audit and stable revision protocol next; current UI only corrects unresolved reviews, no editing settled entry |
| No merchant match / multiple equal-looking payments | don't assert duplicates without proof; human review for heuristic matches; expand matching and aliases next |

## Engineering sequence
1. Build and physically verify starter using synthetic data. Add instrumentation tests for secure persistence, share flows, process death, rotation, backups, and error recovery. Implement edit/void and append-only audit with stable event/evidence/revision IDs.
2. Add explicitly registered accounts (bank, debit, credit, cash, prepaid, loan, deposit) and double-entry atomic postings, balanced per currency and linked FX legs. Imported card bills/transfer legs must never inflate the net spending calculation; missing data should be visible, not invented.
3. Opt-in SMS capture foundation implemented in 0.1.1: exact approved senders, conservative local parsing, review-first, stable provider-row key, protected live signal and resume catch-up. Android restricted permissions remain subject to installer/device policy even for personal sideloading. Test on Galaxy and OPPO; add issuer-specific formats, robust historical coverage, explicit date extraction and optional high-confidence auto-posting after verification. Add receipt and screenshot share intake, offline OCR and image retention opt-in, multiple payment allocations, source quality scoring, canonical links and human review.
4. UI: Luma Prism-inspired Material 3 Expressive gradient surfaces, floating accessible navigation, chart drill-down, budgets, net/gross and refund date modes, cash flow, trip budgets and reports. Add adaptable portrait/tablet layouts and reduced motion.
5. LumaOS: design authenticated device pairing; encrypted application-level payloads even over Bluetooth, explicit user approval and scope (trip summaries default); durable idempotency with stable operation IDs/device IDs/revisions, conflict review, deletion tombstones, ack/retry, offline queue. Phone retains raw SMS and receipts. Test disconnect/replay/concurrent edit. Car display should use lightweight read-only summary.
6. Signed release pipeline, OTA integrity checking, regression gates, user consent and physical device tests on Galaxy S24+, OPPO Find X10, later tablets, and actual Blaupunkt integration. No signing keys in source.

## Release limitation
49 JVM tests passed against synthetic events; storage, ledger and SMS sources typechecked with Android SDK. Full Compose APK requires Android CI. UI, encrypted storage runtime, permission grant, live SMS arrival, real bank formats, receipt OCR and sync need physical verification. Review-first SMS intentionally does not auto-post spending; unsupported/ambiguous alerts are skipped or reviewed rather than guessed.

## Reference-group conflict checkpoint (after build #79)
A strong labelled UPI reference is an identity hint, not proof that all its
observations agree. Check unresolved same-reference observations together, and
all incoming observations for that reference in a batch before choosing a
winner. Missing fields cannot arbitrate contradictory card, account, merchant,
amount, currency, purpose, printed settled timestamp or settled/failed evidence.
Two unclassified outgoing observations may veto on incompatible identities but
are never classified by that veto. Quarantine the entire unresolved group;
do not auto-link, sort or create a second expense for it while a conflict
review remains. Preserve existing recorded transactions unchanged; later
legitimate evidence may be captured for review until the owner resolves the
conflict. Compatible pending-to-settled observations still reconcile normally.
A dismissed source is not reopened on replay. This gate does not reconcile
account balances or prove a refund/reversal; it protects automatic ingestion.

## Observed reporting cutoff
For reports, filter canonical transaction dates through the requested
observation day in the selected local zone before applying settled returns.
A later-dated adjustment cannot reduce recorded spending early; after its
date it reduces the original purchase's attributed spend even if the
purchase is in a historical range. The stored ledger, original evidence and
adjustment allocation constraints are untouched. Raw ledger totals remain
available for inventory/reconciliation. CSV/PDF observed exports select
cutoff and zone before the document picker, and exclude future entries.
This is a date-based view of current canonical data, not an audit-time
snapshot or a verified bank balance.

## Manual reference review workflow
Present exact UPI-reference groups; each observation remains an independent
review, never aggregated into a new financial event. Compare existing recorded
entries without adding their amounts to unresolved totals. Verify conflicts
explicitly with the original source; keep other unresolved observations
quarantined. Validate the expected review and same-reference sibling set
inside the save transaction; require current review and current recorded
target for link/dismiss actions. A stale editor must be reopened, not silently
rebased. No bulk dismiss. This preserves stable source identity and original
receipt attachments; immutable review-correction provenance beyond the existing
ledger edit history is pending a dedicated schema-compatible design.

## Portable archive integrity
Validate snapshots before export or restoration: a recorded source belongs
to one transaction, but may have a contradictory observation quarantined
in review; canonical evidence must retain its original source key. Reject
duplicate identities, invalid linked-return allocations and overflow in
currency totals. Decode portable integer amounts without JSON numeric
coercion. Preserve the archive format and installed ledger compatibility;
an inconsistent archive is rejected, not silently repaired. Restoration
still requires an empty ledger. An authenticated receipt must also match
its SHA-256 content identity before it can be reused.

## Explicit review decisions (build #83 follow-up)
Manual correction, quick category sorting, linking, separate posting and
dismissal append a review decision to the encrypted snapshot. Preserve the
previous review (including original parsed evidence, candidate IDs and reason),
submitted evidence where applicable, selected link target, explicit conflict
verification, initial resulting outcome and local decision time. A correction
that returns to review keeps its prior observation; failed/stale decisions
do not create history. History is not live evidence and is never a reference
alias, posting, budget amount, or source deduplication input. Existing archives
without history decode to an empty list; current archives retain the optional
field. This is append-only at the decision path, not a tamper-proof external
audit trail. Automated rescans and auto-linked observations are not a full
audit history; earlier overwritten observations cannot be reconstructed.
Do not downgrade to old readers that would discard the new field.

## Read-only decision history (build #84 follow-up)
Review's Decision history action displays stored explicit review decisions
in reverse append order, not device-clock order. Search original/submitted
observations and decision labels locally. Show the prior and submitted
amounts/status/source/time separately, with outcome at the decision time.
A current selected link target is explicitly not a historical target
snapshot. Return-to-review, dismissal and duplicate outcomes are never
represented as new spending. The inspector does not write to the ledger.

## Saved receipt without a strong reference (build #85 follow-up)
A settled outgoing receipt with unclassified purpose and a known merchant
can propose a recorded settled purchase, never post or auto-link based
on amount/merchant proximity. No missing references are manufactured.
Exact merchant/amount/currency, compatible payment mode/app and identity,
bounded time window, actual saved original and an unowned source are
required. Multiple candidates stay visible (more than eight requires manual
verification). User explicitly selects a candidate; the transaction is
rechecked inside the ledger operation. Attach the original unclassified
receipt as supporting evidence and retain the review decision; do not
replace canonical amount, date, category or reference. Contradictory or
unreadable OCR, unconfirmed status, stale candidates and existing strong
reference conflicts use normal review. Capture time is not payment time.

## SMS amount roles and combined alerts (build #86 follow-up)
A labelled remaining balance/credit limit can use INR before or after
the value. Exclude only incidental labelled values from payment parsing,
not a balance that is explicitly the subject of a debit/credit action.
A separately stated payment event with its own amount is not equivalent
to a repeated amount label; multiple independently stated events in one
SMS/notification are quarantined rather than collapsed by amount. No raw
message or guessed money is stored for ambiguous digests. Conflicting
explicit single-payment card identities also remain in review. Explicit
owner-facing outgoing confirmation with a merchant label may classify a
purchase; a generic recipient alone is still not purchase evidence.

## Linked category enrichment (build #89 follow-up)
After an already permitted attachment, a previously uncategorized automatic
purchase with newly identified merchant or confirmed settlement may receive
a category suggestion using its merged canonical identity. This is not a
new payment, merchant match, or authorization to bypass a conflict.
Incoming pending alerts, manual or revised records, explicit user category
choices, measured fuel receipts and existing categorized purchases do not
receive this additional automatic refinement. Attach original observations
unchanged; preserve reference and amounts. No learning from exact processor
names or normalized UPI handles/long digit sequences.

## Merchant category preference and completed-trip wire integrity
Automatic receipt hints yield to an explicit always-ask preference or
conflicting settled user purchase categories for the same merchant and currency.
Manual choices and measured fuel receipts remain untouched.
Completed-trip JSON uses integer SI values, exact text identities and a
Boolean acknowledgement scoped to the requested fuel trip. A malformed
batch or conflicting telemetry ID fails before import preview. Repeated
matching telemetry preserves local labels; stored duplicate IDs fail rather
than silently discarding records. No new spending or protocol identity change.

## Live CarLink fuel snapshot and category pacing
Only current settled INR fuel purchases and current linked settled adjustments
enter the binary fuel export. Invalid eligible identity, amount, duplicate ID,
or over-refund rejects the whole export rather than silently losing records.
A read/validation failure sends no replacement, unlike a valid empty snapshot.
A positive full-snapshot reply confirms persistence for that authenticated
peer; rejection retries after a bounded delay, reconnect rechecks and resends
the authoritative snapshot. LumaOS is responsible for per-peer Keystore
encryption and explicit legacy assignment; pairing does not prove scanner
coverage or successful physical persistence. Category pacing is a straight-line
allocation of the configured limit over inclusive elapsed cycle days, computed
with integer arithmetic and the same net-spending scope as category budgets.
No additional transaction, forecast or cash balance is inferred.
