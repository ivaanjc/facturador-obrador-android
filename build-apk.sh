#!/usr/bin/env bash
set -euo pipefail

# Compilación manual sin Gradle. Requiere JDK 17 y Android SDK con:
#   platforms;android-35  y  build-tools;35.0.0
ROOT="$(cd "$(dirname "$0")" && pwd)"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}"
BUILD_TOOLS="$SDK/build-tools/35.0.0"
ANDROID_JAR="$SDK/platforms/android-35/android.jar"
OUT="$ROOT/build"
VERSION_CODE="${VERSION_CODE:-110}"
VERSION_NAME="${VERSION_NAME:-1.0.6}"
GEN="$OUT/generated"
CLASSES="$OUT/classes"
DEX="$OUT/dex"

for required in "$BUILD_TOOLS/aapt2" "$BUILD_TOOLS/d8" "$BUILD_TOOLS/zipalign" "$BUILD_TOOLS/apksigner" "$ANDROID_JAR"; do
    if [[ ! -e "$required" ]]; then
        echo "Falta: $required" >&2
        echo "Define ANDROID_HOME o instala platform 35 y build-tools 35.0.0." >&2
        exit 1
    fi
done

# El logo y el icono se guardan en base64 (texto) y se decodifican al compilar.
mkdir -p "$ROOT/app/src/main/res/drawable-nodpi"
base64 --decode "$ROOT/app/logo.jpg.b64" > "$ROOT/app/src/main/res/drawable-nodpi/logo.jpg"
base64 --decode "$ROOT/app/logo_icon.png.b64" > "$ROOT/app/src/main/res/drawable-nodpi/logo_icon.png"

rm -rf "$OUT"
mkdir -p "$GEN" "$CLASSES" "$DEX"

"$BUILD_TOOLS/aapt2" compile --dir "$ROOT/app/src/main/res" -o "$OUT/resources.zip"
# Gradle inyecta el paquete desde namespace; aapt2 manual necesita el atributo.
sed 's/<manifest /<manifest package="com.ivaanjc.facturadorobrador" /' \
    "$ROOT/app/src/main/AndroidManifest.xml" > "$OUT/AndroidManifest.xml"
"$BUILD_TOOLS/aapt2" link \
    -o "$OUT/app-unsigned.apk" \
    -I "$ANDROID_JAR" \
    --manifest "$OUT/AndroidManifest.xml" \
    --java "$GEN" \
    --min-sdk-version 26 \
    --target-sdk-version 35 \
    --version-code "$VERSION_CODE" \
    --version-name "$VERSION_NAME" \
    "$OUT/resources.zip"

find "$ROOT/app/src/main/java" "$GEN" -name '*.java' > "$OUT/sources.txt"
javac -encoding UTF-8 -source 17 -target 17 -classpath "$ANDROID_JAR" -d "$CLASSES" @"$OUT/sources.txt"
"$BUILD_TOOLS/d8" --lib "$ANDROID_JAR" --min-api 26 --output "$DEX" $(find "$CLASSES" -name '*.class')

cp "$OUT/app-unsigned.apk" "$OUT/app-with-dex.apk"
(cd "$DEX" && zip -q "$OUT/app-with-dex.apk" classes.dex)
"$BUILD_TOOLS/zipalign" -f 4 "$OUT/app-with-dex.apk" "$OUT/app-aligned.apk"

if [[ -n "${RELEASE_KEYSTORE:-}" ]]; then
    : "${RELEASE_KEYSTORE_PASSWORD:?Define RELEASE_KEYSTORE_PASSWORD}"
    : "${RELEASE_KEY_ALIAS:?Define RELEASE_KEY_ALIAS}"
    : "${RELEASE_KEY_PASSWORD:?Define RELEASE_KEY_PASSWORD}"
    "$BUILD_TOOLS/apksigner" sign \
        --ks "$RELEASE_KEYSTORE" \
        --ks-pass "pass:$RELEASE_KEYSTORE_PASSWORD" \
        --ks-key-alias "$RELEASE_KEY_ALIAS" \
        --key-pass "pass:$RELEASE_KEY_PASSWORD" \
        --out "$ROOT/Facturador-Obrador-Android.apk" "$OUT/app-aligned.apk"
else
    KEYSTORE="$ROOT/debug.keystore"
    if [[ ! -f "$KEYSTORE" ]]; then
        keytool -genkeypair -keystore "$KEYSTORE" -storepass android -keypass android \
            -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 \
            -dname "CN=Android Debug,O=Facturador Obrador,C=ES" >/dev/null
    fi
    "$BUILD_TOOLS/apksigner" sign \
        --ks "$KEYSTORE" --ks-pass pass:android --key-pass pass:android \
        --out "$ROOT/Facturador-Obrador-Android.apk" "$OUT/app-aligned.apk"
fi
"$BUILD_TOOLS/apksigner" verify --verbose "$ROOT/Facturador-Obrador-Android.apk"
echo "APK creado: $ROOT/Facturador-Obrador-Android.apk"
