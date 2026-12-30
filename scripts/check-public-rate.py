#!/usr/bin/env python3
"""Public synthetic currency-pair smoke test. No user data, keys, or credentials."""
import datetime
import decimal
import json
import urllib.request

url = "https://api.frankfurter.dev/v2/rate/USD/INR"
with urllib.request.urlopen(url, timeout=15) as response:
    payload = json.loads(response.read(65536), parse_float=decimal.Decimal)
assert payload["base"] == "USD" and payload["quote"] == "INR"
date = datetime.date.fromisoformat(payload["date"])
rate = decimal.Decimal(str(payload["rate"]))
assert rate.is_finite() and rate > 0
assert date <= datetime.date.today()
print("Public USD/INR endpoint passed; observation date:", date.isoformat())
