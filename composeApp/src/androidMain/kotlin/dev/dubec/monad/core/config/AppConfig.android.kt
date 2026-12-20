package dev.dubec.monad.core.config

import android.content.pm.ApplicationInfo
import dev.dubec.monad.core.util.ContextProvider

/**
 * True only for a debuggable install, which is what a debug build type produces.
 *
 * This code is in the KMP library since the AGP 9 module split, and a KMP library has no
 * BuildConfig and no build types, so `BuildConfig.DEBUG` is not available here. The flag of the
 * installed application is the same fact, read at run time: AGP sets `android:debuggable` for the
 * debug build type and never for release. A release APK therefore returns false, which keeps
 * `createUnsafeOkHttpClient()` out of it.
 *
 * MonadApplication.onCreate initialises ContextProvider before any other component runs.
 */
actual fun isDebug(): Boolean =
    (ContextProvider.getContext().applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0

actual fun apiBaseUrlOverride(): String? =
    AndroidBuildOverrides.API_BASE_URL_OVERRIDE.takeIf { it.isNotBlank() }
