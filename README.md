# Nox Vault

**A private, fully offline app lock and encrypted photo vault for Android.**

Nox Vault keeps your apps and your most personal photos, videos and documents behind your PIN or fingerprint. It has no internet permission at all, so nothing you protect can ever leave your phone through the app. There are no accounts, no ads, no analytics and no trackers.

- Android 8.0 (API 26) or newer
- Works on phones from any maker
- 100% offline, free of tracking

---

## App Lock

Choose any installed app and switch it on. The next time someone opens it, a black cover appears and the app stays hidden until your PIN or fingerprint is entered.

- **Lock any app**, including Android Settings, so the app can't be force-stopped or changed behind your back
- **Relock rules** you choose: immediately, after the screen turns off, or after 30 seconds, 1 minute or 5 minutes
- **Lock new apps automatically**: when you install something new, Nox Vault offers to lock it
- **Fingerprint unlock** as an optional shortcut to your PIN
- **Protection health check** on the home screen tells you in plain words if anything stops protection from working, with a Fix button
- **Intruder log** records failed unlock attempts (which app, when, and whether PIN or fingerprint). It never takes photos and never stores anything anyone typed. The latest 100 entries are kept
- **Brute-force protection**: after 5 wrong attempts the app pauses for 30 seconds with a live countdown. Repeated lockouts last longer, up to 5 minutes
- The app locks itself too: leave Nox Vault and it asks for your PIN again

### Disguise and decoy

- **Five launcher icons**: Nox Vault, Home, System Settings, SIM Settings or My Device. The name in your launcher, in Recents and in the small background notification all follow the icon you pick
- **Fake "keeps stopping" screen**: optionally show a believable crash message over a locked app. Tapping OK takes the person home. Long-pressing OK, or tapping the title three times, reveals your real lock screen

---

## Photo and Video Vault

The Vault tab is a separate, stricter safe for photos, videos and documents.

- **Encrypted on your phone**: every file is encrypted with AES-256 before it is stored. Files are decrypted only in memory while you look at them
- **Opens only with your app PIN or your fingerprint**, every single time, even if Nox Vault is already open. The recovery key, the security question and the hidden fallback tap never open the Vault
- **Verified import**: each file is copied in, decrypted again and compared with the original before you are offered the chance to delete the originals from your gallery
- **Photos, videos and documents** in one place, sorted into All, Photos, Videos, Docs and Bin. Video plays straight from the encrypted file with a seek bar
- **Viewer** with swipe, pinch-to-zoom and double-tap zoom
- **Documents** (PDFs and other files) open in another app on your phone, and only while the share block is off
- **Recycle bin**: deleted items wait in the bin for 1, 2, 5 or 7 days (your choice, 7 by default), then are erased for good. You can restore, erase or empty the bin at any time
- **Encrypted backup and restore** to a file you choose, protected by a separate backup password

### Photo editor

Open any photo in the Vault and tap **Edit**:

- Crop (original, 1:1, 4:3, 3:4, 16:9, 9:16)
- Rotate left or right, flip
- Brightness, contrast, saturation
- Filters: Mono, Sepia, Warm, Cool, Vivid, Fade
- Draw with a pen in six colours and adjustable thickness
- **Hide**: drag a box over anything sensitive and pixelate, blur or black it out
- Save as a copy or replace the original

Everything is edited inside the Vault. Saved edits are stored encrypted and don't keep the original's metadata such as location.

### Screenshot block and share block

Both are **on by default** and switch back on whenever you leave the Vault.

- **Screenshot block**: no screenshots, screen recording or Recents preview while the Vault is open
- **Share block**: nothing can be shared, saved out or opened in another app

Turning either off asks for your PIN or fingerprint again.

### Important: if you lose your PIN and fingerprint

The Vault has no back door. If you forget your PIN **and** your fingerprint no longer works, **nobody can open the Vault**, including the developer. You are reminded of this before the Vault is created, and you have to confirm it.

- After you reset your app PIN with a recovery key, the new PIN does not open the Vault. Your old PIN or your fingerprint still does, and the Vault then offers to link your new PIN
- Adding a new fingerprint to your phone switches off fingerprint unlock for the Vault until you turn it on again with your PIN
- Fingerprint unlock for the Vault needs a phone with a strong fingerprint sensor. Otherwise the Vault uses your PIN only
- Uninstalling Nox Vault or clearing its data **permanently erases the Vault**. Keep an encrypted backup if your photos matter to you

---

## If you forget your app PIN

App Lock has three ways back in. None of them opens the Photo Vault.

1. **Recovery key**: a 12-character key (like `XXXX-XXXX-XXXX`) shown once during setup. Save it somewhere safe and offline
2. **Security question**: an optional question and answer only you know
3. **Phone screen lock**: a hidden fallback that uses your phone's own PIN, pattern or fingerprint. Tap the lock icon on the lock screen 10 times within 5 seconds. You can turn this off in Settings

---

## Privacy

- **No internet access**: the app does not request the network permission, so it cannot send anything anywhere
- **No accounts, analytics, ads, crash reporting or trackers**
- **PIN** is never stored as plain text. Only a salted, slowed-down fingerprint of it is kept, inside encrypted storage
- **Vault keys** never leave your phone. They are protected by your PIN and the phone's secure hardware, and by your fingerprint if you link it
- **Your data stays private to the app**: Android's cloud backup is switched off for Nox Vault

## Permissions, and why

| Permission | Why |
|---|---|
| Usage access | To see which app is currently open so it can be covered |
| Display over other apps | To show the black cover above a locked app |
| Notifications | To keep the small background service running and to offer "Lock this new app?". Optional |
| Battery: Unrestricted | So your phone doesn't stop the lock service to save power |
| Fingerprint | For optional fingerprint unlock |
| Start at boot | To protect your apps again after a restart |
| See installed apps | To list the apps you can lock |
| Device Admin (optional) | Only to block a simple uninstall. It has no lock or wipe powers. Switch it off in Settings whenever you like |

Nox Vault does **not** use an Accessibility Service.

---

## Good to know

- Locking works while the lock service is running. The health check on the home screen tells you if anything needs attention
- Some phone makers close background apps aggressively. Setting battery to Unrestricted avoids this
- If the phone is started in Android Safe Mode, third-party services, including this one, are switched off by Android itself
- Deleting an original photo after import is best effort and varies between phones. Copies already in Google Photos, WhatsApp or other backups, and the gallery's own bin, are not touched
- Shared or saved-out copies are your responsibility once they leave the Vault

---

Developed by **Priyam Rai**
