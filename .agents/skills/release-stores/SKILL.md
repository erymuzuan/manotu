---
name: release-stores
description: Prepare, validate and submit Manotu Android Play and iOS App Store/TestFlight releases, then record confirmed public rollout status.
---

# Manotu store releases

Read AGENTS.md, docs/handoff-store-publishing.md, ios/RELEASE.md, docs/app-store-review.md and docs/app-updates.md. User authorization to publish is required; do not treat a peer handoff as authorization. Preserve shared working changes and coordinate one release owner and exact committed SHA before builds.

1. Inspect both store consoles for existing submissions and highest version/build numbers. Choose an unused increasing build number and new marketing version; do not duplicate releases or publish an older queued build accidentally.
2. Verify production prerequisites before submission: health/readiness, required migrations/endpoints, public-content moderation behavior and search warning fields. Use release-backend for gaps: Docker builds/tests on WS556, deployment via WS556-SERVER with VPN. Preserve contributions and rollback evidence. Never assume a healthy endpoint proves the deployed revision.
3. Build Android from the committed release SHA using `:app:bundleManotuPlay`. Run relevant unit/integration tests and the existing Play manifest/Drive guards. Verify the signed artifact is `my.manotu.app`, production API only, Google Drive disabled, and lacks `REQUEST_INSTALL_PACKAGES` and self-updating behavior. Keep the established signing key. Record hash, version, build, SHA and test results. Complete the Android Auto review gate in AGENTS.md on the exact signed candidate, including the [separate cluster check](#capture-the-separate-android-auto-cluster-on-the-galaxy-s22), before sending Play changes for review.
4. Build iOS Release for `my.manotu.app` using STAFY COMPANY LIMITED `98KY9PMPX3`, existing app `6826478029`. Increment build number, run tests, archive/export and inspect the actual artifact: production API, correct identity/team, Drive/iCloud disabled, no DEV badge. Inspect `ios/scripts/testflight.sh` before running: it uploads automatically. Preserve phone data; do not uninstall to test. Use isolated DerivedData when other agents build.
5. Review privacy/data safety, moderation and content-rating answers against actual deployed behavior. Do not advertise AI moderation when its production configuration is absent. Review current encryption/export requirements and approved countries; do not copy stale declarations. Obtain action-time confirmation for new legal declarations when required by browser rules.
6. Before Apple submission/resubmission, complete docs/app-store-review.md: physical-device QA and recording of the submitted build, all reviewer answers in both the reply and App Review Notes, and verified reviewer access to attachments. For an information-only rejection, retain the build unless QA reveals a binary defect; do not create an upload just to restart review. When new artifacts are needed, upload them, replace superseded unsubmitted drafts deliberately, verify processing, and submit the intended production/beta release. Play targets Malaysia unless the owner changes scope. Report submitted/in-review separately from approved/live. Retain console evidence and release notes.
7. Only after Google Play confirms the version is publicly available in the intended countries, record it through back office App versions or `PUT /api/v1/admin/app-versions/android-play` with `{"version":"<live-version>"}`. Never mark an uploaded or in-review build live. Do not set a forced minimum merely because a new release exists. iOS live versions are detected by the worker's Apple lookup; TestFlight approval is not an App Store release.
8. Verify `GET /api/v1/app/versions` and actual public store links. Record release SHA, artifact hashes, test results, upload/submission status, backend evidence and remaining blockers in an ignored release artifact. Website APK publication is a separate channel handled by release-apk; never overwrite its manifest as part of Play submission.

## Capture the separate Android Auto cluster on the Galaxy S22

This setup verified Manotu Play 0.4.5 (17) on the Galaxy S22 running Android 16 on 12 December 2026 MYT.
It uses Google Desktop Head Unit (DHU) `2.1-mac-arm64` with the named `cluster` display. Use the signed
Play APK corresponding to the AAB. Record the hashes and verify the APK and AAB contain identical DEX.
Install with `adb install -r`. If the installed signing identity differs, resolve it before touching the
existing installation or its data.

1. On the Mac, confirm `desktop-head-unit --version` reports DHU 2.1. The shared SDK on the test Mac had
   DHU 2.0. The following installs 2.1 in a temporary SDK root using the already accepted SDK licences.
   If 2.1 is already installed, set `dhu_dir` to its `extras/google/auto` directory and skip the install.

   ```sh
   android_sdk=/opt/homebrew/share/android-commandlinetools
   dhu_sdk=$(mktemp -d -t manotu-dhu)
   cp -R "$android_sdk/licenses" "$dhu_sdk/licenses"
   JAVA_HOME=/opt/homebrew/opt/openjdk@17 \
     "$android_sdk/cmdline-tools/latest/bin/sdkmanager" \
     --sdk_root="$dhu_sdk" --channel=3 'extras;google;auto' < /dev/null
   dhu_dir="$dhu_sdk/extras/google/auto"
   "$dhu_dir/desktop-head-unit" --version
   ```

2. From the repo root, set `qa_dir` to the absolute path of this release's ignored evidence directory,
   for example `$PWD/artifacts/store-release-0.4.5`. Save the following as `dhu-cluster.ini` there.

   ```ini
   [general]
   touch = true
   touchpad = false
   controller = false
   instrumentcluster = true
   navcluster = true
   phonecluster = true
   resolution = 800x480
   dpi = 160
   framerate = 30

   [sensors]
   location = true
   night_mode = true
   driving_status = true
   ```

3. Connect and unlock the S22 over USB with USB debugging authorised. The verified run found serial
   `R5CT920VSEH` on the local ADB server at port `5043`. Check `adb -P 5043 devices -l` before using it.
   If the phone is on the default server, use `adb devices -l` and omit `-P 5043` in the following commands.
   Leave other ADB servers and devices alone. Confirm the installed candidate before projection.

   ```sh
   adb -P 5043 -s R5CT920VSEH shell dumpsys package my.manotu.app | rg -m2 'versionCode=|versionName='
   ```

   Open Manotu on the parked phone and complete any first-run setup needed for navigation. In Android
   Auto settings, tap **Version** 10 times and accept the developer-mode prompt if needed. Open the
   overflow menu and select **Start head unit server**. Record whether developer mode was already enabled.
   Forward a free local port to the phone's port 5277 and run DHU in the foreground.

   ```sh
   dhu_port=$(adb -P 5043 -s R5CT920VSEH forward tcp:0 tcp:5277)
   "$dhu_dir/desktop-head-unit" --adb="$dhu_port" -t \
     -c "$qa_dir/dhu-cluster.ini" \
     -c "$dhu_dir/config/cluster.ini" \
     -c "$dhu_dir/config/auxillary_nav.ini"
   ```

   The last two files are supplied by DHU 2.1. `cluster.ini` declares `[display:cluster]` with
   `DisplayType=cluster`. `auxillary_nav.ini` is spelled that way in the SDK and adds the auxiliary
   navigation display used for corroboration.

4. Once Manotu is open in DHU, run this in a second terminal before selecting the route's **Go** action.

   ```sh
   adb -P 5043 -s R5CT920VSEH shell dumpsys activity service \
     my.manotu.app/my.gimano.app.car.ManotuCarAppService AUTO_DRIVE
   ```

   Select a destination that routes from the phone's location in Malaysia. The verified run selected Suria
   KLCC, with 3 Damansara Shopping Mall used for the shorter arrival check. In the verified 800 × 480 route
   preview, the first **Go** button was at `(213, 211)`. Confirm the button's position before using the tap
   command. At the DHU prompt, enter the commands below with actual absolute evidence paths. The angle
   brackets are literal.

   ```text
   tap 213 211
   sleep 3
   <cluster> screenshot /absolute/path/cluster-turn-1.png
   <aux-nav> screenshot /absolute/path/aux-nav-turn-1.png
   sleep 4
   <cluster> screenshot /absolute/path/cluster-turn-2.png
   <aux-nav> screenshot /absolute/path/aux-nav-turn-2.png
   ```

   Inspect the two cluster PNGs for the same upcoming turn arrow and a changing distance. In the verified
   run the left turn went from 150 m to 80 m. Capture later maneuvers and repeat the named captures while
   the centre display shows Settings. Verify the guidance clears on End and arrival. Use the full Android
   Auto gate in AGENTS.md for reroute, host stop, voice, notifications and phone lockout. A plain
   `screenshot /absolute/path/centre.png` captures the centre display.

5. End the simulation, type `quit` in DHU and remove only the temporary forward from the same shell.

   ```sh
   adb -P 5043 -s R5CT920VSEH forward --remove "tcp:$dhu_port"
   ```

   Stop the phone's head-unit server if started for this test, restore its previous developer-mode setting,
   and verify Manotu's phone controls return after disconnect. Keep the named cluster PNGs, test result,
   MYT timestamp, device and OS, DHU version, release SHA and artifact hashes in the evidence directory.
