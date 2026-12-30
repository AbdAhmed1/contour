# وصلة بيتي (Contour)

Android app (`com.contour.router`) for the WE-branded TP-Link VN020-F3 router: login, connected devices,
blocking (access control), per-device bandwidth limits, Wi-Fi settings, reboot, and a phone-side latency
test. Arabic RTL UI, plain Java, no Gradle.

**Read `NOTES.md` first.** It has the router's exact behaviour: the login crypto, the `/cgi?<act>` data
path, the response format, the error codes, and what this firmware cannot do (no Wi-Fi kick, no traffic
counters). `BUILD.md` has the aapt2 + javac + d8 + apksigner build chain.

## Layout

- `src/com/contour/router/` — `MainActivity` (all screens), `RouterClient` (login + data path),
  `Tls`/`BcTls` (the router only speaks TLS 1.0/1.1), `Diag`, `UiFetch`, `FileShareProvider`, `HelloProbe`.
- `res/`, `libs/` (BouncyCastle bcprov/bcutil/bctls), `AndroidManifest.xml`.

## Current build: v70 (versionCode 70, versionName 7.0)

- v70 is the white theme, applied to the app itself: one page colour, white cards, one deep green
  primary action, green icon tiles, dark text, the same type scale, spacing and 48dp targets, RTL
  throughout. The tokens live in `Ui.java`; every screen follows them.
- v70 also reworks the certificate sheet: the old fingerprint and the new one are named and explained
  in plain Arabic, the accept action says what it does and that the new fingerprint is stored in place
  of the old one, and the connect screen carries a «شهادة الراوتر» action so the sheet is reachable
  with no session. Settings' re-trust action is now «نسيت شهادة الراوتر — سجّلها من جديد». The check
  itself is unchanged: an unexpected certificate still stops the connection before a request.
- v69 closes the fourth review: the CGI parser only reads a record header at the start of a line (a device
  named «Ahmed [TV]» used to split its own record), the quota screens say «مش متقاس» for a device the phone
  never measured instead of showing the whole quota as free, the usage file is written through a temp file
  and a rename so a bad write cannot replace a good one, a partial read is no longer parsed, one damaged
  invite no longer hides the ones after it, migration seals only on the load that needs it, `retOf()` no
  longer reads an empty reply as success, a host change drops the old session cookies, redaction covers
  single-quoted tokens, the dead AES/RSA envelope in `dtOne` is gone, and the diagnostic trace is opt-in.
- Two label fixes that were held from v68 ride this build: the external-link sheet's secondary button says
  «افتحه» instead of «افتح الإذن», and the certificate sheet's primary says «تمام، ارفض الشهادة الجديدة».
- v68 closes the third review: invite SSIDs and Wi-Fi passwords are sealed with the Keystore key at rest (and
  an older file is migrated on first load), cleartext traffic is off in the manifest, clipboard copies are
  marked sensitive and cleared after two minutes, the Wi-Fi password is hidden behind a tap on the code
  screen, an invite link from outside the app asks first and names the network, the certificate pin is
  sealed too, and the wording about the invite tag now says what is actually checked.
- v67 closes the second security review: the certificate is only pinned once the router has accepted a login
  (so a captive portal on the first connection cannot become «the router»), the saved password is no longer
  written into a text field, the plain-HTTP path and the process-wide cookie jar are gone, a stale status
  can no longer make the client retry a login, and shareable diagnostics no longer carry the SSID or a full MAC.
- v66 is one line: the on/off switch mirrors itself in the right-to-left UI, so «off» draws its knob on the
  right and «on» on the left. Every switch in the app is the same view, so all four follow.
- The certificate review and the invite review, in one build (v65):
  - the router's certificate is remembered on the first successful handshake and a different one is
    refused before a request is written, with a screen that explains both fingerprints and one control
    to trust a replaced router (Settings → «ثقة شهادة الراوتر»);
  - the invite code is v3: the tag is keyed from the network secret the code already carries, so a
    guest's phone can check it, and it is checked in constant time before any field is used; the id is
    64 bits instead of a 32-bit hash; a v2 code is refused with a reason instead of half-read;
  - the invites screen lists every invite with its own state and actions. Nothing is revoked without a
    confirmation, and making an invite for one guest no longer revokes another;
  - «بلا حد» and «دائم» read as themselves instead of a countdown or a zero; a long guest name wraps and
    opens a full record; the guest's name survives every chip and role change; decimals that the field
    cannot hold are refused instead of rounded; a code pasted inside a WhatsApp message is found; device
    search has a clear button and a result count, and the list has a visible refresh with the time it
    was read; an expired or revoked invite offers the next step instead of a dead end;
  - an invite that expires while the guest's screen is open stops offering the network, and the owner's
    card follows its own countdown.
- The app's display name is now «وصلة بيتي» (`@string/app_name`) and the launcher icon is the chosen
  option-B artwork, drawn as adaptive layers (background / foreground / monochrome) plus legacy PNGs at
  every density. The package name stays `com.contour.router`, so this installs over v55.
- Everything from v55 below is unchanged.

- The twelve UI fixes agreed in review: tab highlight follows the page, «الماك» label, units after the
  number, tab bar clears the system bar, «سرعة الاستجابة» instead of ping jargon, chart bars proportional
  with an axis and scale, connect screen shows «غير متصل» until a session exists, block moved off the device
  row into device detail behind a confirmation, counters carry words («7 أجهزة»), the speed-limit sheet
  reachable from device detail, blocking stated as permanent, reboot behind a confirmation.
- Developer mode: one switch in settings plus a small switch on the login screen, off by default. Technical
  readouts (TLS line, raw diagnostics, system log, router files, model strings, line rate, counters) appear
  inline where they belong when it is on, and are hidden when it is off.
- The Wi-Fi "kick" action was removed: the firmware has no deauth/kick operation (9804 = object not found)
  and `LAN_WLAN_ASSOC_DEV` is read-only. Blocking is the only supported way to cut a device off.

### What changed after v49

- **5.0** — the saved router password is encrypted with an Android Keystore key (`CredentialStore`) instead
  of being stored as plaintext, and `FileShareProvider` refuses anything outside the app's own files
  directory.
- **5.1** — values that start with a digit are pinned to left-to-right so RTL cannot put the unit first
  («10 Mbps», «22 ms»), and the usage chart uses one number format at every axis mark (100 / 50 / 0).
- **5.2** — the TLS version/cipher the router answers with is negotiated once per host:port and cached for the
  session (cleared on logout and on a host change) instead of being re-negotiated on every request;
  response bodies in the diagnostic trace are passed through `redact()`; dead code removed (`gdprPost`,
  `rsaHexChunked`, unused view helpers).
- **5.3** — nothing the user can share carries a credential any more. The diagnostic data trace masks the
  session token and reports cookies as a count instead of their values, `redact()` also masks
  `X_TP_PreSharedKey` (the Wi-Fi password) in router replies, the diagnostic HTTP header dump says a cookie
  was set without printing its value, and the router-UI zip stores `index.htm` and the other `.htm` pages
  with the session token scrubbed.
- **5.4** — the five findings from the static review. A dropped router session is now detected instead of
  failing silently: a data call that comes back as the login page, or that fails while the home page no
  longer carries a token, marks the session lost, and the app says so and puts the login screen back up with
  the saved password filled in. The device, block and limit lists are replaced whole instead of being edited
  in place, so the UI thread can never iterate a list a background thread is rewriting. Each screen keeps one
  poll: re-entering a tab cancels the previous one instead of stacking a second. The BouncyCastle TLS fallback
  now only runs when the request was never sent, so a write cannot be delivered twice. Block, unblock and the
  speed limit confirm every router call by reading it back, and undo the first step if the second one fails.
- **5.5** — the UI/UX review. One type scale (11 small, 13 label, 15 body, 18 large numbers, 24 titles)
  and one spacing scale (4/8/12/16/20/24dp) across every screen; cards and fields get a hairline stroke so
  they read against the background; the connect fields put their label above a full-width field; the
  developer chip and the connect button use readable colours; the devices hint survives a refresh; the
  blocklist row loses the dead ban circle and the duplicate permanent badge; the usage chart puts download
  first like its legend; the settings screen keeps one row per action and puts the developer switch above the
  developer-only cards. Touch targets for the switches and the eye buttons are 48dp while the shapes they
  draw stay the same.

Builds are signed with the user's existing debug key so updates install over the previous version. The key
is not in this repository, and `BUILD.md` documents the build chain without any password, key fingerprint or
local machine path.
