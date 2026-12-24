# Sandbox native programs: sources, licenses and source release

The Vexia Zovex sandbox ships three executables, all in `app/src/main/jniLibs/arm64-v8a/`; they are installed with the APK into `nativeLibraryDir`.
Vexia Zovex only ever runs them as subprocesses and never links them.

| File | What it is | Source | Version | License |
|---|---|---|---|---|
| `libproot.so` | PRoot itself, statically linked with talloc | PRoot: the `proot` source archive from `sources.lock` plus `patches/proot-*.patch`; talloc: the `talloc` source archive from `sources.lock`, compiling only `talloc.c`, unmodified | PRoot 5.4.0, talloc 2.4.3 | GPL-2.0-or-later (PRoot), LGPL-3.0-or-later (talloc) |
| `libproot_loader.so` | PRoot's loader (static, `-nostdlib`) | the same PRoot source archive | 5.4.0 | GPL-2.0-or-later |
| `libvexia_zovexrun.so` | Vexia Zovex's sandbox launcher (timeouts, network cut-off, cleanup, pseudo-terminal) | `app/src/main/cpp/vexia_zovexrun/vexia_zovexrun.c` | ships with Vexia Zovex | MIT |

Full license texts and copyright notices (`licenses/THIRD_PARTY_NOTICES.md`) live in `licenses/` at the repository root.

## Bundled runtime

The runtime (a minimal Alpine 3.22 root filesystem plus packages such as Python and Node) ships with the APK at
`app/src/main/assets/runtime/rootfs.tar.xz`. On the phone's first launch of Vexia Zovex it is unpacked in the background into `files/sandbox/rootfs`, with no network access.

- `runtime/sources.lock`: the minimal root filesystem's URL and SHA-256, plus each package's repository, version, APKINDEX checksum and the `.apk` SHA-256.
- `runtime/pip-requires.lock`: the wheels baked into `site-packages` (name, version, file name, download URL, SHA-256, license). At build time each SHA-256 is
  verified and the wheel is unpacked directly — pip never runs, so neither offline builds nor rebuilds depend on PyPI; after a Python minor-version bump the
  dependency set is re-resolved against the wheels' own tags. Like `sources.lock`, this file is a required build input; the build fails without it. The lock
  must list the full runtime dependency closure of those wheels: the build resolves each wheel's `Requires-Dist` from `METADATA` (extras excluded) against the
  runtime's Python and platform, and fails on a missing entry, a version mismatch, or two dist-infos with the same name — because unpacking a wheel does not
  install its dependencies the way pip would. Wheels are also code shipped with the APK, so `license` is a required field (recording the license the wheel's
  own `METADATA` declares): for wheels under GPL/LGPL/MPL, `runtime-sources.py` fetches the sdist of the same version for the source package.
- `build-runtime.py`: downloads and verifies everything in `sources.lock`, then assembles `rootfs.tar.xz`. apk never runs: packages are unpacked according to
  apk's layout, and `/lib/apk/db/installed` is written from the packages' signed metadata, so apk inside the runtime sees a consistent database.
  Every `.apk` is checked: the SHA-256 from the lock file, its own RSA signature (public key taken from the pinned minimal root filesystem), the control
  section checksum against APKINDEX, and the data section against the `datahash` in the signed `.PKGINFO`. Install scripts and triggers that would execute on
  the phone must be listed one by one in `SCRIPTS_NOT_RUN` (pinned by content SHA-256, with a note on why not running them is still correct), otherwise the
  build fails.
  It also generates `app/src/main/java/com/wangzan101/vexia_zovex/cap/sandbox/BundledRuntime.kt` (version, SHA-256, size) and
  `app/src/main/assets/runtime/packages.json` (every package, version and license; the "Open source licenses" page is generated from it).
- The artifact is byte-for-byte reproducible:

```bash
python3 tools/sandbox/build-runtime.py --resolve   # re-resolve dependencies after an Alpine point release or package change; rewrites runtime/sources.lock
python3 tools/sandbox/build-runtime.py             # generate rootfs.tar.xz, BundledRuntime.kt, packages.json
python3 tools/sandbox/build-runtime.py --check     # regenerate and compare with the checked-in artifacts; exit 1 on mismatch or missing artifact
```

`WANT` in `build-runtime.py` must match core's `SANDBOX_PACKAGES` (verified by `BundledRuntimeTest`).

`--resolve` computes the dependency closure from the branch index. When the minimal root filesystem is older than the index, a package keeps the root
filesystem's version in the runtime (an `apk` entry in the lock file cannot replace a package the root filesystem ships), so if some package requires that
exact version `--resolve` fails outright and reports which minirootfs version to move to.

The runtime includes `tzdata`. Every time a command starts, `ProcRunner.env` writes the phone's current IANA time zone into `TZ`, so the local time in the
shell, Python and Node matches the phone's, including daylight-saving and historical offset rules; after the phone switches time zones the next command picks
the change up.

## Files

- `sources.lock`: one line per source archive: `name version url sha256`. Builds and source packages use only the archives listed here; each download is
  verified against its SHA-256 first.
- `patches/`: changes to upstream sources, named `<name>-<number>-<description>.patch`, applied in file-name order with `patch -p1`. Patches follow the license
  of the component they modify.
  - `proot-0001-exitkill.patch`: adds `PTRACE_O_EXITKILL` to PRoot's trace options, so when PRoot exits (even if killed with SIGKILL) the kernel kills every
    traced process and sandboxed commands cannot keep running in the background.
  - `proot-0002-seccomp-trap-enosys.patch`: Android's seccomp policy for apps sends SIGSYS for new system calls (io_uring, clone3, faccessat2, epoll_pwait2,
    rseq, …) and takes priority over any later-installed filter, so a sandboxed program dies the moment it probes one. PRoot turns such SIGSYS stops
    (`si_code == SYS_SECCOMP`) into a `-ENOSYS` return with the signal cancelled, letting the program fall back to its own path; on arm64 a faccessat2 carrying
    only `AT_EACCESS` is rewritten to faccessat (an app process's real and effective identities are always identical, so the two are equivalent) and the
    permission decision still comes from the kernel.
  - `proot-0003-arm64-new-path-syscalls.patch`: PRoot 5.4.0's arm64 syscall table only goes up to statx (291); later calls are unknown to PRoot, and when the
    platform allows them they reach the kernel with untranslated paths and execute against host paths (for example musl's `faccessat(…, AT_EACCESS)` tries
    faccessat2 first and checks the wrong file). These numbers are added and hooked into PRoot's seccomp tracing list: faccessat2 and fchmodat2 translate
    paths just like faccessat and fchmodat; execveat (which bypasses execve's handling), openat2 (its `RESOLVE_*` rules apply to the in-sandbox directory
    tree), io_uring_setup (path operations outside the syscall path), the new mount interface (open_tree, move_mount, fspick, mount_setattr, open_tree_attr)
    and setxattrat-style *xattrat plus file_getattr/file_setattr all return `-ENOSYS` so callers fall back to the old calls, which PRoot translates normally.
    The table lookup's bounds check is fixed at the same time (`index > length` becomes `>=`).
  - `proot-0004-link2symlink-fstat-nonfile.patch`: the link2symlink extension lstats the descriptor's `/proc` link as a path when fstat returns; for pipes,
    sockets and the like (`pipe:[…]`) the lstat fails and the original code went on to read an uninitialized stat struct, which — depending on leftover stack
    values — sometimes turned a successful fstat into -1 (EPERM). Programs that check the standard descriptors at startup (node aborts outright) therefore
    failed at random. The fix: do nothing when lstat fails; only check the `" (deleted)"` suffix after the link was read; return -errno instead of -1 when the
    link target is gone.
- `build-native.sh`: downloads the sources from `sources.lock`, verifies their SHA-256, applies the patches, and cross-compiles the three programs with NDK
  28.2.13676358 (API 30).

## Reproducible builds

```bash
export ANDROID_NDK_HOME=$ANDROID_HOME/ndk/28.2.13676358
tools/sandbox/build-native.sh           # build and overwrite the artifacts in app/src/main/jniLibs/arm64-v8a/
tools/sandbox/build-native.sh --check   # rebuild only and compare SHA-256 with the checked-in artifacts; exit 1 on mismatch
```

The build applies path-prefix mapping and writes no build-id, so the same NDK produces byte-identical artifacts. `--check` confirms the binaries in the
repository really come from these sources.

## Shipping the source package with every APK release

Every APK release must package the source archives listed in `sources.lock`, `patches/`, the build scripts and the licenses as
`vexia_zovex-<version>-gpl-sources.tar.gz`, on the same release page as the APK. Run from the repository root:

```bash
set -euo pipefail   # stop on any failure; never publish a package missing sources
VERSION=$(sed -n 's/.*versionName = "\(.*\)".*/\1/p' app/build.gradle.kts)
NAME=vexia_zovex-$VERSION-gpl-sources
OUT=build/gpl-sources/$NAME
rm -rf "$OUT" && mkdir -p "$OUT"
while read -r name version url sum; do
  case "$name" in ''|'#'*) continue ;; esac
  curl -fsSL "$url" -o "$OUT/$name-$version.tar.gz"
  echo "$sum  $OUT/$name-$version.tar.gz" | shasum -a 256 -c -
done < tools/sandbox/sources.lock
cp -R tools/sandbox/patches tools/sandbox/sources.lock tools/sandbox/build-native.sh tools/sandbox/README.md "$OUT/"
cp licenses/GPL-2.0.txt licenses/GPL-3.0.txt licenses/LGPL-3.0.txt "$OUT/"
# For every GPL/LGPL/MPL package in the runtime: Alpine's build recipe (pinned to the aports commit the package records) plus the upstream source, each verified by SHA-512;
# copyleft wheels baked into site-packages (license recorded in runtime/pip-requires.lock) use the sdist of the same version, verified against PyPI's SHA-256
python3 tools/sandbox/runtime-sources.py "$OUT/runtime"
cp tools/sandbox/build-runtime.py tools/sandbox/runtime-sources.py app/src/main/assets/runtime/packages.json "$OUT/runtime/"
cp -R tools/sandbox/runtime "$OUT/runtime/lock"
COPYFILE_DISABLE=1 tar -czf "build/gpl-sources/$NAME.tar.gz" -C build/gpl-sources "$NAME"
```

This produces `build/gpl-sources/vexia_zovex-<version>-gpl-sources.tar.gz`. Before uploading, list it with `tar -tzf` and confirm it contains the two source
archives, `patches/`, a directory per GPL/LGPL/MPL package under `runtime/`, a directory per copyleft wheel, and `runtime/SOURCES.txt` (sources such as gcc are
large; the whole package runs to several hundred MB).
