#!/usr/bin/env bash
set -e
adb shell cmd overlay enable-exclusive --user current --category com.android.internal.systemui.navbar.threebutton
adb shell settings put secure immersive_mode_confirmations confirmed
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
test_status=0
adb shell am instrument -w -r -e class de.feldaufmass.pro.UiScreenshotTest de.feldaufmass.pro.test/androidx.test.runner.AndroidJUnitRunner > screenshot-test.log || test_status=1
cat screenshot-test.log
grep -Eq '^OK \([1-9][0-9]* tests?\)\r?
mkdir -p ui-screenshots
for name in 01-start-menu 02-normal-portrait 03-normal-landscape 04-full-portrait 05-full-landscape 06-regelprofil 07-regelprofil-rotation 08-project-profile-toolbar; do
  if ! adb exec-out run-as de.feldaufmass.pro cat files/ui-screenshots/$name.png > ui-screenshots/$name.png || ! test -s ui-screenshots/$name.png; then
    rm -f ui-screenshots/$name.png
    test_status=1
  fi
done
exit "$test_status"
 screenshot-test.log || test_status=1
mkdir -p ui-screenshots
for name in 01-start-menu 02-normal-portrait 03-normal-landscape 04-full-portrait 05-full-landscape 06-regelprofil 07-regelprofil-rotation; do
  if ! adb exec-out run-as de.feldaufmass.pro cat files/ui-screenshots/$name.png > ui-screenshots/$name.png || ! test -s ui-screenshots/$name.png; then
    rm -f ui-screenshots/$name.png
    test_status=1
  fi
done
exit "$test_status"
