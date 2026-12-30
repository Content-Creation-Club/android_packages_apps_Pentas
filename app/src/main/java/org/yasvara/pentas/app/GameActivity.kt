/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.app

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.yasvara.pentas.R
import org.yasvara.pentas.cache.AppIconCache
import org.yasvara.pentas.cache.BannerBitmapCache
import org.yasvara.pentas.data.AppLists
import org.yasvara.pentas.data.AppSettings
import org.yasvara.pentas.data.GameModes
import org.yasvara.pentas.data.PerAppSettingStore
import org.yasvara.pentas.data.banner.GameBannerRepository
import org.yasvara.pentas.ui.kit.Glyph
import org.yasvara.pentas.ui.kit.HapticToken
import org.yasvara.pentas.ui.kit.LocalPentasHaptics
import org.yasvara.pentas.ui.kit.Segmented
import org.yasvara.pentas.ui.kit.Sym
import org.yasvara.pentas.ui.kit.label
import org.yasvara.pentas.ui.theme.PentasTheme
import org.yasvara.pentas.ui.tuning.GameBypass
import org.yasvara.pentas.ui.tuning.GraphicsEditor
import org.yasvara.pentas.ui.tuning.LocalTunerPreview
import org.yasvara.pentas.ui.tuning.SoundEditor
import org.yasvara.pentas.ui.tuning.TouchEditor
import org.yasvara.pentas.ui.tuning.TunerPreviewCard
import org.yasvara.pentas.ui.tuning.TunerPreviewController

/** Launch a game or edit its mode and per-app settings. */
class GameActivity : ComponentActivity() {
    private val resumeTick = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val pkg = intent.getStringExtra(EXTRA_PACKAGE) ?: return finish()
        setContent { PentasTheme { GameScreen(pkg, resumeTick.intValue, ::finish) } }
    }

    override fun onResume() {
        super.onResume()
        resumeTick.intValue++
    }

    companion object {
        const val EXTRA_PACKAGE = "package_name"
        fun start(context: Context, pkg: String) =
            context.startActivity(Intent(context, GameActivity::class.java).putExtra(EXTRA_PACKAGE, pkg))
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface GameDeps {
    fun perApp(): PerAppSettingStore
    fun appLists(): AppLists
    fun icons(): AppIconCache
    fun banners(): GameBannerRepository
    fun bitmaps(): BannerBitmapCache
    fun settings(): AppSettings
}

private enum class Part(val title: String) {
    GRAPHICS("Graphics"), TOUCH("Touch"), SOUND("Sound"),
}

@Composable
private fun GameScreen(pkg: String, revision: Int, finish: () -> Unit) {
    val ctx = LocalContext.current
    val deps = remember { EntryPointAccessors.fromApplication(ctx.applicationContext, GameDeps::class.java) }
    val listed = remember(pkg, revision) { deps.appLists().isGame(pkg) }
    var part by remember { mutableStateOf<Part?>(null) }
    val preview = remember { TunerPreviewController() }
    LaunchedEffect(part) { preview.dismiss() }
    BackHandler(preview.active != null) { preview.dismiss() }
    BackHandler(part != null && preview.active == null) { part = null }
    CompositionLocalProvider(LocalTunerPreview provides preview) {
        Box(Modifier.fillMaxSize()) {
            AnimatedContent(part, label = "part") { p ->
                if (p == null) Overview(pkg, deps, listed, revision, onOpen = { part = it }, finish = finish)
                else Screen(p.title, onBack = { part = null }) {
                    when (p) {
                        Part.GRAPHICS -> GraphicsEditor(pkg, game = listed)
                        Part.TOUCH -> TouchEditor(pkg, pad = false)
                        Part.SOUND -> SoundEditor()
                    }
                }
            }
            TunerPreviewCard(
                preview,
                Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(12.dp),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Overview(
    pkg: String,
    deps: GameDeps,
    listed: Boolean,
    revision: Int,
    onOpen: (Part) -> Unit,
    finish: () -> Unit,
) {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val pm = ctx.packageManager
    val haptics = LocalPentasHaptics.current
    var rev by remember { mutableIntStateOf(0) }

    val name = remember(pkg) { deps.icons().label(pkg) }
    val icon by produceState(deps.icons().peekIcon(pkg, 192), pkg) {
        if (value == null) value = withContext(Dispatchers.IO) { deps.icons().icon(pkg, 192) }
    }
    val banner = rememberGameBanner(pkg, deps.banners(), deps.bitmaps(), deps.settings(), reqW = 960)
    val perApp = deps.perApp()
    val scope = rememberCoroutineScope()
    fun reset(remove: Boolean) {
        scope.launch {
            if (remove) deps.appLists().setGame(pkg, false)
            perApp.removeAllForPackage(pkg)
            if (remove) finish() else rev++
        }
    }

    val resLabel = if (listed) {
        produceState<String?>(null, pkg, revision, rev) {
            val state = withContext(Dispatchers.IO) { perApp.resolutionState(pkg) }
            value = when {
                !state.available -> null
                state.scale == 1f -> "Default"
                else -> "${state.scale}×"
            }
        }.value
    } else null

    Screen(name, onBack = finish) {
        // Widescreen 16:9 banner + identity card (connected flat M3E split)
        Column(
            Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(28.dp, 28.dp, 6.dp, 6.dp)),
            ) {
                GameBannerArt(
                    banner = banner,
                    icon = icon,
                    modifier = Modifier.fillMaxSize(),
                    showFallbackEmblem = true,
                    emblemSize = 52.dp,
                )
                Row(
                    Modifier
                        .align(Alignment.TopStart)
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    resLabel?.let { BannerStatusPill(it) }
                }
            }

            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp, 6.dp, 28.dp, 28.dp))
                    .background(cs.surfaceContainer)
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Box(
                        Modifier
                            .size(60.dp)
                            .clip(MaterialShapes.Cookie12Sided.toShape())
                            .background(cs.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        icon?.let { Image(it, null, Modifier.size(46.dp)) }
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            pkg,
                            style = label(12.sp),
                            fontFamily = FontFamily.Monospace,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            if (listed) "Game" else "App",
                            style = label(13.sp, 600),
                            color = cs.primary,
                        )
                    }
                }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .clip(CircleShape)
                        .background(cs.primary)
                        .clickable(role = Role.Button) {
                            haptics.play(HapticToken.SuccessCelebration)
                            pm.getLaunchIntentForPackage(pkg)?.let(ctx::startActivity)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Glyph(R.drawable.sym_play_arrow, cs.onPrimary, 20.dp)
                        Text(if (listed) "Play" else "Open", style = label(16.sp, 650), color = cs.onPrimary, textAlign = TextAlign.Center)
                    }
                }
            }
        }

        if (listed) {
            Text("Game mode", style = label(14.sp, 600), color = cs.primary)
            Segmented(
                options = GameModes.ALL.map { GameModes.nameOf(it) to it },
                selected = remember(pkg, revision, rev) { perApp.gameMode(pkg) },
                onSelect = {
                    perApp.setGameMode(pkg, it)
                    rev++
                },
            )
            GameBypass(perApp, pkg)
        }
        val rows = listOfNotNull(
            Triple(Part.GRAPHICS, Sym.AspectRatio, resLabel),
            if (listed) Triple(Part.TOUCH, Sym.TouchApp, null) else null,
            Triple(Part.SOUND, Sym.GraphicEq, null),
        )
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            rows.forEachIndexed { i, (p, ic, v) -> NavRow(ic, p.title, v, i, rows.size) { onOpen(p) } }
        }

        // Safe reset (keeps game in library) + destructive remove separated clearly
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(cs.surfaceContainerHigh)
                    .clickable(role = Role.Button) {
                        haptics.play(HapticToken.WarningAlert)
                        reset(remove = false)
                    }
                    .padding(horizontal = 18.dp, vertical = 15.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Glyph(R.drawable.sym_restart_alt, cs.onSurface, 18.dp)
                Text("Reset tuning", style = label(14.sp, 600), color = cs.onSurface)
            }

            if (listed) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(24.dp))
                        .background(cs.errorContainer)
                        .clickable(role = Role.Button) {
                            haptics.play(HapticToken.WarningAlert)
                            reset(remove = true)
                        }
                        .padding(horizontal = 18.dp, vertical = 15.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Glyph(R.drawable.sym_delete, cs.onErrorContainer, 18.dp)
                    Text("Remove from games", style = label(14.sp, 600), color = cs.onErrorContainer)
                }
            }
        }
    }
}

@Composable
private fun BannerStatusPill(text: String) {
    val cs = MaterialTheme.colorScheme
    Text(
        text,
        Modifier
            .clip(CircleShape)
            .background(cs.surfaceContainer.copy(alpha = 0.88f))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        style = label(11.sp, 650),
        color = cs.onSurface,
        maxLines = 1,
    )
}
