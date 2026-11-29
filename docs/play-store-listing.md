# Play Store listing draft — NewsReader 1.0

Draft only: the owner uploads the signed bundle and publishes the listing. Every statement below is
taken from the shipped code (see `docs/privacy-policy.md` and the Stage 6 audit). Items marked
**[owner]** need a value only the account owner can supply.

## App identity

- App name: **News Reader**
- Package: `com.newsreader`
- Version: 1.0 (versionCode 1)
- Category: **News & Magazines**
- Tags: RSS, feed reader, news, offline reading, privacy
- Ads: **No**
- In-app purchases: **No**
- Accounts / login: **None**
- Support contact: https://github.com/caldefoc/NewsReader/issues  **[owner: confirm or replace with a
  monitored email address]**
- Privacy policy URL: publish `docs/privacy-policy.md` at a public URL and paste it here **[owner]**

## Short description (max 80 characters)

> Private RSS and Atom feed reader. No accounts, no ads, no tracking.

(68 characters including spaces)

## Full description

> NewsReader is a lightweight, private RSS and Atom feed reader for Android.
>
> Add the feeds you follow, group them into categories, and read the newest articles first or oldest
> first. Mark articles as read or unread, keep favorites, and import or export your subscriptions as
> OPML through Android's file picker.
>
> NewsReader is built to stay out of the way:
> • No account and no sign-up
> • No advertising, analytics, or tracking SDKs
> • Feed requests go directly from your device to the sites you choose, over HTTPS
> • Article scripts are removed before reading, and links open in your browser
> • For feeds you choose, the full article text is fetched and cleaned up on your device instead of
>   sending you to the publisher's page
> • Download the articles you choose to keep, with a storage limit so the app cannot fill your device,
>   and read them with no connection
> • Optional local notifications when new articles arrive
> • Dark mode, configurable update interval, and a Wi-Fi-only update option
>
> Requires Android 5.0 (API 21) or newer. An internet connection is needed to refresh feeds.

Do not add claims about in-app search, widgets, or podcast subscriptions: none of these exist in 1.0.
Offline reading covers the images and media an article already links to, downloaded on request; a
downloaded audio or video file opens in the player you choose rather than in NewsReader itself.

## Content rating questionnaire (suggested answers)

Answer truthfully in the Play Console; these are the answers this build supports.

| Question | Answer |
| --- | --- |
| Category | Reference, News, or Education (utility/reader) |
| Violence, sexuality, profanity, controlled substances | No |
| Gambling or simulated gambling | No |
| User-generated content or user-to-user interaction | No — the app displays third-party feed content it does not host, and has no posting, chat, or profiles |
| Users can share personal information | No — sharing an article sends its title and link only, on user action |
| Location sharing | No |
| Purchases | No |
| Unrestricted web access | No — the reader renders sanitized article HTML in a WebView with JavaScript disabled; navigating a link opens the device browser |
| Ads | No |

Likely outcome: **Everyone / PEGI 3**. **[owner]** confirm after answering the live questionnaire,
and note that user-selected feeds can themselves contain mature content, which the app does not
filter or host.

## Data safety form (suggested answers)

| Section | Answer |
| --- | --- |
| Does your app collect or share any of the required user data types? | **No** |
| Is all user data encrypted in transit? | Not applicable to collection; feed/article traffic is HTTPS-only. **[owner]** declare the security practice if the form asks |
| Do you provide a way for users to request data deletion? | No developer-held data exists; uninstalling or clearing app storage deletes local data |
| Advertising ID | Not used; no `AD_ID` permission |
| Data types accessed | None collected. Feed URLs, article content, read/favorite state, and settings stay on the device |

## Other declarations

- **News app declaration:** the app is a feed reader; it does not produce or host news itself.
- **Target audience:** 13+ suggested because feed content is not moderated. **[owner]** confirm.
- **Government app:** no.
- **Financial features:** no.
- **Health:** no.
- **Permissions in the manifest:** the app itself declares `INTERNET`, `ACCESS_NETWORK_STATE`,
  `RECEIVE_BOOT_COMPLETED`, and `POST_NOTIFICATIONS` (runtime, optional). The merged manifest adds
  `WAKE_LOCK` and `FOREGROUND_SERVICE` from WorkManager, plus the signature-level
  `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` that AndroidX adds for the `targetSdk` this app builds
  against. None of these are runtime permissions the user is asked for.

## Screenshots / store assets **[owner]**

Provide phone screenshots of the article list, filters, article detail, settings, and About, plus a
512×512 icon and a 1024×500 feature graphic. The adaptive icon and screenshots are not produced by
this code change.
