set -euo pipefail
: "${ANDROID_HOME:?Indica el SDK}"
: "${LAB_KEY:?Indica una clave temporal}"
: "${LAB_PASS:?Indica el archivo temporal de acceso}"
out=$(mktemp -d)
echo "$out"
cd "$(dirname "$0")"
export PATH="$ANDROID_HOME/build-tools/36.0.0:$PATH"
sdk="$ANDROID_HOME/platforms/android-36/android.jar"
for name in testigo control receptor; do
  dir="$out/$name"
  mkdir -p "$dir/classes" "$dir/dex"
  javac --release 11 -classpath "$sdk" -d "$dir/classes" "$name/Inicio.java"
  d8 --min-api 26 --lib "$sdk" --output "$dir/dex" "$dir/classes/lab/$name/"*.class
  aapt2 link -o "$dir/raw.apk" --manifest "$name/AndroidManifest.xml" -I "$sdk" --min-sdk-version 26 --target-sdk-version 36
  (cd "$dir/dex"; zip -q ../raw.apk classes.dex)
  zipalign -f -p 4 "$dir/raw.apk" "$dir/aligned.apk"
  apksigner sign --ks "$LAB_KEY" --ks-pass "file:$LAB_PASS" --v4-signing-enabled false --out "$out/$name.apk" "$dir/aligned.apk"
done
