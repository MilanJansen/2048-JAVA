#!/usr/bin/env sh
set -eu
cd "$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
if [ -n "${JAVA_HOME:-}" ]; then
  JAVAC="$JAVA_HOME/bin/javac"
  JAVA="$JAVA_HOME/bin/java"
  JAR="$JAVA_HOME/bin/jar"
else
  JAVAC=javac; JAVA=java; JAR=jar
fi
mkdir -p target/classes
find src/main/java -name '*.java' > target/sources.txt
"$JAVAC" --release 17 -encoding UTF-8 -d target/classes @target/sources.txt
if command -v "$JAR" >/dev/null 2>&1; then
  "$JAR" --create --file target/2048-lab.jar --main-class game.Main -C target/classes .
else
  "$JAVA" --source 17 tools/PackageJar.java target/classes target/2048-lab.jar
fi
if [ "${1:-}" = test ]; then
  mkdir -p target/test-classes
  find src/test/java -name '*.java' > target/test-sources.txt
  "$JAVAC" --release 17 -encoding UTF-8 -cp target/classes -d target/test-classes @target/test-sources.txt
  shift
  "$JAVA" -Djava.awt.headless=true -cp target/classes:target/test-classes checks.RegressionSuite "$@"
else
  "$JAVA" -jar target/2048-lab.jar "$@"
fi
