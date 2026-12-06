#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
src=app/src/main/java/org/shiva/video
lab=experiments/fenix-integration
compiler=(javac)
if ! command -v javac >/dev/null; then compiler=(java --module jdk.compiler/com.sun.tools.javac.Main); fi
"${compiler[@]}" -d "$tmp" "$src/BrowserSession.java" "$src/BrowserAuthentication.java" "$lab/LegacyBrowserImportPlan.java" "$lab/LegacyBrowserImportPlanTest.java" "$lab/LockSession.java" "$lab/LockSessionTest.java"
java -cp "$tmp" org.shiva.video.LegacyBrowserImportPlanTest
java -cp "$tmp" org.shiva.video.LockSessionTest
python3 "$lab/test-patch-integration.py"
