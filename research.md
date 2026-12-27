# RepStandard: product research and how to build an app like it

Researched 26 December 2026.

**How to read this.** Each claim carries one of three labels where it matters:

- **Confirmed**: stated by RepStandard, or visible in its site code, store listings or screenshots.
- **Inferred**: my deduction from that evidence.
- **Proposed**: my own design for our version. It is not how RepStandard does it.

**What I did not do.** I did not install the app, take a workout, sign up, or decompile it. App behaviour below comes from store listings, 21 store and website screenshots, the site's code, legal pages and the maker's replies on Product Hunt. Section 14 lists what still needs hands-on checking.

---

## 1. Summary

- **What it is.** A phone app for bodyweight training. You lean the phone against something, stand sideways, and the camera counts push-ups, squats and sit-ups and times planks. It wraps that in a daily plan, XP, 20 ranks, achievements and streaks.
- **How the core works.** Google MediaPipe pose detection runs on the phone and finds the body's joints in each camera frame. App logic turns joint positions into reps. No video is uploaded.
- **The website is only marketing.** The one interactive part is a rank calculator. The product is the mobile app.
- **Business.** Free download with a subscription. US iOS prices run from $6.99 to $11.99 monthly and $19.99 to $39.99 yearly.
- **Traction.** Launched July 2026. 10K+ Android downloads; 3.2 stars from 21 ratings on the US App Store.
- **The hard part** is not detecting a body, which is free and off the shelf. It is counting reps correctly: no phantom reps while getting into position, no missed real ones. The maker says the same.
- **Recommendation for us.** Prove the rep counter first, then build one cross-platform app (React Native with Expo) with a small native camera and pose module, a Supabase backend and RevenueCat for subscriptions. Start on Android, because this computer runs Windows and iOS builds need a Mac or a cloud build service.
- **Do not clone the brand.** Mechanics can be reused; the name, rank names and descriptions, artwork, text and music should be our own.

---

## 2. Company and timeline

| Item | Detail |
|---|---|
| Operator | Duomenų vizija, MB, a small company in Vilnius, Lithuania |
| Public maker | Edvinas, plus one unnamed co-builder |
| Build time | About 6 months, according to the maker |
| iOS bundle ID | `app.repstandard.ios`, requires iOS 17.6+, iPhone only, 323 MB |
| Android package | `app.repstandard.android` |

| Date (2026) | Event |
|---|---|
| 3 Jul | iOS 1.0 |
| 8 Jul | 1.0.1: better push-up counting accuracy, smoother sign-up |
| 10 Jul | Product Hunt launch, #13 of the day, roughly 94-103 upvotes depending on the page |
| 22 Jul | 1.0.2: adds the ad-tracking permission prompt |
| 5 Aug, 29 Sep | 1.0.3 and 1.0.4: fixes and performance |
| 12 Nov | 1.1.0: weekly challenge, population comparison, 12 real-world fitness tests, new XP screen, camera trial and max test inside onboarding, choice of coach voice |
| 13 Nov | 1.1.1: shorter setup, where you just enter your current maxes |
| 20 Nov | iOS 1.1.2 (current) |
| 29 Nov | Latest Android update, fixing a sign-in bug |

Two lessons in this history: accuracy needed a fix within a week of launch, and onboarding was shortened one day after a release that added camera steps to it. The second suggests the longer onboarding lost people (inferred).

---

## 3. The website

### Structure

One long landing page plus `/privacy`, `/terms` and `/delete-account`. Sections in order:

1. Hero: "Your phone counts every rep", store buttons, Product Hunt badge
2. Stat strip: 20 ranks, 50+ achievements, 0 equipment
3. How it works, in three steps, with an uncut demo video
4. Feature cards with real screenshots
5. The full 20-rank ladder
6. "Your standard" rank calculator
7. Testimonials
8. FAQ
9. Final call to action and footer

### How it is built (confirmed from source)

- Hand-written static HTML, one CSS file and one plain JavaScript file. No framework.
- Served through Cloudflare, with a strict security policy (`script-src 'self'`).
- The YouTube video loads only after a click, so no third-party cookies load before that.
- `/get?src=...` is a smart download link: it sends phones to the right store and records an anonymous click with its source. Desktop visitors go to the homepage.
- Store links carry campaign tags for the hero, bottom call to action and footer, so installs can be attributed.
- Structured data (`SoftwareApplication`) for search engines.
- Cloudflare's analytics script is currently blocked by the site's own security policy, so that analytics is not running.

### The calculator

You enter your max for the four movements. It returns the highest rank where **all four** requirements are met, then shows the gap to the next rank as pills such as "+4 push-ups". One weak movement holds you back. The result is drawn as a "Fitness Passport" card with a button to claim the rank in the app.

This is the cleverest part of the site: useful without installing, personal, and it ends in a download prompt.

### Design language

| Token | Value |
|---|---|
| Cream background | `#F5F0EB` |
| Ink | `#0E0E0E` |
| Lime accent | `#D9F26B` |
| Push-ups | `#ED7E55` (orange) |
| Squats | `#34B891` (green) |
| Sit-ups | `#6D62C9` (purple) |
| Plank | `#D8902F` (amber) |

System fonts at very heavy weights, tight letter spacing, white rounded cards, black pill buttons. Each exercise keeps its colour everywhere, including the camera controls, so you know the current exercise from across the room.

### Audience and tone

Aimed at young men: "Most men never hit twenty clean push-ups", with ranks such as Gigachad and Sigma. This makes it memorable and shareable on short video, but largely ignores women and older users. That is an opening for a competitor.

---

## 4. How the app works

### 4.1 Main navigation

Four tabs: **Home, Progress, Program, Profile**.

### 4.2 First run (partly inferred)

1. Welcome and sign-in with email, Apple or Google
2. Questions on fitness level, goals, height and weight
3. Current maxes: typed in, or tested with the camera
4. Plan generated
5. Subscription offer
6. Home

The listed products include "Welcome Offer" and "Final Offer" annual plans, which suggests a discount appears when someone declines the first price. The exact order and which features are free are unconfirmed.

### 4.3 Home

- Week strip with completed days, and a streak counter
- Today's workout: day number, format, duration and sets, with a large Start button
- Weekly challenge progress
- Current rank and XP to the next rank
- Rest days available, for example "1 available, next in 4 workouts"
- "Mentor" card with a motivational quote

### 4.4 Camera workout (the core)

What the screen shows:

- Full-screen camera with a white skeleton drawn on shoulders, elbows, wrists, hips, knees and ankles
- A huge rep count against target, for example "9/12", readable from the floor
- Set number and exercise name
- Four buttons: quit, finish set, sound, flip camera
- A thin progress bar along the bottom

What you hear: rep counts, form and pace cues, set announcements, a choice of two coach voices, and music that builds during sets and eases during rest.

What the site says is checked:

| Exercise | Check |
|---|---|
| Push-up | Elbow angle and chest depth |
| Squat | Hip crease below the knee |
| Sit-up | Full torso travel in both directions |
| Plank | Time held; the clock stops when form breaks |

Useful details from the maker:

- Users are told to stand side-on for the best view.
- Sit-ups were the hardest to detect, because technique and range vary so much.
- The biggest counting problem was false reps while a user gets into position.
- Heavy movement in the background can confuse it.
- Older iPhones get somewhat hot after a while. Testing covered iPhone 13 to 17 Pro.
- A sound marks each good rep, so silence tells you a rep did not count.
- Questions about dim lighting went unanswered.

Rep counts appear to be accepted or ignored, with voice cues. I saw no evidence of a per-rep form score.

### 4.5 Program

- Workouts last 7, 14 or 21 minutes, built from your max test.
- Formats seen or named: **Ladder Up**, **Fixed Sets**, **Alternated Fixed Sets**, and intervals.
- Weeks are generated as you progress; future weeks are listed but locked to your progress.

Real examples from screenshots:

| Workout | Contents |
|---|---|
| Fixed Sets, 21 min | Push-ups 4x14, squats 4x18, sit-ups 30 |
| Alternated Fixed Sets, 21 min | Squats 7x8, push-ups 7x8, plank 2:00 |
| Ladder, 14 min 22 s | Squats and push-ups at 8, 9, 10, 11, 12, 13 |

The screenshot account has a push-up max of 26, so 4x14 is about 54% of max per set and 7x8 about 31%. That is a sensible sub-maximal approach. These may be demo accounts, so treat the ratios as hints.

### 4.6 XP, ranks and achievements

- XP comes from workouts, achievements (+200 and +250 seen) and weekly challenges.
- After a workout: XP total, challenge progress, achievements unlocked, then rank progress.
- Examples: "First Hundred" (100 lifetime push-ups), "Five Hundred" (500 lifetime squats), "On the Board" (first Bronze).
- The store says 64 achievements; the site says 50+; screenshots show 50.

**An important contradiction.** The website says each rank has a hard requirement in all four movements and is not given for showing up. The app's screens show ranks advancing by **XP**. One screenshot shows rank *Solid* with maxes of 26 push-ups, 33 sit-ups and 42 squats, but the site's table requires 36, 45 and 60 for Solid. By that table the account would only be *Standard*, four ranks lower, because Focused needs 45 squats. So either ranks are XP-driven in the app, or the screenshot data is not real.

XP thresholds, read from screenshots or estimated from progress bars:

| Rank | Total XP to reach | Source |
|---|---|---|
| Boar | ~480 | Estimated from bar |
| Wolf | 812 | Shown |
| Standard | ~1,320 | Estimated from bar |
| Focused | 2,077 | Shown |
| Solid | ~7,500 | Estimated from bar |
| Stoic | 11,330 | Shown |

Each rank costs roughly 1.5 to 1.7 times the previous total, a normal exponential game curve.

### 4.7 The 20-rank table (published in the site's code)

| # | Rank | Tier | Claimed percentile | Push-ups | Squats | Sit-ups | Plank |
|---|---|---|---|---|---|---|---|
| 1 | Sheep | No Standard | Top 99% | 3 | 10 | 5 | 0:15 |
| 2 | Stray | No Standard | 97% | 5 | 15 | 8 | 0:20 |
| 3 | Cub | No Standard | 92% | 10 | 25 | 15 | 0:30 |
| 4 | Boar | No Standard | 85% | 13 | 30 | 18 | 0:40 |
| 5 | Wolf | No Standard | 75% | 16 | 35 | 22 | 0:50 |
| 6 | Standard | Building | 60% | 20 | 40 | 26 | 1:00 |
| 7 | Focused | Building | 45% | 24 | 45 | 30 | 1:15 |
| 8 | Locked | Building | 35% | 28 | 50 | 35 | 1:30 |
| 9 | Committed | Building | 25% | 32 | 55 | 40 | 1:45 |
| 10 | Solid | Building | 18% | 36 | 60 | 45 | 2:00 |
| 11 | Stoic | Proven | 12% | 40 | 65 | 50 | 2:15 |
| 12 | Grinder | Proven | 8% | 44 | 70 | 55 | 2:30 |
| 13 | Soldier | Proven | 5% | 52 | 80 | 60 | 3:00 |
| 14 | Savage | Proven | 3.5% | 56 | 85 | 70 | 3:15 |
| 15 | Based | Proven | 2.5% | 60 | 90 | 75 | 3:30 |
| 16 | Monk Mode | Elite | 1.8% | 65 | 95 | 80 | 3:45 |
| 17 | GOAT | Elite | 1.2% | 70 | 100 | 85 | 4:00 |
| 18 | Gigachad | Elite | 0.7% | 80 | 110 | 95 | 4:30 |
| 19 | Final Boss | Elite | 0.1% | 85 | 115 | 100 | 4:45 |
| 20 | Sigma | Elite | 0.01% | 90 | 120 | 110 | 5:00 |

The site calls these percentiles its own benchmark for adult men. They should not be treated as science.

### 4.8 Progress and social features

- **Personal bests**, marked *verified* (counted by camera) or *unverified* (typed in). A simple idea that makes numbers trustworthy.
- **Where you stand**: a bell curve against published norms by age and sex.
- **Real-world standards**: 12 fitness tests (Army, Navy, Marines, FBI, police and others), bodyweight events only.
- **Weekly challenge**: one exercise each Monday with Bronze, Silver and Gold targets based on your best. Example: 50, 100 and 150 push-ups. Gold gives a mystery reward.
- **Fitness Passport**: a shareable card with photo, rank, bests and lifetime reps.
- **Certificate** of personal best, daily rep charts, and a custom workout builder with rests and saved templates.
- **Rest days** are earned by training and protect the streak.
- I found no friends, leaderboard, Apple Health, watch or widget feature advertised.

---

## 5. Their technology

| Layer | Technology | Evidence |
|---|---|---|
| Pose detection | Google MediaPipe, on-device | Privacy policy |
| iOS app | Native Swift | Site code refers to `AppTheme.swift` and `RepsRecognition/Data/ranks.json` |
| Android app | Unknown; screens closely match iOS | Not determinable without inspecting the app |
| Accounts and database | Supabase | Privacy policy, Product Hunt |
| Subscriptions | RevenueCat over Apple and Google billing | Privacy policy |
| Analytics and crashes | Firebase Analytics, Crashlytics, BigQuery | Privacy policy |
| Ad measurement | Meta, only with permission | Privacy policy |
| Experiments | Onboarding and pricing variations | Privacy policy |
| Website | Static files on Cloudflare | Response headers, source |

**What leaves the phone:** account details, workout counts, maxes, body measurements, analytics and purchase status. **What does not:** video, images and joint positions.

The backend is deliberately simple. All expensive AI work happens on the user's phone, so server cost per user is tiny.

---

## 6. Business and reception

### Prices (US App Store)

| Product | Price |
|---|---|
| Monthly | $6.99 |
| Premium Monthly | $11.99 |
| Annual, including a free-trial version | $34.99 |
| Premium Annual | $39.99 |
| Annual Welcome Offer | $24.99 |
| Annual Final Offer / Premium Offer | $19.99 |

Google Play shows $6.99 to $39.99 per item. The duplicate prices fit with price testing.

### Reception

- App Store (US): 3.2 stars, 21 ratings. Visible reviews praise the game feel and time-efficiency. One complains the subscription is expensive; one asks for meal planning.
- Google Play: 10K+ downloads; I found no rating shown on the page.
- The website's six testimonials do not link to any source, so I cannot verify them.

### Growth channels

TikTok, Instagram, YouTube, X, Facebook, Product Hunt, and Meta ads. The skeleton overlay and big counter make good short videos by themselves.

---

## 7. Competitors

A sample from the App Store. The category is crowded and mostly small.

| App | Focus | US pricing listed | Rating (count) |
|---|---|---|---|
| RepStandard | 4 moves, plan, ranks | $6.99-$11.99/mo, $19.99-$39.99/yr | 3.2 (21) |
| RepSquad | Friends, private groups, A/B/C form grades | $6.99/mo, $29.99/yr, $59.99 lifetime | 3.7 (3) |
| Repito | Push-ups and squats only | $5.99, $19.99/yr | 4.7 (3) |
| Setshot | Count burned into your workout video | $2.99, $22.99/yr | Not seen |
| Pushup AI | Push-ups with voice coaching | $9.99/mo, $49.99/yr | 2.0 (1) |
| Push Up Counter | Push-ups | $4.99 once | 4.7 (7) |

**What this means**

- Camera counting alone is no longer special. Many apps have it.
- No app in this sample has many ratings. The market is unproven or still open.
- RepStandard stands out through its game layer and identity, not its detection.

### Gaps we could use

1. A tone that works for everyone, with fair standards by age and sex
2. Easier starting points: knee or incline push-ups, for people who cannot do three push-ups
3. Clear camera setup help and warnings for poor light or angle
4. Friends and small groups
5. A genuinely useful free tier, since price is a visible complaint
6. Ranks that honestly mean what they claim
7. More movements, such as lunges, pull-ups and burpees
8. Explaining *why* a rep did not count

---

## 8. How rep counting works, and how to build it

This section is **proposed**. RepStandard has not published its algorithm.

### 8.1 Pipeline

```
Camera frame
  -> pose model (33 body points with a visibility score)
  -> pick the side facing the camera
  -> smooth the points
  -> calculate angles and body position
  -> check the user is in the right starting position
  -> state machine: up -> going down -> bottom -> going up -> count
  -> sound, voice, screen and saved result
```

### 8.2 Choosing the pose model

| Option | Platforms | Points | Notes |
|---|---|---|---|
| **MediaPipe Pose Landmarker** | iOS, Android, web | 33 | Recommended. Apache 2.0 licence, same model everywhere |
| ML Kit Pose | iOS, Android | 33 | Easier to add; same BlazePose research underneath |
| Apple Vision | iOS only | Fewer | No app-size cost, but Android would need a second engine |
| MoveNet | Via LiteRT | 17 | Fast, but no foot points beyond ankles |
| YOLO pose (Ultralytics) | Export needed | 17 | AGPL-3.0: a problem for a closed app without a paid licence |

Google's published numbers, which are old and from its own tests, so use them for relative comparison only:

| Model | Pixel 3 (GPU) | Accuracy on workout images (PCK@0.2) |
|---|---|---|
| Lite | 20 ms | 93.5 |
| Full | 25 ms | 95.7 |
| Heavy | 53 ms | 97.5 |
| Apple Vision | Not listed | 88.6 |

Start with **Full**, fall back to **Lite** on slow or hot phones. Live-stream mode drops frames when busy, so the count stays current.

### 8.3 Counting rules

Angle at joint B between points A and C:

```
angle = acos( dot(A-B, C-B) / (|A-B| * |C-B|) )
```

Starting values to tune against real footage. These are my estimates, not RepStandard's:

| Exercise | Main signal | Bottom | Top | Extra checks |
|---|---|---|---|---|
| Push-up | Elbow angle | below ~90° | above ~155° | Body roughly horizontal; shoulder-hip-ankle straight; shoulder actually drops |
| Squat | Knee angle and hip height | Hip level with or below knee | Knee above ~160° | Feet still; torso upright at the top |
| Sit-up | Torso angle to the floor | below ~20° | above ~60-70° | Knees bent; hips stay put |
| Plank | Shoulder-hip-ankle line | n/a | within ~15-20° of straight | Body horizontal, off the floor; short grace period before the clock stops |

### 8.4 State machine

```
NOT_READY -> READY   correct position held ~0.7 s, key joints visible
READY     -> DOWN    angle passes the bottom threshold
DOWN      -> COUNT   angle returns past the top threshold
COUNT     -> READY   play sound, save rep
any state -> PAUSED  body lost or position broken for ~1 s
```

Protections that decide whether it feels accurate:

- **Two separate thresholds** for down and up, so jitter near one line cannot create extra reps. Google's own sample does this.
- **A ready gate**, so getting into position never counts. This is the exact problem the maker described.
- **Minimum rep time**, about 0.4 to 0.5 s.
- **Smoothing** with a One Euro filter, which cuts jitter without adding much delay.
- **Visibility check**, ignoring joints the model is unsure of.
- **Person lock**, following the same body so passers-by do not count.
- **Partial-rep detection**: if someone rises without reaching depth, say "lower" and do not count.
- **Time-based logic**, not frame-based, so slow phones behave the same.

A trained classifier is an alternative: Google describes a nearest-neighbour method needing a few hundred sample images per position. Begin with rules. They are easier to debug and explain. Consider a classifier for sit-ups if rules fall short.

### 8.5 Proving accuracy

Build a test set of videos before the rest of the app:

- Different people, body types, clothing, lighting, distances, angles and phones
- Good reps, half reps, pauses, getting in and out of position, people walking behind
- Each video labelled by hand with its true count

Store the extracted joint data and replay it through the counter on every code change. Proposed targets before launch:

| Measure | Target |
|---|---|
| Sets with an exact count, good conditions | 95% or more |
| Sets within one rep | 99% or more |
| Phantom reps while setting up | Near zero |
| Delay from rep to sound | Under 200 ms |
| Long session on a mid-range phone | 21 minutes without severe heating |

Get consent from anyone filmed.

---

## 9. Recommended build

### 9.1 App framework

| Option | For | Against |
|---|---|---|
| **React Native + Expo** | One codebase; cloud iOS builds, so no Mac needed to begin; web skills carry over | Camera and pose need native code |
| Flutter | One codebase; excellent custom graphics | Dart; same native camera work; still needs a Mac or cloud build for iOS |
| Swift + Kotlin | Best camera performance; what RepStandard uses on iOS | Two apps to build and maintain; needs a Mac |
| Web app | Works on Windows today; ideal prototype | Weaker performance, notifications and store presence |

**Recommendation: React Native with Expo**, with pose detection kept in a small native module (Kotlin and Swift). Native code handles camera, model and skeleton drawing; only joint data crosses to the TypeScript rep engine.

Community packages such as `react-native-mediapipe-posedetection` (version 0.4.0) already wrap MediaPipe. They are useful for a prototype but young, and iOS build problems are widely reported. Expect to maintain our own version. This app cannot run inside the standard Expo Go app; it needs a custom development build.

If the framework proves too slow on mid-range Android phones, move the rep engine into native code. That is why the prototype must test this first.

### 9.2 Full stack

| Need | Choice |
|---|---|
| App | React Native, Expo, TypeScript |
| Camera | VisionCamera, or CameraX and AVFoundation in our module |
| Pose | MediaPipe Pose Landmarker |
| Local storage | SQLite; workouts must work offline, then sync |
| Accounts and database | Supabase with row-level security |
| Subscriptions | RevenueCat |
| Analytics | PostHog or Firebase |
| Crash reports | Sentry or Crashlytics |
| Notifications | Local reminders first, push later |
| Voice | Pre-recorded or licensed AI voice clips stored in the app |
| Website | Static site on Cloudflare with a rank calculator and smart download link |

### 9.3 Structure

```
apps/mobile          screens, navigation, camera workout
apps/web             landing page, calculator, legal pages
packages/rep-engine  angles, filters, state machines (no UI)
packages/training    plan generator, XP, ranks, achievements
native/pose          Kotlin and Swift camera and pose module
supabase             database schema and server functions
test-data            labelled joint recordings
```

Keeping `rep-engine` separate means the web prototype, the mobile app and the automated tests all use the same counting code.

### 9.4 Data model

| Table | Main fields |
|---|---|
| profiles | id, name, birth year, sex, height, weight, goal, minutes per day |
| max_tests | user, exercise, value, verified, date |
| programs, program_days | user, week, day, format, prescription, status |
| workouts | user, start, end, source (plan, custom, challenge) |
| workout_sets | workout, exercise, target, completed, duration, counted by camera or by hand |
| xp_events | user, amount, reason, reference |
| achievements | user, achievement, date |
| streaks, rest_days | user, current streak, rest days available |
| weekly_challenges | week, exercise, user targets, progress, medal |
| subscriptions | user, status, plan, expiry (from RevenueCat) |

Record XP as individual events rather than one running total. It prevents double awards after offline sync and allows recalculation. If leaderboards arrive later, check totals on the server.

### 9.5 Plan generator (proposed)

No AI model is needed. Simple rules are cheaper, predictable and safer:

- Store a working max per exercise.
- Fixed sets: 4 sets at 50-60% of max.
- Alternating sets: 6-8 sets at 30-35%.
- Ladder: climb in steps around 30-50%.
- Fill 7, 14 or 21 minutes using estimated seconds per rep plus rest.
- All targets met twice: raise working max 3-5%.
- Clearly missed: lower it about 5%.
- Suggest a new max test every 2-4 weeks.
- Include rest days and a "too hard / too easy" button.
- Have a qualified trainer review the rules before launch.

### 9.6 XP and ranks (proposed)

Keep two separate things, avoiding RepStandard's contradiction:

- **Level**, from XP, rewards showing up. Curve: about `100 x level^1.6`.
- **Rank**, from camera-verified maxes, rewards ability, adjusted for age and sex.

---

## 10. Build plan

| Phase | Work | Finished when |
|---|---|---|
| **0. Prototype** | Web page using MediaPipe, counting push-ups and squats through a webcam or phone browser | Counts are right on our own test videos |
| **1. Phone proof** | Android build with native pose module and skeleton overlay | Smooth and accurate on one mid-range Android phone |
| **2. MVP** | Section 11 list | Strangers complete workouts without help |
| **3. Closed test** | Android testers, iOS TestFlight, accuracy fixes | Accuracy and retention targets met |
| **4. Launch** | Subscription, store pages, website, legal | Live in both stores |
| **5. Growth** | Challenges, norms, fitness tests, passport, friends | Driven by user data |

**Phase 0 decides everything.** If counting is not trustworthy, no amount of ranks or design will help.

For scale: RepStandard's two makers took about 6 months for their iOS version. One fixed wait applies to Android: personal Google Play accounts created after 13 November 2023 must run a closed test with at least 12 testers for 14 continuous days before release.

---

## 11. MVP scope

**Include**

- Push-ups, squats, sit-ups and plank by camera
- Camera setup guide with "step back" and "turn sideways" prompts
- Voice counting and a sound for each good rep
- Max test, and manual entry as an alternative
- Adaptive daily plan at 7, 14 or 21 minutes
- XP, levels, ranks, about 15 achievements, streaks and rest days
- Progress charts and personal bests
- Offline workouts and manual correction of a wrong count
- Accounts, account deletion, subscription, reminders

**Leave for later**

- Real-world fitness tests, population norms, weekly challenges
- Friends and leaderboards
- Adaptive music, multiple voices
- Watch app, widgets, Apple Health and Health Connect
- Nutrition

---

## 12. Costs

| Item | Cost |
|---|---|
| Apple Developer Program | $99 per year |
| Google Play developer account | $25 once |
| Supabase | Free tier covers 50,000 monthly users, but pauses inactive projects; Pro from $25/month |
| RevenueCat | Free up to $2,500 monthly tracked revenue, then 1% |
| Expo cloud builds | Free tier listed with 15 Android and 15 iOS builds; confirm current limits |
| MediaPipe | Free |
| Apple commission | 15% for small businesses that qualify (under $1M a year) |
| Hosting for website | Free or near free |
| Also budget for | Domain, test phones, voice clips, artwork, legal review, advertising |

The Apple and Google account fees are from general knowledge; I did not re-check them today. The largest real cost is likely to be finding users, not running servers.

---

## 13. Legal, privacy and risks

### Legal and store rules

- **Copying.** RepStandard's terms claim its content, design and trademarks and forbid reverse engineering. Build from our own ideas, code, names and art.
- **Advertising.** Apple bars using health and fitness data for advertising. Do not send workout data to ad networks.
- **Login.** If we offer Google sign-in on iOS, Apple requires an equivalent privacy-friendly option; Sign in with Apple covers it.
- **Account deletion** must be possible inside the app.
- **Privacy law.** Fitness and body data can count as health data under GDPR, so get explicit consent, and offer export and deletion. If we launch in India, review the DPDP Act too.
- **Government tests.** If added, use official current standards, date them, and state there is no affiliation. RepStandard does this on Google Play. US military standards have been changing, so they need upkeep.
- **Population norms.** Get original data and check usage rights. Women's push-up norms often use the knee position, so they cannot be compared directly with men's.
- **Safety.** Add a medical disclaimer, warm-up guidance and an easy stop.

I am not a lawyer; have the legal pages reviewed before launch.

### Main risks

| Risk | Response |
|---|---|
| Wrong counts destroy trust | Test set, accuracy targets, manual correction |
| Heat and battery drain | Cap at 15-24 frames per second, use the Lite model, stop detection during rest |
| Weak Android phones | Set a minimum device level, test on cheap phones early |
| Poor camera setup | Live guidance before the first set |
| People quit within weeks | Short sessions, rest-day protection, gentle reminders |
| Crowded market | Pick one clear audience and difference |
| Subscription resistance | Real free tier, clear price, possible lifetime option |

---

## 14. Open questions

**Check by using the real app** (needs a phone and an account)

1. What exactly is free, and when does the paywall appear?
2. Trial length, and the order of discount offers
3. Real accuracy in dim light, bad angles, and with half reps
4. Whether ranks move by XP, by maxes, or both
5. How the plan changes after a good or bad workout
6. Which 12 fitness tests are included, and their standards
7. What happens when the camera loses you mid-set

**Decisions for you**

1. Who is it for: the same young male audience, or a wider one?
2. What makes ours different? My suggestion: beginner-friendly progressions, honest ranks and small friend groups.
3. Android first, or both stores together?
4. Business or learning project? That sets how much of sections 6, 12 and 13 applies.
5. Which country first? It affects price, language and privacy law.

---

## 15. Sources

**RepStandard**

- Website, `app.js`, `styles.css`: https://repstandard.com/
- Privacy: https://repstandard.com/privacy
- Terms: https://repstandard.com/terms
- Account deletion: https://repstandard.com/delete-account
- App Store: https://apps.apple.com/us/app/repstandard-home-workouts/id6761927539
- Google Play: https://play.google.com/store/apps/details?id=app.repstandard.android
- Product Hunt: https://www.producthunt.com/products/repstandard
- Launch statistics: https://www.hunted.space/dashboard/repstandard

**Technology**

- MediaPipe Pose Landmarker: https://developers.google.com/edge/mediapipe/solutions/vision/pose_landmarker
- MediaPipe repository and licence: https://github.com/google-ai-edge/mediapipe
- Pose benchmarks (mirror of older MediaPipe docs): https://chuoling.github.io/mediapipe/solutions/pose.html
- Rep counting method (same mirror): https://chuoling.github.io/mediapipe/solutions/pose_classification.html
- ML Kit pose classification: https://developers.google.com/ml-kit/vision/pose-detection/classifying-poses
- React Native wrapper: https://www.npmjs.com/package/react-native-mediapipe-posedetection
- Ultralytics licence: https://github.com/ultralytics/ultralytics

**Business and rules**

- Apple review guidelines: https://developer.apple.com/app-store/review/guidelines/
- Apple Small Business Program: https://developer.apple.com/app-store/small-business-program/
- Google Play testing rule: https://support.google.com/googleplay/android-developer/answer/14151465
- RevenueCat pricing: https://www.revenuecat.com/pricing
- Supabase pricing: https://supabase.com/pricing
- Expo pricing: https://expo.dev/pricing
- Push-up norms and their limits: https://fitnessnorms.pages.dev/strength/push-ups/
- US Army fitness test: https://www.army.mil/aft/

**Competitors**

- RepSquad: https://apps.apple.com/app/id6756504196
- Repito: https://apps.apple.com/us/app/-/id6761841062
- Setshot: https://apps.apple.com/us/app/setshot/id6763389335
- Pushup AI: https://apps.apple.com/us/app/id6757660469
- Push Up Counter: https://apps.apple.com/app/id6758037844
