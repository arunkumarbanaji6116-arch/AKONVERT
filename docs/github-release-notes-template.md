# AKONVERT GitHub Release Metadata Format

When publishing a new official release at:
`https://github.com/arunkumarbanaji6116-arch/AKONVERT/releases`

1. Upload the signed release APK named **`AKONVERT-v1.0.2.apk`** (or `AKONVERT.apk`; legacy `app-release.apk` is also supported, signed with permanent keystore certificate `0d1f8ff3757954f59edce9d77cd840cda0fb02e98e04a89b61e27a2b7519f706`).
2. Ensure the release is published (not Draft and not Pre-release).
3. Include these exact metadata lines in the release notes (`body`):

```text
Version: 1.0.2
Version Code: 3
Minimum Supported Version Code: 1
Force Update: false

What's new:
- Apple Liquid Glass UI redesign with dark navy and cyan visual theme
- Animated dark-navy splash intro and updated AK emblem
- Share-to-Convert: open AKONVERT directly from Android's Share menu
- Word-to-PDF converter and PDF toolkit upgrades
- Branded release APK downloads (AKONVERT-v1.0.2.apk)
```

Notes:
- `Force Update: true` will block dismissing the update dialog only when the user's installed `versionCode` is below `Minimum Supported Version Code`.
- Keep `applicationId` as `com.ak.akonvert` and increment `versionCode` in `app/build.gradle.kts` for every release.
