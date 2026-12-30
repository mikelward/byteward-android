# Privacy

Last updated December 30, 2026

This page covers the Byteward app for Android. Byteward is an unofficial app for Bitwarden accounts, and isn't affiliated with Bitwarden, Inc. It has no ads or analytics, and never sells your data.

## Your vault

Byteward has no servers of its own. It works with the server you choose when you log in: bitwarden.com, bitwarden.eu, or one run by you or someone else.

Your passwords and everything else in your vault are encrypted on your phone before they are sent to that server. The server never gets your master password, only a value worked out from it that proves you know it. Byteward's maintainer can't see your vault, your master password or your account.

The server does see your email address, your phone's model, an ID for this installation and your internet address. If you create an account in Byteward, it also gets your name and password hint, if you enter them, and whether you want marketing emails from Bitwarden. If you belong to an organization, the server may also be told when you view, copy or fill in its items or export your vault, for the organization's records. What the server keeps is covered by the privacy policy of whoever runs it. For Bitwarden's own servers, that's [Bitwarden's privacy policy](https://bitwarden.com/privacy/).

While Byteward is open, it stays connected to that server, so that changes you make on other devices and requests to log in show up right away. The connection closes about a minute after you leave the app.

## On your phone

Byteward keeps an encrypted copy of your vault so that it works offline. Logging out deletes it. Android's backups don't include it.

- **Autofill and accessibility:** if you turn these on, Byteward looks at the app or website on your screen to find login fields and match them to your logins. To offer a website's login in that website's app, Byteward asks Android which websites belong to the app. When you save a login from an app, Byteward adds those websites to it, and you can change them before saving. In Settings > Vault you can also add them to logins you saved earlier. This happens on your phone. Byteward doesn't keep or send what it sees, unless you choose to save a login.
- **Fingerprint or face unlock:** Android checks it. Byteward never gets your fingerprint or face.
- **Camera:** used only when you scan a code or a card. The pictures aren't kept or sent.

## Other services

Byteward also contacts these, and each one sees your internet address:

- **Website icons:** the website addresses in your logins are sent to your server, or to Bitwarden's icon server, to get their icons. Turn off **Show website icons** in Settings to stop this.
- **Have I Been Pwned:** when you check whether a password has been leaked, the first five characters of its hash are sent. The password can't be worked out from them.
- **Google's Digital Asset Links:** when an app uses a passkey, Google is asked whether the app and the website belong together. It's sent the website's address and the app's package name and signature.
- **Fill assist:** if your server offers it, Byteward downloads a list of login pages that need special handling from an address the server gives. The sites you visit aren't sent.
- **Email alias services,** such as addy.io or SimpleLogin: contacted only if you set one up in the generator.
- **Google libraries:** the app includes Google's code for scanning cards, Google Play and crash reports. It may send Google details about your phone and how that code is working, but never your vault. Crash reports are turned off.

## Bug reports

Byteward keeps a log on your phone to help fix bugs. It leaves your phone only if you use **Send bug report** and choose where to share it.

A report has the app's version and settings, your phone's model, the server's name and version, and the log. Byteward hides what looks like passwords, codes, keys and card numbers, but the log can still include things like website or email addresses. You see the report before you share it.

Reports sent to Byteward's maintainer are used only to fix the problem, and deleted if you ask.

## Deleting your data

Logging out or uninstalling Byteward removes your vault from your phone. To delete your account and everything on the server from Byteward, open **Settings > Account security** and tap **Delete account**.

You can also delete your account without the app. Enter your email address on the page for your server, then follow the link you're sent:

- [bitwarden.com](https://vault.bitwarden.com/#/recover-delete)
- [bitwarden.eu](https://vault.bitwarden.eu/#/recover-delete)

For any other server, ask whoever runs it. The server's own privacy policy says how long it keeps backups or other records afterwards.

## Children

Byteward isn't meant for children under 13.

## Changes and questions

If this policy changes, this page and the date above change too. For questions, email [play@mikelward.com](mailto:play@mikelward.com).
