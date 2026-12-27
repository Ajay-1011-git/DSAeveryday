# DSA Everyday

An Android app that keeps your social apps locked until LeetCode shows you solved a NeetCode 150 problem today.

## Put it on your phone

1. On the phone, open **Settings > About phone** and tap **Build number** seven times.
2. Search Settings for **USB debugging** and turn it on. (Xiaomi, Redmi and POCO phones also need **Install via USB**.)
3. Connect the phone to this Mac with a USB cable and tap **Allow** on the phone.
4. In Terminal, from this folder, run:

   ```bash
   ~/Library/Android/sdk/platform-tools/adb install -r DSA-Everyday.apk
   ```

5. Open **DSA Everyday** on the phone and follow the steps: LeetCode username, then the Accessibility switch.
6. Check **Blocked apps** and add the widget. Only social media can be locked. Calls, messages, WhatsApp, maps, payments and everything else always work.
7. Open **See all problems**. Your 20 most recent accepted LeetCode solutions are already matched; tick any older ones yourself.
8. Turn USB debugging off again.

Installing over USB is the reliable way. Android may block this kind of app if you send the file to the phone and open it there.

If the lock stops working after a while, the phone's battery saver is probably closing it: set the app's battery use to **Unrestricted**.

## Rules

- The day runs from 6 am to 6 am, so solving at 1 am still counts for the evening before.
- Only an accepted LeetCode solution to a NeetCode 150 problem unlocks. Ticking a box doesn't.
- Repeating an old problem counts, up to twice a week.
- Skipping a problem suggests the next one, but you still have to solve one. Skipped problems come back after the rest of the list. Any NeetCode 150 problem counts, not only the suggested one.
- Two emergency passes a week, 15 minutes each.
- Rules can be made stricter any time, but easier only once today is done.
- Seven of the 150 need LeetCode Premium. They're never suggested unless you turn on "I have LeetCode Premium".

## Change the app

The rules are in `app/src/main/java/com/dsaeveryday/app/Rules.kt`, with tests in `app/src/test`. To rebuild:

```bash
JAVA_HOME=/opt/homebrew/opt/openjdk@17 ./gradlew testDebugUnitTest assembleRelease && cp app/build/outputs/apk/release/app-release.apk DSA-Everyday.apk
```

Then install again as in step 4. Your progress is kept.

## Fonts

Inter and Geist Mono, both under the SIL Open Font License. The licence texts are in `licenses/`.
