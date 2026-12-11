#!/bin/sh
# Run the JVM unit tests without Gradle (the daemon cannot run in this VM):
# kotlinc + JUnitCore. Only the pure-logic sources are compiled (Model,
# Swiss, Strings, Backup) — MainActivity/Store need the Android runtime and are
# covered by the APK build instead. Usage: ./run-tests.sh
set -e
ROOT="$(cd "$(dirname "$0")" && pwd)"
export JAVA_HOME="$ROOT/tools/jdk17"
export PATH="$JAVA_HOME/bin:$PATH"
KOTLIN_CP="$ROOT/tools/kotlinc/lib/kotlin-compiler.jar:$ROOT/tools/kotlinc/lib/kotlin-stdlib.jar:$ROOT/tools/kotlinc/lib/kotlin-script-runtime.jar"
JUNIT="$ROOT/tools/gradle-8.5/lib/junit-4.13.2.jar"
HAMCREST="$ROOT/tools/gradle-8.5/lib/hamcrest-core-1.3.jar"
JSON="$ROOT/tools/json-20240303.jar"
BUILD="$ROOT/.testbuild"
rm -rf "$BUILD"; mkdir -p "$BUILD/classes"
java -Xmx1024m -cp "$KOTLIN_CP" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler \
  -cp "$ROOT/tools/kotlinc/lib/kotlin-stdlib.jar:$JUNIT:$HAMCREST:$JSON" \
  -d "$BUILD/classes" \
  "$ROOT/app/src/main/java/com/yugioh/swiss/Model.kt" \
  "$ROOT/app/src/main/java/com/yugioh/swiss/Swiss.kt" \
  "$ROOT/app/src/main/java/com/yugioh/swiss/Strings.kt" \
  "$ROOT/app/src/main/java/com/yugioh/swiss/Backup.kt" \
  "$ROOT/app/src/test/java/com/yugioh/swiss/"*.kt
java -cp "$BUILD/classes:$ROOT/tools/kotlinc/lib/kotlin-stdlib.jar:$JUNIT:$HAMCREST:$JSON" \
  org.junit.runner.JUnitCore \
  com.yugioh.swiss.SwissTest com.yugioh.swiss.KnockoutTest com.yugioh.swiss.StringsTest \
  com.yugioh.swiss.KnockoutCutTest com.yugioh.swiss.BracketTest com.yugioh.swiss.KnockoutOnlyTest \
  com.yugioh.swiss.QuickScoreTest com.yugioh.swiss.V21Test com.yugioh.swiss.V22Test \
 
