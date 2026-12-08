# Tesla Shortcuts

Android app for one-tap Tesla shortcuts: home-screen icons and widgets that run a chain of
commands (for example climate on → 22 °C → driver seat heat high → steering wheel heat) on a
Tesla, through Tesla's official Fleet API.

- Commands are signed on the phone with Tesla's Vehicle Command Protocol (a Kotlin port of the
  signer from [teslamotors/vehicle-command](https://github.com/teslamotors/vehicle-command)).
  No proxy server is needed.
- The app's private key never leaves the phone (stored encrypted with the Android Keystore).
- Costs nothing within Tesla's $10/month Fleet API credit for personal use.

## Install

Download `TeslaShortcuts.apk` from the [latest release](../../releases/tag/latest) on the phone and
open it (allow "install unknown apps" for your browser when asked). Every push to `main` builds a
new APK there.

## One-time setup

1. **Tesla developer app** (developer.tesla.com): grant type "Authorization Code and
   Machine-to-Machine", allowed origin `https://futureinkllc.github.io`, redirect URI
   `https://futureinkllc.github.io/callback/`, scopes Vehicle Information, Vehicle Commands,
   Vehicle Charging Management. Add a payment method and a low billing limit.
2. In the app, open **Setup**:
   1. Enter the client secret (the client ID is prefilled), pick the region.
   2. **Generate key**, then publish the public key in the
      [futureinkllc.github.io](https://github.com/futureinkllc/futureinkllc.github.io) repo at
      `.well-known/appspecific/com.tesla.3p.public-key.pem`. Use **Check** to verify.
   3. **Register** the domain with Tesla.
   4. **Sign in** with your Tesla account.
   5. **Load cars** and pick yours.
   6. **Pair key**: approve the key in the Tesla app, then **Test** (flashes the lights).
3. Create shortcuts, then use **⋮ → Add to home screen**, or add the *Tesla shortcut* widget.

## Development

```
./gradlew :app:assembleDebug        # build
./gradlew :app:testDebugUnitTest    # unit tests
```

`InteropTest` checks the Kotlin signer against Tesla's Go reference verifier. It runs when
`TESLA_INTEROP_VEHICLE` points to a binary built from `tools/interop-vehicle` inside a checkout of
teslamotors/vehicle-command (`cp -r tools/interop-vehicle <vehicle-command>/cmd/ && go build ./cmd/interop-vehicle`);
otherwise it is skipped.
