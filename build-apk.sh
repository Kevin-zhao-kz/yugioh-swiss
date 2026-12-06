#!/bin/sh
# Manual APK build (no Gradle daemon): kotlinc + aapt2 + d8 + zipalign + apksigner.
# Gradle's daemon cannot run in this sandbox because Java TCP loopback is
# intercepted (other_tcp is Deny); all steps below run in-process / native.
# Usage: ./build-apk.sh   -> produces app-debug.apk in this directory.
set -e
ROOT="$(cd "$(dirname "$0")" && pwd)"
export JAVA_HOME="$ROOT/tools/jdk17"
export ANDROID_HOME="$ROOT/tools/android-sdk"
export PATH="$JAVA_HOME/bin:$PATH"
BT="$ANDROID_HOME/build-tools/34.0.0"
SDK_JAR="$ANDROID_HOME/platforms/android-34/android.jar"
KOTLIN_CP="$ROOT/tools/kotlinc/lib/kotlin-compiler.jar:$ROOT/tools/kotlinc/lib/kotlin-stdlib.jar:$ROOT/tools/kotlinc/lib/kotlin-script-runtime.jar"
BUILD="$ROOT/.apkbuild"
rm -rf "$BUILD"; mkdir -p "$BUILD/classes" "$BUILD/dex"

# 1. Link resources + manifest first: aapt2 --java generates R.java, which the
# Kotlin code references (R.drawable.bg_yugi), so it must exist before kotlinc.
"$BT/aapt2" compile --dir "$ROOT/app/src/main/res" -o "$BUILD/res.zip"
"$BT/aapt2" link --java "$BUILD/gen" -o "$BUILD/base.apk" -I "$SDK_JAR" \
  --manifest "$ROOT/app/src/main/AndroidManifest.xml" "$BUILD/res.zip" --auto-add-overlay
javac -encoding UTF-8 -cp "$SDK_JAR" -d "$BUILD/classes" \
  "$BUILD/gen/com/yugioh/swiss/R.java"

# 2. Compile Kotlin (R.class is on the classpath)
java -Xmx1024m -cp "$KOTLIN_CP" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler \
  -cp "$ROOT/tools/kotlinc/lib/kotlin-stdlib.jar:$SDK_JAR:$BUILD/classes" \
  -d "$BUILD/classes" "$ROOT/app/src/main/java/com/yugioh/swiss/"*.kt

# 3. Dex (app classes + kotlin stdlib)
(cd "$BUILD/classes" && jar --create --file "$BUILD/app-classes.jar" -C "$BUILD/classes" .)
"$BT/d8" --lib "$SDK_JAR" --min-api 26 --output "$BUILD/dex" \
  "$BUILD/app-classes.jar" "$ROOT/tools/kotlinc/lib/kotlin-stdlib.jar"

# 4. Assemble, align, sign (debug keystore, created on first run)
python3 - "$BUILD/base.apk" "$BUILD/dex/classes.dex" << 'PY'
import sys, zipfile
apk, dex = sys.argv[1], sys.argv[2]
with zipfile.ZipFile(apk, 'a', zipfile.ZIP_DEFLATED) as z:
    z.write(dex, 'classes.dex')
PY
"$BT/zipalign" -f 4 "$BUILD/base.apk" "$BUILD/aligned.apk"
if [ ! -f "$ROOT/debug.keystore" ]; then
  keytool -genkeypair -keystore "$ROOT/debug.keystore" -alias debug \
    -storepass android -keypass android \
    -dname "CN=YuGiOh Swiss Debug, O=Debug" -validity 10000 -keyalg RSA -keysize 2048
fi
"$BT/apksigner" sign --ks "$ROOT/debug.keystore" --ks-pass pass:android \
  --key-pass pass:android --out "$ROOT/app-debug.apk" "$BUILD/aligned.apk"
"$BT/apksigner" verify "$ROOT/app-debug.apk"
ls -lh "$ROOT/app-debug.apk"
