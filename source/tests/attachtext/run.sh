#!/bin/bash
set -e
cd "$(dirname "$0")"
KOTLINC="${KOTLINC:-$HOME/kotlinc/bin/kotlinc}"
JAVA="${JAVA:-$HOME/jdk17/bin/java}"
SRC="../../app/src/main/java/com/mazharansari/lumi/AttachText.kt"
"$KOTLINC" "$SRC" Harness.kt -include-runtime -d /tmp/attachtext-harness.jar
"$JAVA" -jar /tmp/attachtext-harness.jar
