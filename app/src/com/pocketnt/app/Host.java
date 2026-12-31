package com.pocketnt.app;

import android.os.Build;

/**
 * Which processor this phone has. Windows carries a translator for the programs of another processor, but only its own
 * are native: an ARM64 phone takes Windows for Arm, and a phone with an Intel or AMD processor takes Windows for x64,
 * where x64 programs and 32-bit ones run as they are. What the app downloads, installs and offers follows this.
 */
final class Host {
    private static Boolean x64;

    private Host() { }

    static boolean x64() {
        if (x64 == null) {
            String[] abis = Build.SUPPORTED_ABIS;
            x64 = abis != null && abis.length > 0 && abis[0].startsWith("x86_64");
        }
        return x64;
    }

    /** As Android names the folder our programs are installed in: arm64-v8a, or x86_64. */
    static String abi() { return x64() ? "x86_64" : "arm64-v8a"; }

    /** As this project names the Windows of that processor: Arm64, or x64. */
    static String windows() { return x64() ? "x64" : "Arm64"; }

    /** The name of that processor in Scoop's lists, which the lists of Newest are. */
    static String key() { return x64() ? "64bit" : "arm64"; }

    /**
     * The processor of an image, as Windows numbers it in the catalogue of a WIM or an ESD: 12 for ARM64 and 9 for x64,
     * beside 0 for 32-bit. pntsetup prints it as the fifth column of `list`.
     */
    static String wim() { return x64() ? "9" : "12"; }
}
