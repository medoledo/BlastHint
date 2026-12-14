# Release signing

BlastHint release APKs are signed in GitHub Actions. The keystore lives only on
your machine and in repository secrets — never in git.

## 1. Create the keystore

Use the JDK 17 `keytool`. Choose a strong password and store both the file and
the password somewhere safe (password manager / encrypted backup).

```powershell
& "C:\path\to\jdk-17\bin\keytool.exe" -genkeypair -v `
  -keystore "C:\Users\you\keystores\blasthint-release.jks" `
  -alias blasthint `
  -keyalg RSA -keysize 4096 -validity 10000
```

On Linux/macOS:

```bash
keytool -genkeypair -v \
  -keystore ~/keystores/blasthint-release.jks \
  -alias blasthint \
  -keyalg RSA -keysize 4096 -validity 10000
```

> **Back this up.** If you lose the keystore or its password, you cannot update
> apps already installed from your releases. Anyone who obtains it can sign
> malicious updates, so keep it private.

## 2. Add GitHub Actions secrets

In **Settings → Secrets and variables → Actions**, add:

| Secret | Value |
|---|---|
| `KEYSTORE_BASE64` | base64 of the `.jks` file |
| `KEYSTORE_PASSWORD` | keystore password |
| `KEY_ALIAS` | `blasthint` (or your alias) |
| `KEY_PASSWORD` | key password |

PowerShell:

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes("C:\Users\you\keystores\blasthint-release.jks")) | Set-Clipboard
```

Linux/macOS:

```bash
base64 -w0 ~/keystores/blasthint-release.jks
```

Paste the result into `KEYSTORE_BASE64`. Do not add line breaks.

## 3. Local signed builds (optional)

Create `keystore.properties` in the repository root (it is git-ignored):

```properties
storeFile=C:\\Users\\you\\keystores\\blasthint-release.jks
storePassword=your-keystore-password
keyAlias=blasthint
keyPassword=your-key-password
```

Then:

```powershell
./gradlew assembleRelease
```

Without `keystore.properties` or the environment variables below, Gradle
produces an unsigned release APK (useful for CI checks, not for distribution).

Alternatively set the environment variables used by CI:

```text
KEYSTORE_FILE, KEYSTORE_PASSWORD, KEY_ALIAS, KEY_PASSWORD
```

## 4. Publish

Push a version tag:

```bash
git tag -a v1.0.0 -m "BlastHint 1.0.0"
git push origin v1.0.0
```

The release workflow builds, signs, verifies, and attaches
`BlastHint-<version>.apk` plus a SHA-256 checksum. Release notes are read from
`docs/releases/<tag>.md` when present.

## 5. Verify manually

```bash
apksigner verify --print-certs BlastHint-1.0.0.apk
```

The certificate should match your release keystore. Keep the APK and checksum
together when sharing.

## Key rotation

Changing the signing key means users must uninstall the previous version before
installing the new one. If you ever need to rotate, announce it in the release
notes. Prefer Play App Signing if you later publish to Google Play.
