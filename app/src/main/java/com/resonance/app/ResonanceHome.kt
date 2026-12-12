package com.resonance.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.remember
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import kotlin.math.abs

internal data class PlaybackClock(val mid: String, val positionMs: Long, val listeningMinutes: Long)
internal fun PlayerStatus.clock() = PlaybackClock(mid, positionMs, listeningTimeMs / 60_000)
internal fun PlayerStatus.withoutClock() = copy(positionMs = 0, listeningTimeMs = 0)

@Composable
internal fun HomePlate(
    song: QqCatalogueTrack?, cover: ArtworkLoad, renderer: HomeSandRenderer, ticker: FrameTicker,
    visible: Boolean, cold: Boolean, systemMotion: Boolean, playing: Boolean, current: Boolean,
    onPlayPause: () -> Unit, onExpand: () -> Unit, onSearch: () -> Unit, onFirstPattern: () -> Unit,
    onPrevious: () -> Unit, onNext: () -> Unit, compact: Boolean, header: @Composable () -> Unit, mode: @Composable () -> Unit,
    artworkSlot: @Composable (@Composable () -> Unit) -> Unit = { it() }
) {
    Box(Modifier.edgeToEdgeArt().fillMaxWidth()) {
        TideBackdrop(cover, Modifier.matchParentSize(), visible)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().padding(start = Space.x5, end = Space.x3, top = Space.x2),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f).padding(end = Space.x2)) { header() }
                IconAction("搜索歌曲", onSearch, ResonancePalette.ink.copy(.38f), filled = true) {
                    Glyph(ResonanceGlyph.SEARCH, Modifier.size(Space.x5), ResonancePalette.sand)
                }
            }
            BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                val diameter = (maxWidth * .58f).coerceAtMost(Space.discMax)
                SandPlate(song?.mid.orEmpty(), Modifier.fillMaxWidth().height(diameter + Space.x5),
                    opacity = .65f, animated = true, background = Color.Transparent,
                    animation = SandAnimation(renderer, ticker, visible, playing = playing, cold = cold,
                        systemMotion = systemMotion, onFirstPattern = onFirstPattern, priority = 2,
                        sigmaDp = Motion.HomeSigmaDp, needleOrigin = Offset(.5f, .5f)))
                if (compact) Box(Modifier.align(Alignment.BottomStart).padding(start = Space.x3)
                    .background(ResonancePalette.ink.copy(.46f), CircleShape)) { mode() }
                Box(Modifier.size(diameter)) {
                    artworkSlot {
                        TideDisc(cover, visible, playing, Modifier.fillMaxSize(), onPrevious.takeIf { current },
                            onNext.takeIf { current }, if (current) onExpand else onPlayPause.takeIf { song != null })
                    }
                }
            }
            if (song != null) Row(Modifier.fillMaxWidth().padding(start = Space.x5, end = Space.x3, top = Space.x2),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.x2)) {
                Column(Modifier.weight(1f).clickable(remember { MutableInteractionSource() }, null,
                    onClick = if (current) onExpand else onPlayPause)) {
                    Text(song.name, style = resonanceTextStyle(if (song.name.length > 16) TypeSize.song else TypeSize.deckTitle,
                        FontWeight.ExtraBold, english = true), color = ResonancePalette.artTitle,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    ResonanceText(song.artist, TypeSize.body, color = ResonancePalette.muted, english = true)
                }
                IconAction(if (compact) "播放或暂停" else if (current && playing) "暂停当前歌曲" else "播放当前歌曲",
                    onPlayPause, ResonancePalette.sand, filled = true, diameter = Space.listCover) {
                    PlayPauseMorph(current && playing, Modifier.size(Space.x8))
                }
                if (current) IconAction("播放下一首", onNext, ResonancePalette.sand) {
                    Glyph(ResonanceGlyph.NEXT, Modifier.size(Space.x6))
                }
            }
        }
    }
}

@Composable
internal fun TideAction(label: String, onClick: () -> Unit, modifier: Modifier, primary: Boolean = false) {
    val press = remember { MutableInteractionSource() }
    val color = if (primary) ResonancePalette.signal else ResonancePalette.sand
    Row(modifier.heightIn(min = Space.touch).clip(CircleShape).clickable(press, null, onClick = onClick)
        .resonancePress(press).background(color.copy(if (primary) .15f else .035f), CircleShape)
        .border(Space.thin, color.copy(if (primary) .05f else .18f), CircleShape),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        if (primary) Glyph(ResonanceGlyph.WAVE, Modifier.size(Space.x4).padding(end = Space.x1), color)
        ResonanceText(label, TypeSize.action, color = color, weight = FontWeight.Bold, lines = 2)
    }
}

@Composable
internal fun HomeHero(
    connected: Boolean, song: QqCatalogueTrack?,
    onLogin: () -> Unit, onSimilar: () -> Unit, onSurprise: () -> Unit, onIntent: () -> Unit
) {
    Column(Modifier.fillMaxWidth().padding(top = Space.x1), verticalArrangement = Arrangement.spacedBy(Space.x2)) {
        if (song == null) {
            ResonanceText(if (connected) "收藏同步后可听相似推荐" else "从你的收藏开始", TypeSize.lead,
                lines = 2, weight = FontWeight.Bold)
        }
        if (!connected) PrimaryButton("连接我的 QQ 音乐", onLogin, Modifier.fillMaxWidth())
        else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.x2)) {
            if (song != null) TideAction("相似推荐", onSimilar, Modifier.weight(1.2f), primary = true)
            TideAction("随心听", onSurprise, Modifier.weight(.88f))
            TideAction("调整这次选歌", onIntent, Modifier.weight(1.24f))
        }
    }
}

@Composable
internal fun HomeCatalogueStatus(syncing: Boolean, message: String, count: Int) {
    val reading = "正在自动整理曲风 · $count 首已有资料"
    Row(Modifier.fillMaxWidth().padding(vertical = Space.opticalInset), horizontalArrangement = Arrangement.spacedBy(Space.x2),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(Space.statusDot).background(ResonancePalette.signal, CircleShape))
        if (syncing) ResonanceText(message, TypeSize.secondary, color = ResonancePalette.muted, english = true, lines = 2)
        else ResonanceText("正在整理曲风，$count 首已有资料", TypeSize.secondary,
            Modifier.clearAndSetSemantics { contentDescription = reading }, ResonancePalette.muted, english = true)
    }
}

@Composable
internal fun HomeScoreCards(scores: List<GenreScore>, ticker: FrameTicker, systemMotion: Boolean,
    onAll: () -> Unit, onClear: () -> Unit) {
    val maxAbs = (scores.firstOrNull()?.let { abs(it.combined) } ?: 0.0).coerceAtLeast(6.0)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.x1)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ResonanceText("标签分数", TypeSize.title, Modifier.weight(1f), weight = FontWeight.Black)
            TextAction("全部 ${scores.size} 项", onAll, ResonancePalette.signal, "查看全部 ${scores.size} 项")
            TextAction("清除", onClear, ResonancePalette.muted, "清除当前所有分数")
        }
        if (scores.isEmpty()) ResonanceText("暂无曲风标签，取得资料后会在这里显示。", TypeSize.secondary,
            color = ResonancePalette.muted, lines = 2)
        else BoxWithConstraints(Modifier.fillMaxWidth()) {
            val textWidth = ((maxWidth - Space.x4) / 3 - Space.x6).coerceAtLeast(Space.thin)
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Space.x2)) {
                scores.take(3).forEach { score ->
                    androidx.compose.runtime.key(score.label) {
                        ScoreCard(score, maxAbs, textWidth, ticker, systemMotion, Modifier.weight(1f).fillMaxHeight())
                    }
                }
                repeat(3 - scores.size.coerceAtMost(3)) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
internal fun HomeRecommendationReason(plan: StylePlan, expanded: Boolean, onToggle: () -> Unit) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ResonanceText(plan.heading, TypeSize.action, Modifier.weight(1f), ResonancePalette.muted, lines = 2)
            TextAction("推荐理由", onToggle, ResonancePalette.sand)
        }
        if (expanded || plan.picks.isEmpty()) ResonanceText(plan.explanation, TypeSize.secondary, color = ResonancePalette.muted, lines = Int.MAX_VALUE)
    }
}
