# On a phone with an x86_64 processor

PocketNT's kernel is not tied to a processor: `trap_x64.cpp`, `cpu_x64.cpp` and `enter_x64.S` are the same code that
carries Windows programs on a Linux computer for x64, and the seccomp filter already names
`AUDIT_ARCH_X86_64` on that processor (`trap.cpp`). What was missing was everything around it: the build made only
`arm64-v8a` libraries, the app asked Microsoft for `A64FRE` images, and the programs it offers are ARM64 ones.

This fork adds that. On a phone whose `Build.SUPPORTED_ABIS[0]` is `x86_64`:

| Part | Before | Now |
|---|---|---|
| Kernel, graphics and sound helpers | `kernel/CMakeLists.txt` built them for `arm64-v8a` only | built for `x86_64` too, with `--target=x86_64-linux-android33` |
| The APK | `scripts/build_apk.sh` packed `lib/arm64-v8a` | packs `lib/x86_64` with `CPU=x64` |
| Windows | `WindowsImage.java` had the `A64FRE` files only | the `x64FRE` files of the same build, 19 languages |
| Programs | ARM64 installers | x64 installers, with the sums of the files checked |
| Updates | `Newest.java` read `architecture.arm64` | reads `architecture.x64` |

The whole Windows for x64 runs its 32-bit programs itself, so nothing is added for them as on Arm (`pntsetup add … x86`),
and Prism is not needed: x64 programs run as they are.

## The image base, which had to move

The kernel is linked `-static` with `--image-base` so that it sits far from where programs go. On Arm that base is
`0x1F00000000`. On x86_64 that killed the program before a single line of it ran: bionic's own beginning, before `main`,
resolves what its C library leaves for the processor to choose through 32-bit sign-extended addresses, and anything from
2 GB up is lost on the way. Measured on an x86_64 machine: `0x10000000`, `0x40000000` and `0x60000000` run;
`0x80000000`, `0x100000000` and `0x1F00000000` die with `SIGSEGV` before the first constructor, the processor sent to
`0x1003e0002` (an address that is in no mapping). x86_64 therefore links at `0x60000000`, which is under 2 GB, above
the 32-bit images at 0x400000 and below the session heap at 0xC0000000.

## What has not been proved

It has been built for `x86_64` and not run on a phone yet. Where it can end:

- **The seccomp filter.** On Android the filter that turns Windows' `svc`/`syscall` into a signal must be installable by
  the app. Nothing in the filter depends on the processor, but this has only been tried on ARM64 phones.
- **32-bit Windows programs.** On Linux these need a kernel with `fsgsbase` and 32-bit syscall entry (5.9 or newer). An
  Android kernel has the second only if `CONFIG_IA32_EMULATION` is set, and Android's own seccomp policy may refuse the
  first `int 0x80` a program makes. If it does, x64 programs still run and 32-bit ones do not.
- **The GPU.** `pntgpu` is the same Vulkan process, built for x86_64. It needs a Vulkan driver the phone offers to apps;
  where there is none, Direct3D draws with WARP, and the desktop still works.
- **Importing a Vulkan driver.** `VulkanDrivers.java` checks that an imported driver is an ELF of *this* phone's
  processor. On x86_64 that is `EM_X86_64`, so a Turnip or Adreno package (AArch64) is refused with a message that says
  so, and an x86_64 ICD — lavapipe, SwiftShader, or Intel's ANV where `/dev/dri` is reachable — is accepted.

## Build

```
ANDROID_NDK_HOME=… CPU=x64 ./scripts/build_kernel.sh   # build/android-x64: pocketnt, pntgpu, pntvk, pntgl, pntvideo,
                                                       # pntsound, pntsetup, libpntbuf.so
ANDROID_HOME=…     CPU=x64 ./scripts/build_apk.sh       # build-apk/PocketNT.apk, lib/x86_64
```

The Windows image is downloaded by the app at setup, as on Arm: Windows 11 Pro 26H2, build 26300.10251, in the language
chosen, `x64FRE` instead of `A64FRE`. A license for Windows 11 is still the user's.

## Check the phone first

```
adb shell cmd gpu vkjson | head -40     # apiVersion, and whether there is a driver at all
adb shell getconf PAGESIZE              # 4096, as Windows needs
adb shell "ls /system/lib64/libc.so"    # an x86_64 phone has it
```

A phone with 16 KB pages cannot run Windows inside PocketNT, on either processor.

## Updating an install of the other processor's build

Nothing of the user's is thrown away. `Kernel.updatePrograms()` compares every Windows program this project brings —
the shell, the Direct3D, audio, video, SxS, UI, OpenGL and Vulkan drivers, and `pntvk.json` — with the copy already in
`Windows/System32` and `SysWOW64` of the installed root, and replaces only the ones that differ. So an update that
rewrites the Vulkan driver, as 0.6.0 did, reaches an existing Windows without the image being downloaded or unpacked
again; the registry, the programs the user installed and their files are untouched.
