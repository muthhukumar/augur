# JDK 25: prefer Android Studio's bundled JBR 25 when present; otherwise use the shell's JAVA_HOME.
JBR := /Applications/Android Studio.app/Contents/jbr/Contents/Home
JAVA_HOME := $(shell if [ -x "$(JBR)/bin/java" ]; then echo "$(JBR)"; else printf '%s' "$${JAVA_HOME}"; fi)
export JAVA_HOME

# Tint is built from the checkout beside this repo (../tint); LOCAL=1 forces -PtintLocal.
TINT := $(if $(LOCAL),-PtintLocal,)

# Locally use the kit wrapper when it is installed; public users fall back to ./gradlew.
GW := $(shell command -v kit >/dev/null 2>&1 && echo "kit gw" || echo "./gradlew")

# Prints only what went wrong; one module or test: kit gw :feature:home:testDebugUnitTest --tests '*Home*'

.PHONY: check emu sim install apk release publish releases test androidtest replay benchmark battery

check:            ## Verify the toolchain (JDK, SDK, Gradle)
	@echo "JAVA_HOME=$(JAVA_HOME)"
	@$(if $(JAVA_HOME),"$(JAVA_HOME)/bin/java",java) -version 2>&1 | head -2
	@./gradlew --version | sed -n '1,12p'
	@echo "SDK: $$ANDROID_HOME $$ANDROID_SDK_ROOT"

emu:              ## Boot the shared emulator if it isn't running
	kit android-emu

sim:              ## Home in the simulator with real app icons, sample notifications and your history: make sim [DB=augur.db] [LOCAL=1]
	./gradlew :app:assembleDebug -PnoBump -q $(TINT)
	python3 tools/sim.py --samples $(if $(DB),--db $(DB))

install:          ## Debug build installed on the emulator (no version bump)
	./gradlew :app:installDebug -PnoBump $(TINT)

apk:              ## Debug APK
	$(GW) :app:assembleDebug -PnoBump $(TINT)

release:          ## Signed release APK (bumps version.properties)
	./gradlew :app:assembleRelease $(TINT)

test:             ## JVM + Robolectric tests (engine, replay, data layer, ingestion, place clustering, search)
	$(GW) :engine:test :eval:test testDebugUnitTest $(TINT)

replay:           ## The learned ranker against habit, week by week, on an exported database: make replay DB=augur.db [HOLDOUT=7d] [SLOTS=5] [ZONE=Asia/Kolkata]
	./gradlew :eval:run -q $(TINT) --args="--db $(DB) --holdout $(or $(HOLDOUT),7d)$(if $(SLOTS), --slots $(SLOTS))$(if $(ZONE), --zone $(ZONE))"

androidtest:      ## Instrumented tests on the emulator (SQLCipher encryption)
	./gradlew :core:data:connectedDebugAndroidTest -PnoBump $(TINT)

benchmark:        ## Macrobenchmark (cold start, return home, ranker) on the connected device. Augur must be onboarded; the APKs stay installed
	@# Build at the installed versionCode: a lower one is refused as a downgrade, and Gradle still reports success.
	VERSION_CODE=$$(adb shell dumpsys package com.muthukumar.augur | sed -n 's/.*versionCode=\([0-9]*\).*/\1/p' | head -1) \
	VERSION_NAME=benchmark ./gradlew :benchmark:connectedBenchmarkAndroidTest -PnoBump $(TINT) -Pandroid.injected.androidTest.leaveApksInstalledAfterRun=true
	@grep -h -o 'tests="[0-9]*" failures="[0-9]*"' benchmark/build/outputs/androidTest-results/connected/benchmark/*.xml

battery:          ## Battery check on the connected device after a normal day: wakelocks, background location, jobs. BUGREPORT=1 also saves a bugreport for Battery Historian
	python3 tools/battery_check.py$(if $(BUGREPORT), --bugreport)

publish:          ## Publishing is a push to main: CI builds, signs and makes a GitHub Release
	@echo "Publish by pushing to main: .github/workflows/release-apk.yml builds, signs and releases it."
	@echo "First time: add the workflow's 4 RELEASE_* secrets in GitHub Actions. Check with: make releases"
	@exit 1

releases:         ## Latest release runs and the newest GitHub Release
	gh run list --workflow release-apk.yml --limit 3
	gh release view --json tagName,publishedAt,assets -q '{tag: .tagName, at: .publishedAt, assets: [.assets[].name]}'
