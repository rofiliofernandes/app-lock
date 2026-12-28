# App Lock

An original Android app that puts chosen apps behind your fingerprint, with a PIN, password or pattern as backup. Android 8.0 and later. No ads and no third-party libraries. The internet is used only to fetch updates from this repository's releases.

## Publishing updates
Every push to `main` that changes the app is built, signed and published as a release. Phones check about every six hours, or at once from Settings > Updates in the app.

One-time set-up:
1. The repository must be **public**, or phones cannot see its releases.
2. In Settings > Secrets and variables > Actions, add two repository secrets:
   - `KEYSTORE_BASE64`: the whole text of `signing-key.txt`
   - `KEYSTORE_PASSWORD`: the key's password
3. Push to `main`, or open Actions > Release > Run workflow.

Never commit the signing key, and keep a backup. Without it, installed copies can no longer be updated.

## How it works
- `GuardService` watches which app is in front, and `Cover` hides a locked one at once. It does not use accessibility, which payment apps object to.
- `LockEngine` decides whether it needs unlocking, using the general delay or the app's own.
- `LockActivity` and `Unlocker` ask for a fingerprint, and after three failed tries for the backup lock.
- `LockNowTile` is the Quick Settings button that locks everything again.
- `NewApps` offers to lock an app that was just installed.
- `PinHash` stores the backup lock as a salted hash. `Throttle` makes wrong tries wait: 30 s after five, doubling up to an hour.
- `Updater` installs new releases. Android rejects any that are not signed with the same key.

## Limits
- Android reports an app just as it opens, so on a slow or busy phone a locked app may still show very briefly.
- Picture-in-picture windows, and second copies of an app such as Dual Messenger, are not covered.
- Anyone whose fingerprint is saved on the phone can open locked apps.
- Notifications and recent-app previews of locked apps are not hidden.
- It deters people holding your phone. It does not encrypt anything, and safe mode turns it off.
- Google Play does not allow apps that update themselves, so a Play version would need `Updater` removed.
