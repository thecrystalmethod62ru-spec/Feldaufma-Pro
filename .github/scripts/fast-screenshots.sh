#!/usr/bin/env bash
set -euo pipefail
adb shell cmd overlay enable-exclusive --user current --category com.android.internal.systemui.navbar.threebutton
adb shell settings put secure immersive_mode_confirmations confirmed
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
test_status=0
echo "Running UiScreenshotTest"
if timeout --kill-after=15s 480s adb shell am instrument -w -r -e class de.feldaufmass.pro.UiScreenshotTest de.feldaufmass.pro.test/androidx.test.runner.AndroidJUnitRunner 2>&1 | tee screenshot-test.log; then
  echo "UiScreenshotTest instrumentation finished"
else
  echo "::error::UiScreenshotTest instrumentation failed or timed out" | tee -a screenshot-test.log
  timeout 15s adb shell am force-stop de.feldaufmass.pro.test || true
  timeout 15s adb shell am force-stop de.feldaufmass.pro || true
  test_status=1
fi
grep -Fq 'OK (8 tests)' screenshot-test.log || test_status=1
echo "Running ProfileStorageRegressionTest"
if timeout --kill-after=15s 180s adb shell am instrument -w -r -e class de.feldaufmass.pro.ProfileStorageRegressionTest de.feldaufmass.pro.test/androidx.test.runner.AndroidJUnitRunner 2>&1 | tee profile-storage-test.log; then
  echo "ProfileStorageRegressionTest instrumentation finished"
else
  echo "::error::ProfileStorageRegressionTest instrumentation failed or timed out" | tee -a profile-storage-test.log
  timeout 15s adb shell am force-stop de.feldaufmass.pro.test || true
  timeout 15s adb shell am force-stop de.feldaufmass.pro || true
  test_status=1
fi
grep -Fq 'OK (1 test)' profile-storage-test.log || test_status=1
mkdir -p ui-screenshots
for name in 01-start-menu 02-normal-portrait 03-normal-landscape 04-full-portrait 05-full-landscape 06-regelprofil 07-regelprofil-rotation 08-project-profile-toolbar; do
  if ! adb exec-out run-as de.feldaufmass.pro cat files/ui-screenshots/$name.png > ui-screenshots/$name.png || ! test -s ui-screenshots/$name.png; then
    rm -f ui-screenshots/$name.png
    test_status=1
  fi
done
if [ "$test_status" -ne 0 ]; then
  timeout 20s adb logcat -d -t 1500 > emulator-logcat.txt 2>&1 || true
  cat emulator-logcat.txt >> screenshot-test.log
  cat profile-storage-test.log >> screenshot-test.log
fi
exit "$test_status"
