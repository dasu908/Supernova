#!/bin/bash
set -euo pipefail

cd "$(dirname "$0")"

# Finder does not load the shell's Java or Android environment.
if [[ -d /opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home ]]; then
    export JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home
elif [[ -d /usr/local/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home ]]; then
    export JAVA_HOME=/usr/local/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home
else
    export JAVA_HOME="$(/usr/libexec/java_home -v 17)"
fi
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$PATH"

avd=Supernova_API_36
adb="$ANDROID_HOME/platform-tools/adb"
emulator="$ANDROID_HOME/emulator/emulator"
if [[ ! -x "$adb" || ! -x "$emulator" ]]; then
    echo "Android tools are missing. See the Development section in README.md."
    exit 1
fi
if ! "$emulator" -list-avds | /usr/bin/grep -Fxq "$avd"; then
    echo "The $avd virtual device is missing. See README.md to create it."
    exit 1
fi

echo "Building Supernova (the first build downloads dependencies)…"
./gradlew :app:assembleDebug

# Reuse this project's emulator if it is already running. Target it by
# serial so installing never selects a connected phone by accident.
"$adb" start-server
serial=""
while read -r candidate state rest; do
    if [[ "$candidate" == emulator-* && "$state" == device ]]; then
        name="$("$adb" -s "$candidate" emu avd name 2>/dev/null | tr -d '\r' | head -n 1)"
        if [[ "$name" == "$avd" ]]; then
            serial="$candidate"
            break
        fi
    fi
done < <("$adb" devices)

if [[ -z "$serial" ]]; then
    port=5554
    devices="$("$adb" devices)"
    while [[ "$devices" == *"emulator-$port"* ]]; do
        port=$((port + 2))
    done
    serial="emulator-$port"
    mkdir -p local
    echo "Starting the Android emulator…"
    nohup "$emulator" -avd "$avd" -port "$port" > local/emulator.log 2>&1 < /dev/null &
fi

echo "Waiting for Android to finish starting…"
booted=false
for ((attempt=0; attempt<120; attempt++)); do
    if [[ "$("$adb" -s "$serial" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" == 1 ]]; then
        booted=true
        break
    fi
    sleep 2
done
if [[ "$booted" != true ]]; then
    echo "The emulator did not finish starting. Check local/emulator.log."
    exit 1
fi

"$adb" -s "$serial" install -r app/build/outputs/apk/debug/app-debug.apk
"$adb" -s "$serial" shell am start -n com.supernova.launcher.debug/com.supernova.launcher.LauncherActivity
echo "Supernova is running. Complete its welcome screens on the first launch."
