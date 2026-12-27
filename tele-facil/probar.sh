#!/bin/zsh
# Pruebas en el ordenador con una tele simulada. "./probar.sh ver" abre el panel en el puerto 8799.
cd "$(dirname "$0")"; D=$(mktemp -d); export PATH=/opt/homebrew/opt/openjdk@17/bin:$PATH
javac -d $D $(ls app/src/main/java/com/hogar/telefacil/*.java | grep -vE 'MainActivity|AndroidPlatform|KeepAlive') prueba/*.java || exit 1
[ "${1:-}" = ver ] && exec java -cp $D com.hogar.telefacil.Panel ver
java -cp $D com.hogar.telefacil.Prueba $D/k.pem && java -cp $D com.hogar.telefacil.Panel
