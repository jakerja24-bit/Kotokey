# Publishing KotoKey on Google Play (v0.11.0)

Nothing here has been done for you: no Play Console app, product, price or key exists yet.
Every step is yours to take when you decide to publish. Nothing in KotoKey charges anyone until
the subscription is created and active in Play Console.

## 1. Two builds, two signing keys

| | GitHub build (debug) | Google Play build (release) |
|---|---|---|
| Who it's for | You and testers, as today | Google Play users |
| Signed with | `signing/kotokey-personal-debug.jks` (in the repo, public password) | Your private upload key, from GitHub secrets |
| Premium | Everything unlocked | Sold through Google Play |
| Updates | KotoKey checks GitHub Releases | Google Play (the GitHub check is removed, as Play requires) |
| Output | `KotoKey.apk` on GitHub Releases | `app-release.aab` (upload to Play) and `app-release.apk` (private workflow artifact) |

**Signing-key conflict (can't be avoided safely):** the copy on your phone is signed with the
debug key, whose password is public. Google Play builds are signed with a different, private
key, so **Android won't install the Play version over the GitHub version**. To switch, back up
in Settings → Backup & restore, uninstall, install from Play, and restore the backup. (Using
the public debug key for Play would let anyone sign a fake "update" of your app, so don't.)
GitHub builds keep installing over each other as before.

### Create the upload key and add the secrets

1. On your own computer (never commit the file):
   ```
   keytool -genkeypair -v -keystore kotokey-upload.jks -alias kotokey -keyalg RSA -keysize 4096 -validity 10000
   base64 -w0 kotokey-upload.jks > kotokey-upload.b64     # macOS: base64 -i kotokey-upload.jks
   ```
   Keep `kotokey-upload.jks` and its password somewhere safe and backed up.
   The existing "Generate KotoKey Signing Key" workflow can also make one; decrypt its
   artifact with your `KOTOKEY_KEY_PASSWORD`.
2. GitHub → repository → Settings → Secrets and variables → Actions → New repository secret:
   - `KOTOKEY_RELEASE_KEYSTORE_B64`: the contents of `kotokey-upload.b64`
   - `KOTOKEY_RELEASE_STORE_PASSWORD`: the keystore password
   - `KOTOKEY_RELEASE_KEY_ALIAS`: `kotokey`
   - `KOTOKEY_RELEASE_KEY_PASSWORD`: the key password (same as the store password if you used one)
   - `KOTOKEY_PLAY_LICENSE_KEY`: see step 3 (add it after the app exists in Play Console)
3. Run **Build KotoKey APK** (Actions tab). Download the **KotoKey-Play-release** artifact: it has
   the signed `.aab`, the release `.apk` and the lint report. Without the secrets these are
   built unsigned, and Play won't accept them.
4. In Play Console, use **Play App Signing** (the default). Upload the AAB signed with your upload
   key, and Google signs what users install. If you ever lose the upload key, Play support can
   reset it. The app signing key itself is never in GitHub.

### Version numbers

CI picks the versionCode automatically: one above the newest `build-N` release, or the number in
`app/build.gradle` if that's higher. Play and GitHub builds share the counter, so each upload is
higher than the last.

## 2. Create the app in Play Console

1. Create the app: name "KotoKey", default language, App, Free (Premium is an in-app subscription).
2. Package name: `com.kotokey.ime` (fixed by the first upload; it's the same as today).
3. Upload the first AAB to **Internal testing** and add yourself as a tester.
4. Monetization setup → **Licensing**: copy the Base64 public key into the
   `KOTOKEY_PLAY_LICENSE_KEY` secret and rebuild. Without it, the Play build can't verify
   purchases and **won't unlock Premium**. That's deliberate: it fails safe.

## 3. Create the subscription

Monetize → Products → Subscriptions → Create subscription:

- **Product ID:** `kotokey_premium` (it can't be changed later). Name: "KotoKey Premium".
- **Base plan 1:** ID `monthly`, auto-renewing, billing period 1 month, price **US$2.99**.
  Let Play Console convert it to other countries, or set local prices yourself.
- **Base plan 2:** ID `annual`, auto-renewing, billing period 1 year, price **US$19.99**. Tag it
  "Best value" if you want the tag in Play too; the app shows the badge itself and works out the
  saving from the real local prices (about 44% at these prices).
- **No offers:** don't create free trials or introductory offers. The app ignores offers anyway
  and shows only the two base plans.
- **Grace period:** turn it on (e.g. 7 days) so a failed card doesn't cut Premium off at once.
  **Account hold:** leave it on (Play's default). The app follows what Play reports. During
  account hold, Play doesn't list the subscription, so Premium switches off until the payment is
  fixed, and "Manage subscription" opens the place to fix it.
- Activate both base plans.

## 4. Test purchases (no real money)

1. Play Console → Settings → **License testing**: add your Google account.
2. Install from the internal testing link (not the GitHub APK).
3. KotoKey → Premium: check that both prices show in your currency, buy monthly with a test
   card, check that Premium unlocks, and that Restore purchases works after you reinstall.
4. Test cards in the Play sheet can simulate "slow card" (pending), declined (fails), and
   renewals every few minutes. Cancel in Play and confirm Premium stays until the test period
   ends. Refund from Order management and confirm Premium switches off at the next check.
5. Turn on airplane mode: Premium should stay for up to 7 days without a check.

## 5. Stronger purchase verification (recommended, needs a server)

The app checks Google Play's signature on each purchase on the phone and keeps a
Keystore-sealed record. That stops casual tampering, but a rooted, patched phone could get
around it. The robust way needs a small server, which isn't part of this release:

- Real-time developer notifications (Pub/Sub) for renewals, holds, refunds and revocations.
- The server checks each purchase token with the Google Play Developer API
  (`purchases.subscriptionsv2.get`) using a service account. **The service-account key lives
  only on the server, never in the app or the repository.**
- Acknowledging on the server is also possible. Today the app acknowledges after verifying.

## 6. Other Play Console forms

- **Data safety:** answers in `docs/DATA_SAFETY.md`.
- **Privacy policy URL:** host `docs/PRIVACY_POLICY.md` at a stable public URL (the app links
  to it on the `main` branch, so merge this branch first, or turn on GitHub Pages).
- **Accessibility API declaration:** for the floating translator (see DATA_SAFETY.md).
- **Store listing:** text in `docs/STORE_LISTING.md`; you need screenshots and a feature graphic.
- **Content rating** questionnaire, **target audience** (13+), **ads**: none.
