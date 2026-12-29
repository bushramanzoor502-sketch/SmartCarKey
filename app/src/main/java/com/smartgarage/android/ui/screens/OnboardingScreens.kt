package com.smartgarage.android.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.animation.Crossfade
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.saveable.Saver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DirectionsRun
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.DirectionsCar
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.navigation.NavGraphBuilder
import com.smartgarage.android.R
import com.smartgarage.android.data.CarCatalog
import com.smartgarage.android.data.local.Record
import com.smartgarage.android.ui.components.Art
import com.smartgarage.android.ui.components.FitColumn
import com.smartgarage.android.ui.components.IconBadge
import com.smartgarage.android.ui.components.PrimaryButton
import com.smartgarage.android.ui.components.SwitchCard
import com.smartgarage.android.ui.components.Subtle
import com.smartgarage.android.ui.navigation.AppModel
import com.smartgarage.android.ui.navigation.Routes
import com.smartgarage.android.ui.navigation.screen
import com.smartgarage.android.ui.theme.G
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Calendar

/** First-run flow: intro pages → let's go → make → model → year → setting up → all set → permissions. "make" is also Add vehicle. */
fun NavGraphBuilder.onboardingGraph(app: AppModel) {
    screen("welcome") { IntroPages(app) }
    screen("letsgo") { LetsGo(app) }
    screen("make") { SelectMake(app) }
    screen("model/{make}") { SelectModel(app, it.arguments?.getString("make").orEmpty()) }
    screen("year/{make}/{model}") {
        SelectYear(app, it.arguments?.getString("make").orEmpty(), it.arguments?.getString("model").orEmpty())
    }
    screen("setup/{car}/{year}") { SettingUp(app, it.arguments?.getString("car").orEmpty(), it.arguments?.getString("year").orEmpty()) }
    screen("allset/{car}/{year}") { AllSet(app, it.arguments?.getString("car").orEmpty(), it.arguments?.getString("year").orEmpty()) }
    screen("permissions") { Permissions(app) }
}

// ---------------- Intro ----------------

private class IntroPage(val eyebrow: String?, val title: String, val body: String)

private val IntroPagesData = listOf(
    IntroPage("WELCOME TO", "SmartGarage", "Everything about your car, in one place"),
    IntroPage(null, "Your phone, your key", "Lock, unlock and check a supported car from anywhere"),
    IntroPage(null, "See every mile", "Follow your distance, services and expenses over time"),
    IntroPage(null, "Always know your car", "Fuel, battery and tire pressure at a glance"),
)

@Composable
private fun IntroPages(app: AppModel) {
    val pager = rememberPagerState { IntroPagesData.size }
    val scope = rememberCoroutineScope()
    fun show(page: Int) = scope.launch { pager.animateScrollToPage(page, animationSpec = tween(300, easing = FastOutSlowInEasing)) }
    // The log-in line belongs to the first page and arrives after everything else on it.
    var settled by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(1200); settled = true }
    BackHandler(pager.currentPage > 0) { show(pager.currentPage - 1) }
    Column(Modifier.fillMaxSize().background(G.Bg).statusBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        HorizontalPager(pager, Modifier.weight(1f)) { i ->
            val p = IntroPagesData[i]
            val clock = rememberEnter(active = pager.currentPage == i, millis = 1200)
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                IntroScene(i, pager.currentPage == i, Modifier.weight(1f).fillMaxWidth().padding(vertical = 16.dp))
                if (p.eyebrow != null) Text(p.eyebrow, Modifier.enter(clock, 3), style = MaterialTheme.typography.labelLarge, color = G.Amber)
                Text(p.title, Modifier.enter(clock, 4).padding(horizontal = 24.dp), style = MaterialTheme.typography.displaySmall.copy(lineBreak = LineBreak.Heading), color = G.Text, textAlign = TextAlign.Center)
                Spacer(Modifier.height(8.dp))
                Text(p.body, Modifier.enter(clock, 6).padding(horizontal = 32.dp), style = MaterialTheme.typography.bodyLarge, color = G.Muted, textAlign = TextAlign.Center)
            }
        }
        Dots(IntroPagesData.size, pager.currentPage, Modifier.padding(vertical = 24.dp))
        PrimaryButton(if (pager.currentPage == 0) "Get started" else "Continue", {
            if (pager.currentPage == IntroPagesData.lastIndex) app.go("letsgo") else show(pager.currentPage + 1)
        }, Modifier.padding(horizontal = 20.dp))
        // Keeps its height on every page so the dots and button never move.
        Box(Modifier.heightIn(min = 76.dp), contentAlignment = Alignment.Center) {
            androidx.compose.animation.AnimatedVisibility(settled && pager.currentPage == 0, enter = fadeIn(tween(300)), exit = fadeOut(tween(150))) {
                Row(Modifier.clip(CircleShape).clickable { app.go(Routes.SIGN_IN) }.padding(12.dp)) {
                    Text("Already have an account? ", style = MaterialTheme.typography.bodyLarge, color = G.Muted)
                    Text("Log in", style = MaterialTheme.typography.titleMedium, color = G.Text)
                }
            }
        }
    }
}

/** Every intro page has its own moving scene; it starts when the page is swiped in. */
@Composable
private fun IntroScene(page: Int, active: Boolean, modifier: Modifier) = when (page) {
    0 -> OrbitScene(active, modifier)
    1 -> KeyScene(active, modifier)
    2 -> JourneyScene(active, modifier)
    else -> ScanScene(active, modifier)
}

/** Short breather between the intro and the car questions; moves on by itself. */
@Composable
private fun LetsGo(app: AppModel) {
    val clock = rememberEnter()
    LaunchedEffect(Unit) {
        delay(2200)
        app.nav.navigate("make") { popUpTo("letsgo") { inclusive = true } }
    }
    Column(
        Modifier.fillMaxSize().background(G.Bg).statusBarsPadding().padding(horizontal = 32.dp),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        SpinningWheel(Modifier.enter(clock, 0, dy = 0.dp).size(240.dp))
        Spacer(Modifier.height(24.dp))
        Text("Let's add your car", Modifier.enter(clock, 2), style = MaterialTheme.typography.displaySmall, color = G.Text, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text("Three quick questions and you're ready", Modifier.enter(clock, 4), style = MaterialTheme.typography.bodyLarge, color = G.Muted, textAlign = TextAlign.Center)
        Spacer(Modifier.height(60.dp))
    }
}

@Composable
fun Dots(count: Int, current: Int, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        repeat(count) {
            val c by animateColorAsState(if (it == current) G.Amber else G.Line, label = "dotColor")
            Box(Modifier.size(8.dp).clip(CircleShape).background(c))
        }
    }
}

// ---------------- Select your car ----------------

/** Remembers that a step's bar already filled, so coming back doesn't replay it. */
private val FillSaver = Saver<Animatable<Float, AnimationVector1D>, Float>(save = { it.value }, restore = { Animatable(it) })

/** Back arrow, big title, step text and progress segments, then [content] filling the rest. */
@Composable
private fun StepScreen(app: AppModel, title: String, step: Int, content: @Composable ColumnScope.() -> Unit) {
    val fill = rememberSaveable(saver = FillSaver) { Animatable(0f) }
    LaunchedEffect(Unit) { fill.animateTo(1f, tween(600, delayMillis = 150, easing = FastOutSlowInEasing)) }
    Column(Modifier.fillMaxSize().background(G.Bg).statusBarsPadding()) {
        Box(Modifier.padding(start = 8.dp, top = 4.dp).size(48.dp).clip(CircleShape).clickable { app.back() }, contentAlignment = Alignment.Center) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = G.Text)
        }
        Column(Modifier.padding(horizontal = 20.dp)) {
            Spacer(Modifier.height(8.dp))
            Text(title, style = MaterialTheme.typography.headlineMedium, color = G.Text)
            Subtle("$step of 3", Modifier.padding(top = 4.dp, bottom = 12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                repeat(3) {
                    Box(Modifier.weight(1f).height(3.dp).clip(CircleShape).background(G.Line)) {
                        val part = when { it < step - 1 -> 1f; it == step - 1 -> fill.value; else -> 0f }
                        Box(Modifier.fillMaxWidth(part).height(3.dp).clip(CircleShape).background(G.Amber))
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
        content()
    }
}

@Composable
private fun PickRow(title: String, badge: String? = null, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(18.dp)).background(G.Surface)
            .border(1.dp, G.Line, RoundedCornerShape(18.dp)).clickable(onClick = onClick)
            .heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (badge != null) {
            Box(Modifier.size(40.dp).clip(CircleShape).background(G.Amber.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                Text(badge, style = MaterialTheme.typography.titleMedium, color = G.Amber)
            }
            Spacer(Modifier.width(14.dp))
        }
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = G.Text)
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = G.Amber)
    }
}

@Composable
private fun ListLabel(text: String) =
    Text(text, Modifier.padding(top = 12.dp, bottom = 10.dp), style = MaterialTheme.typography.labelLarge, color = G.Amber)

@Composable
private fun SelectMake(app: AppModel) {
    val list = rememberLazyListState()
    val clock = rememberEnter()
    val scope = rememberCoroutineScope()
    val groups = remember { CarCatalog.makes.groupBy { it.first().uppercaseChar() }.toSortedMap() }
    // Item index of each letter heading: "most popular" label + its rows come first.
    val index = remember {
        var i = 1 + CarCatalog.popular.size
        groups.map { (c, makes) -> (c to i).also { i += 1 + makes.size } }
    }
    fun pick(make: String) = app.go("model/${Uri.encode(make)}")
    StepScreen(app, "Select your car's make", 1) {
        Row(Modifier.weight(1f)) {
            LazyColumn(Modifier.weight(1f), list, contentPadding = PaddingValues(start = 20.dp, bottom = 16.dp)) {
                item { ListLabel("MOST POPULAR") }
                itemsIndexed(CarCatalog.popular) { i, m -> PickRow(m, m.take(1), Modifier.enter(clock, i)) { pick(m) } }
                groups.forEach { (c, makes) ->
                    item { ListLabel(c.toString()) }
                    items(makes) { PickRow(it, it.take(1), Modifier.enter(clock, 7)) { pick(it) } }
                }
                item { PickRow("My car isn't listed") { app.go("addmanual") } }
                item { Art(R.drawable.art_make, Modifier.fillMaxWidth().height(150.dp)) }
            }
            Column(
                Modifier.fillMaxHeight().width(36.dp).padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                index.forEach { (c, i) ->
                    Box(Modifier.weight(1f).fillMaxWidth().clickable { scope.launch { list.scrollToItem(i) } }, contentAlignment = Alignment.Center) {
                        Text(c.toString(), fontSize = 11.sp, lineHeight = 12.sp, color = G.Muted)
                    }
                }
            }
        }
    }
}

@Composable
private fun YourVehicle(name: String) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp).clip(RoundedCornerShape(20.dp)).background(G.Bg)
            .border(1.dp, G.Line, RoundedCornerShape(20.dp)).padding(start = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconBadge(Icons.Outlined.DirectionsCar)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Subtle("Your vehicle")
            Text(name, style = MaterialTheme.typography.titleMedium, color = G.Text)
        }
        Art(R.drawable.art_model, Modifier.width(130.dp).height(76.dp), ContentScale.Crop)
    }
}

@Composable
private fun SelectModel(app: AppModel, make: String) {
    val clock = rememberEnter()
    StepScreen(app, "Select your car's model", 2) {
        YourVehicle(make)
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 16.dp)) {
            item { ListLabel("MODEL") }
            itemsIndexed(CarCatalog.models(make)) { i, m -> PickRow(m, modifier = Modifier.enter(clock, i)) { app.go("year/${Uri.encode(make)}/${Uri.encode(m)}") } }
            item { PickRow("My model isn't listed") { app.go("addmanual") } }
        }
    }
}

@Composable
private fun SelectYear(app: AppModel, make: String, model: String) {
    val thisYear = remember { Calendar.getInstance().get(Calendar.YEAR) }
    val years = remember { (thisYear + 1 downTo 1990).toList() }
    val list = rememberLazyListState(initialFirstVisibleItemIndex = 1)
    val rowHeight = 64.dp
    val selected by remember {
        derivedStateOf {
            val first = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == list.firstVisibleItemIndex }?.size ?: 1
            (list.firstVisibleItemIndex + if (list.firstVisibleItemScrollOffset > first / 2) 1 else 0).coerceIn(years.indices)
        }
    }
    val scope = rememberCoroutineScope()
    val car = "$make $model"
    StepScreen(app, "Select your car's year", 3) {
        YourVehicle(car)
        Column(Modifier.padding(horizontal = 20.dp)) { ListLabel("YEAR OF MANUFACTURE") }
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Column(Modifier.width(170.dp)) {
                Box(Modifier.fillMaxWidth().height(1.5.dp).background(G.Amber))
                Spacer(Modifier.height(rowHeight))
                Box(Modifier.fillMaxWidth().height(1.5.dp).background(G.Amber))
            }
            LazyColumn(
                Modifier.fillMaxWidth().height(rowHeight * 3), list,
                contentPadding = PaddingValues(vertical = rowHeight),
                flingBehavior = rememberSnapFlingBehavior(list),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                items(years.size) { i ->
                    Box(Modifier.width(170.dp).height(rowHeight).clickable { scope.launch { list.animateScrollToItem(i) } }, contentAlignment = Alignment.Center) {
                        Text("${years[i]}", style = MaterialTheme.typography.headlineSmall, color = if (i == selected) G.Text else G.Faint)
                    }
                }
            }
        }
        PrimaryButton("Continue", { app.go("setup/${Uri.encode(car)}/${years[selected]}") }, Modifier.padding(20.dp))
    }
}

// ---------------- Setting up / all set ----------------

@Composable
private fun SettingUp(app: AppModel, car: String, year: String) {
    val progress = remember { Animatable(0f) }
    var saved by rememberSaveable { mutableStateOf(false) }
    var done by remember { mutableStateOf(false) }
    BackHandler {} // A couple of seconds; leaving halfway would drop the car's summary.
    LaunchedEffect(Unit) {
        if (!saved) {
            saved = true
            val record = Record(kind = "MANUAL_VEHICLE", title = car, category = year)
            app.local.run { addRecord(record); setPrimaryVehicle(record.id) }
        }
        progress.animateTo(1f, tween(2600, easing = LinearEasing))
        done = true
        delay(1900) // Long enough for the tick and confetti.
        app.nav.navigate("allset/${Uri.encode(car)}/$year") { popUpTo("make") { inclusive = true } }
    }
    val steps = listOf(
        Triple(Icons.Outlined.DirectionsCar, "Adding your $car", "Saved to your garage on this phone"),
        Triple(Icons.Outlined.Build, "Preparing your toolkits", "Documents, service and expenses"),
        Triple(Icons.Outlined.Notifications, "Getting your dashboard ready", "Almost there"),
    )
    val clock = rememberEnter()
    FitColumn(500.dp, Modifier.fillMaxSize().background(G.Bg).statusBarsPadding().padding(horizontal = 20.dp), align = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(16.dp))
        Crossfade(done, Modifier.fillMaxWidth().weight(1f), label = "done") {
            if (it) DoneScene(Modifier.fillMaxSize()) else BuildScene({ progress.value }, Modifier.fillMaxSize())
        }
        Spacer(Modifier.height(16.dp))
        Text(if (done) "Your car is added" else "Setting up your garage", style = MaterialTheme.typography.headlineMedium, color = G.Text, textAlign = TextAlign.Center)
        Spacer(Modifier.height(24.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).height(8.dp).clip(CircleShape).background(G.Raised)) {
                Box(Modifier.fillMaxWidth(progress.value).height(8.dp).clip(CircleShape).background(G.Amber))
            }
            Text("${(progress.value * 100).toInt()}%", Modifier.width(48.dp), style = MaterialTheme.typography.labelLarge, color = G.Amber, textAlign = TextAlign.End)
        }
        Spacer(Modifier.height(20.dp))
        steps.forEachIndexed { i, (icon, title, body) ->
            val ok = progress.value >= (i + 1) / 3f - 0.01f
            val tick by animateFloatAsState(if (ok) 1f else 0f, spring(dampingRatio = 0.45f, stiffness = 420f), label = "tick")
            Row(Modifier.enter(clock, i * 2).padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(26.dp).clip(CircleShape).background(if (ok) G.Amber else G.Bg).border(1.5.dp, if (ok) G.Amber else G.Faint, CircleShape),
                    contentAlignment = Alignment.Center,
                ) { if (ok) Icon(Icons.Outlined.Check, "Done", tint = G.OnAmber, modifier = Modifier.size(16.dp).graphicsLayer { scaleX = tick; scaleY = tick }) }
                Spacer(Modifier.width(12.dp))
                Feature(icon, title, body, Modifier.clip(RoundedCornerShape(18.dp)).background(G.Surface).border(1.dp, G.Line, RoundedCornerShape(18.dp)).padding(12.dp))
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun Feature(icon: ImageVector, title: String, body: String, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconBadge(icon)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = G.Text)
            Subtle(body)
        }
    }
}

@Composable
private fun AllSet(app: AppModel, car: String, year: String) {
    val local = rememberLocal(app)
    val next = { if (local.onboarded) app.reset(Routes.HOME) else app.go("permissions") }
    BackHandler(local.onboarded) { next() }
    val clock = rememberEnter(millis = 1300)
    Column(Modifier.fillMaxSize().background(G.Bg).statusBarsPadding()) {
        FitColumn(500.dp, Modifier.weight(1f).padding(horizontal = 20.dp), align = Alignment.CenterHorizontally) { height ->
            ReadyScene(Modifier.fillMaxWidth().weight(1f))
            Subtle("$car · $year", Modifier.enter(clock, 2))
            Spacer(Modifier.height(6.dp))
            Text("You're all set", Modifier.enter(clock, 3), style = MaterialTheme.typography.displaySmall, color = G.Text)
            Spacer(Modifier.height(4.dp))
            Text("Here's what SmartGarage can do for you.", Modifier.enter(clock, 4), style = MaterialTheme.typography.bodyLarge, color = G.Muted, textAlign = TextAlign.Center)
            Spacer(Modifier.height(20.dp))
            FeatureCard("DIGITAL KEY", "Your phone.\nYour key.", "Sign in to your carmaker's account to link your car.", R.drawable.art_phone, "Needs car connection", roomy = height >= 720.dp, modifier = Modifier.enter(clock, 6)) {
                Feature(Icons.Outlined.Lock, "Lock & unlock remotely", "Use your phone on supported cars.")
                Feature(Icons.Outlined.DirectionsCar, "Keep tabs on car health", "Fuel, battery and tire pressure.")
                Feature(Icons.Outlined.LocationOn, "See where you parked", "Save the spot with one tap.")
                Feature(Icons.Outlined.Speed, "Every mile in numbers", "Distance, service and expenses.")
            }
            Spacer(Modifier.height(8.dp))
        }
        PrimaryButton("Let's go", next, Modifier.padding(horizontal = 20.dp, vertical = 14.dp))
    }
}

/** [roomy] adds the headline with its picture; shorter phones get just the list. */
@Composable
private fun FeatureCard(label: String, title: String, body: String, @DrawableRes art: Int, tag: String?, roomy: Boolean, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(24.dp)
    Column(modifier.fillMaxWidth().clip(shape).background(G.Bg).border(1.dp, G.Line, shape).padding(if (roomy) 18.dp else 14.dp), verticalArrangement = Arrangement.spacedBy(if (roomy) 14.dp else 10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = G.Amber)
            if (tag != null) Text(tag, Modifier.clip(CircleShape).background(G.Amber.copy(alpha = 0.12f)).padding(horizontal = 10.dp, vertical = 4.dp),
                style = MaterialTheme.typography.labelSmall, color = G.Amber)
        }
        if (roomy) Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.headlineMedium, color = G.Text)
                Spacer(Modifier.height(6.dp))
                Text(body, style = MaterialTheme.typography.bodyMedium, color = G.Muted)
            }
            Art(art, Modifier.width(130.dp).height(140.dp))
        }
        content()
    }
}

// ---------------- Permissions ----------------

private enum class Perm(val icon: ImageVector, val title: String, val body: String, val minSdk: Int, val names: List<String>) {
    LOCATION(Icons.Outlined.LocationOn, "Location", "Find your car and services near you", 0,
        listOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)),
    ACTIVITY(Icons.AutoMirrored.Filled.DirectionsRun, "Physical activity", "Tell driving apart from walking", 29,
        listOf("android.permission.ACTIVITY_RECOGNITION")),
    NOTIFICATIONS(Icons.Outlined.Notifications, "Notifications", "Vehicle alerts and service reminders", 33,
        listOf("android.permission.POST_NOTIFICATIONS"));

    fun granted(ctx: Context) = Build.VERSION.SDK_INT < minSdk ||
        names.any { ContextCompat.checkSelfPermission(ctx, it) == PackageManager.PERMISSION_GRANTED }
}

/** How many of the three permissions are still off; re-read whenever the screen resumes. */
@Composable
fun rememberMissingPermissions(): Int {
    val ctx = LocalContext.current
    var missing by remember { mutableStateOf(Perm.entries.count { !it.granted(ctx) }) }
    LifecycleResumeEffect(Unit) { missing = Perm.entries.count { !it.granted(ctx) }; onPauseOrDispose {} }
    return missing
}

@Composable
private fun Permissions(app: AppModel) {
    val ctx = LocalContext.current
    val local = rememberLocal(app)
    val clock = rememberEnter()
    var on by remember { mutableStateOf(Perm.entries.filter { it.granted(ctx) }.toSet()) }
    // Android stops showing the dialog after repeated denials; from then on only app settings can grant it.
    var blocked by remember { mutableStateOf(emptySet<Perm>()) }
    var asking by rememberSaveable { mutableStateOf<Perm?>(null) }
    val ready = on.size == Perm.entries.size
    fun refresh() { on = Perm.entries.filter { it.granted(ctx) }.toSet() }
    LifecycleResumeEffect(Unit) { refresh(); onPauseOrDispose {} }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        refresh()
        val p = asking
        if (p != null && p !in on && p.names.none { n -> ActivityCompat.shouldShowRequestPermissionRationale(ctx as Activity, n) }) {
            blocked = blocked + p
            app.toast("${p.title} is off. Tap again to open app settings.")
        }
    }
    // Own task: otherwise reopening SmartGarage from the launcher would show the settings page.
    fun openSettings() = ctx.startActivity(
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )

    Column(Modifier.fillMaxSize().background(G.Bg).statusBarsPadding()) {
        FitColumn(460.dp, Modifier.weight(1f).padding(horizontal = 20.dp), align = Alignment.CenterHorizontally) {
            JourneyScene(true, Modifier.fillMaxWidth().weight(1f))
            Text("Allow permissions", Modifier.enter(clock, 1), style = MaterialTheme.typography.displaySmall, color = G.Text, textAlign = TextAlign.Center)
            Spacer(Modifier.height(6.dp))
            Text(if (ready) "You're good to go." else "Turn on what you want to use.", Modifier.enter(clock, 2), style = MaterialTheme.typography.bodyLarge, color = G.Muted, textAlign = TextAlign.Center)
            Spacer(Modifier.height(20.dp))
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Perm.entries.forEach { p ->
                    Box(Modifier.enter(clock, 3 + p.ordinal * 2, dy = 40.dp)) { SwitchCard(p.icon, p.title, p.body, p in on) { want ->
                        // Apps can't revoke their own permission, so switching off goes through app settings.
                        if (!want || p in blocked) { blocked = blocked - p; openSettings() }
                        else { asking = p; launcher.launch(p.names.toTypedArray()) }
                    } }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
        PrimaryButton("Continue", {
            if (local.onboarded) app.back() else { app.local.run { setOnboarded() }; app.reset(Routes.HOME) }
        }, modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp))
    }
}
