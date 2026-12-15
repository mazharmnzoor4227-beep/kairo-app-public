#!/bin/bash
# Compiles the REAL ToolFix29.kt from the app source with the fixture harness and
# runs it on the JVM. No APK build. Needs kotlinc + a JDK + lib/json.jar (org.json).
set -e
cd "$(dirname "$0")"
KOTLINC="${KOTLINC:-$HOME/kotlinc/bin/kotlinc}"
JAVA="${JAVA:-$HOME/jdk17/bin/java}"
SRC="../../app/src/main/java/com/mazharansari/lumi/ToolFix29.kt"
"$KOTLINC" "$SRC" Harness.kt -cp lib/json.jar -include-runtime -d /tmp/toolfix-harness.jar
"$JAVA" -cp /tmp/toolfix-harness.jar:lib/json.jar com.mazharansari.lumi.HarnessKt notion-fixture.json
