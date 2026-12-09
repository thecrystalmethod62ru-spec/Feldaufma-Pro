#!/usr/bin/env bash
# Execute as a single shell inside the emulator action.
set -euo pipefail
rows="${1:-100000}"
case "$rows" in
  25000|100000|250000) ;;
  *) echo "Unsupported test fixture size: $rows" >&2; exit 2 ;;
esac
mkdir -p stress-results
adb logcat -c
result=0
gradle :app:connectedDebugAndroidTest --no-configuration-cache \
  -Pandroid.testInstrumentationRunnerArguments.class=de.feldaufmass.pro.LocalReferenceStressTest,de.feldaufmass.pro.LocalReferenceChunksTest,de.feldaufmass.pro.LocalReferenceMemoryTest \
  -Pandroid.testInstrumentationRunnerArguments.landmarks="$rows" \
  --stacktrace >stress-results/gradle.log 2>&1 || result=$?
adb logcat -d -s OpenCVStress:I >stress-results/performance.log || true
cat stress-results/performance.log
if [ "$result" -ne 0 ]; then
  # The root failure usually precedes the long Gradle stack trace.
  head -120 stress-results/gradle.log
  grep -n -E -A 12 'What went wrong|Execution failed|error:|Caused by:|FAILED|AssertionError' stress-results/gradle.log | head -180 || true
fi
tail -60 stress-results/gradle.log
exit "$result"
