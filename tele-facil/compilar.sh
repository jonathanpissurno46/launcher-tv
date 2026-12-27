#!/bin/zsh
# Compila el launcher, lo mete dentro de Launcher TV y compila Launcher TV.
set -e; cd "$(dirname "$0")"
export JAVA_HOME=${JAVA_HOME:-/opt/homebrew/opt/openjdk@17} ANDROID_HOME=${ANDROID_HOME:-/opt/homebrew/share/android-commandlinetools}
(cd ../launcher-tv && gradle -q "$@" assembleRelease)
cp ../launcher-tv/app/build/outputs/apk/release/app-release.apk app/src/main/assets/inicio.apk
gradle -q "$@" assembleRelease
