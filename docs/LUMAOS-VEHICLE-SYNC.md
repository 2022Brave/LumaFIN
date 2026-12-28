# LumaFIN / LumaOS vehicle exchange v1
LumaFIN v0.4 supports an explicit pull from a user-selected, bonded Bluetooth Classic device.
The LumaOS exporter is a separate integration requirement; the app displays an honest connection failure
if the service is absent. No OBD polling or fake measurements occur in LumaFIN.

## Transport
- Secure RFCOMM service UUID `f6540d4e-12de-4c87-8d70-b6e33a09f741`.
- LumaOS must listen on a secure Bluetooth server socket only while the user enables sharing.
- Accept only an explicitly approved paired phone; verify the requesting device against the owner's allowlist.
- Receive exactly ASCII `LUMAFIN/1\n`. Reply with a 4-byte big-endian payload length followed by UTF-8 JSON.
- Maximum 262144 bytes and 500 trips per request. A trip ID is stable and unique per producer;
  use a UUID or installation-namespaced unique identifier. Send completed trips only.
- Payload example (illustrative, not real OBD measurements):
  ```json
  {"protocol":"lumafin.vehicle","version":1,"trips":[{"id":"example-vehicle:trip-001","startedAt":1760000000000,"endedAt":1760003600000,"distanceMetres":120000,"fuelMillilitres":8000,"label":"Example trip","source":"LumaOS"}]}
  ```
- Fuel consumed is null when not reliably measured. Distance and fuel must be measured/integrated
  over precisely the same journey. Never infer fuel used from instantaneous tank percent.
- A missing distance must prevent export until a measured distance exists. No VIN, raw location,
  route geometry, SMS, financial data or other identifiers should be transmitted.
- Imports are previewed and confirmed, deduplicated by stable trip ID, rejected on conflicting telemetry,
  and encrypted in the existing private ledger. Imported drives cannot create financial transactions.
- Cost/km uses matching user-defined ledger tags and actual settled spending, not inferred fuel prices.
- Internet transport and background continuous synchronization are future phases.

## v2: opt-in fuel snapshot + journey pull
The same secure paired RFCOMM service accepts ASCII `LUMAFIN/2\n`. The phone then
writes a 4-byte big-endian length and UTF-8 JSON (1–262144 bytes), followed by the existing
length-framed trip response. A v1 trip-only request remains supported; it never sends spending.
The v2 request is an authoritative replacement of **one explicitly chosen named trip** on
the receiving paired device, not an append operation:
```json
{"protocol":"lumafin.fuel","version":2,"trip":"Example trip","purchases":[{"id":"stable-ledger-id","timestamp":1760000000000,"currency":"INR","netMinor":50000,"purchasedMillilitres":5000}]}
```
Include at most 500 settled fuel purchases; netMinor is the original settled expense less
settled linked refunds/reimbursements, never bills or transfers. An empty list clears the previous
scope. No merchant, card/bank account, receipt, payment reference, location, SMS or other spending is exported.
The optional purchased volume is not OBD fuel use. The recipient stores the snapshot privately,
validates every record, and acknowledges using `"fuelAccepted":true,"fuelTrip":"Example trip"`
in the v1 trip response only after persisting successfully. The client treats missing/mismatched
acknowledgment as unconfirmed; retry is idempotent. Pairing and explicit confirmation are required.
