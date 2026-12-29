#!/bin/bash
# Ubuntu: apt install aapt apksigner zipalign dalvik-exchange libandroid-23-java openjdk-21-jdk
set -e; cd "$(dirname "$0")"; J=/usr/lib/android-sdk/platforms/android-23/android.jar
rm -rf build; mkdir -p build/c
javac -nowarn -source 8 -target 8 -bootclasspath $J -d build/c src/com/parihar/printport/*.java
dalvik-exchange --dex --min-sdk-version=24 --output=build/classes.dex build/c
aapt package -f -M AndroidManifest.xml -S res -A assets -I $J -0 arsc -F build/u.apk
(cd build && aapt add u.apk classes.dex >/dev/null)
zipalign -f 4 build/u.apk build/a.apk
[ -f key.jks ] || keytool -genkeypair -keystore key.jks -storepass "$KEYPASS" -keypass "$KEYPASS" -alias k -keyalg RSA -keysize 3072 -validity 12000 -dname "CN=PrintPort" 
apksigner sign --ks key.jks --ks-pass "pass:$KEYPASS" --min-sdk-version 24 --out build/PrintPort.apk build/a.apk
