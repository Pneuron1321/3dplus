#!/bin/sh
# Экран моста на столе: sh zapusk.sh ANDROID_JAR ПАПКА [фильтр теста] → ПАПКА/out/*.png и что из кнопок за краем окна.
set -e
D=$(cd "$(dirname "$0")" && pwd); export ANDROID_JAR=${1:?android.jar API 34} EKRAN_PAPKA=${2:?рабочая папка}
P=$EKRAN_PAPKA; mkdir -p "$P/deps" "$P/java" "$P/out"
M=https://maven-central.storage-download.googleapis.com/maven2/org/robolectric/android-all-instrumented
for v in 14-robolectric-10818077-i7 15-robolectric-12650502-i7; do
  f=android-all-instrumented-$v.jar; [ -s "$P/deps/$f" ] || curl -fsSL -o "$P/deps/$f" "$M/$v/$f"
done
G=https://raw.githubusercontent.com/android/android-test/main
beri() { [ -s "$P/java/$2.java" ] || curl -fsSL --create-dirs -o "$P/java/$2.java" "$G/$1/$2.java"; }
R=runner/monitor/java
for f in internal/platform/ServiceLoaderWrapper internal/platform/ThreadChecker internal/platform/app/ActivityInvoker \
  internal/platform/content/PermissionGranter internal/platform/os/ControlledLooper internal/runner/intent/IntentMonitorImpl \
  internal/runner/lifecycle/ActivityLifecycleMonitorImpl internal/runner/lifecycle/ApplicationLifecycleMonitorImpl internal/util/Checks \
  internal/util/LogUtil internal/util/ProcSummary platform/TestFrameworkException platform/app/InstrumentationRegistry \
  platform/ui/InjectEventSecurityException platform/ui/UiController runner/intent/IntentCallback runner/intent/IntentMonitor \
  runner/intent/IntentMonitorRegistry runner/intent/IntentStubber runner/intent/IntentStubberRegistry runner/lifecycle/ActivityLifecycleCallback \
  runner/lifecycle/ActivityLifecycleMonitor runner/lifecycle/ActivityLifecycleMonitorRegistry runner/lifecycle/ApplicationLifecycleCallback \
  runner/lifecycle/ApplicationLifecycleMonitor runner/lifecycle/ApplicationLifecycleMonitorRegistry runner/lifecycle/ApplicationStage \
  runner/lifecycle/Stage; do beri $R androidx/test/$f; done
for f in IdlingRegistry IdlingResource; do beri espresso/idling_resource/java androidx/test/espresso/$f; done
# мелочь, которой в исходниках не хватает
nov() { mkdir -p "$(dirname "$P/java/$1.java")"; [ -s "$P/java/$1.java" ] || printf '%s\n' "$2" > "$P/java/$1.java"; }
for a in NonNull Nullable VisibleForTesting; do nov androidx/annotation/$a "package androidx.annotation; public @interface $a { int otherwise() default 0; }"; done
nov androidx/annotation/RestrictTo 'package androidx.annotation; public @interface RestrictTo { Scope[] value(); enum Scope { LIBRARY, LIBRARY_GROUP, LIBRARY_GROUP_PREFIX, GROUP_ID, TESTS, SUBCLASSES } }'
nov com/google/errorprone/annotations/CanIgnoreReturnValue 'package com.google.errorprone.annotations; public @interface CanIgnoreReturnValue {}'
nov androidx/test/internal/platform/Supersedes 'package androidx.test.internal.platform; @java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.RUNTIME) public @interface Supersedes { Class<?> value(); }'
nov androidx/test/internal/platform/util/TestOutputEmitter 'package androidx.test.internal.platform.util; public final class TestOutputEmitter { public static void dumpThreadStates(String f) {} public static void takeScreenshot(String f) {} public static void captureWindowHierarchy(String f) {} public static void addOutputProperties(java.util.Map<String, java.io.Serializable> p) {} }'
cd "$D" && gradle -q test ${3:+--tests "$3"} 2>&1 | grep -E '^e: |FAILED' | head -20 || true
python3 - "$P" <<'PY'
import glob, html, re, sys
for f in glob.glob(sys.argv[1] + '/build/test-results/test/*.xml'):
    s = html.unescape(open(f, encoding='utf-8').read())
    print(re.search(r'tests="\d+" skipped="\d+" failures="\d+" errors="\d+"', s)[0])
    for l in re.findall(r'ЭКРАН.*', s): print(l[:700])
    for m in re.finditer(r'<testcase name="([^"]+)"[^>]*>\s*<failure message="([^"]{0,700})', s): print('УПАЛ', m[1], '→', m[2])
PY
