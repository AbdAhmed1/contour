# Contour — what this build is, and what the router can actually do

Android app (`com.contour.router`) for the WE-branded TP-Link VN020-F3 router. Arabic RTL UI, Java, no
Gradle: it is built with aapt2 + javac + d8 + apksigner (see BUILD.md for the exact chain).

**Review focus:** the twelve UI fixes agreed in the group, developer mode (one switch in settings plus a
small switch on the login screen, off by default, technical readouts inline), and the removal of the
Wi-Fi "kick" action because the firmware does not support it.

## The router

- TP-Link VN020-F3, sold as WE in Egypt (TD-W9960 family). Gateway `192.168.1.1`.
- Web UI on ports 80 and 443 only. HTTPS negotiates TLS 1.0/1.1 with RSA-CBC suites; the app carries
  BouncyCastle (`libs/bctls`) because the platform TLS stack refuses those versions.
- `INCLUDE_LOGIN_USERNAME=0`: the login form is password-only. `UserName` is still required, and it is
  sent as `rsaHex("admin")` — the raw string, not base64. Only the password is base64'd before RSA.
  The app shows a username field anyway and falls back to `admin` when it is empty.

## Data path

- Login: `POST /cgi/getParm` gives `nn`/`ee` (RSA modulus and exponent) and `seq`; then
  `POST /cgi/login?UserName=..&Passwd=..&Action=1&LoginStatus=0`; `ret=0` is success (71233 = bad
  credentials). `GET /` returns `var token=` which is sent back as the `TokenID` header.
- `/cgi_gdpr` answers 500 on this unit. Never use it.
- Data: the act goes in the URL — `POST /cgi?<act>` with a body of `[OID#stack#parentStack]index,count`
  followed by bare attribute names (`attr=value` per line for set/add).
- Acts: 1 get, 2 set, 3 add, 4 del, 5 list (ACT_GL), 6 list on the wireless stack, 7 op, 8 cgi.
- Responses: blocks are bracketed `[stack]index`, each preceded by a counter token to strip (`5d`, `3d`,
  `8`), attributes are `name=value`, and `[error]0` means success. A non-zero code is a real error and is
  shown to the user instead of an empty screen.

## Error codes seen

- `9804` — `CMM_OBJECT_NOT_FOUND`, "Corresponding object not found" (the object does not exist here).
- `9003` — `CMM_INVALID_ARGUMENTS` (the object exists but not with these arguments).
- `71014` — rejected act on `/cgi` when the act is in the body instead of the URL.

## What this firmware cannot do

- **No Wi-Fi kick / deauth / disassoc of any kind.** `LAN_WLAN_ASSOC_DEV` is read-only, the operation list
  has no such op, and asking for one returns 9804. The action was removed from the app in v49.
- No MAC filter in this build.
- `INCLUDE_STS_INTF=0`: interface traffic counters are compiled out, so there is no per-device or total
  usage, and no true line speed. The app says so instead of showing zeros.
- `WAN_PPP_CONN_STATS` and `IF_STS_ENTRY` are absent (9003 / 9804).

## What it can do

- Access-control blocking: `INTERNAL_HOST` (`type=1`, mac) + `RULE` (`action=1`, enable=1). This is the
  "block" in the app, and it is permanent until removed.
- Bandwidth control per device: `TC` (enable + totals) + `TC_RULE` (per-IP up/down limits in kbps).
- Read the wireless client table: `ACT_OP_WLAN_UPDATE_ASSOC` (act=7) then `LAN_WLAN_ASSOC_DEV` (act=6) —
  hostname, MAC, packet counts. Used to decide which devices are really on Wi-Fi.
- WPS, wireless schedule, multi-SSID, DDNS, static routing, system log (`/cgi/log`), reboot
  (`ACT_REBOOT` via act=7), and the router's own connectivity self test (`ACT_DIAG_STARTDIAG`).

## Build and signing

`BUILD.md` has the exact commands. Signing key is not in this repo; builds must be signed with the same
keystore the user already installs over (alias `androiddebugkey`), or Android refuses the update.

## v57 (versionCode 57, versionName 5.7) — owner dashboard, quotas, guest QR

Screens: لوحة المالك (home tab), تفاصيل جهاز, شيت كوتة الجهاز/الشهر, ضيف جديد بكود QR,
التنبيهات, and the guest-side إذن ضيف view. Nav is four tabs: الرئيسية، الاستهلاك، الأجهزة،
الإعدادات. الحظر moved under الأجهزة, الشبكة and ضيف جديد live in الإعدادات.

Rules picked where the brief was open (local-only, no cloud, no account):

- Period: a calendar month, reset on the 1st. Changing a quota mid-month keeps the usage counted
  and only recalculates what is left.
- Usage is measured on this phone only, with Android's NetworkStatsManager (Wi-Fi, this month),
  behind the «الوصول للاستخدام» permission. The router reports no per-device byte counters
  (see BUILD.md), so other devices show «مش متقاس» rather than an invented number, and a device
  quota for them is stored and shown but cannot fire on its own. Quotas and alerts are enforced
  only where a measurement exists.
- A quota's 100% action: تنبيه فقط / تقليل السرعة (a TC_RULE at the chosen Mbps) / قطع النت
  (the existing MAC block). The router action is applied when the owner saves the quota.
- Guest invite: one QR carrying waslatbayti://invite/1.<payload>.<hmac>. The payload holds the
  Wi-Fi SSID and password plus the expiry, quota, speed cap and device count, so a guest with the
  app joins the network and sees what is left; the signature is an HMAC with a secret kept in the
  owner's install, so only the owner's app can verify it (the guest view says so).
  A guest without the app gets plain Wi-Fi and sees nothing — the QR opens the app.
- Revoking an invite cannot reach the guest's phone (no server), and the Wi-Fi password stays with
  them, so revoke marks the token dead and then asks the owner to pick the guest's device and
  block it at the router by MAC. Changing the Wi-Fi password is offered as the fallback.
- The QR is drawn in-app from the token with the MIT-licensed Nayuki QR generator
  (src/io/nayuki/qrcodegen, one getSize() accessor added). No placeholder image.

## v58 (versionCode 58, versionName 5.8) — scan from the connect screen, typed numbers

- الاتصال now has «امسح كود دعوة» under the status row, before the login card: a guest with an invite
  does not need the router password. It asks for the camera, opens ScanActivity, decodes the QR with
  ZXing core (Apache-2.0, vendored in libs/core-3.5.3.jar), and lands on the same إذن ضيف view the
  waslatbayti:// link opens. The link path is unchanged.
  If the camera permission is refused the toast names the exact place to grant it; if the camera
  cannot open, ScanActivity says so on the screen instead of showing a black rectangle.
- Numbers are typed now, with the chips kept as shortcuts: المدة (minutes, 5..10080), الكوتة (GB,
  0..500), أقصى سرعة (Mbps, 0..100), عدد الأجهزة (1..10) on ضيف جديد, and الكوتة on the quota sheet
  (GB, 0..500, the +/- buttons and the presets stay). Each field shows its unit in the label, an
  error line when the number is out of range, and create/save refuses an invalid number.
- Decided: the invite carries the device count the owner typed (it was hard-coded to one before);
  the default is still one device.
- The speed fields are typed too: تحميل and رفع on تحديد السرعة, and سرعة التقليل on the quota sheet
  (1..1000 Mbps, unit in the label, the +/- buttons stay as shortcuts, a non-number says «ده مش رقم»).
- The month quota on «كوتة الشهر» is a typed GB field with +/- and the presets kept.
- Fixed the chip highlight: a chip is lit only while the value really equals it, and typing or
  nudging the value re-evaluates every chip on that screen (guest screen and quota sheet).
- Fixed «إضافة من الأجهزة» on الحظر: it opened tab 0, which became الرئيسية in v57, so it looked like
  it threw the user home. It now opens a device picker sheet (name, IP, MAC, احظر per row); closing
  it comes back to الحظر, and when the router session is closed it says so in the sheet instead of
  navigating.
- Sheets can no longer leave the screen: one placement rule (placeSheet) gives every sheet the
  space between the top and the nav bar + system inset, and the body scrolls. The quota sheet pins
  its save button in a footer that stays on screen; the others keep the action at the end of the
  scroll. Checked at 360x640dp with the sheets open.

## v59 (versionCode 59, versionName 5.9) — bottom clearance

- body() adds the tab bar height plus the system inset to the bottom padding of every screen, and the
  connect screen keeps its own padding plus the inset, so the اتصال button and the guest screen's
  last chip row and create button scroll clear of the tab bar and the gesture area.

## v60 (versionCode 60, versionName 6.0) — a code you can type, and a scanner you can drive

- Every invite now carries a six-character code (alphabet without O/0/I/1), stored inside the invite
  payload and in the local invite list, shown under the QR with «انسخ الكود» and the line that it can
  be typed instead of scanning.
- «امسح كود دعوة» on the connect screen now asks first: camera, or type the code. «اكتب الكود» also
  sits on the scanner screen, so the camera is never a trap.
- The typed box takes either the six-character code or the full waslatbayti:// invite; a full invite
  goes through exactly the same parse/verify path as a scanned one.
  Known limit: the six-character code is resolved against the invites stored on this phone. The
  owner's phone holds them, a guest's phone does not, so on a guest's phone the code says plainly to
  use the QR or the long invite. Carrying SSID + password + limits needs far more than six characters,
  and there is no server to look a code up.
- Scanner: torch toggle, pinch-to-zoom (camera zoom range), tap-to-focus (one-shot auto focus, then
  back to continuous), plus the zoom/focus hint line.

## v61 (versionCode 61, versionName 6.1) — one self-contained code

- The invite carries one long code (InviteCode): version byte, id, expiry, quota in MB, speed cap,
  device count, guest name, SSID and password, plus a truncated HMAC, written in Crockford base32
  (no I, L, O, U) and grouped four characters per group with dashes. Around 106 characters, small and
  monospace on the invite screen with «انسخ الكود» and «شارك» (a plain text share intent) instead of
  a big box. The grey INV id is gone from both the invite screen and the guest view: one code only.
- Decoding ignores case, dashes, spaces and newlines and folds O->0, I/L->1, U->V, so a paste out of
  WhatsApp parses. The typed box takes the long code, the waslatbayti:// link, or the six-character
  quick code; all three land on the same guest view.
- The six-character code stays as a shortcut that only resolves on the phone holding the invite, and
  is labelled «كود سريع على الموبايل ده بس» so it never reads as the guest path.

## v62 — بلا حد (unlimited) on invites, and عضو البيت (house member)

Requested from device testing: an invite with no time limit, no data quota and no
speed cap, and a permanent "house member" role that is not a guest.

### بلا حد on a guest invite
Each of المدة / الكوتة / أقصى سرعة gets a «بلا حد» chip next to the numbers.
Picking a number clears that flag for that row; picking «بلا حد» hides the number
field and shows "بلا حد — مفيش رقم بيتحسب على البُعد ده". عدد الأجهزة stays
numeric (1..10): an invite always covers a countable number of phones.

Model: `Invite.noExpiry / noQuota / noSpeed`; `Invite.create(...)` treats a
minutes/quota/speed value <= 0 as unlimited too, so an unlimited invite can never
be stored as "0 minutes" and read back as expired or as a zero quota.

Wire format: `InviteCode` VERSION 2 adds one flags byte (noExpiry, noQuota,
noSpeed, member). Old builds check the version byte and refuse a v2 code with
"الكود مش مقروء" instead of guessing — a v61-or-older phone will not show an
unlimited invite as expired or as zero.

### عضو البيت
Role lives on the invite (`Invite.role`), separate from duration/quota/speed.
Forced permanent and one device. Own list on the devices screen («أعضاء البيت»,
badge count, «شيله» to remove). Member view header says «عضو البيت» and «دائم»
instead of a countdown, with «بلا حد» for quota and speed, plus a note of what a
member can and cannot do.

Enforcement is UI-level only. The app hides block / Wi-Fi name / Wi-Fi password /
router-login actions from a member's phone, and the member cannot touch another
member. The router has one admin password and no per-account model, so anyone who
knows that password can still do all of it from a browser. Members are not slot
counted (guests are not either).

### Devices screen
`devicesBase` now records how many fixed children the screen added before the
live list, so the refresh loop trims only its own rows (a fixed child count broke
when the members section was present). Blocked-devices count is a badge like the
section counters.

Build: versionCode 62 / versionName 6.2. sha256 2dd3f816f312def44e343cd84ef6027efc7eea3e652abcf7f18322d8772ec43b

## v63 — «بلا حد» becomes the first chip of its row

The v62 build put «بلا حد» on the label line, floating beside «المدة» / «الكوتة» /
«أقصى سرعة», so it read as part of the label. It is now the first chip of the
choice row for each dimension, one row of choices: بلا حد · 30 دقيقة · ساعة ·
3 ساعات · يوم (and the same shape for الكوتة and أقصى سرعة).

«بلا حد» hugs its own width, the numbers share the remaining width, so every row
of choices is flush on both sides and no label gets clipped (a five-chip row
cannot be five equal weights inside 320dp at 13sp). While «بلا حد» is on, the
numbers stay in place and read as inert (muted text, faint stroke) and one tap on
any of them turns the limit back on.

Robolectric note: `setSingleLine(true)` on these chips made their text vanish in
the native-graphics capture (text measured, not drawn), so the chips do not use
it. Device rendering was never the problem; the capture was.

Build: versionCode 63 / versionName 6.3, invite code format still v2.

## v64 — one label line, and the same height in both states

Two defects from the v63 renders:

1. The unit was orphaned. `numField` drew its own `label + "  ·  " + unit` line while
   `unlimitedRow` drew the label separately, so a dimension with a limit showed
   «الكوتة» on one line and «· جيجا» alone on the next. The label and its unit are now
   one right-aligned line in every state: «المدة · دقيقة», «الكوتة · جيجا»,
   «أقصى سرعة · Mbps». `numField` was split into the label line plus `fieldBody`, so
   the dimension rows draw the label once and add only the field.

2. The row jumped when «بلا حد» was tapped: the field disappeared and a short note
   took its place. The unlimited state now shows a box of exactly the field's size
   (52dp, same radius, fill and border, 8dp above) holding «بلا حد — مفيش رقم
   بيتحسب على البُعد ده», so the three sections sit at the same y in all three
   states and nothing moves when a chip is tapped.

Also fixed: the chips never showed the values the screen opened with, because
`refreshChips()` only ran from the number field's text watcher. It now runs once at
the end of `showGuest`, so the chip that matches the current value is lit on entry.

Build: versionCode 64 / versionName 6.4, invite code format still v2.

## v65 — the certificate review and the invite review

Two reviews landed together: one security, one UX. Each finding was checked against the code first;
what was real is fixed, what was not is recorded here.

Security.

1. Certificate pinning. `Tls` parsed the router's certificate and then used its key without checking
   it, so anyone on the same Wi-Fi could answer in the router's place and collect the admin password.
   `Pins` now remembers the certificate's public key (SHA-256 of the SPKI) on the first successful
   handshake and refuses any other key before the client key exchange; the same check runs in the
   BouncyCastle fallback through a pinned `X509TrustManager`. Settings → «ثقة شهادة الراوتر» shows the
   learned fingerprint and can forget it, and a refused login opens a sheet with both fingerprints and
   one button to trust the new certificate, which is what replacing the router looks like.
2. Guest verification. The v2 tag was an HMAC with a secret that lived only on the owner's phone, so a
   guest could only print «مش متحقق». The v3 tag is keyed from the network secret the code carries
   (`SHA-256("waslatbayti-invite-v3" 0x00 SSID 0x00 PSK)`), so a guest derives the same key and checks
   the code itself. What that proves, and what it does not, is on the guest screen in plain Arabic: the
   code was written by someone who knew this network's password and has not been edited since; it does
   not prove who wrote it, because without a server or an out-of-band key there is nothing to compare
   against, and a code naming another network is signed with that network's password. So the screen
   names the network before the password is used, and refuses to show a password for a code whose tag
   does not match.
3. Fields after a bad signature. `decode` used to parse every field and set `signed` afterwards. It now
   computes the tag over the payload bytes and compares it before handing back an invite: a bad tag
   returns an error and no fields.
4. Constant time. `Invite.parse` compared the tag with `String.equals`. Both paths now compare bytes
   with `MessageDigest.isEqual`; the padding/MAC path in `Tls` already did.
5. Invite ids. They were a 32-bit `String.hashCode`. `InviteCode.newId()` draws 8 random bytes and the
   code carries all 8, so ids are 64 bits and two invites cannot share one. 500 created in a row, no
   collision.
6. Expiry on a connected guest. The guest screen rendered its countdown once. It now re-renders every
   15 seconds while the invite is live, and at zero it drops the join button and the password and says
   the invite has ended; the owner's card follows its own countdown the same way.
7. Padding oracle. `readRecord` threw a different message for bad padding than for a bad MAC, and
   checked only the last padding byte. It now checks every padding byte, computes the MAC either way,
   and fails with one message for both. A middleman cannot reach this code once the pin is in place;
   this is the second lock.

UX.

8. One invite at a time. The QR screen hid everything behind the newest live invite, and «إذن لضيف
   تاني» revoked the current one on the spot. The screen is now a list: every invite with its own state
   (شغال / خلص وقته / اتلغى / من نسخة قديمة), its own actions, and «إذن جديد» beside it. Revoking asks
   first, and says that the guest keeps the Wi-Fi password so the next step is blocking the device.
9. «بلا حد» and «دائم». The owner's card printed `فاضل ` + `leftText(-1)`, which read «فاضل خلص», and a
   zero quota read as «مفيش». Unlimited, permanent and no-quota states now say what they are.
10. Name and scroll. Every chip tap rebuilt the screen, and the name field was only written back on
    «اعمل الإذن», so a typed name vanished. The name is now written back as it is typed, a chip tap
    rewrites the field and the chips in place, and the page puts itself back where it was.
11. Codes inside a message. `openTypedInvite` required the whole text to be the code. `InviteCode.read`
    now tries the whole text, the longest run of code characters, and each long token, and accepts the
    first that verifies, so a code pasted out of WhatsApp with words around it opens.
12. Decimals. Minutes, Mbps and device count are whole things and a quota takes one decimal; anything
    finer now shows «مفيش كسور هنا» instead of being rounded silently.
13. Long names. Rows wrap to two lines, and tapping the card opens the full record with the name
    selectable.
14. Device search and refresh. The field has a clear button, a line says how many devices the search
    found out of how many are online, an empty result offers «امسح البحث», and the list has a visible
    «تحديث» with the time it was last read instead of only the silent 8-second poll.
15. Ended invites. Expired and revoked invites offer «احظر جهازه» / «شيله من القائمة» instead of
    stopping at a status chip.

From the renders, after the review work: the speed row opened on 0 with no chip lit, which is a value
that row does not accept, so it opens on «بلا حد» (a cap is opt-in) and the field and the lit chip agree
on entry; the settings action rows could overdraw their own label, so the label column takes the leftover
width and is capped at two lines with an ellipsis while the button gets a 96–116dp box, and the row clips
its children; the device search field's EditText hint is not painted by every renderer, so the
placeholder is its own TextView («دوّر على جهاز بالاسم أو العنوان»), and «تحديث القائمة» sits on its own
line under the count. `render/` in the repo draws these screens to PNG without a device (see BUILD.md).

Docs. `README.md` and `BUILD.md` said v56 and v59 while this file was at v64; both now describe v65 and
the v3 code format, and `BUILD.md` documents the pin.

Robolectric note (carried over): `setSingleLine(true)` on the chips makes their text vanish in the
native-graphics capture, so the chips still do not use it.

Build: versionCode 65 / versionName 6.5, invite code format v3 (v2 codes are refused with a reason).

## v66 — the switch knows which way the screen runs

One defect, found in the v65 settings render: the developer switch was off, its subtitle said the
technical information was hidden, and its knob sat on the left. `Toggle` drew the knob in absolute
coordinates (`checked ? w - h/2 : h/2`), which is the left-to-right convention; in a right-to-left screen
an off switch therefore looked on. It now asks the view which way it runs (`getLayoutDirection()`), so
«off» draws the knob on the right and «on» on the left. Every switch in the app is this one view — the
developer switch in settings, «إخفاء الشبكة» in the network screen, the on/off row in the quota sheet and
the row from `Screens.toggleRow` — so all four follow from the one change. The track colour was already
right: accent when on, grey when off.

Build: versionCode 66 / versionName 6.6, invite code format v3.

## v67 — the second security review

Sanad's second review was written against v64. Each point checked against the code as it stands after
v66; the ones already closed are marked so.

1. Token reusable and exposed, no pinning. Pinning was added in v65, and this build tightens when it
   counts: the first handshake only records a *candidate* key, and `Pins.confirm` promotes it to the
   pin when the router has actually answered a login. Until then another key may replace the candidate,
   because on the very first connection the app cannot yet tell the router from a captive portal on the
   same network. The token itself is never written to disk, never put in a URL, and the trace prints it
   as `***(len)`.
2. Automatic relogin and a prefilled password. Real, and changed: the connect screen no longer loads the
   saved password into its field (an empty field means «use the saved one», and the field says so as a
   hint), so the password is not in a view that the eye button can reveal, and the settings screen shows
   «محفوظ ومشفر على الموبايل» instead of the password. The only automatic login is one attempt after a
   reboot the user asked for, and it runs only after `/` answers.
3. Process-wide cookie jar. Real: `CookieHandler.setDefault(new CookieManager(null, ACCEPT_ALL))` put
   every cookie in the process into one jar. Removed. This client already parses `Set-Cookie` out of the
   router's replies and sends the cookies back itself, so the jar was never needed.
4. Retries on a stale status. Real: `login()` retries when `lastStatus == 0`, and `lastStatus` was left
   over from the previous request, so a failed credential attempt could be read as a transport failure.
   `doLogin` now resets `lastStatus` and `lastHead` before it starts, so the retry rule describes this
   attempt only. The client-side 60-second cooldown between attempts and the one-attempt reboot login are
   unchanged.
5. A leftover plain-HTTP path. Real: `get`/`post` had an `if (!https)` branch built on
   `HttpURLConnection` that would have sent `TokenID` over `http://`. `https` is set to true before every
   login, so the branch was unreachable, but it is gone now, along with `open()` and its reader.
6. Login-page detection looping. `get()` follows at most four redirects and then the login-page test
   (`wizard` or a missing token) ends the attempt with an error, so there is no loop. What was open is
   the first-connection case, and the candidate-then-confirm rule in (1) closes it: a captive portal can
   present a certificate, but it cannot answer `/cgi/login` with `ret=0`, so it never becomes the pin.
7. Diagnostics exposing the SSID, a MAC and device data. Real for the trace, which is the text the app
   invites him to share. `redact()` now masks `SSID=` / `X_TP_SSID=`, keeps only the first two octets of
   any MAC, and masks the value of any `Set-Cookie` whatever the cookie is called (it used to know only
   `JSESSIONID`). The app's own screens still show the SSID and MACs: that is his own UI, not shareable
   text.
8. A legacy endpoint with a signature sequence that does not increment. Not changed, and here is why: the
   sequence is the router's own anti-replay counter. The app reads it fresh from `/cgi/getParm` at the
   start of every login and signs `h=<md5(user+pwd)>&s=<seq+len>`; it never reuses a value it read
   earlier. Whether the counter advances between logins is the router's behaviour, and making the client
   invent its own increment would either break the signature the router expects or do nothing, with no
   way to test it from here. What the app can do it already does: the login request only travels inside
   the pinned TLS connection, so a replay needs the router's private key or a position on the wire that
   the pin makes useless.

Kept as they were, because Sanad was right about them: `CredentialStore` still encrypts the saved
password with AES-GCM under an Android Keystore key, and no plaintext password is written to preferences.

Build: versionCode 67 / versionName 6.7, invite code format v3.

## v68 — the third review: what is at rest, what is on screen, what is emphasised

1. The invite file carried the Wi-Fi password in the clear. True, and it was my own regression from v65:
   `usage.json` held `psk` as plain text, and `tok` too, which is the same password in base32. The invite
   does have to carry the password so a guest can join with no server; the copy on this phone does not
   have to be readable. `CredentialStore.seal`/`open` use the same Android Keystore AES-GCM key the router
   password already uses, and the file now stores the SSID and PSK sealed, with no token at all (it is
   rebuilt from the fields when shown). An older file is migrated on the first load: the plain values are
   read, used, sealed and written back, so an invite made in v65–v67 keeps working across the upgrade. If
   the Keystore refuses to seal, the value stays as it is — an invite is never traded for an empty secret —
   and the invites screen says the file could not be sealed instead of dropping anything.
2. Cleartext traffic. True: the manifest said `android:usesCleartextTraffic="true"` and there is no network
   security config in the repo, so that attribute was the whole policy. Now `"false"`. Nothing needs it:
   the router is TLS-only and file sharing is a content:// provider.
3. Clipboard and screenshots. True. `setClip` marked the clip sensitive on 13+ and clears it after two
   minutes, so it is out of the clipboard preview and the clipboard history; and the Wi-Fi password row on
   the code screen is dots until he taps it, so a screenshot or the recents thumbnail does not carry it.
   FLAG_SECURE is deliberately not set on that screen: blocking screenshots would break how a QR is
   actually handed to a guest.
4. Deep links. True: the scheme is BROWSABLE and `handleInviteIntent` rendered whatever arrived. A link now
   opens a sheet that names the network and the name the code claims and says it came from outside the app;
   the in-app scanner is unchanged and still goes straight through.
5. Integrity wording and emphasis. True. The screen said «التوقيع مطابق لباسورد الشبكة» / «الكود سليم
   ومطابق للشبكة», which reads as «the password was checked against the router». Nothing of the sort is
   checked: the tag is an HMAC keyed from the SSID and PSK the code itself carries, so it proves the code
   was not edited after someone who knew that password wrote it, and not who that was. The screens now say
   exactly that, and the certificate-changed sheet puts the emphasis on «تمام، سيبها زي ما هي» with the
   trust action as a red outline — the emphasised button is never the one that changes trust.

Three more claims, checked:

- The pin was in plain SharedPreferences. True. It is now sealed with the same Keystore key, so a file copy
  cannot quietly rewrite which certificate this phone trusts; if sealing fails the plain value is kept.
- A logout loop and an unredacted data trace. No loop exists: `logout()` posts `/cgi/logout` once when a
  session exists, clears the flag and the TLS cache, and is called once from `onDestroy` and once from the
  settings row; the only loops on the login path are the redirect follower (max four hops) and the
  post-reboot waiter, which polls `/` unauthenticated at most 36 times and never a credential. The trace
  was already redacted line by line, but the diagnostics text as a whole carried the phone's SSID in
  `wifiInfo()`, so that is masked now and `getTrace()`/`dataTrace()` run the whole block through
  `redact()` as a last gate.
- The signature sequence. Unchanged, and the v67 answer still holds: the app reads it fresh from
  `/cgi/getParm` on every login and never reuses an earlier value.

The device-bound invite proposal is not in this build: it changes what an invite is, and that is the
user's decision.

Build: versionCode 68 / versionName 6.8, invite code format v3.

## v69 — the fourth review (fifteen points)

Checked against v68 one by one. All fifteen were real except where noted.

RouterClient:
1. `parse()` read `]` anywhere in a line as the end of a record header. True: a device named «Ahmed [TV]»
   produced `hostName=Ahmed [TV]`, and `line.indexOf('[')` started a header at that bracket, so the record
   was cut in two and the rest of the device's fields landed in a record with no stack. A header now has to
   be the first character of the line (`line.startsWith("[")`), which is what the firmware emits.
2. `dtOne()` computed an AES envelope and an RSA signature and then sent the plain body. True as to the dead
   work: `plain`, `b64`, `sign` were built and only `plain.substring(...)` went out. The reviewer's «and is
   unused» is not right — `dataTrace()` calls it three times and it is in the trace he can turn on — so the
   method stayed and the envelope, the signature and the 404/500 retry that re-sent the same body are gone.
3. Redaction missed single-quoted tokens. True: the pattern only matched `token="…"` while the parser reads
   `token\s*=\s*["']…["']`. Added the single-quoted form and a bare `token=abc123` form.
4. `retOf()` returned 0 for an empty body, and 0 means success. True: a router that answered with nothing was
   read as a successful login. It now returns -1, and `retMeaning(-1)` says «مفيش رد واضح من الراوتر».
5. Changing the host reset TLS but kept cookies, the token and `loggedIn`. True: the session of the previous
   router carried into the next one. `useHost()` now clears all three when the host actually changes.

UsageStore:
6. A device with no measurement showed its whole quota as free. True: `remaining()` returned `bytes - max(0,
   usage)`, and `usage()` is -1 for a device the phone never measured, so the -1 became 0 and the whole quota
   read as remaining. `remaining()` now returns -1 and the screens say «مش متقاس» (`Screens.remainText`).
7. Rounding could call a quota exhausted at 99.5%. True: `Math.round` at 995/1000 gave 100 while bytes were
   left. It floors now and caps at 99 while any byte remains.
8. A read created an empty quota entry. True: `quota()` inserts, and the usage screen, the device detail and
   the quota sheet all called it, so opening a screen wrote a zero-byte quota into the file. Reads use
   `peek()`, which returns a shared empty quota and never inserts. Writes still use `quota()`.
9. Writes went straight at `usage.json`. True: a throw mid-write left a truncated file that the next load
   could not parse, and that lost the invites too. `save()` writes `usage.json.tmp`, `getFD().sync()`, then
   renames over the real file (with a copy fallback if the rename fails).
10. Migration re-sealed every invite on every load. True: `migrate()` ran the sealing loop unconditionally and
    only the return value was gated. It returns early unless `needsMigration`.
11. A single `read()` could come back partial. True: `in.read(buf)` was called once and its count used as the
    whole file. Now it loops until the buffer is full or the stream ends.
12. One malformed invite stopped the invites after it. True: the loop had no per-item guard, and one bad row
    threw out of `fromJson` and dropped the rest. Each invite is read in its own try/catch now.
13. `periodStart` was stored and never read. True: nothing in the app read it; it is out of `Quota`, out of
    the JSON, and the line in the quota sheet that set it is gone.

Two more:
14. Automatic relogin after a reboot. True as a gap: `reloginAfterReboot` sent the saved admin password as
    soon as any page came back, with no check that this phone had ever logged into that router. It now
    returns to the manual connect screen unless `Pins.has(ip)`. The «the reboot was started by the app» half
    was already true by construction — the only caller is `doReboot()` → `waitForRouter()`.
15. The diagnostic trace was in the default shared text. True: `getTrace()` and `dataTrace()` were appended
    to the text the copy button takes, whether or not he wanted them. The diagnostic screen now has a
    «التتبع الكامل» switch, off by default; when it is off the text carries the probe results and says the
    trace is switched off.

Held from v68, in this build: the external-link sheet's secondary button reads «افتحه», and the
certificate-changed sheet's primary reads «تمام، ارفض الشهادة الجديدة» (it says what it does: it refuses the
new certificate and keeps the pinned one). The emphasis on that sheet stays on the button that keeps the
current certificate.

Build: versionCode 69 / versionName 6.9, invite code format v3.

## v70 — the white theme, and a way out of a changed certificate

The theme is a token change, not a rewrite: Ui.java holds every colour, so BG / CARD / FIELD / STROKE /
ACCENT / TXT / MUTED / GREEN / RED became the light values (page #F2F3F5, card #FFFFFF, hairline
#E7E9EE, field #F5F6F8, accent and primary #0E7A46, text #161A22, muted #6C7484, red #D23A3F), the
gradient on the primary button became the same green, the nav and the sheets became white, and the
status and navigation bars ask for dark icons because a light page needs them. No screen changed its
structure.

The certificate problem on his phone: the pin is the router's public key, remembered on the first
successful login and compared on every handshake, so a firmware update that regenerated the router's
key is enough to stop the connection. v69 already had a way to accept the new key, but the emphasised
button on the sheet was the one that refused, and the sheet never said which one solves it. v70:
- the sheet names the old fingerprint and the new one, says in plain Arabic what a changed certificate
  means (router replaced, reset or updated, or someone on the same Wi-Fi pretending), and says that the
  connection stops until he decides;
- the accept action is a full sentence with a line above it explaining that the new fingerprint is
  stored in place of the old one and will be what the next connection compares against;
- the connect screen carries a «شهادة الراوتر» row that opens the same sheet with no session, which is
  exactly the state a mismatch leaves him in, since the nav and settings are hidden while disconnected;
- Settings' action is now «نسيت شهادة الراوتر — سجّلها من جديد», which forgets the pin so the next
  handshake learns the certificate that answers.
The check is untouched: an unexpected certificate still fails the handshake before a request is written,
and only an explicit tap records a new one.

Build: versionCode 70 / versionName 7.0, invite code format v3.
