# `build/` - prebuilt inputs for the web build

These files let `scripts/build-web.sh` produce `dist/` without needing a development Tinydroid binary to run inside the build environment. They are project inputs, not part of the deployed site.

## `apks/`

Fallback copies of the two demo apps, built from `demo-apps/` with `tests/apk.sh`:

- `tiny-sketch.apk` (16,871 bytes)
- `pocket-notes.apk` (16,871 bytes)

`scripts/build-web.sh` rebuilds both from source when the Android build tools are present and only falls back to these copies if they are not.

## `known/`

Scanner metadata for the two demo apps, in the format Tinydroid keeps under `/data/system/apps` after scanning an APK:

- `data-app-sketch.apk.{act,png,txt}`
- `data-app-notes.apk.{act,png,txt}`

`tools/mkpack.py --known build/known ...` places these into the packs as `/system/etc/apps/system-app-sketch.apk.*` and `/system/etc/apps/system-app-notes.apk.*`, so the home screen shows each app's name and icon immediately on first start. The `.txt` files record the APK size on their first line (`3 <bytes>`). If a rebuilt APK has a different size, the build script drops that metadata and the app is scanned on first launch instead.

These files were produced by letting Tinydroid v0.11.5 (Windows build) scan the two APKs against the same system image.

## `idx/tinydroid.idx`

The shared class index (185,588 bytes) that `tools/mkpack.py` packs into `system.pack` for the framework and demo classes. Upstream's `tools/web.sh` generates this by starting the development host binary once so that it scans the system image and apps and writes `data/cache/classes-*.idx`. The development binary refuses to start inside a virtual machine or container, so this copy was taken from a scan of the same image and demo APKs done with the Windows Tinydroid v0.11.5 build.

To regenerate it on a machine where a development build can run directly (not in a VM/container), after the bundled apps are built:

```bash
# from the upstream source tree, with image/ ready and a quick dev build in target/quick/tinydroid
D=$(mktemp -d)
target/quick/tinydroid --sys image --data "$D/root" --log 5 \
  --app <path>/tiny-sketch.apk --app <path>/pocket-notes.apk --script "wait 4000"
ls -S "$D/root/data/cache"/classes-*.idx | head -1   # copy this file to build/idx/tinydroid.idx
```

`TINYWASM_INDEX=/path/to/classes-*.idx bash scripts/build-web.sh` packs a different index without editing the project.
