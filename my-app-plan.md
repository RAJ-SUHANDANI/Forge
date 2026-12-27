# Forge: my Android workout app

Updated 26 December 2026. This replaces the earlier web-app plan. Background on RepStandard is in [research.md](research.md).

**Status: version 1.4 is built.** Steps count by themselves all day, a filter ignores phone shaking, the coach is a realistic recorded voice (two to choose from), and the whole app has a gym look with moving footage. Details are at the end under "Version 1.4".

**Version 1.3:** It adds steps, calories, GPS walks, runs, hikes and rides on a street map, and seven training modes. Details are at the end. Older sections that say the app never uses the internet are out of date: it now downloads street map pictures, and nothing else.

**Version 1.2:** It has a new look: black-and-white training photos, large condensed type, square shapes, one strong colour, and a light/dark switch at the top of every tab. Where older sections below describe mint colours, rounded cards, stick figures or a chest, this replaces them (the chest is now a reward card you flip).

**Version 1.1:** It adds "About you" and three moves you count yourself. The app to install is `Forge.apk` in this folder. It is tested on an emulator; rep counting with a real person still has to be checked on your phone.

---

## 1. What we are building

A private, native Android app that counts reps through the camera, plans each workout, and keeps the full history on the phone.

| Rule | Decision |
|---|---|
| Cost | Free. No subscriptions, purchases, ads or trials |
| Users | One: you. No sign-in |
| Data | In a database on your phone |
| Internet | Not needed. The app will not request internet permission |
| Video | Processed live, never saved |
| Store | Not published. Installed directly on your phone |

Without internet permission, Android itself stops the app from connecting to the internet. One detail matters here: the MediaPipe library includes a Google component for sending usage statistics, which can add internet permission by itself. We remove that permission in the build and check the finished app file to prove it is gone.

---

## 2. Technology

Everything is standard, current Android development. Versions are the latest stable releases found in the official repositories on 26 December 2026.

| Part | Choice | Version |
|---|---|---|
| Language | Kotlin | 2.5.0 |
| Build tools | Android Gradle Plugin | 9.5.3 |
| Interface | Jetpack Compose | BOM 2026.12.00 |
| Design components | Material 3 | 1.5.0 |
| Camera | CameraX | 1.7.0 |
| Body tracking | MediaPipe Pose Landmarker | 1.5.0 |
| Database | Room (SQLite) | 2.8.5 |
| Daily reminder, automatic backup | WorkManager | 2.12.0 |
| Celebration animations | Drawn in Compose | No library |
| Background work | Kotlin Coroutines | 1.11.0 |
| Backup file format | Kotlin Serialization | 1.13.0 |
| Voice coach | Android's built-in text-to-speech | Built in |
| Vibration and sounds | Android system features | Built in |
| Charts | Drawn in Compose to match our design | No library |

Exact versions are locked in the project and build together.

- **Minimum Android version:** Android 9, because the body-tracking library requires it. The app is built with Android platform 37, which the current design components require.
- **Body-tracking model:** included in the app, so it works offline. "Full" is 9.4 MB and "Lite" is 5.8 MB. The app picks the one that runs smoothly on your phone.

### Deliberately left out

Firebase, Supabase, RevenueCat, analytics and ad tools. They serve public products and would add cost, tracking or failure points.

---

## 3. Design

Aim: calm and premium while browsing, very bold while training. It should have its own identity, not copy RepStandard's name, ranks, artwork or wording.

### Look

| Element | Direction |
|---|---|
| Theme | Dark by default, with a light option |
| Background | Near-black `#0B0C0E`, raised cards `#15171B` |
| Main accent | Electric mint `#5CF2B0` |
| Push-ups | Coral `#FF7A59` |
| Squats | Mint-green `#3DDC97` |
| Sit-ups | Violet `#8B7CFF` |
| Plank | Amber `#FFB547` |
| Type | One bold modern font, with very large numerals |
| Shape | Large rounded cards, generous spacing |

Each exercise has a colour **and** an icon, so meaning never depends on colour alone.

### Motion

- The count "pops" and the phone vibrates lightly on each good rep.
- A ring around the counter fills toward the target.
- The skeleton turns green at correct depth and amber when form slips.
- Cards expand smoothly into detail screens.
- Celebrations appear only for real events: a new best, a level or a streak milestone.
- Animations are reduced if your phone is set to reduce motion.

### Rules that keep it easy

1. **One tap from opening the app to starting today's workout.**
2. One main button per screen.
3. During a workout, everything important is readable from 2-3 metres away and also spoken.
4. No typing needed in daily use.
5. Every mistake can be undone: edit a count, delete or restore a workout.
6. Plain words. For example, "Move back a little", not "Landmark visibility low".
7. Large touch targets, readable contrast and support for bigger system text.

---

## 4. Screens

Four tabs: **Today, Progress, Plan, Me**.

### First launch (about five short steps)

1. Welcome
2. Goal and workout length: 7, 14 or 21 minutes
3. Current ability: choose "I know my maxes", "Test me" or "I'm a beginner"
4. Camera permission, with a plain explanation
5. Phone placement guide and quick calibration

Calibration can be skipped and done later.

### Today

- Greeting, streak and a seven-day strip
- Today's workout card with a large **Start** button
- Weekly challenge progress
- Level, and a recovery suggestion

### Workout

1. **Setup:** a body outline to stand inside. Live tips such as "turn sideways", "move back" and "more light needed". It says "Ready" and counts down by itself.
2. **Set:** full-screen camera, skeleton, huge counter, progress ring and set number.
3. **Rest:** timer, next exercise, and buttons to add 15 seconds or skip.
4. **Pause:** starts automatically if you leave the frame.
5. **Finish:** summary, corrections, "how hard was that?", then XP and personal bests.

You never need to touch the phone between sets.

### Progress

- Personal bests, marked as camera-verified or entered by hand
- Reps per day, week and month for each exercise
- Calendar heat map; tap a day to see every set
- Strength trend, average depth and speed, and fatigue within sets
- Achievements

### Plan

- This week and past weeks
- Move, swap or skip a workout
- Custom workout builder with drag to reorder, and saved routines
- Max tests

### Me

- Profile, body weight and daily notes
- Calibration for each exercise
- Voice, sound, vibration, theme and reminder time
- Backup and restore
- Export to a spreadsheet

---

## 5. How rep counting works

```
CameraX frame
 -> MediaPipe finds 33 body points
 -> choose the side facing the camera
 -> smooth out jitter
 -> calculate joint angles
 -> confirm the correct starting position
 -> down and up movement check
 -> count, sound, vibration, voice, save
```

If the phone is busy, old frames are dropped so the count stays live.

### Starting rules

They are then adjusted by your calibration.

| Exercise | Bottom | Top | Also checked |
|---|---|---|---|
| Push-up | Elbow below ~90° | Elbow above ~155° | Straight body, shoulders really drop |
| Squat | Hip level with or below knee | Knee above ~160° | Feet stay still |
| Sit-up | Torso below ~20° from floor | Torso above ~60-70° | Knees bent |
| Plank | - | Body within ~15-20° of straight | Clock pauses if hips drop |

### Protection against wrong counts

| Problem | Protection |
|---|---|
| Getting into position counts as a rep | Counting starts only after you hold the start position |
| Jitter creates double reps | Separate limits for down and up, plus a minimum rep time |
| Half reps | Not counted; the voice says why |
| Someone walks behind you | The app keeps following the same body |
| A joint is hidden | The app waits instead of guessing |
| It is still wrong | Fix the number in the summary |

### Personal calibration

You do about 5 good reps, and the app learns your top and bottom positions. It keeps a minimum standard, so shallow calibration reps cannot make half reps count.

---

## 6. Training plan

Runs on the phone with clear rules. No paid AI service is involved.

- **Workout types:** steady sets, short alternating sets, ladders and intervals.
- **Starting effort:** 50-60% of your max for normal sets, 30-35% for many short sets.
- **Progress:** targets hit twice go up about 3-5%. Clearly missed targets drop about 5%.
- **Feedback:** two "too hard" answers in a row make the next workout lighter.
- **Time off:** after several missed days, the plan restarts slightly lower.
- **Max test:** every 2-4 weeks.
- **Rest:** at least one or two days a week, without breaking the streak.
- **Levels of difficulty:** knee, incline, standard and decline push-ups, with similar steps for other moves.

These starting rules are mine, not medical advice. Stop if something hurts, and see a doctor first if you have an injury or condition.

### About you: how your answers change the plan

| Answer | Effect |
|---|---|
| Goal: general fitness | Balanced mix |
| Goal: strength and muscle | Harder sets, longer rests |
| Goal: lose fat | More circuits and leg work, shorter rests |
| Goal: endurance | Lighter sets, very short rests |
| Experience | Starting numbers and how fast they grow |
| Age | Over 40: lower start and slower growth. Over 50: longer rests too |
| Height and weight | Lower starting numbers when there is more body to lift |
| Knees | No squats, lunges or wall sits |
| Wrists | No push-ups |
| Shoulders | No push-ups or plank |
| Lower back, neck | No sit-ups |
| Extra work | More push-ups, core or legs |
| Skipped moves | Left out |

These are general rules, not medical advice. Numbers you already earned are never overwritten. Lunges, glute bridges and wall sits are counted by hand; camera counting for them is not built.

### Motivation: built to bring you back every day

| Moment | What happens |
|---|---|
| Every rep | A tone that climbs as you go, a vibration and a jumping number; combos and perfect reps |
| Every workout | XP counts up, levels, quests, then a chest with a surprise (XP, shields or theme colours) |
| Every day | Three small quests and a streak flame |
| Every week | Bronze, silver and gold challenge |
| Long term | 50 achievements and strength ranks from Raw Ore to Forgemaster |

What keeps you from quitting:

- **2-minute Spark:** on bad days a tiny workout keeps the streak.
- **Recovery days** never break the streak.
- **Shields** cover a missed day by themselves. You start with one and can earn more, up to three.
- **Comeback bonus** after a lost streak, instead of guilt.
- An evening last call only when a streak is at stake.

Strength rank only counts sets seen by the camera.

---

## 7. Your data

| Table | Holds |
|---|---|
| profile | Name, height, goal, workout length |
| calibration | Your personal limits for each exercise |
| plan_day | Date, type, targets, status |
| workout | Start, end, effort rating, notes |
| exercise_set | Exercise, variation, target, counted, corrected number, partial reps, seconds held |
| rep | Time, duration, depth |
| max_test | Exercise, result, verified or not, date |
| daily_log | Body weight, sleep, soreness, notes |
| xp_event, achievement | Rewards and their reasons |
| routine | Your custom workouts |

Size is a few KB per workout, so years of history stay small.

### Protection against losing it

- **Saved after every set**, so a crash or dead battery loses at most the current set.
- **Automatic backup** to a folder you choose once, such as Documents. It is outside the app, so it survives uninstalling.
- **Manual backup and restore** in one tap.
- Every restore is checked before it replaces anything, and the current data is backed up first.
- App updates keep your data. Each database change gets its own upgrade test.
- A backup only on your phone is lost with the phone. Copy it to this computer or your own cloud now and then.

---

## 8. Code structure

```
engine/   rep counting, plan, XP, streaks, ranks, chests (pure Kotlin, tested on the computer)
app/      camera, body tracking, database, backup, reminders, sound and all screens
```

Build again after a change: `.\gradlew.bat :app:assembleRelease` with `JAVA_HOME` set to `C:\Users\rajsu\Android\jdk-21`.

---

## 9. How we avoid mistakes

Nobody can honestly promise zero bugs, and camera counting will sometimes be wrong. What we can do is catch problems early and make any that remain easy to fix.

| Check | What it covers |
|---|---|
| Automatic counting tests | Good reps, half reps, jitter, pauses, hidden joints, getting into position |
| Replay tests | Joint movements recorded from your real sets, re-run after every change |
| Plan tests | Beginners, high maxes, missed days, zero values |
| Privacy test | The finished app file has no internet permission, and body tracking still works without it |
| Database tests | Saving, upgrades, backup and restore |
| Interface tests | First launch, start to finish of a workout, permission denied |
| Real phone test | Accuracy, heat, battery, dim light, phone calls, screen rotation |

Replay recordings hold joint positions only, not video. You choose when to record them.

**Targets before you rely on it**

| Measure | Target |
|---|---|
| Sets counted exactly right, normal light | At least 19 of 20 per exercise |
| Phantom reps while getting ready | 0 in 20 attempts |
| Smoothness | At least 15 body readings per second |
| 21-minute workout | No crash and no serious overheating |
| Closing the app mid-workout | Completed sets are kept |

I can run the automatic tests here. **The real-camera checks need you and your phone.**

---

## 10. Checked, and not yet checked

| Checked | Result |
|---|---|
| Automatic tests | 84 passed: 60 for counting, planning and motivation, 24 for data and safety |
| Body tracker on real photos, on the emulator | Finds the body and gives sensible joint angles |
| Internet permission in the finished app | Absent |
| Phone (ARM) version of the tracker | Runs on the emulator with a realistic phone chip. Google's library crashes on some chips it does not recognise; after two such crashes the app switches to counting by hand |
| Every goal, level, injury and focus combination, over two weeks | No move that loads an injured place ever appears in the plan, Spark, quests or weekly challenge |
| Updating from 1.0 | Streak, history and earned numbers were kept |
| App killed during a workout | Finished sets were kept |
| Backup, full wipe, restore | Everything came back |
| Streak, shield, comeback and reminder on later dates | Work |

Still to check on your phone: counting accuracy with real movement, speed and heat, voice and vibration. Not built: a home-screen widget, and slowing down automatically when the phone is hot.

---

## 11. Getting started

### On this computer

The tools are installed in `C:\Users\rajsu\Android`. They are only needed to change the app.

### On your phone

1. Open Settings, then About phone, and tap **Build number** seven times.
2. In Developer options, turn on **USB debugging**.
3. Connect the phone by USB and accept the prompt.

You can turn USB debugging off again after installing.

Google is introducing identity checks for apps installed outside stores, with a gradual worldwide rollout planned from January 2027. Installing by USB (ADB) is exempt, so this plan is not affected.

The app is signed with a private key created on this computer. **Keep a copy of that key**: without it, a new version cannot be installed over the old one.

---

## 12. Risks

| Risk | Answer |
|---|---|
| Phone too slow | Lite model, lower camera resolution, fewer readings per second |
| Heating | No body tracking during rest |
| Sit-ups are hard to detect | Extra calibration and testing; RepStandard's maker found these the hardest |
| Your phone is older than Android 9 | This body tracker will not install; we would need an older version or a different one |
| Poor light | Warning before the set begins |
| No voice installed on the phone | Beeps and vibration still work; the app shows how to add a voice |
| Phone's battery saver blocks reminders | A guide to allow them |

---

## 13. Sources

- Library versions: Google Maven (https://maven.google.com) and Maven Central
- MediaPipe Pose Landmarker: https://developers.google.com/edge/mediapipe/solutions/vision/pose_landmarker
- Android Gradle Plugin: https://developer.android.com/build/releases/gradle-plugin
- Developer verification: https://developer.android.com/developer-verification
- ADB exemption: https://www.androidauthority.com/how-to-bypass-android-developer-verification-sideloading-rules-3718002/
- RepStandard maker's comments: https://www.producthunt.com/products/repstandard

## Version 1.2: the look

| Part | What is used |
|---|---|
| Photos | 15 source photos, stored in the app. StockSnap (CC0), and one from Wikimedia Commons (glute bridge, Marianne Gilbak, CC BY-SA 4.0) |
| Type | Archivo, normal width for reading and narrow for headlines (Open Font License) |
| Animated flame and trophy | Lottie, with Google Noto Emoji (CC BY 4.0) |
| Confetti | Konfetti |
| Photo loading | Coil |
| Everything else that moves | Jetpack Compose animation |

The credits are shown in the app under Me. A blur library (Haze) was tried and removed because it crashed the emulator's software graphics.
The wall sit has no free photo of its own, so it shows a squat hold.

## Version 1.3: moving

| Part | How it works |
|---|---|
| Steps | The phone's step sensor while the app is open, and Google's on-phone recorder (no account) while it is closed. The higher total of the day wins, so nothing is counted twice |
| Walks, runs, hikes, rides | GPS from Android itself, recorded by a foreground service that keeps going with the screen off. Saved every 5 seconds; a recording cut off by the system is finished the next time the app opens |
| Route filter | Points only count after a clear move away from the last one. Impossible speeds, such as a car during a walk, are ignored |
| Treadmill | Distance from steps and your height |
| Run and walk | 3 minutes to warm up, then rounds of 1 minute running and 1 1/2 walking, with voice cues |
| Map | MapLibre with OpenFreeMap, free and without a key. Off, offline or not working: the route is drawn without streets |
| Calories | Estimates on top of rest, from your weight, distance, climb and sets. 70 kg and 170 cm are assumed until you fill in About you |
| Streak | 10 minutes of movement or 1 km counts as training (3 km or 10 minutes on a bike). One reward card a day, shared with workouts |
| Modes | Tabata, Intervals, Every minute, Max rounds, Ladder, Core, Legs, all built from your own numbers |
| Data | Database version 3. Routes and steps are in backups; walks and runs have their own spreadsheet export |

What the internet is used for: map pictures of the area on screen. The map service can see which area that is. Routes, steps and workouts are never sent. Me > Street maps switches it off.

---

## Version 1.4 (26 December 2026)

**Steps**
- Counting starts after one Android permission question. No button. A small service keeps it going with the screen off and after a restart. Android requires it to show a notification.
- Steps only count as part of a real walk: at least 10 steps in a steady rhythm. New steps therefore appear after about 7 to 10 seconds, then catch up.
- With the screen on, the motion sensors also check whether the movement looks like walking. Tested on public recordings of real people: about 95 to 99% of walking steps kept, and typing, writing and eating almost entirely ignored. Clapping and dribbling a ball still let some steps through.
- "Never miss a step" on the Move tab asks Android not to stop the counter to save battery.

**Voice**
- Every coach line was recorded in advance on the PC with Qwen3-TTS 1.7B (free, Apache 2.0) and is stored in the app. Nothing is generated or sent online. Choose Ryan or Aiden under Me.
- Each clip was checked by speech recognition against its text.
- To change a line: edit `engine/.../Voice.kt`, run the engine tests (they write `engine/build/voice.tsv`), record the new lines and put them in `app/src/main/assets/<coach>/voice/`.

**Look**
- Typefaces Barlow Condensed Black Italic and Barlow, slanted shapes, rubber gym-floor background, colour photos and 11 short silent video loops.
- The week is a barbell: each trained day adds a pair of competition plates.

**Not tested on a real phone:** the step sensor in your pocket, and how the voice sounds through your phone speaker.

## Version 1.5 (27 December 2026)

**Steps.** In 1.4 the walk filter recognised only about 55 % of walking with the phone held in the hand, and threw doubtful steps away.
- The filter was refitted on 22 recordings of hand-held walking. Replayed through the app's own code, 98 % of those steps count with the screen on and 99 % with it off. Pocket walking, jogging and stairs: 99 to 100 %.
- Doubtful steps are now kept aside and counted once the walk proves steady. Late or bunched reports from the step chip are accepted.
- The price: lively, rhythmic hand movement can count as steps more often than in 1.4.
- Me > Steps and maps has a switch "Ignore a phone that is only moved". Off means every step the phone reports counts. The phone's own number is shown when it is higher.
- Steps, quests and plan start fresh at midnight, also while the app stays open, and in the notification.

**Full day.** Train + step goal + 2 of 3 quests = Day complete: 80 XP and a prize card, rare or better, epic or better every 7th full day. On recovery days only the steps are needed. Without step counting: train and quests. Stored in the existing `unlock` table (`full:date`, `prize:date`), so no database change.

**Reminders.** Exact alarms instead of WorkManager. Levels Light, Steady (default) and Push me, with times set in `Push` in `FullDay.kt`. Texts follow the day, and a complete day stays quiet. Buttons: Start, 2-minute Spark, Start a walk, In 30 min. They come back after a restart or update.

**Checked:** 144 automatic tests. On a simulated phone: midnight with the app open, reminders at their minute, all buttons, full day from start to prize, update from 1.4 with the streak kept, reminders after a restart, light theme with large text.
**Not checked:** the real step chip, and whether the phone's battery saver delays anything.
