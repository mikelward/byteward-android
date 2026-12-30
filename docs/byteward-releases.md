# Byteward releases

| Build | Package name | When | Where |
| --- | --- | --- | --- |
| Debug | `app.byteward.dev` | Every code push to `main` | GitHub prerelease `debug-<version code>` |
| Release | `app.byteward` | Every push to `main` that changes the app, once the tests pass | GitHub prerelease `v<version code>`, then Google Play's internal testing track |

The version code is the number of commits on `main`: `git rev-list --count origin/main`. The
release workflow can also be run by hand from the **Actions** tab.

The GitHub prerelease holds the bundle (`.aab`) that goes to Google Play, which phones can't
install directly. Its notes, also used as Play's "What's new", are the titles of Byteward's
commits since the last upload to Google Play, which the workflow tags `play-<version code>`.
Everything new from Bitwarden is one line.

Debug builds are signed with a key that is public in this repository, so anyone can build an
"update" for one. Use them for testing, never with real passwords.
Only the newest 10 are kept.

## Set up signing (once)

1. Make the upload key, which proves to Google Play that a bundle is ours. Google signs what
   phones install. Keep `release.keystore` and the password somewhere safe outside GitHub, which
   never shows a secret again. If you lose the key, you can ask Google to reset it.

   ```sh
   KEYSTORE_PASSWORD=$(openssl rand -hex 24)
   keytool -genkeypair -keystore release.keystore -alias byteward -storetype PKCS12 \
     -storepass "$KEYSTORE_PASSWORD" -keypass "$KEYSTORE_PASSWORD" \
     -dname "CN=Byteward" -validity 36500 -keyalg RSA -keysize 4096
   openssl base64 -A -in release.keystore -out release.keystore.b64
   echo "Password: $KEYSTORE_PASSWORD"
   ```

2. In **Settings > Environments**, create `production` and limit it to the `main` branch. Add these
   secrets to the environment, not to the repository:

   | Secret | Value |
   | --- | --- |
   | `RELEASE_KEYSTORE_BASE64` | The contents of `release.keystore.b64` |
   | `RELEASE_KEYSTORE_PASSWORD` | The password |
   | `RELEASE_KEY_ALIAS` | `byteward` |
   | `RELEASE_KEY_PASSWORD` | The same password |

## Set up Google Play (once)

1. In [Play Console](https://play.google.com/console), create an app named Byteward.
2. In the **Actions** tab, run the `release` workflow. Download the `.aab` from the new GitHub
   prerelease and upload it by hand under **Internal testing**: Play accepts uploads from CI only
   after the first one. Accept Play App Signing. This first bundle sets the package name,
   `app.byteward`, for good.
3. Fill in **App content**. The accessibility service, which older apps and browsers need for
   autofill, has its own declaration, and Play may refuse uploads until it's saved. The Data
   safety form and a privacy policy link are also required.
4. In a Google Cloud project, turn on the
   [Google Play Android Developer API](https://console.cloud.google.com/apis/library/androidpublisher.googleapis.com),
   create a service account and download a JSON key for it.
5. In Play Console, under **Users and permissions**, invite the service account's email address
   and give it **Release to testing tracks** and **Manage store presence** for Byteward.
6. Add the JSON to the `production` environment as `PLAY_SERVICE_ACCOUNT_JSON`.

## Change the Google Play listing

The icon, feature graphic, screenshots, title and descriptions are in `play/`. Each push to `main` that changes
them updates Google Play. Don't edit any of these in Play Console, because the next push overwrites
them.

The screenshots are in `play/listings/en-US/phone-screenshots/`, and appear in name order.
`PlayScreenshotsTest` draws them from made-up vault data. After a change to a screen they show, run
the [play-screenshots](https://github.com/mikelward/byteward-android/actions/workflows/play-screenshots.yml)
workflow, download its artifact, and commit the PNGs you want.
