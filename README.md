# PaisaPing

Android app that tells the payer, aloud, about each payment of ₹500 or less they make. Money received is ignored. It reads notifications from UPI and bank
apps, plus bank SMS and bank emails shown by Gmail. No internet permission.

- `PaymentParser.kt` turns message text into a payment. Add a test in `CoreTest.kt` when a bank's wording is missed.
- `Sources.kt` lists the apps that are read.
- `Dedup.kt` merges one payment reported by several apps.
- `Speaker.kt` speaks; `Assistant.kt` understands questions.

Keep `targetSdk` at 36: from 37, Android mutes speech started in the background without a user-started service.

Build: `ANDROID_HOME=/opt/homebrew/share/android-commandlinetools JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home ./gradlew testDebugUnitTest assembleDebug`

Try it: after building, `cp app/build/outputs/apk/debug/app-debug.apk PaisaPing.apk`, then `./try.sh 40 "AUTO RIDE"`.
It starts the `chillar` emulator, opens the app and sends a pretend bank SMS.
