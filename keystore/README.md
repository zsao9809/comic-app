# Preview signing key

`baimiao-preview.p12` is a fixed, non-production signing key for the debug technical preview APK.

- Alias: `baimiao-preview`
- Store/key password: `baimiao-preview`
- Type: PKCS12
- SHA-256 certificate fingerprint: `43:06:9B:13:DA:5B:71:AE:E1:9F:34:A8:54:3A:A4:FD:2A:C9:8B:36:87:7A:5E:2F:56:34:EF:B2:B2:21:24:F2`

It is committed on purpose so every cloud build has the same signature and can update the previous preview in place. Do not use it for a production release. Replacing or losing this key requires one uninstall before installing the next preview.
