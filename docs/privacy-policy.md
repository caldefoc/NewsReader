# NewsReader privacy policy

Effective date: 2026-11-22

NewsReader is an RSS and Atom feed reader published by CaldeFoc. This policy describes what the
Android app actually does, as implemented in the source code on the same release.

## Summary

- NewsReader has no accounts and no developer-operated server.
- It contains no analytics, advertising, crash-reporting, or attribution SDKs.
- Feeds and articles are fetched directly from the addresses you add, over HTTPS.
- Your subscriptions and reading state are stored on your device.
- Nothing is sold, and no personal data is collected by the developer.

## What is stored on your device

- The feeds and categories you add, including their URLs.
- Articles downloaded from those feeds, their content, and your read and favorite state.
- App settings such as theme, update interval, network preference, and notification choices.

The app stores this in a local Room database and in Android shared preferences. It is removed when
you clear the app storage or uninstall the app.

## Network access

When the app refreshes, each feed request goes directly from your device to the feed URL you added.
Opening an article fetches that article from the link in the feed. The app enforces HTTPS and blocks
cleartext HTTP. Article pages may reference images and links on the article site; those requests go
to that site when you view the article. NewsReader does not proxy traffic through a developer server.

## Sharing and OPML

Sharing an article and exporting OPML happen only when you choose those actions. Exported OPML files
contain your feed URLs, which may embed credentials or access tokens if a feed URL does. The file is
written through Android's system file picker to the location you choose. Importing OPML reads only the
file you pick.

## Notifications and background work

Notifications are generated locally when new articles are found. There is no push notification
service. Background sync uses Android WorkManager and follows the update interval and network
preference you set. The app declares the boot-completed permission so the sync schedule can be
restored after a reboot.

## Backups

Android Auto Backup and device transfer are controlled by Android and your Google account settings.
When enabled, they can copy the app database and preferences, including feed URLs and article
history. NewsReader does not add its own backup or encryption on top of Android's transport. You can
disable backup for this app in Android settings.

## Permissions

- Internet and network state: fetch feeds and respect the network preference.
- Boot completed: restore the background sync schedule after a reboot.
- Notifications: optional; requested in the app and revocable in Android settings.

The app does not request location, contacts, camera, microphone, storage, advertising ID, or phone
state permissions.

## Children

NewsReader is a general-purpose feed reader and does not knowingly collect personal data from
children. Feed content itself comes from sources the user chooses and is not moderated by the app.

## Changes

Material changes to this policy will be published in the project repository and reflected in the app
before the affected release.

## Contact

Questions or requests: open an issue at https://github.com/caldefoc/NewsReader/issues
