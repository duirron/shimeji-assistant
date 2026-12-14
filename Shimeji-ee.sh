#!/bin/sh
# Requires Java 21 or newer on the PATH (or set JAVA_HOME).
cd "$(dirname "$0")" || exit 1
JAVA="${JAVA_HOME:+$JAVA_HOME/bin/}java"
exec "$JAVA" -Xmx1000m -jar Shimeji-ee.jar "$@"
