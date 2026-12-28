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
