# Bundled root certificates (1.8.9 only)

The vanilla launcher runs 1.8.9 on an old Java 8 (8u51) whose trust store has no ISRG roots.
`api.texturepacks.gg` chains to ISRG Root X2 / X1 (Let's Encrypt) and the image CDN and R2 to
Google Trust Services roots cross-signed by GlobalSign. `LegacyTls` trusts the JVM defaults plus
these files, and only for the mod's own HTTPS connections (never the game's or other mods').

Downloaded 2026-11-08 from the issuers and checked against the SHA-256 fingerprints below (the same
values are pinned in `LegacyTls`; a file that does not match is ignored at run time). Cross-checked
with the Eclipse Adoptium JDK 25 `cacerts` (X1, X2, GTS R1, R3, R4, GlobalSign ECC R4) and, for
GlobalSign Root CA, with GlobalSign's own `root-r1.crt`.

| File | Source | SHA-256 |
|---|---|---|
| isrgrootx1.pem | https://letsencrypt.org/certs/isrgrootx1.pem | 96BCEC06264976F37460779ACF28C5A7CFE8A3C0AAE11A8FFCEE05C0BDDF08C6 |
| isrg-root-x2.pem | https://letsencrypt.org/certs/isrg-root-x2.pem | 69729B8E15A86EFC177A57AFB7171DFC64ADD28C2FCA8CF1507E34453CCB1470 |
| gtsr1.pem | https://pki.goog/repo/certs/gtsr1.pem | D947432ABDE7B7FA90FC2E6B59101B1280E0E1C7E4E40FA3C6887FFF57A7F4CF |
| gtsr2.pem | https://pki.goog/repo/certs/gtsr2.pem | 8D25CD97229DBF70356BDA4EB3CC734031E24CF00FAFCFD32DC76EB5841C7EA8 |
| gtsr3.pem | https://pki.goog/repo/certs/gtsr3.pem | 34D8A73EE208D9BCDB0D956520934B4E40E69482596E8B6F73C8426B010A6F48 |
| gtsr4.pem | https://pki.goog/repo/certs/gtsr4.pem | 349DFA4058C5E263123B398AE795573C4E1313C83FE68F93556CD5E8031B3C7D |
| gsr1.pem (GlobalSign Root CA) | https://pki.goog/repo/certs/gsr1.pem, same as https://secure.globalsign.com/cacert/root-r1.crt | EBD41040E4BB3EC742C9E381D31EF2A41A48B6685C96E7CEF3C1DF6CD4331C99 |
| gsr4.pem (GlobalSign ECC Root CA R4) | https://pki.goog/repo/certs/gsr4.pem | B085D70B964F191A73E4AF0D54AE7A0E07AAFDAF9B71DD0862138AB7325A24A2 |
