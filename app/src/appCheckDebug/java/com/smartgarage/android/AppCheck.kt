package com.smartgarage.android

import com.google.firebase.appcheck.AppCheckProviderFactory
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory

/** Debug and fast builds: prints a debug token to logcat once, to be registered in Firebase console, App Check. */
fun appCheckProvider(): AppCheckProviderFactory = DebugAppCheckProviderFactory.getInstance()
