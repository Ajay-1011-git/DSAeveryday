# DSA Everyday

An Android app that keeps your social apps, and any others you choose, locked until LeetCode shows you've solved today's problems. It works with the NeetCode 150 and the NeetCode 250.

There's also a [browser extension](#browser-extension) that does the same for websites on your computer.

## Get the app

[**Download the latest version**](https://github.com/Ajay-1011-git/DSAeveryday/raw/main/DSA-Everyday.apk). It's about 0.2 MB and runs on Android 8 and newer.

**Updating:** from version 2.3 on, the app does it by itself. When a new version is out, it asks the next time you open the app or a blocked one. Tap **Update now**, and it's done in a few seconds. The first time, your phone asks you to allow DSA Everyday to install updates. **Later** asks again the next day.

From version 2.2 or older, open the download link above once more, then open the file and tap **Update**.

Everything you've solved, today's progress and your settings stay. Don't uninstall the old version first, because that erases them.

**Coming from version 2.0 or older:** the app lock works differently now, so after updating, open the app and turn on its two switches. Then restart the phone once, because Google Pay keeps blocking payments until you do. Later updates don't need this.

## Put it on your phone

You need a computer with [Android's platform tools](https://developer.android.com/tools/releases/platform-tools), which include `adb`.

1. On the phone, open **Settings > About phone** and tap **Build number** seven times.
2. Search Settings for **USB debugging** and turn it on. (Xiaomi, Redmi and POCO phones also need **Install via USB**.)
3. Connect the phone to the computer with a USB cable and tap **Allow** on the phone.
4. In a terminal, in the folder with the APK, run:

   ```bash
   adb install -r DSA-Everyday.apk
   ```

5. Open **DSA Everyday** on the phone. A short guide sets everything up and opens each phone setting for you. You can run it again from **Setup guide** at the bottom of the app.
6. Add your own apps under **Blocked apps**. Social media is suggested, and **Add another app** locks anything else, such as games, shopping or streaming. Calls, messages, WhatsApp, maps, payments and other essentials can't be locked.
7. Open **See all problems**. Your 20 most recent accepted LeetCode solutions are already matched; tick any older ones yourself.
8. Turn USB debugging off again.

The app lock needs two switches, and the setup guide opens both: **Display over other apps** (Samsung: **Appear on top**), so the lock screen may open by itself, and **Usage access**, to see which app is open. It doesn't use accessibility, because payment apps such as Google Pay refuse to work while an app from outside the Play Store has it.

On Android 15 and newer, both switches are greyed out at first if the app was installed from a downloaded file. The setup guide walks you through it, or do it yourself:

1. Tap the greyed out switch once and close the message.
2. Open **Settings > Apps > DSA Everyday**, tap **⋮** at the top right, then **Allow restricted settings**.
3. Go back and turn the switch on.

On Xiaomi, Redmi and POCO phones, also allow **Display pop-up windows while running in the background** under the app's **Other permissions**.

If the lock stops working after a while, the phone's battery saver is probably closing it: open **Setup guide** and turn on **Keep it running**.

## Rules

- The daily goal is 3 problems. You can change it from 1 to 4 at any time. A higher number counts at once; a lower one starts the next day, unless today is already done. Anything extra still counts towards the list.
- The day runs from 6 am to 6 am, so solving at 1 am still counts for the evening before.
- Only an accepted LeetCode solution to a problem on your list unlocks. Ticking a box doesn't.
- Repeating an old problem counts, up to twice a week.
- Skipping a problem suggests the next one, but today's goal stays the same. Skipped problems come back after the rest of the list. Any problem on your list counts, not only the suggested one.
- Two emergency passes a week, 15 minutes each.
- Rules can be made stricter any time, but easier only once today is done.
- **Time off** pauses the goal, the reminders and the streak:
  - **A few days off:** without a partner, you can take up to 3 days in any 30 yourself, for when you're unwell or needed at home. With one, ask your partner for 1, 3 or 5 days. Until they say yes, the day counts as usual. A yes opens your apps, costs nothing and counts from the day you asked, so a late answer still saves your streak. The first day back asks for one problem.
  - **Going on a trip:** pick the dates, from tomorrow and up to two weeks. Each day away costs one extra problem. Solve them before you leave, or make them up after, never more than four problems a day.
- You can switch between the two lists at any time. Solved problems count on both.
- Seven problems on each list need LeetCode Premium. They're never suggested unless you turn on "I have LeetCode Premium".

## Partner

Partners approve each other's days off. Each person has one. Without a partner you can take 3 days off in any 30 yourself; a partner can approve more. Open **Partner** in the app, enter your name and send your partner code to someone. They enter it under **Enter their code**, see your name, and you accept their request.

- Your first partner can approve at once. If you change partners, the new one can approve from the next day.
- They see how many days off you've had in the last 30.
- After a no, you can ask again, but switching partners doesn't help until the next day.
- The app looks for requests every two minutes while the screen is on, so **Message** your partner if it's urgent.
- If you end with your partner, or stop using partners, you can take days off yourself from the next day.
- Days off started in version 2.1 or older need your partner's yes to go on when you update. Without a partner they go on, up to the 3 days.

Your name, partner code, partner and requests are kept in a Firebase database. Someone with your code can see your name; everything else is readable only by you and the person it concerns. There's no email or password. **Stop using this** deletes all of it.

## Browser extension

Blocks Instagram, YouTube, Reddit and other sites on your computer until today's problems are solved. It works in Chrome, Brave, Edge and other browsers built on Chromium, but not in Safari or Firefox.

1. [**Download the extension**](https://github.com/Ajay-1011-git/DSAeveryday/raw/main/DSA-Everyday-Browser.zip) and unzip it. Keep the folder somewhere it can stay, because the browser runs it from there.
2. Open `chrome://extensions` (in Brave `brave://extensions`) and turn on **Developer mode** at the top right.
3. Click **Load unpacked** and choose the **DSA Everyday Browser** folder.
4. The setup page opens. If you use the Android app, [link your phone](#link-your-phone). Otherwise enter your LeetCode username, choose your list, goal and sites, and click **Start blocking**.

If you're signed in to LeetCode in that browser, your username is filled in and everything you've already solved is ticked off.

It follows the same rules as the app: the daily goal, the 6 am start, repeats, passes, skipping, trips, and days off.

### Link your phone

1. On your phone, open DSA Everyday, scroll down to **Browser** and tap **Get a code**.
2. Enter it in the extension under **Link your phone**, during setup or in the settings. It works once, for 10 minutes.

Your partner, their requests, days off, trips, passes, goal, list and progress are then the same on both, and you can change them on either. The two passes a week are shared. Blocked sites are chosen in the browser, blocked apps on the phone. Changes arrive within about two minutes, or at once when you open either one. **Unlink** on either side ends it; both keep their progress, and the partner stays on the phone.

Without the app, open **Partner** in the extension to get a partner code of your own. Your partner can use the app or the extension.

### Good to know

- Add any other site in the settings. Mail, search, WhatsApp, banks, government and college sites can't be blocked.
- Signing in to other sites with Google, Facebook or X still works, and so do Facebook messages and the videos inside NeetCode's own pages.
- Private windows aren't blocked unless you turn on **Allow in Incognito** in the extension's details.
- It tells you when a new version is ready. Click **Update now**. The first time, choose the **DSA Everyday Browser** folder and allow changes to it. Your progress is kept. Brave doesn't allow this by default, so there you download the new version and replace the files yourself.
- Updating from 1.0 has to be done by hand once: download it again, replace the folder's contents and click the reload arrow on the extensions page.

It reads your public solutions from LeetCode. Only if you use a partner or link your phone does it send anything else: what the **Partner** section lists, and the shared record of your settings and progress, which only your own phone and browser can read. Unlinking deletes that record.

## Lock and home screen

**Lock and home screen** in the app sets a wallpaper that changes as you solve. Choose from six styles:

- **Tiles:** a geometric quilt, laid from the bottom up.
- **Seeds:** dots filling a sunflower spiral.
- **Strands:** flat lines that rise into hills.
- **Agate:** a cut stone that grows a ring for every problem.
- **Bloom:** a paper dahlia that opens from its heart. Today's petals drift loose above your icons.
- **Town:** a little town, one building at a time. Unlocking lifts you above it, over today's buildings.

Every piece is one problem, and the brightest colour is what's left today. The app, its lock screen and the home screen widget follow the style you choose. The background turns green once today's goal is met. The picture changes shape as you unlock the phone.

It updates when you turn the screen on and about every 30 minutes. If you pick another lock screen picture, the app leaves yours alone.

## Change the app

The rules are in `app/src/main/java/com/dsaeveryday/app/Rules.kt`, with tests in `app/src/test`. To rebuild:

```bash
JAVA_HOME=/opt/homebrew/opt/openjdk@17 ./gradlew testDebugUnitTest assembleRelease
```

This also refreshes `DSA-Everyday.apk` and `latest.txt`. To release a new version, raise `versionCode` and `versionName` and write `whatsNew` in `app/build.gradle.kts`, rebuild, and push both files together. Installed apps look every six hours, and whenever the app is opened.

The extension is in `browser/extension`. Its rules and sharing are copies of `Rules.kt` and `Shared.kt`, so change both. Test it with the first two commands, the second one in a real Chromium with a pretend internet. To release a new version, raise `version` in `manifest.json`, write `browser/extension/whats-new.txt`, run the third, and push `DSA-Everyday-Browser.zip` and `latest-browser.txt` together:

```bash
node --test browser/test/*.test.mjs
CHROME="/path/to/Chrome for Testing" node browser/test/live.mjs
browser/zip.sh
```

Partners need a free Firebase project. Without one the app still builds, only without partners. To use your own:

1. Create a project at [console.firebase.google.com](https://console.firebase.google.com), turn on **Authentication > Sign-in method > Anonymous**, and create a **Realtime Database** in locked mode.
2. Paste `firebase/database.rules.json` into the database's **Rules** tab and publish.
3. Put a file called `.env` next to this README:

```
FIREBASE_KEY=the web API key from the project settings
FIREBASE_DB=the database address, without a slash at the end
```

Then install again as in step 4. Your progress is kept.

## Fonts

Inter and Geist Mono, both under the SIL Open Font License. The licence texts are in `licenses/`.
