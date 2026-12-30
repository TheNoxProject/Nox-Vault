# Nox Vault

Offline native Android app locker (Kotlin + Jetpack Compose, pure-black AMOLED UI).

- No network permissions, no analytics, no Accessibility Service.
- App detection via UsageStatsManager + a lightweight foreground service; cover via "Display over other apps".
- PIN (salted PBKDF2-SHA256 in encrypted storage), fingerprint, recovery key, security question, hidden device-lock fallback.
- Disguise launcher icons, fake-crash decoy, intruder log, protection health check.

## Build

GitHub Actions (`.github/workflows/build.yml`) builds a beta debug APK on every push.
Download it from the run's **Artifacts** section. The signed stable release (permanent signing key) is set up last.
