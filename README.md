# Contour — WE VN020-F3 router app (Android)

A native Android app that talks to the web UI of the **TP-Link VN020-F3** router that WE (Telecom Egypt) ships,
so the owner can see connected devices, block them, change the Wi-Fi name/password, set a per-device speed limit
and read total usage from the phone.

**Status: blocked on one thing — the router rejects every login attempt with `71233`.**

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

## The login path we use

This firmware answers on the **classic** path, not the GDPR one:

```
POST /cgi/getParm            -> var ee="010001"; var nn="<256 hex>"; var seq="0"; $.ret=0;
POST /cgi/login?UserName=<RSA(base64("admin"))>&Passwd=<RSA(base64(password))>&Action=1&LoginStatus=0
                             -> $.ret = 0 on success, 71233 = wrong password
GET  /                       -> var token="..."   (sent back as the TokenID header)
POST /cgi?<act>              -> body: "<act>\r\n[<OID>#<stack>#<parent>]0,<n>\r\n<attrs>"
```

* RSA: PKCS#1 v1.5 padding, 256 hex chars for the 1024-bit key.
* `/cgi/getGDPRParm` and `/cgi_gdpr` both answer **500** on this unit, so the GDPR/encrypted-envelope path is
  not available here.
* Without a session every data call (`/cgi?1`, `/cgi/info`, `/cgi_gdpr`) answers **500**, so there is no
  unauthenticated read path.

## The problem

`/cgi/login` returns **`71233` (`ERR_HTTP_ERR_USER_PWD_NOT_CORRECT`) for every password tried**, including the
value printed on the router's sticker. The request shape is accepted — the router decrypts the RSA payload and
reaches its password comparison — so this is a credential rejection, not a malformed request.

At the same time the router serves the **open-WAN setup wizard** to every unauthenticated visitor instead of a
login form:

* `GET /` returns the shell page whose script calls `$.loadPage("pc-scroll", "openWan.htm")`
* `openWan.htm` is the first-time internet-setup page (PPP username + `@tedata.net.eg` suffix + password + Next)
* the firmware picks wizard vs login from `X_TP_IsFD` inside `IGD_DEV_INFO` (`1` = first run, `3` = done); the
  flag was never cleared when the line was configured, and clearing it needs a logged-in data call
* the admin login form on this firmware has **no username field**, so a page with both fields is the wizard,
  not the login

The line works fine (the user is online through this router). The admin password was set by the WE technician
who installed it and is not known to the owner.

## What we want from a review

1. Is there a way into the admin area on this firmware state (wizard flag set, internet up) that does not
   depend on the admin password — e.g. a different endpoint, an unauthenticated CGI, or a session the httpd
   issues before login?
2. Is `71233` really only "wrong password", or can it also be returned when the RSA payload decrypts but the
   firmware fails to match its own encoding (e.g. it expects a different plaintext than `base64(password)`)?
3. Anything in the classic Agile login flow we have wrong: the exact `Passwd` plaintext, `Action`/`LoginStatus`
   values, or a required header/cookie we are missing.
4. The post-login data path (`/cgi?<act>` + `TokenID`) is unverified because we never got a session. A note on
   what that endpoint expects on this firmware would help.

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
