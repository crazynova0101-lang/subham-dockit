# DocKit ko Play Store par kaise daalein (step by step)

> **Play Console mein upload karne wali file (aapki private key se signed):**
> https://github.com/crazynova0101-lang/subham-dockit/releases/tag/play-upload → `DocKit-play.aab`
>
> Har build ki latest files: https://github.com/crazynova0101-lang/subham-dockit/releases/tag/latest
> * `DocKit.apk` → seedha phone mein install / Samsung Galaxy Store ke liye
> * `DocKit.aab` → GitHub secrets na hon to debug key se signed hoti hai, ise Play par **mat** daalna

## Sirf aap kar sakte ho (aapki pehchaan / paisa / phone chahiye)
* Play Console account ($25 fees + ID verification)
* AdMob account (bank + PAN)
* 12 testers (Gmail IDs) jodna
* Phone se app ke screenshots lena

---

## 0. Signing key (sabse zaroori)
* `dockit-upload.jks` file aur uska password (`dockit-upload-key-info.txt`) **Google Drive + pendrive** dono jagah safe rakho. Kisi ko mat do, GitHub par public mat karo.
* Har naye update ke liye AAB is key se sign karni hoti hai. Do tareeke:
  1. **Aasan:** naye Claude session mein `dockit-upload.jks` + password do aur bolo "AAB sign karke play-upload release par daal do" – `tools/sign-aab.sh` yahi karta hai.
  2. **Automatic (optional):** GitHub → repo → **Settings → Secrets and variables → Actions → Secrets** mein yeh 4 secrets daal do, phir har build apne aap sign hoga:
  | Secret | Value |
  |---|---|
  | `KEYSTORE_BASE64` | `.jks` file ka base64 text |
  | `KEYSTORE_PASSWORD` | store password |
  | `KEY_PASSWORD` | key password |
  | `KEY_ALIAS` | `upload` |
* Secrets na hon to CI public debug key se sign karta hai (Play Store par woh nahi chalega).
* Key kho gayi? Play App Signing on hai to Play Console → *App integrity* se "upload key reset" ki request kar sakte ho.

## 1. Google Play Console account
1. https://play.google.com/console → Google account se sign up.
2. Account type **Personal** chuno, $25 (ek baar) fees bharo.
3. Identity verification (Aadhaar/PAN/Passport jaisa ID) aur phone/email verify karo. 1–3 din lag sakte hain.
4. Android phone par **Play Console app** se device verification bhi maanga ja sakta hai.

## 2. App banao
* *Create app* → Name: `DocKit: PDF Maker & Scanner` · Default language: English (India) · App · **Free**.
* ⚠️ Free app baad mein paid nahi ban sakta (in-app purchase se kamai theek hai).

## 3. Store listing (`store/` folder)
* Short + full description: `listing-en.md` (aur Hindi translation `listing-hi.md` → *Manage translations → Hindi*).
* App icon: `graphics/icon-512.png` · Feature graphic: `graphics/feature-graphic-1024x500.png`.
* **Screenshots** (kam se kam 2, behtar 6–8): phone mein app kholo aur screenshot lo – Home, PDF tools, Scanner, Viewer, Recorder, Settings (dark theme wala bhi).
* Category: **Productivity** · Contact email: apna email (Play par public dikhta hai) · Website: `https://github.com/crazynova0101-lang/subham-dockit`
* Privacy policy URL: `https://github.com/crazynova0101-lang/subham-dockit/blob/main/PRIVACY.md`

## 4. App content (Policy section) – kya bharna hai
| Sawal | Jawab |
|---|---|
| Privacy policy | upar wala URL |
| Ads | **Yes, my app contains ads** |
| App access | All functionality available without special access |
| Content rating | Questionnaire bharo → Category *Utility/Productivity*, sab "No" → rating 3+/Everyone |
| Target audience | **13+ / 18+** chuno (children ke liye nahi – warna Families policy lagegi) |
| News app | No |
| Government app | No |
| Financial features | No |
| Health | No |
| **Foreground service permissions** | `FOREGROUND_SERVICE_MEDIA_PROJECTION` + `FOREGROUND_SERVICE_MICROPHONE` → reason: *"Screen recording started by the user"*. Ek 30-sec ka YouTube (unlisted) video link do jisme Record dabana, recording chalna aur notification dikhe. |
| Advertising ID | **Yes** – used for *Advertising or marketing* (AdMob) |

### Data safety form
* Does your app collect or share user data? **Yes** (AdMob ki wajah se)
* Encrypted in transit: **Yes** · Users can request deletion: **No account / data on device** → "No"
* Data types:
  * **Device or other IDs** – Collected + Shared – purpose: *Advertising or marketing, Analytics* – (AdMob)
  * **App activity → App interactions** – Collected – *Advertising, Analytics* (AdMob)
  * **App info and performance → Crash logs, Diagnostics** – Collected – *Analytics* (AdMob SDK)
  * **Approximate location** – Collected + Shared – *Advertising* (AdMob, IP se)
  * **Files and docs** – sirf tab jab user CloudConvert online mode chalaye → "Collected, optional, processed ephemerally, App functionality"
* Photos/videos/audio recording: device par hi rehte hain → collected **nahi** (Google ki definition mein "collected" = phone se bahar bhejna).

## 5. AdMob (kamai)
1. https://admob.google.com → same Google account → sign up, payments (India bank account, PAN) bharo.
2. *Apps → Add app → Android → "Is it listed on a supported app store?"* → abhi **No** (publish hone ke baad link kar dena).
3. 2 ad units banao: **Banner** aur **Interstitial**.
4. GitHub → repo → *Settings → Secrets and variables → Actions → **Variables*** mein daalo:
   | Variable | Example |
   |---|---|
   | `ADMOB_APP_ID` | `ca-app-pub-1234567890123456~1234567890` |
   | `ADMOB_BANNER_ID` | `ca-app-pub-1234567890123456/1111111111` |
   | `ADMOB_INTERSTITIAL_ID` | `ca-app-pub-1234567890123456/2222222222` |
5. *Actions → Android build → Run workflow* se naya build banao. Bina variables ke app Google ke **test ads** dikhata hai (unse paisa nahi milta).
6. ⚠️ Apne hi real ads par kabhi click mat karna – AdMob account ban ho jaata hai. Testing ke liye AdMob → *Settings → Test devices* mein apna phone add karo.
7. App publish hone ke baad `app-ads.txt` AdMob ke kehne par apni website par lagana (optional par recommended).
8. EU users ke liye consent message: AdMob → *Privacy & messaging → GDPR* → message banao aur publish karo (app mein form already laga hai).

## 6. DocKit Pro (ads hatane ka purchase)
1. Play Console → app → *Monetize → Products → **One-time products*** → Create.
2. Product ID: **`dockit_pro`** (bilkul yahi), Name: "DocKit Pro – Remove ads", price: ₹99 (ya jo chaho).
3. Activate karo. Merchant/payments profile pehle banana padega (bank account).
4. Testing: *Settings → License testing* mein apna Gmail daalo → test purchase free hoti hai.

## 7. Testing aur release
1. *Testing → Closed testing* → track banao → `DocKit.aab` upload karo.
2. **12 testers** (Gmail IDs) add karo, unhe opt-in link bhejo. Sabko app install karke **14 din lagatar** rakhna hai.
3. 14 din baad *Dashboard → Apply for production* → kuch sawal (testers ka feedback) → approval (aam taur par kuch din).
4. *Production → Create release* → wahi/naya AAB → Countries: India (+ jo chaho) → Review → **Rollout**.
5. Pehla review 1–7 din le sakta hai.

## 8. Har update kaise karein
* Code push hote hi CI naya `DocKit.aab` banata hai (versionCode apne aap badhta hai).
* Play Console → Production (ya testing) → *Create new release* → naya AAB upload → Rollout.

## 9. Package name
* App ka package name `com.dockit.app` hai. Upload ke waqt "package name already exists" aaye to GitHub *Variables* mein `APP_ID` = kuch unique (jaise `com.yourname.dockit`) daal kar dobara build karo. **Publish hone ke baad package name kabhi nahi badalta.**

## 10. Samsung Galaxy Store (free)
* https://seller.samsungapps.com → free seller account → *Add new application* → `DocKit.apk` upload, wahi description / icon / screenshots / privacy URL.
* Note: Galaxy Store wala APK aur Play Store wala app alag signature ke hote hain, user ek se doosre par update nahi kar sakta.

## Growth tips
* Pehle 50–100 reviews sabse zaroori: dost/parivaar se honest rating maango (fake reviews = ban).
* Title/description mein keywords: *PDF maker, image to PDF, document scanner, merge PDF, compress PDF, screen recorder*.
* WhatsApp/Instagram/YouTube par 30-sec demo video.
* Har user feedback par jaldi update – rating badhti hai.
