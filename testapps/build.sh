#!/usr/bin/env bash
# Build the tiny test-shell APKs used to verify normal / downgrade / cross-signature installs.
# Usage (Git Bash): bash testapps/build.sh
# Outputs: dist/testapps/*.apk, dist/testapps/keys/*.jks, dist/testapps/SHA256SUMS.txt
# Test-only keys (password: test123456, alias testa / testb). NEVER use these keys for real apps.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
PROJ="$(cd "$ROOT/.." && pwd)"
export JAVA_HOME=/d/environment/jdk21/jdk-21.0.13+9
JAVA="$JAVA_HOME/bin/java"
BT=/d/environment/sdk/build-tools/36.0.0
AJ=/d/environment/sdk/platforms/android-37.0/android.jar
AJ_W="D:\\environment\\sdk\\platforms\\android-37.0\\android.jar"
BT_W="D:\\environment\\sdk\\build-tools\\36.0.0"
KEYS="$ROOT/keys"
OUT="$ROOT/build"
DIST="$PROJ/dist/testapps"
KEYPASS=test123456

mkdir -p "$KEYS" "$DIST/keys"
rm -rf "$OUT"
mkdir -p "$OUT/classes" "$OUT/dex" "$OUT/apk"

# --- test keys (key A = initial/normal key, key B = different-signature key) ---
make_key() {
  local ks="$1" alias="$2" cn="$3"
  if [ ! -f "$ks" ]; then
    "$JAVA_HOME/bin/keytool" -genkeypair -keystore "$(cygpath -w "$ks")" \
      -storepass "$KEYPASS" -keypass "$KEYPASS" -alias "$alias" \
      -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=$cn, O=OhMy Test Only, C=CN"
  fi
}
make_key "$KEYS/testkey-a.jks" testa "OhMy Installer Test Key A"
make_key "$KEYS/testkey-b.jks" testb "OhMy Installer Test Key B"
cp -f "$KEYS/testkey-a.jks" "$KEYS/testkey-b.jks" "$DIST/keys/"

echo "[1/4] javac"
"$JAVA_HOME/bin/javac" --release 8 -encoding UTF-8 \
  -cp "$AJ_W" -d "$OUT/classes" \
  "$ROOT/src/com/ohmy/installertest/MainActivity.java"

echo "[2/4] d8"
"$JAVA_HOME/bin/jar" cf "$OUT/classes.jar" -C "$OUT/classes" .
"$JAVA" -cp "$BT_W\\lib\\d8.jar" com.android.tools.r8.D8 \
  --release --min-api 28 --classpath "$AJ_W" --lib "$AJ_W" \
  --output "$(cygpath -w "$OUT/dex")" "$(cygpath -w "$OUT/classes.jar")"

echo "[3/4] per-variant aapt2 link + add dex + align + sign"
# fields: out-name | package | versionName | versionCode | key(a|b) | label
VARIANTS=(
  "OhMyTest-A-1.0.0-vc1.apk|com.ohmy.installertest|1.0.0|1|a|OhMyTest A 1.0"
  "OhMyTest-A-2.0.0-vc2.apk|com.ohmy.installertest|2.0.0|2|a|OhMyTest A 2.0"
  "OhMyTest-B-3.0.0-vc3.apk|com.ohmy.installertest|3.0.0|3|b|OhMyTest B 3.0"
  "OhMyTest-B-0.9.0-vc1.apk|com.ohmy.installertest|0.9.0|1|b|OhMyTest B 0.9"
  "OhMyTest-Protected-A-1.0.0-vc1.apk|com.android.ohmyinstallertest|1.0.0|1|a|OhMyTest Protected A 1.0"
  "OhMyTest-Protected-A-2.0.0-vc2.apk|com.android.ohmyinstallertest|2.0.0|2|a|OhMyTest Protected A 2.0"
  "OhMyTest-Protected-B-3.0.0-vc3.apk|com.android.ohmyinstallertest|3.0.0|3|b|OhMyTest Protected B 3.0"
)

for spec in "${VARIANTS[@]}"; do
  IFS='|' read -r name pkg vname vcode key label <<< "$spec"
  work="$OUT/apk/$name"
  mkdir -p "$work"
  sed -e "s/__PACKAGE__/$pkg/g" -e "s/__VERSION_CODE__/$vcode/g" \
      -e "s/__VERSION_NAME__/$vname/g" -e "s/__LABEL__/$label/g" \
      "$ROOT/manifest-template.xml" > "$work/AndroidManifest.xml"
  "$BT/aapt2.exe" link -I "$AJ_W" --manifest "$(cygpath -w "$work/AndroidManifest.xml")" \
      -o "$work/base.apk"
  cp "$OUT/dex/classes.dex" "$work/classes.dex"
  (cd "$work" && "$JAVA_HOME/bin/jar" uf base.apk classes.dex >/dev/null)
  "$BT/zipalign.exe" -f -p 4 "$work/base.apk" "$work/aligned.apk"
  if [ "$key" = "a" ]; then ks="$KEYS/testkey-a.jks"; ka=testa; else ks="$KEYS/testkey-b.jks"; ka=testb; fi
  "$JAVA" -jar "$BT_W\\lib\\apksigner.jar" sign --ks "$(cygpath -w "$ks")" \
      --ks-key-alias "$ka" --ks-pass "pass:$KEYPASS" --key-pass "pass:$KEYPASS" \
      --out "$(cygpath -w "$DIST/$name")" "$(cygpath -w "$work/aligned.apk")"
  echo "built: $name"
done

echo "[4/4] verify + record sha256 / cert fingerprints"
: > "$DIST/SHA256SUMS.txt"
for f in "$DIST"/*.apk; do
  (cd "$DIST" && sha256sum "$(basename "$f")") >> "$DIST/SHA256SUMS.txt"
done
cat "$DIST/SHA256SUMS.txt"
echo "--- certs ---"
"$JAVA" -jar "$BT_W\\lib\\apksigner.jar" verify --print-certs "$(cygpath -w "$DIST/OhMyTest-A-1.0.0-vc1.apk")" | grep -E "certificate SHA-256|Signer #1"
"$JAVA" -jar "$BT_W\\lib\\apksigner.jar" verify --print-certs "$(cygpath -w "$DIST/OhMyTest-B-3.0.0-vc3.apk")" | grep -E "certificate SHA-256|Signer #1"
echo "Built into: $DIST"
ls -l "$DIST"
