# What still blocks publishing KotoKey on Google Play (v0.11.0)

Status after the v0.11.0 work. "You" items need your accounts, decisions or legal details, so
they can't be done from the repository.

## Must do before the first upload

1. **Upload key and GitHub secrets (you).** CI builds the AAB, but unsigned, because the
   `KOTOKEY_RELEASE_*` secrets aren't set. Steps: docs/PLAY_SETUP.md §1.
2. **Google Play developer account and app (you).** Create the app, pay the one-time fee, and
   complete identity verification. A new personal account must also run a **closed test with
   at least 12 testers for 14 days** before it can publish to production (Play's rule for
   personal accounts created since Nov 2023; check what applies to yours).
3. **Payments profile (you):** to sell subscriptions you need a Play merchant/payments profile
   with tax and bank details.
4. **Licence key (you):** after the app exists, put the Base64 licence key in the
   `KOTOKEY_PLAY_LICENSE_KEY` secret and rebuild. Without it, the Play build never unlocks
   Premium (it fails safe).
5. **Create `kotokey_premium`** with the `monthly` (US$2.99) and `annual` (US$19.99) base plans,
   with no offers (§3 of PLAY_SETUP.md). **Not tested at all yet:** prices loading, buying,
   acknowledgement, restore, cancellation, pending, grace period, account hold and refunds have
   only been checked by unit tests of the decision logic and by compiling against Billing
   9.2.1. They need licence-tester purchases on a phone installed from the internal testing
   track (§4).
6. **Public privacy policy and terms URLs.** The app links to `docs/PRIVACY_POLICY.md` and
   `docs/TERMS_OF_SERVICE.md` on the **main** branch, and this work is on
   `claude/inspiring-thompson-5vwy76`, so the links 404 until it's merged (or GitHub Pages is
   set up and the URLs in `Premium.java` are changed).
7. **Legal details in the drafts (you):** developer name, contact email, country, governing
   law and effective date in the privacy policy and terms, plus a review by someone qualified.
8. **Data Safety form (you):** answers in docs/DATA_SAFETY.md. Verify the two "verify" rows
   against Google's current ML Kit and Play Billing data disclosures. Billing 9.2.1 also brings
   Google's data transport library, which reports billing diagnostics to Google.
9. **Accessibility declaration (you):** the floating translator needs Play's Accessibility API
   declaration and a video of the disclosure flow. This is the review step most likely to fail.
   Fallback: ship the Play build without the floating translator (remove the `BubbleService`
   entry from the manifest for release builds). I can do that if you want.
10. **Store listing assets (you):** screenshots (phone, and tablet if offered), a 512×512 icon
    and a 1024×500 feature graphic. Text is in docs/STORE_LISTING.md.
11. **Content rating questionnaire, target audience (13+), ads (none)** in Play Console.
12. **Dictionary packs URL.** DictionaryPacks downloads from the repository's `main` branch, with
    this development branch as a fallback. Merge to main before publishing, and remove the
    branch fallback.

## Should fix (not hard blockers)

- **Real-phone testing of v0.11.0.** Nothing in this release has been run on a phone: Android 16
  back navigation, edge-to-edge insets, the Premium screen in light and dark mode, gating with
  "Preview the free plan", the accessibility disclosure, and incognito no-learning. Unit tests
  (94) and the CI build pass.
- **Natural translation model** (✨ Natural): still unproven on a real phone (the 0.10.5 report
  shows answers being rejected). It's left free and not sold as part of Premium until it works.
- **Server-side purchase verification** (PLAY_SETUP.md §5): on-device signature checks can be
  bypassed on rooted, patched phones. That's acceptable for a launch, but a server with
  real-time developer notifications is stronger.
- **Switching from the GitHub build to the Play build** needs an uninstall (signing-key
  conflict). Back up first in Settings → Backup & restore.
- **Lint:** 0 errors after fixes. 47 "SetTextI18n" warnings (string concatenation in
  `setText`) and other minor warnings remain; none affect behaviour.
- **QA areas from the request that weren't re-measured in this release:** translation
  naturalness (last measured: docs/TRANSLATION_ENGINE.md), autocorrect (docs/AUTOCORRECT.md),
  keystroke latency, battery and offline reliability. These need on-device measurement.
- **R8/minification** is off for release builds (ML Kit and LiteRT use reflection/JNI). Turning
  it on would shrink the app, but needs keep rules and device testing.
