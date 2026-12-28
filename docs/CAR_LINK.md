# LumaOS ↔ LumaFIN Car Link v1

This is a separate, opt-in, local Bluetooth Classic (secure RFCOMM) connection, independent of Android Auto, phone navigation/media relay and the scanner connection.

1. Park, pair the phone and head unit in Android Bluetooth settings, connect the OBD scanner from LumaOS.
2. In LumaOS **Vehicle → Vehicle hub → LumaFIN**, grant Nearby devices permission, select the paired phone, then Start LumaFIN sync.
3. In LumaFIN **Vehicle → Live car link**, grant Nearby devices permission, select the head unit, enter the displayed six-digit code and Connect. The listener expires after two minutes. A foreground service keeps the explicitly started session active. Disconnect on either device to stop. This live link is separate from the completed journey importer; do not import the same journey twice.
4. In LumaFIN, start a trip, optionally assign the same tag as your ledger expenses and enter the actual fuel price per litre, finish and save. Disconnect also saves usable partial readings. Distance is integrated from measured speed; fuel volume from measured ECU fuel rate (PID 5E). Missing/old readings and gaps are not extrapolated. The shown coverage indicates how much of the trip was actually measured; not all cars support fuel rate. No estimated trip cost becomes a ledger expense.
5. LumaOS stores the latest 200 confirmed INR fuel purchases, with linked confirmed refunds deducted; the stable ID prevents repeated imports. Only dates, stable IDs, gross and net amounts are transmitted. Manual refuel history stays separate; select **Use for refuel** and enter actual litres/odometer to link a payment. A later refund does not silently change a user-saved refuel record.

Both apps use identical bounded version-1 frames and a dedicated UUID. Only the explicitly selected bonded peer and matching code are accepted. The exchange cannot send ECU commands. No bank/SMS text, credentials, merchant/account identifiers or location history are transmitted. The head unit encrypts its fuel snapshot with Android Keystore, and trip summaries use LumaFIN's existing encrypted ledger. The sync is manual-start, not an automatic background reconnection or a cloud backup; actual hardware compatibility (including the head unit's RFCOMM and simultaneous audio/scanner support) requires testing.

## Validation
Unit tests cover framing, invalid frames, fuel eligibility/refunds, and trip integration with missing readings or gaps. On real devices verify pairing, wrong code, disconnect, repeated sync, empty snapshot, stale readings, Bluetooth media in parallel, scanner direct/relay, and no external-screen takeover. Confirm actual scanner PIDs with the vehicle; do not infer unsupported values.

## Reconciled v0.5.1
The live PIN-authenticated connection is the selected two-way protocol shared with LumaOS PR #81.
Fuel transmission is **off by default**. Enabling it and confirming explicitly authorizes the latest
200 confirmed INR fuel purchases for the active session; read-only OBD works without sharing any
spending. The separate completed-journey importer uses the earlier v1 pull, and the app checks
overlap against locally recorded live trips before saving. The named-trip v2 fuel snapshot prototype
in v0.5.0 is not the current live protocol and is not exposed in this reconciled UI.
