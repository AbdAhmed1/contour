# Contour — WE VN020-F3 router app (Android)

A native Android app that talks to the web UI of the **TP-Link VN020-F3** router that WE (Telecom Egypt) ships,
so the owner can see connected devices, block them, change the Wi-Fi name/password, set a per-device speed limit
and read total usage from the phone.

**Status: login works. The data path is the open problem — every data call answers `404`.**

Login was solved on the device: the classic path expects `UserName` as the *raw* username under RSA, not
`base64(username)`. With that fixed the router returns `$.ret = 0`, issues a `JSESSIONID`, and the home page
carries a real `token`. Data calls (`/cgi?<act>`) still return `404`, which is what we are working on now.

---

## The hardware

| | |
|---|---|
| Model | TP-Link VN020-F3 (TD-W9960 family), WE firmware, Egypt |
| Address | `http://192.168.1.1` → `302` → `https://192.168.1.1:443` |
| Open ports | 80, 443 only (verified by port scan from the phone) |
| TLS | **TLS 1.0 / 1.1 only, RSA key exchange, AES-CBC / 3DES / RC4 ciphers.** SSLv3 refused. Chrome and Android's own TLS stack refuse it (`ERR_SSL_VERSION_OR_CIPHER_MISMATCH`), which is why the stock browser can never open the page |
| RSA key | 1024-bit (`nn` = 256 hex chars), `ee` = 010001 |
| Admin username | `admin` (the firmware forces it: `INCLUDE_LOGIN_USERNAME = 0`) |

## What the app already does

* `Tls.java` — a hand-written TLS 1.0/1.1 client (RSA key exchange, AES-CBC-SHA, HMAC-SHA1, TLS PRF, explicit IV
  for 1.1, self-signed certs accepted, no cipher policy, no minimum key size). This is the only thing that gets
  through the router's TLS stack. Verified end-to-end against a local OpenSSL TLS 1.0/1.1 server.
* `HelloProbe.java` — sends hand-built `ClientHello`s (one protocol + one cipher, no extensions) to find out what
  the router accepts. On this unit: TLS 1.0 and TLS 1.1 with all RSA-CBC suites → `ok`; SSLv3 → reset.
* `RouterClient.java` — the WE/TP-Link "Agile" web-UI client: login, session cookies, token, data calls.
* `MainActivity.java` — the 7 screens (connect, devices, block, network, usage, speed sheet, settings) plus a
  diagnostics screen and a "download the router's own web files" tool.
* `UiFetch.java` — pulls the router's `html/js/css` over the working stack and zips them, so the firmware's own
  code can be read instead of guessed at.
* `Diag.java` — raw HTTP/TLS probes with the exact status line, headers and body of every step.

## The login path we use (verified on the device, 27 Dec)

```
POST /cgi/getParm            -> var ee="010001"; var nn="<256 hex>"; var seq="0"; $.ret=0;
POST /cgi/login?UserName=<RSA("admin")>&Passwd=<RSA(base64(password))>&Action=1&LoginStatus=0
                             -> $.ret = 0 on success, 71233 = wrong password
GET  /                       -> var token="..."   (sent back as the TokenID header)
POST /cgi/clearBusy
POST /cgi?<act>              -> body: "[<OID>#<stack>#<parent>]0,<n>\r\n<attrs>"
```

**The detail that broke us for hours:** `UserName` is RSA over the *plain* username (`admin`), while `Passwd` is
RSA over `base64(password)`. Using `base64` for the username as well still returns `71233`, so it looks exactly
like a wrong password.

* RSA: PKCS#1 v1.5 padding, 256 hex chars for the 1024-bit key (`encrypt.js` `$.rsa.encrypt`).
* `/cgi/getGDPRParm` and `/cgi_gdpr` answer **500** on this unit (`INCLUDE_LOGIN_GDPR_ENCRYPT = 0`), so the
  encrypted-envelope path does not exist here.
* Without a session every data call answers **500**; after login they answer **404**.
* Lockout counters (from `frame/login.htm`): `authTimes` counts failed attempts, at `>= 5` the router locks for
  `600 - forbidTime` seconds (10 minutes).

## The problem now: data calls answer 404

With a valid session and a real token, every data call comes back `404 Not Found` (106-byte HTML body):

```
POST /cgi?5
TokenID: d6f60bce803ef6b3b8d71c7e52674a
Content-Type: text/plain

[LAN_HOST_ENTRY#0,0,0,0,0,0#0,0,0,0,0,0]0,4
IPAddress
MACAddress
hostName
Active
```

Things we already know and have tried:

* `js/proxy.js` builds the URL as `"/cgi?" + act + "&"`, strips the trailing `&`, and posts the body
  `[OID#stack#pStack]index,count\r\n` + attribute lines (no leading act line) — that is what we send.
* `TokenID` is always set (the value from the home page), `Content-Type: text/plain`.
* The app also tries `POST /cgi` with the act as the first body line, and `POST /cgi?<act>&`; all three are
  logged with their status and first 160 chars of the response.
* Attribute lines for a GET are bare names (that is what `$.toStr(array, "=", "\r\n", true)` produces);
  `name=value` is used for SET.

Also still open from before: the router serves the **open-WAN wizard** to unauthenticated visitors instead of a
login form (`X_TP_IsFD` never cleared), which is why the admin page never renders in a normal browser.

## What we want from a review

1. Why would `POST /cgi?5` with a valid `TokenID` and a valid `JSESSIONID` return `404` on this firmware — wrong
   path (`/cgi` vs `/cgi?<act>` vs something else), a required header, a `Referer`, or a session check that
   answers 404 instead of 401?
2. The exact URL and body `$.exe()` produces on the WE build (we only have the generic TD-W9960 `proxy.js`).
3. Whether `X_TP_IsFD` / the open-WAN state changes which CGI paths exist (the `openWan` page posts to
   `/cgi_open?`, which suggests a second endpoint family).

## Build

No Gradle. The app is built with the plain SDK tools (`build.sh` documents every step):

```
aapt2 compile res -> aapt2 link -> javac -> d8 -> zip classes.dex -> zipalign -> apksigner
```

Requirements: Android SDK build-tools + `android-35/android.jar`, JDK 17, and the BouncyCastle jars
`bcprov`, `bcutil`, `bctls` (1.78.1) in `libs/` — they are **not committed** (licence/size); `build.sh` lists
the exact versions. BouncyCastle is only a fallback; the primary transport is `Tls.java`.

## Notes

* No keystore, signing key or credential is in this repo.
* Arabic UI, RTL, package `com.contour.router`.
