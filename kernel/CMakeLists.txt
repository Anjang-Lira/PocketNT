cmake_minimum_required(VERSION 3.20)
project(pocketnt CXX ASM)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
if(NOT CMAKE_BUILD_TYPE)
  set(CMAKE_BUILD_TYPE Release)
endif()

file(GLOB POCKETNT_SOURCES CONFIGURE_DEPENDS src/*.cpp src/*.S src/nt/*.cpp src/win32k/*.cpp)
add_executable(pocketnt ${POCKETNT_SOURCES})

# x18 holds the Windows TEB while Windows code runs; the kernel must never use it.
if(NOT CMAKE_SYSTEM_PROCESSOR STREQUAL "x86_64")
  target_compile_options(pocketnt PRIVATE -ffixed-x18 -fno-sanitize=shadow-call-stack)
endif()
target_compile_options(pocketnt PRIVATE
  -Wall -Wextra -Wno-unused-parameter -Wno-missing-field-initializers -fno-rtti)
# Static, so the only host code the seccomp filter lets through is this binary and the vDSO.
# Far from where programs are: those that cannot be moved are for 0x400000, where static programs are too.
if(ANDROID_ABI STREQUAL "x86_64")
  # Below 2 GB on purpose. bionic's own beginning, before main and before any of this program's code, resolves what its
  # C library has left for the processor to choose, with addresses that are 32-bit and sign-extended: at 1.5 GB they
  # still hold, at 4 GB and above they do not, and the program is sent into nothing before it can say a word (measured:
  # 0x10000000, 0x40000000 and 0x60000000 run; 0x80000000, 0x100000000 and 0x1F00000000 fault). The session heap is at
  # 3 GB, and programs that cannot be moved are for 0x400000, so this leaves both alone.
  target_link_options(pocketnt PRIVATE -static -Wl,-z,noexecstack -Wl,--image-base=0x60000000)
else()
  target_link_options(pocketnt PRIVATE -static -Wl,-z,noexecstack -Wl,--image-base=0x1F00000000)
endif()

# Makes the root filesystem from an image, in the app and on a computer.
file(GLOB PNTSETUP_SOURCES CONFIGURE_DEPENDS ../setup/*.cpp)
add_executable(pntsetup ${PNTSETUP_SOURCES})
target_compile_options(pntsetup PRIVATE -O2 -Wall -Wextra)
if(ANDROID)
  target_link_options(pntsetup PRIVATE -static)
endif()

# Shared Vulkan ICD bridge components (ring dispatcher, daemon control loop, portable ICD client).
add_library(pntvk_bridge STATIC
  ../driver/vulkan/server_dispatch.cpp
  ../driver/vulkan/daemon_loop.cpp
  ../driver/vulkan/icd_client.cpp)
target_compile_options(pntvk_bridge PRIVATE -Wall -Wextra -Wno-unused-parameter -fno-rtti)

# The process with the phone's Vulkan driver: an ordinary Android program, for Android 13 (Vulkan
# 1.3) and later. On older versions it does not start, and there is only the software adapter.
# Those are of the app; a computer for x64 gets the kernel alone.
# Both kinds of Android processor get them: ARM64 with aarch64, and x86_64 with x86_64 (see docs/android-x64.md).
if(ANDROID AND (CMAKE_ANDROID_ARCH_ABI STREQUAL "arm64-v8a" OR CMAKE_ANDROID_ARCH_ABI STREQUAL "x86_64"))
  if(CMAKE_ANDROID_ARCH_ABI STREQUAL "x86_64")
    set(PNT_TRIPLE x86_64-linux-android33)
    set(PNT_TRIPLE_29 x86_64-linux-android29)
  else()
    set(PNT_TRIPLE aarch64-linux-android33)
    set(PNT_TRIPLE_29 aarch64-linux-android29)
  endif()
  file(GLOB PNTGPU_SOURCES CONFIGURE_DEPENDS ../driver/gpu/*.cpp)
  add_executable(pntgpu ${PNTGPU_SOURCES} ../driver/common/vk_loader.cpp)
  target_compile_options(pntgpu PRIVATE --target=${PNT_TRIPLE}
    -Wall -Wextra -Wno-unused-parameter -Wno-missing-field-initializers)
  target_link_options(pntgpu PRIVATE --target=${PNT_TRIPLE} -static-libstdc++)
  target_link_libraries(pntgpu PRIVATE dl nativewindow)
  # The standalone Vulkan ICD daemon for Windows Vulkan programs (driver/vulkan).
  add_executable(pntvk ../driver/vulkan/main.cpp ../driver/vulkan/triangle.cpp ../driver/common/vk_loader.cpp)
  target_compile_options(pntvk PRIVATE --target=${PNT_TRIPLE}
    -Wall -Wextra -Wno-unused-parameter -Wno-missing-field-initializers -fno-rtti)
  target_link_options(pntvk PRIVATE --target=${PNT_TRIPLE} -static-libstdc++)
  target_link_libraries(pntvk PRIVATE pntvk_bridge dl)
  # The standalone OpenGL ES 3.x daemon (probe + triangle self-test) for future OpenGL 3+ support.
  add_executable(pntgl ../driver/gl/main.cpp ../driver/gl/glsl_es.cpp)
  target_compile_options(pntgl PRIVATE --target=${PNT_TRIPLE_29}
    -Wall -Wextra -Wno-unused-parameter -fno-rtti)
  target_link_options(pntgl PRIVATE --target=${PNT_TRIPLE_29} -static-libstdc++)
  target_link_libraries(pntgl PRIVATE EGL GLESv3)
  # The process with the phone's audio.
  add_executable(pntsound ../driver/sound/main.cpp ../driver/sound/aaudio.cpp)
  target_compile_options(pntsound PRIVATE -Wall -Wextra)
  target_link_options(pntsound PRIVATE -static-libstdc++)
  target_link_libraries(pntsound PRIVATE aaudio log)
  # That with a Mac's, for the Linux of its virtual machine (macos/build_guest.sh): an ARM64 Mac only.
  if(CMAKE_ANDROID_ARCH_ABI STREQUAL "arm64-v8a")
  add_executable(pntsound-mac ../driver/sound/main.cpp ../driver/sound/vsock.cpp)
  target_compile_options(pntsound-mac PRIVATE -Wall -Wextra)
  target_link_options(pntsound-mac PRIVATE -static)
  endif()
endif()
