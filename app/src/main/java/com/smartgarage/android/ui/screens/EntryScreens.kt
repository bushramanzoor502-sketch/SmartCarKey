package com.smartgarage.android.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraphBuilder
import com.smartgarage.android.R
import com.smartgarage.android.ui.components.AppScreen
import com.smartgarage.android.ui.components.Art
import com.smartgarage.android.ui.components.Field
import com.smartgarage.android.ui.components.LinkText
import com.smartgarage.android.ui.components.PrimaryButton
import com.smartgarage.android.ui.components.Subtle
import com.smartgarage.android.ui.components.loadArt
import com.smartgarage.android.ui.navigation.AppModel
import com.smartgarage.android.ui.navigation.Routes
import com.smartgarage.android.ui.navigation.screen
import com.smartgarage.android.ui.theme.G
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

fun NavGraphBuilder.entryGraph(app: AppModel) {
    screen(Routes.SPLASH) { Splash(app) }
    screen(Routes.SIGN_IN) { SignIn(app) }
    screen("signup") { SignUp(app) }
    screen("forgot") { Forgot(app) }
}

@Composable
private fun Splash(app: AppModel) {
    val fade = remember { Animatable(0f) }
    val state by app.local.state.collectAsStateWithLifecycle()
    val account by app.accounts.account.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { fade.animateTo(1f, tween(350)) }
    // Gets the pictures of the intro ready while the splash plays, so its screens open without a hitch.
    val context = LocalContext.current.applicationContext
    LaunchedEffect(state?.onboarded) {
        loadArt(context, R.drawable.car_top)
        if (state?.onboarded == false) listOf(R.drawable.art_drive, R.drawable.art_make, R.drawable.art_all_set).forEach { loadArt(context, it) }
    }
    LaunchedEffect(state) {
        val s = state ?: return@LaunchedEffect
        // Browsing works without an account; connecting a car asks for one.
        val returning = account != null || s.onboarded
        delay(if (returning) 1100 else 2000) // The full scene plays on first run only.
        app.reset(if (returning) Routes.HOME else "welcome")
    }
    Box(Modifier.fillMaxSize().background(G.Bg).graphicsLayer { alpha = fade.value }) {
        NightDrive(Modifier.fillMaxSize())
        Column(Modifier.align(Alignment.BottomCenter).padding(bottom = 88.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("SMARTGARAGE", style = MaterialTheme.typography.headlineMedium, color = G.Text, letterSpacing = 6.sp)
            Spacer(Modifier.height(8.dp))
            Text("CONNECTED CAR", style = MaterialTheme.typography.labelLarge, color = G.Amber, letterSpacing = 5.sp)
        }
    }
}

/** Runs one account call with a busy flag and a user-facing error. */
@Composable
private fun rememberSubmit(): Triple<Boolean, String?, (suspend () -> Unit, () -> Unit) -> Unit> {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    return Triple(busy, error) { call, onDone ->
        if (!busy) scope.launch {
            busy = true; error = null
            try { call(); onDone() } catch (e: Exception) { error = e.message ?: "Something went wrong. Try again." }
            busy = false
        }
    }
}

private fun afterSignIn(app: AppModel, local: com.smartgarage.android.data.local.LocalState) =
    app.reset(if (local.onboarded) Routes.HOME else "permissions")

@Composable
private fun SignIn(app: AppModel) {
    var email by rememberSaveable { mutableStateOf("") }
    var pw by rememberSaveable { mutableStateOf("") }
    val local = rememberLocal(app)
    val (busy, error, submit) = rememberSubmit()
    val canGoBack = remember { app.nav.previousBackStackEntry != null }
    AppScreen("Sign in", onBack = if (canGoBack) ({ app.back() }) else null, footer = {
        PrimaryButton("Sign in", { submit({ app.accounts.logIn(email, pw) }) { afterSignIn(app, local) } },
            enabled = email.isNotBlank() && pw.isNotBlank(), busy = busy)
        Row2(
            { LinkText("Forgot password?") { app.go("forgot") } },
            { LinkText("Create account") { app.go("signup") } },
        )
        if (!canGoBack) LinkText("Continue without an account") { app.reset(if (local.onboarded) Routes.HOME else "welcome") }
    }) {
        val why = remember { app.signInNeeded }
        Subtle(if (why) "Sign in to connect your car" else "Sign in to your SmartGarage account", color = if (why) G.Amber else G.Muted)
        Field("Email address", email, { email = it }, "name@example.com", keyboard = KeyboardType.Email)
        Field("Password", pw, { pw = it }, "Enter password", password = true)
        error?.let { Subtle(it, color = G.Red) }
        Subtle("Your cars are saved to your account, so they come back when you sign in on a new phone.")
    }
}

@Composable
private fun Row2(a: @Composable () -> Unit, b: @Composable () -> Unit) {
    androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) { a(); Text("•", color = G.Faint); b() }
}

@Composable
private fun SignUp(app: AppModel) {
    var name by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    var pw by rememberSaveable { mutableStateOf("") }
    val local = rememberLocal(app)
    val (busy, error, submit) = rememberSubmit()
    val valid = name.isNotBlank() && email.contains('@') && pw.length >= 8
    AppScreen("Create account", onBack = { app.back() }, footer = {
        PrimaryButton("Create account", {
            submit({ app.accounts.signUp(email, pw) }) {
                app.local.run { updateProfile(name, email.trim().lowercase()) }
                afterSignIn(app, local)
            }
        }, enabled = valid, busy = busy)
        LinkText("Already have an account? Sign in") { app.go(Routes.SIGN_IN) }
    }) {
        Subtle("Create your account")
        Field("Full name", name, { name = it }, "Enter your name")
        Field("Email address", email, { email = it }, "name@example.com", keyboard = KeyboardType.Email)
        Field("Password", pw, { pw = it }, "At least 8 characters", password = true)
        if (pw.isNotEmpty() && pw.length < 8) Subtle("Use at least 8 characters.", color = G.Amber)
        error?.let { Subtle(it, color = G.Red) }
        Subtle("Your name stays on this phone. Your email and password are stored on the SmartGarage server (the password only as a secure hash).")
    }
}

@Composable
private fun Forgot(app: AppModel) {
    var email by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }
    var pw by rememberSaveable { mutableStateOf("") }
    var sent by rememberSaveable { mutableStateOf(false) }
    var available by remember { mutableStateOf<Boolean?>(null) }
    val local = rememberLocal(app)
    val (busy, error, submit) = rememberSubmit()
    LaunchedEffect(Unit) { available = runCatching { app.accounts.config().passwordReset }.getOrDefault(false) }
    AppScreen("Forgot password", onBack = { app.back() }, footer = {
        when {
            available != true -> {}
            !sent -> PrimaryButton("Email me a code", { submit({ app.accounts.forgotPassword(email) }) { sent = true } },
                enabled = email.contains('@'), busy = busy)
            else -> PrimaryButton("Set new password", { submit({ app.accounts.resetPassword(email, code, pw) }) { afterSignIn(app, local) } },
                enabled = code.length >= 6 && pw.length >= 8, busy = busy)
        }
        LinkText("Return to sign in") { app.back() }
    }) {
        Subtle("Reset your password")
        when (available) {
            null -> Subtle("Checking…")
            false -> Subtle("Password reset by email isn't available on this server yet. Contact support to recover your account.")
            true -> {
                Field("Email address", email, { email = it; sent = false }, "name@example.com", keyboard = KeyboardType.Email)
                if (sent) {
                    Subtle("If an account exists for $email, we sent a 6-digit code. It expires in 15 minutes.", color = G.Green)
                    Field("Code from the email", code, { code = it.filter(Char::isDigit).take(6) }, "123456", keyboard = KeyboardType.Number)
                    Field("New password", pw, { pw = it }, "At least 8 characters", password = true)
                }
            }
        }
        error?.let { Subtle(it, color = G.Red) }
    }
}
