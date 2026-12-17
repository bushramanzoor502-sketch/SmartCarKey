package com.smartgarage.android.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraphBuilder
import com.smartgarage.android.ui.components.AppScreen
import com.smartgarage.android.ui.components.CarHero
import com.smartgarage.android.ui.components.Field
import com.smartgarage.android.ui.components.LinkText
import com.smartgarage.android.ui.components.PrimaryButton
import com.smartgarage.android.ui.components.RowCard
import com.smartgarage.android.ui.components.SecondaryButton
import com.smartgarage.android.ui.components.Subtle
import com.smartgarage.android.ui.navigation.AppModel
import com.smartgarage.android.ui.navigation.Routes
import com.smartgarage.android.ui.navigation.screen
import com.smartgarage.android.ui.theme.G
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

fun NavGraphBuilder.entryGraph(app: AppModel) {
    screen(Routes.SPLASH) { Splash(app) }
    screen("welcome") {
        Intro(app, "Welcome", "Your car, connected", "Vehicle information and supported remote commands",
            "Get started", { app.go("onboarding") }, "Sign in", { app.go("signin") })
    }
    screen("onboarding") {
        Intro(app, "Onboarding", "Control with confidence",
            "Lock, unlock and check your vehicle. Every command is confirmed by the car before it counts as done.",
            "Create account", { app.go("signup") }, "I already have an account", { app.go(Routes.SIGN_IN) }, back = true)
    }
    screen(Routes.SIGN_IN) { SignIn(app) }
    screen("signup") { SignUp(app) }
    screen("forgot") { Forgot(app) }
    screen("permissions") { Permissions(app) }
}

@Composable
private fun Splash(app: AppModel) {
    val fade = remember { Animatable(0f) }
    val state by app.local.state.collectAsStateWithLifecycle()
    val account by app.accounts.account.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { fade.animateTo(1f, tween(700)) }
    LaunchedEffect(state) {
        val s = state ?: return@LaunchedEffect
        delay(1100)
        app.reset(
            when {
                account != null -> Routes.HOME
                !s.onboarded -> "welcome"
                else -> Routes.SIGN_IN
            },
        )
    }
    Column(
        Modifier.fillMaxSize().background(G.Bg).padding(24.dp).alpha(fade.value),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CarHero(height = 200.dp)
        Spacer(Modifier.height(24.dp))
        Text("SmartGarage", style = MaterialTheme.typography.headlineMedium, color = G.Text)
        Spacer(Modifier.height(6.dp))
        Subtle("Vehicle information and supported remote commands", align = TextAlign.Center)
    }
}

@Composable
private fun Intro(
    app: AppModel, header: String, title: String, body: String,
    primary: String, onPrimary: () -> Unit, secondary: String, onSecondary: () -> Unit, back: Boolean = false,
) {
    AppScreen(header, onBack = if (back) ({ app.back() }) else null, footer = {
        PrimaryButton(primary, onPrimary)
        SecondaryButton(secondary, onSecondary)
    }) {
        Spacer(Modifier.height(60.dp))
        CarHero(height = 200.dp)
        Spacer(Modifier.height(28.dp))
        Text(title, Modifier.fillMaxWidth(), style = MaterialTheme.typography.headlineSmall, color = G.Text, textAlign = TextAlign.Center)
        Subtle(body, Modifier.fillMaxWidth(), align = TextAlign.Center)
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
    AppScreen("Sign in", footer = {
        PrimaryButton("Sign in", { submit({ app.accounts.logIn(email, pw) }) { afterSignIn(app, local) } },
            enabled = email.isNotBlank() && pw.isNotBlank(), busy = busy)
        Row2(
            { LinkText("Forgot password?") { app.go("forgot") } },
            { LinkText("Create account") { app.go("signup") } },
        )
    }) {
        Subtle("Sign in to your SmartGarage account")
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

@Composable
private fun Permissions(app: AppModel) {
    val ctx = LocalContext.current
    fun granted(p: String) = ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED
    var loc by remember { mutableStateOf(granted(Manifest.permission.ACCESS_COARSE_LOCATION)) }
    var notif by remember {
        mutableStateOf(Build.VERSION.SDK_INT < 33 || granted(Manifest.permission.POST_NOTIFICATIONS))
    }
    val locLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r -> loc = r.values.any { it } }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { notif = it }
    AppScreen("Permissions", onBack = { app.back() }, footer = {
        PrimaryButton("Continue", { app.local.run { setOnboarded() }; app.reset(Routes.HOME) })
    }) {
        Spacer(Modifier.height(8.dp))
        RowCard("Location", "Find your vehicle when permitted", trailing = if (loc) "Allowed" else "Allow",
            trailingColor = if (loc) G.Green else G.Amber) {
            if (!loc) locLauncher.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
        }
        RowCard("Notifications", "Receive vehicle alerts", trailing = if (notif) "Allowed" else "Allow",
            trailingColor = if (notif) G.Green else G.Amber) {
            if (!notif && Build.VERSION.SDK_INT >= 33) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        Subtle("Both are optional. You can change them later in Android settings.")
        Spacer(Modifier.fillMaxWidth())
    }
}
