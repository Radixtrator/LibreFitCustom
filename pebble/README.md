# LibreFit Pebble companion

A watchapp for Pebble watches (PebbleOS) that shows the workout running in LibreFit on the phone,
and lets you act on it from the wrist.

## What it shows

- The exercise being trained, its load and repetitions (`60 kg x 8`), and which set of how many it
  is (`Set 2/4`).
- The rest timer, counted down by the watch itself (`Rest 1:12`), in orange for the last ten seconds
  and in green as `GO!` when it is over, with a double vibration.
- Bodyweight sets without a load, timed sets as `m:ss`, and `Done` once every set is completed.

## Buttons

| Button | Action |
| --- | --- |
| Select | Complete the set shown on screen (starts its rest, like ticking it in the app) |
| Select (hold) | Take the last completed set back |
| Up | Add 10 seconds to the running rest |
| Down | Take 10 seconds off the running rest |
| Down (hold) | End the rest now |
| Back | Leave the watchapp |

## Building and installing

The watchapp is a plain Pebble C project (no PebbleKit JS, so that the AppMessages go to the
Android app instead of a JS environment).

```shell
pebble build
pebble install --phone <ip of your phone>
# or, signed in to the Rebble appstore tooling:
pebble install --cloudpebble
```

Requires the [Pebble Tool](https://developer.rebble.io/guides/getting-started/install-sdk/) with
SDK 4.x. `pebble build` produces `build/librefit-companion.pbw` for every supported platform
(aplite, basalt, chalk, diorite, emery, flint, gabbro).

## How it talks to the phone

The phone side is `org.librefit.app` (see `PebbleSync.kt` in the Android app), which mirrors the
workout with [PebbleKit Android 2](https://github.com/pebble-dev/PebbleKitAndroid2). The packages of
the app are listed in `companionApp` of `package.json`, which is how the Pebble phone app knows to
hand the messages of this watchapp to LibreFit.

- **Phone → watch**: a dictionary with the exercise, load, reps, set number, state, rest seconds,
  rest length and a sequence number. It is only sent when the watch has to change; the watch counts
  the rest down on its own, so nothing is sent per second.
- **Watch → phone**: a `COMMAND` code (complete set, undo the last set, rest ±10 s, end the rest)
  and the `SEQUENCE` of the state the watch was showing, so a command pressed on a stale screen is
  dropped instead of landing on the wrong set.

Turn the watchapp on in LibreFit's settings (Settings → General → *Pebble watchapp*) and start a
workout: the watchapp is brought up on the watch (or open it by hand from the launcher).

The message keys and command codes are declared in `package.json` here, in `src/c/main.c`, and in
`PebbleSync.kt` / `PebbleCommand.kt` on the Android side; they have to be changed together.
