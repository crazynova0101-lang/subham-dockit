#!/usr/bin/env bash
# Re-sign a DocKit .aab with your private Play upload key (only the JDK is needed).
# Usage: tools/sign-aab.sh <input.aab> <output.aab> <keystore.jks> <password> [alias=upload]
set -euo pipefail
in=$1; out=$2; ks=$3; pw=$4; alias=${5:-upload}
cp "$in" "$out"
# Drop the existing (debug) signature, if any.
zip -q -d "$out" 'META-INF/*.SF' 'META-INF/*.RSA' 'META-INF/*.EC' 'META-INF/MANIFEST.MF' >/dev/null 2>&1 || true
jarsigner -sigalg SHA256withRSA -digestalg SHA-256 -keystore "$ks" -storepass "$pw" -keypass "$pw" "$out" "$alias" >/dev/null
jarsigner -verify "$out" | tail -1
keytool -printcert -jarfile "$out" | grep -E 'Owner|SHA256:'
