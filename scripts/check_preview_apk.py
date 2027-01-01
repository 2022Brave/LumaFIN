"""Verify the actual compiled APK, not just the source manifest."""
import re
import subprocess
import sys


def dump(aapt, apk, command, *args):
    return subprocess.check_output([aapt, "dump", command, *args, apk], text=True)


def package(badging):
    match = re.search(r"^package: name='([^']+)'", badging, re.MULTILINE)
    if not match:
        raise SystemExit("Could not identify APK package")
    return match.group(1)


def require(condition, message):
    if not condition:
        raise SystemExit(message)


def main():
    aapt, preview, release = sys.argv[1:]
    candidate = dump(aapt, preview, "badging")
    production = dump(aapt, release, "badging")
    require(package(candidate) == "com.lumastats.app.preview", "Preview package is not isolated")
    require(package(production) == "com.lumastats.app", "Production package identity changed")
    require("application-label:'LumaFIN Preview'" in candidate, "Preview label missing")
    require("application-debuggable" not in candidate, "Preview must use release-style non-debuggable rendering")
    blocked = {
        "READ_SMS", "RECEIVE_SMS", "INTERNET", "ACCESS_NETWORK_STATE",
        "ACCESS_COARSE_LOCATION", "ACCESS_FINE_LOCATION", "REQUEST_INSTALL_PACKAGES",
        "BLUETOOTH", "BLUETOOTH_ADMIN", "BLUETOOTH_CONNECT", "BLUETOOTH_SCAN",
        "FOREGROUND_SERVICE", "FOREGROUND_SERVICE_CONNECTED_DEVICE",
        "POST_NOTIFICATIONS", "RECEIVE_BOOT_COMPLETED", "READ_EXTERNAL_STORAGE",
        "READ_MEDIA_IMAGES", "MANAGE_EXTERNAL_STORAGE",
    }
    permissions = set(re.findall(r"uses-permission(?:-sdk-23)?: name='([^']+)'", candidate))
    forbidden = sorted(permissions & {"android.permission." + name for name in blocked})
    require(not forbidden, "Sensitive permissions remain in preview: " + ", ".join(forbidden))
    manifest = dump(aapt, preview, "xmltree", "--file", "AndroidManifest.xml")
    for component in ("com.lumafin.app.car.CarSyncService",
                      "com.lumafin.app.notifications.PaymentNotificationService",
                      "com.lumafin.app.notifications.SortReminderReceiver",
                      "com.lumafin.app.sms.SmsSignalReceiver",
                      "android.intent.action.SEND"):
        require(component not in manifest, "Unexpected preview manifest entry: " + component)
    print("Preview sandbox, label, permissions, components and production package verified.")


if __name__ == "__main__":
    main()
