#!/bin/sh
# Recompila assets/apps.jar. Necesita JDK 17+ y ANDROID_HOME con platforms/android-36 y build-tools/36.0.0.
set -e
cd "$(dirname "$0")"; rm -rf out; mkdir out
javac --release 8 -cp "$ANDROID_HOME/platforms/android-36/android.jar" -d out src/Apps.java
"$ANDROID_HOME/build-tools/36.0.0/d8" --release --min-api 21 --lib "$ANDROID_HOME/platforms/android-36/android.jar" --output ../app/src/main/assets/apps.jar out/*.class
rm -rf out
