package com.example.ui.screens

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.battle.AiTrainerProfile
import com.example.battle.BattleEngine
import com.example.battle.BattleFighter
import com.example.battle.BattleType
import com.example.data.CapturedCreature
import com.example.ui.audio.SoundEffectsManager
import com.example.ui.theme.*
import com.example.ui.viewmodel.NatureDexViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private enum class BattlePhase {
    LOBBY,
    FIGHTING,
    FINISHED
}

@Composable
fun BattleScreen(viewModel: NatureDexViewModel) {
    val capturedList by viewModel.capturedList.collectAsState()
    val context = LocalContext.current

    // Build available pool from user's captured creatures, or loaners if empty
    val availableFighters = remember(capturedList) {
        if (capturedList.isNotEmpty()) {
            capturedList.map { BattleEngine.fromCapturedCreature(it) }
                .sortedByDescending { it.cp }
        } else {
            BattleEngine.generateLoanerPlayerTeam()
        }
    }

    var selectedIds by remember(availableFighters) {
        mutableStateOf(availableFighters.take(3).map { it.uid })
    }
    var phase by remember { mutableStateOf(BattlePhase.LOBBY) }
    var encounterSeed by remember { mutableIntStateOf(0) }
    var battleResultWon by remember { mutableStateOf<Boolean?>(null) }
    var xpAwarded by remember { mutableIntStateOf(0) }

    val playerSquad = remember(availableFighters, selectedIds) {
        val chosen = selectedIds.mapNotNull { id -> availableFighters.find { it.uid == id } }
        if (chosen.isNotEmpty()) chosen else availableFighters.take(3)
    }

    val (aiTrainer, initialAiTeam) = remember(encounterSeed, playerSquad.size) {
        BattleEngine.generateAiEncounter(teamSize = playerSquad.size.coerceIn(1, 3))
    }

    // Cache pixel sprites for all active fighters
    val spriteCache = remember { mutableStateMapOf<String, Bitmap?>() }
    LaunchedEffect(playerSquad, initialAiTeam) {
        (playerSquad + initialAiTeam).forEach { fighter ->
            if (!spriteCache.containsKey(fighter.imageUrl)) {
                launch {
                    val bmp = RetroPixelArtGenerator.generatePixelSprite(context, fighter.imageUrl)
                    spriteCache[fighter.imageUrl] = bmp
                }
            }
        }
    }

    when (phase) {
        BattlePhase.LOBBY -> {
            BattleLobbyView(
                usingLoanerTeam = capturedList.isEmpty(),
                availableFighters = availableFighters,
                selectedIds = selectedIds,
                onToggleSelect = { uid ->
                    selectedIds = if (selectedIds.contains(uid)) {
                        if (selectedIds.size > 1) selectedIds - uid else selectedIds
                    } else {
                        if (selectedIds.size < 3) selectedIds + uid else selectedIds.drop(1) + uid
                    }
                },
                aiTrainer = aiTrainer,
                aiTeam = initialAiTeam,
                spriteCache = spriteCache,
                onRerollOpponent = { encounterSeed++ },
                onStartBattle = {
                    battleResultWon = null
                    xpAwarded = 0
                    phase = BattlePhase.FIGHTING
                }
            )
        }

        BattlePhase.FIGHTING, BattlePhase.FINISHED -> {
            BattleArenaView(
                playerInitialTeam = playerSquad,
                aiTrainer = aiTrainer,
                aiInitialTeam = initialAiTeam,
                spriteCache = spriteCache,
                isFinished = phase == BattlePhase.FINISHED,
                battleResultWon = battleResultWon,
                xpAwarded = xpAwarded,
                onBattleFinished = { won ->
                    if (phase != BattlePhase.FINISHED) {
                        battleResultWon = won
                        val xp = if (won) 180 else 45
                        xpAwarded = xp
                        viewModel.incrementExperience(xp)
                        SoundEffectsManager.playSound(
                            context,
                            if (won) SoundEffectsManager.SoundType.SUCCESS
                            else SoundEffectsManager.SoundType.ESCAPE
                        )
                        phase = BattlePhase.FINISHED
                    }
                },
                onRematch = {
                    encounterSeed++
                    battleResultWon = null
                    xpAwarded = 0
                    phase = BattlePhase.FIGHTING
                },
                onBackToLobby = {
                    encounterSeed++
                    phase = BattlePhase.LOBBY
                }
            )
        }
    }
}

@Composable
private fun BattleLobbyView(
    usingLoanerTeam: Boolean,
    availableFighters: List<BattleFighter>,
    selectedIds: List<String>,
    onToggleSelect: (String) -> Unit,
    aiTrainer: AiTrainerProfile,
    aiTeam: List<BattleFighter>,
    spriteCache: Map<String, Bitmap?>,
    onRerollOpponent: () -> Unit,
    onStartBattle: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF0E1726), Color(0xFF13241E), MaterialTheme.colorScheme.background)
                )
            )
            .statusBarsPadding()
            .padding(horizontal = 16.dp)
    ) {
        Spacer(modifier = Modifier.height(10.dp))

        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(
                    text = "WILDLIFE ARENA",
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Black,
                    color = Color.White,
                    letterSpacing = 0.8.sp
                )
                Text(
                    text = "Pokémon GO-style 3v3 real-time AI battle",
                    fontSize = 12.sp,
                    color = Color.White.copy(alpha = 0.7f)
                )
            }
            Surface(
                shape = CircleShape,
                color = VibrantAccentMint.copy(alpha = 0.18f),
                border = BorderStroke(1.dp, VibrantAccentMint.copy(alpha = 0.5f))
            ) {
                Text(
                    text = "OFFLINE AI",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = VibrantAccentMint,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // AI Opponent Card
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = Color(0xFF192436),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(
                            text = "CHALLENGER · ${aiTrainer.difficultyLabel.uppercase()}",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFFF59E0B)
                        )
                        Text(
                            text = "${aiTrainer.name} (${aiTrainer.title})",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }
                    TextButton(onClick = onRerollOpponent) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "New Opponent",
                            tint = VibrantAccentMint,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Reroll", color = VibrantAccentMint, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    aiTeam.forEach { fighter ->
                        MiniFighterPill(
                            fighter = fighter,
                            sprite = spriteCache[fighter.imageUrl],
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Your Squad Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = if (usingLoanerTeam) "STARTER SQUAD (${selectedIds.size}/3)" else "PICK YOUR SQUAD (${selectedIds.size}/3)",
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White.copy(alpha = 0.85f)
            )
            Text(
                text = "Tap to select up to 3",
                fontSize = 11.sp,
                color = Color.White.copy(alpha = 0.55f)
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Roster list
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(bottom = 12.dp)
        ) {
            items(availableFighters, key = { it.uid }) { fighter ->
                val isSelected = selectedIds.contains(fighter.uid)
                val slotNum = selectedIds.indexOf(fighter.uid) + 1
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = if (isSelected) Color(0xFF19352B) else MaterialTheme.colorScheme.surface,
                    border = BorderStroke(
                        width = if (isSelected) 2.dp else 1.dp,
                        color = if (isSelected) VibrantAccentMint else MaterialTheme.colorScheme.outline
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onToggleSelect(fighter.uid) }
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FighterSpriteBox(
                            fighter = fighter,
                            sprite = spriteCache[fighter.imageUrl],
                            modifier = Modifier
                                .size(54.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.Black.copy(alpha = 0.25f))
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = fighter.name,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp,
                                    color = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                TypePill(fighter.type)
                            }
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "CP ${fighter.cp} · HP ${fighter.maxHp} · ${fighter.fastMove.name} / ${fighter.chargedMove.name}",
                                fontSize = 11.sp,
                                color = if (isSelected) Color.White.copy(alpha = 0.75f) else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (isSelected) {
                            Box(
                                modifier = Modifier
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .background(VibrantAccentMint),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "$slotNum",
                                    color = Color(0xFF082218),
                                    fontWeight = FontWeight.Black,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }
                }
            }
        }

        // Start Battle CTA above bottom nav
        Button(
            onClick = onStartBattle,
            colors = ButtonDefaults.buttonColors(containerColor = VibrantAccentMint),
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Bolt,
                contentDescription = null,
                tint = Color(0xFF062016),
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "START BATTLE",
                color = Color(0xFF062016),
                fontWeight = FontWeight.Black,
                fontSize = 15.sp,
                letterSpacing = 0.8.sp
            )
        }

        Spacer(modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars))
        Spacer(modifier = Modifier.height(82.dp))
    }
}

@Composable
private fun BattleArenaView(
    playerInitialTeam: List<BattleFighter>,
    aiTrainer: AiTrainerProfile,
    aiInitialTeam: List<BattleFighter>,
    spriteCache: Map<String, Bitmap?>,
    isFinished: Boolean,
    battleResultWon: Boolean?,
    xpAwarded: Int,
    onBattleFinished: (Boolean) -> Unit,
    onRematch: () -> Unit,
    onBackToLobby: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var playerTeam by remember(playerInitialTeam) { mutableStateOf(playerInitialTeam) }
    var aiTeam by remember(aiInitialTeam) { mutableStateOf(aiInitialTeam) }
    var playerIdx by remember(playerInitialTeam) { mutableIntStateOf(0) }
    var aiIdx by remember(aiInitialTeam) { mutableIntStateOf(0) }

    var playerShields by remember(playerInitialTeam) { mutableIntStateOf(2) }
    var aiShields by remember(aiInitialTeam) { mutableIntStateOf(2) }

    var lastPlayerAttackMs by remember { mutableLongStateOf(0L) }
    var aiIncomingWarning by remember { mutableStateOf<String?>(null) }
    var playerShieldArmed by remember { mutableStateOf(false) }

    var combatBanner by remember { mutableStateOf("TAP ARENA TO ATTACK!") }
    var playerPopup by remember { mutableStateOf<String?>(null) }
    var aiPopup by remember { mutableStateOf<String?>(null) }
    var playerHitShake by remember { mutableStateOf(false) }
    var aiHitShake by remember { mutableStateOf(false) }

    val playerActive = playerTeam.getOrNull(playerIdx)
    val aiActive = aiTeam.getOrNull(aiIdx)

    // Shake animations
    val aiOffsetX by animateIntAsState(
        targetValue = if (aiHitShake) 18 else 0,
        animationSpec = spring(dampingRatio = 0.25f, stiffness = 900f),
        label = "aiShake"
    )
    val playerOffsetX by animateIntAsState(
        targetValue = if (playerHitShake) -18 else 0,
        animationSpec = spring(dampingRatio = 0.25f, stiffness = 900f),
        label = "playerShake"
    )

    // Check win/loss whenever teams update
    LaunchedEffect(playerTeam, aiTeam, isFinished) {
        if (isFinished) return@LaunchedEffect
        val aiAlive = aiTeam.indexOfFirst { !it.isFainted }
        if (aiAlive == -1) {
            onBattleFinished(true)
            return@LaunchedEffect
        } else if (aiTeam.getOrNull(aiIdx)?.isFainted == true) {
            aiIdx = aiAlive
            combatBanner = "${aiTrainer.name} sent out ${aiTeam[aiAlive].name}!"
        }

        val pAlive = playerTeam.indexOfFirst { !it.isFainted }
        if (pAlive == -1) {
            onBattleFinished(false)
            return@LaunchedEffect
        } else if (playerTeam.getOrNull(playerIdx)?.isFainted == true) {
            playerIdx = pAlive
            combatBanner = "Go, ${playerTeam[pAlive].name}!"
        }
    }

    // AI Opponent real-time combat loop
    LaunchedEffect(isFinished, playerInitialTeam, aiInitialTeam) {
        delay(900)
        while (!isFinished) {
            delay(1050)
            if (isFinished) break
            val pCur = playerTeam.getOrNull(playerIdx) ?: break
            val aCur = aiTeam.getOrNull(aiIdx) ?: break
            if (pCur.isFainted || aCur.isFainted) continue

            // Optional tactical switch if bad matchup
            val switchTarget = BattleEngine.pickBestSwitchIndex(aiTeam, aiIdx, pCur)
            if (switchTarget != null && aCur.energy < 60 && kotlin.random.Random.nextFloat() < 0.35f) {
                aiIdx = switchTarget
                combatBanner = "${aiTrainer.name} switched to ${aiTeam[switchTarget].name}!"
                continue
            }

            if (aCur.energy >= 100) {
                // Incoming Charged Attack warning window (2.0s)
                playerShieldArmed = false
                aiIncomingWarning = aCur.chargedMove.name
                combatBanner = "⚠️ ${aCur.name} is charging ${aCur.chargedMove.name}!"
                delay(1850)
                if (isFinished) break

                val latestP = playerTeam.getOrNull(playerIdx) ?: break
                val latestA = aiTeam.getOrNull(aiIdx) ?: break
                if (!latestP.isFainted && !latestA.isFainted) {
                    val shielded = playerShieldArmed && playerShields > 0
                    if (shielded) playerShields--
                    val (dmg, mult) = BattleEngine.calculateDamage(latestA, latestP, latestA.chargedMove, shielded)
                    playerTeam = playerTeam.toMutableList().also { list ->
                        list[playerIdx] = latestP.copy(currentHp = (latestP.currentHp - dmg).coerceAtLeast(0))
                    }
                    aiTeam = aiTeam.toMutableList().also { list ->
                        list[aiIdx] = latestA.copy(energy = 0)
                    }
                    playerPopup = if (shielded) "BLOCKED!" else "-$dmg"
                    combatBanner = if (shielded) {
                        "Shield blocked ${latestA.chargedMove.name}!"
                    } else {
                        BattleEngine.effectivenessLabel(mult) ?: "${latestA.name} used ${latestA.chargedMove.name}!"
                    }
                    SoundEffectsManager.playSound(
                        context,
                        if (shielded) SoundEffectsManager.SoundType.WOBBLE else SoundEffectsManager.SoundType.HIT
                    )
                    playerHitShake = true
                    scope.launch {
                        delay(180)
                        playerHitShake = false
                    }
                }
                aiIncomingWarning = null
                playerShieldArmed = false
            } else {
                // Fast Attack
                val (dmg, mult) = BattleEngine.calculateDamage(aCur, pCur, aCur.fastMove, false)
                playerTeam = playerTeam.toMutableList().also { list ->
                    list[playerIdx] = pCur.copy(currentHp = (pCur.currentHp - dmg).coerceAtLeast(0))
                }
                aiTeam = aiTeam.toMutableList().also { list ->
                    list[aiIdx] = aCur.copy(energy = (aCur.energy + aCur.fastMove.energyDelta).coerceAtMost(100))
                }
                playerPopup = "-$dmg"
                if (mult >= 1.4f) combatBanner = "${aCur.name}'s ${aCur.fastMove.name} is Super Effective!"
                playerHitShake = true
                scope.launch {
                    delay(140)
                    playerHitShake = false
                }
            }
        }
    }

    fun performPlayerFastAttack() {
        if (isFinished) return
        val now = System.currentTimeMillis()
        if (now - lastPlayerAttackMs < 420L) return
        val pCur = playerTeam.getOrNull(playerIdx) ?: return
        val aCur = aiTeam.getOrNull(aiIdx) ?: return
        if (pCur.isFainted || aCur.isFainted) return

        lastPlayerAttackMs = now
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        SoundEffectsManager.playSound(context, SoundEffectsManager.SoundType.HIT)

        val (dmg, mult) = BattleEngine.calculateDamage(pCur, aCur, pCur.fastMove, false)
        aiTeam = aiTeam.toMutableList().also { list ->
            list[aiIdx] = aCur.copy(currentHp = (aCur.currentHp - dmg).coerceAtLeast(0))
        }
        playerTeam = playerTeam.toMutableList().also { list ->
            list[playerIdx] = pCur.copy(energy = (pCur.energy + pCur.fastMove.energyDelta).coerceAtMost(100))
        }
        aiPopup = "-$dmg"
        BattleEngine.effectivenessLabel(mult)?.let { combatBanner = it }
        aiHitShake = true
        scope.launch {
            delay(140)
            aiHitShake = false
        }
    }

    fun performPlayerChargedAttack() {
        if (isFinished) return
        val pCur = playerTeam.getOrNull(playerIdx) ?: return
        val aCur = aiTeam.getOrNull(aiIdx) ?: return
        if (pCur.energy < 100 || pCur.isFainted || aCur.isFainted) return

        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        val aiBlocked = BattleEngine.shouldAiUseShield(aCur, pCur.chargedMove, aiShields)
        if (aiBlocked) aiShields--

        val (dmg, mult) = BattleEngine.calculateDamage(pCur, aCur, pCur.chargedMove, aiBlocked)
        aiTeam = aiTeam.toMutableList().also { list ->
            list[aiIdx] = aCur.copy(currentHp = (aCur.currentHp - dmg).coerceAtLeast(0))
        }
        playerTeam = playerTeam.toMutableList().also { list ->
            list[playerIdx] = pCur.copy(energy = 0)
        }

        aiPopup = if (aiBlocked) "SHIELDED!" else "-$dmg!"
        combatBanner = if (aiBlocked) {
            "${aiTrainer.name} used a Protect Shield!"
        } else {
            val eff = BattleEngine.effectivenessLabel(mult)
            if (eff != null) "${pCur.chargedMove.name} · $eff" else "${pCur.name} unleashed ${pCur.chargedMove.name}!"
        }
        SoundEffectsManager.playSound(
            context,
            if (aiBlocked) SoundEffectsManager.SoundType.WOBBLE else SoundEffectsManager.SoundType.THROW
        )
        aiHitShake = true
        scope.launch {
            delay(220)
            aiHitShake = false
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF0A1628), Color(0xFF102A24), Color(0xFF0C141E))
                )
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                performPlayerFastAttack()
            }
            .statusBarsPadding()
            .padding(horizontal = 14.dp)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Spacer(modifier = Modifier.height(8.dp))

            // Top Opponent HUD
            if (aiActive != null) {
                FighterHudBar(
                    fighter = aiActive,
                    trainerLabel = aiTrainer.name,
                    shieldsLeft = aiShields,
                    team = aiTeam,
                    isOpponent = true
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Combat Status Banner
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = Color.Black.copy(alpha = 0.45f),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = combatBanner,
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                )
            }

            // Battle Stage (Sprites facing off)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                // Opponent Sprite (Top-Right)
                if (aiActive != null) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 18.dp, end = 12.dp)
                            .offset { IntOffset(aiOffsetX, 0) }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Box(
                                modifier = Modifier
                                    .size(138.dp)
                                    .clip(CircleShape)
                                    .background(
                                        Brush.radialGradient(
                                            listOf(aiActive.type.badgeColor.copy(alpha = 0.28f), Color.Transparent)
                                        )
                                    )
                            )
                            FighterSpriteBox(
                                fighter = aiActive,
                                sprite = spriteCache[aiActive.imageUrl],
                                modifier = Modifier.size(132.dp)
                            )
                            aiPopup?.let { pop ->
                                Surface(
                                    shape = CircleShape,
                                    color = if (pop == "SHIELDED!") Color(0xFF38BDF8) else Color(0xFFEF4444),
                                    modifier = Modifier.align(Alignment.TopCenter)
                                ) {
                                    Text(
                                        text = pop,
                                        color = Color.White,
                                        fontWeight = FontWeight.Black,
                                        fontSize = 13.sp,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // Player Sprite (Bottom-Left)
                if (playerActive != null) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(bottom = 10.dp, start = 10.dp)
                            .offset { IntOffset(playerOffsetX, 0) }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Box(
                                modifier = Modifier
                                    .size(152.dp)
                                    .clip(CircleShape)
                                    .background(
                                        Brush.radialGradient(
                                            listOf(playerActive.type.badgeColor.copy(alpha = 0.30f), Color.Transparent)
                                        )
                                    )
                            )
                            FighterSpriteBox(
                                fighter = playerActive,
                                sprite = spriteCache[playerActive.imageUrl],
                                modifier = Modifier.size(146.dp)
                            )
                            playerPopup?.let { pop ->
                                Surface(
                                    shape = CircleShape,
                                    color = if (pop == "BLOCKED!") Color(0xFF38BDF8) else Color(0xFFF97316),
                                    modifier = Modifier.align(Alignment.TopCenter)
                                ) {
                                    Text(
                                        text = pop,
                                        color = Color.White,
                                        fontWeight = FontWeight.Black,
                                        fontSize = 13.sp,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // Incoming Charged Attack Shield Prompt
                this@Column.AnimatedVisibility(
                    visible = aiIncomingWarning != null && !isFinished,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier.align(Alignment.Center)
                ) {
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = Color(0xFF1E293B).copy(alpha = 0.96f),
                        border = BorderStroke(2.dp, Color(0xFF38BDF8)),
                        shadowElevation = 12.dp
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp)
                        ) {
                            Text(
                                text = "INCOMING CHARGED ATTACK!",
                                color = Color(0xFFF59E0B),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Black
                            )
                            Text(
                                text = aiIncomingWarning ?: "",
                                color = Color.White,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            if (playerShields > 0) {
                                Button(
                                    onClick = {
                                        playerShieldArmed = true
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    },
                                    enabled = !playerShieldArmed,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (playerShieldArmed) VibrantAccentMint else Color(0xFF38BDF8)
                                    ),
                                    shape = CircleShape
                                ) {
                                    Icon(Icons.Default.Shield, contentDescription = null, tint = Color(0xFF061622))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (playerShieldArmed) "SHIELD ARMED!" else "PROTECT SHIELD ($playerShields)",
                                        color = Color(0xFF061622),
                                        fontWeight = FontWeight.Black,
                                        fontSize = 13.sp
                                    )
                                }
                            } else {
                                Text("No shields left!", color = Color(0xFFEF4444), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            // Player HUD
            if (playerActive != null) {
                FighterHudBar(
                    fighter = playerActive,
                    trainerLabel = "YOU",
                    shieldsLeft = playerShields,
                    team = playerTeam,
                    isOpponent = false
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Combat Action Controls (Fast Attack + Charged Move + Switch)
            if (playerActive != null) {
                val chargedReady = playerActive.energy >= 100
                val energyFrac = (playerActive.energy / 100f).coerceIn(0f, 1f)
                val pulseScale by rememberInfiniteTransition(label = "chargedPulse").animateFloat(
                    initialValue = 1f,
                    targetValue = if (chargedReady) 1.05f else 1f,
                    animationSpec = infiniteRepeatable(tween(450), RepeatMode.Reverse),
                    label = "pulse"
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Fast Attack Button
                    Button(
                        onClick = { performPlayerFastAttack() },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1E293B)),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(54.dp)
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = playerActive.fastMove.name.uppercase(),
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                maxLines = 1
                            )
                            Text(
                                text = "FAST · TAP",
                                color = Color.White.copy(alpha = 0.6f),
                                fontSize = 9.sp
                            )
                        }
                    }

                    // Charged Attack Button
                    Button(
                        onClick = { performPlayerChargedAttack() },
                        enabled = chargedReady,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (chargedReady) playerActive.type.badgeColor else Color(0xFF162030),
                            disabledContainerColor = Color(0xFF162030)
                        ),
                        border = BorderStroke(
                            width = if (chargedReady) 2.dp else 1.dp,
                            color = if (chargedReady) Color.White else playerActive.type.badgeColor.copy(alpha = 0.45f)
                        ),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .weight(1.2f)
                            .height(54.dp)
                            .scale(pulseScale)
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = playerActive.chargedMove.name.uppercase(),
                                color = if (chargedReady) Color.White else Color.White.copy(alpha = 0.65f),
                                fontWeight = FontWeight.Black,
                                fontSize = 12.sp,
                                maxLines = 1
                            )
                            Text(
                                text = if (chargedReady) "READY! FIRE!" else "ENERGY ${(energyFrac * 100).roundToInt()}%",
                                color = if (chargedReady) Color.White else playerActive.type.badgeColor,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Quick Switch Bench
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(playerTeam.indices.toList()) { idx ->
                        val f = playerTeam[idx]
                        val isActive = idx == playerIdx
                        Surface(
                            shape = CircleShape,
                            color = when {
                                f.isFainted -> Color(0xFF1F161A)
                                isActive -> VibrantAccentMint.copy(alpha = 0.22f)
                                else -> Color(0xFF182433)
                            },
                            border = BorderStroke(
                                1.dp,
                                when {
                                    f.isFainted -> Color(0xFFEF4444).copy(alpha = 0.35f)
                                    isActive -> VibrantAccentMint
                                    else -> Color.White.copy(alpha = 0.16f)
                                }
                            ),
                            modifier = Modifier
                                .alpha(if (f.isFainted) 0.45f else 1f)
                                .clickable(enabled = !f.isFainted && !isActive && !isFinished) {
                                    playerIdx = idx
                                    combatBanner = "Switched to ${f.name}!"
                                }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            ) {
                                Text(
                                    text = f.name,
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = if (f.isFainted) "KO" else "${f.currentHp}hp",
                                    color = if (f.isFainted) Color(0xFFEF4444) else VibrantAccentMint,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars))
            Spacer(modifier = Modifier.height(82.dp))
        }

        // Victory / Defeat Overlay
        if (isFinished && battleResultWon != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.72f)),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = RoundedCornerShape(26.dp),
                    color = Color(0xFF131E2E),
                    border = BorderStroke(
                        2.dp,
                        if (battleResultWon) VibrantAccentMint else Color(0xFFEF4444)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp)
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(24.dp)
                    ) {
                        Icon(
                            imageVector = if (battleResultWon) Icons.Default.EmojiEvents else Icons.Default.Shield,
                            contentDescription = null,
                            tint = if (battleResultWon) Color(0xFFFACC15) else Color(0xFFEF4444),
                            modifier = Modifier.size(52.dp)
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = if (battleResultWon) "VICTORY!" else "DEFEAT",
                            color = Color.White,
                            fontSize = 26.sp,
                            fontWeight = FontWeight.Black
                        )
                        Text(
                            text = if (battleResultWon) {
                                "You defeated ${aiTrainer.name}!"
                            } else {
                                "${aiTrainer.name} won this round."
                            },
                            color = Color.White.copy(alpha = 0.78f),
                            fontSize = 13.sp,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        Surface(
                            shape = CircleShape,
                            color = VibrantAccentMint.copy(alpha = 0.16f),
                            border = BorderStroke(1.dp, VibrantAccentMint.copy(alpha = 0.5f))
                        ) {
                            Text(
                                text = "+$xpAwarded XP EARNED",
                                color = VibrantAccentMint,
                                fontWeight = FontWeight.Black,
                                fontSize = 13.sp,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(18.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = onBackToLobby,
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.3f)),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Squad", color = Color.White, fontWeight = FontWeight.Bold)
                            }
                            Button(
                                onClick = onRematch,
                                colors = ButtonDefaults.buttonColors(containerColor = VibrantAccentMint),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Battle Again", color = Color(0xFF062016), fontWeight = FontWeight.Black)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FighterHudBar(
    fighter: BattleFighter,
    trainerLabel: String,
    shieldsLeft: Int,
    team: List<BattleFighter>,
    isOpponent: Boolean
) {
    val hpColor = when {
        fighter.hpFraction > 0.5f -> Color(0xFF22C55E)
        fighter.hpFraction > 0.25f -> Color(0xFFF59E0B)
        else -> Color(0xFFEF4444)
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = Color(0xFF142032).copy(alpha = 0.9f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = fighter.name,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    TypePill(fighter.type)
                }
                Text(
                    text = "CP ${fighter.cp}",
                    color = Color(0xFFFACC15),
                    fontWeight = FontWeight.Black,
                    fontSize = 12.sp
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            // HP Bar
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.14f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fighter.hpFraction)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .background(hpColor)
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "$trainerLabel · ${fighter.currentHp}/${fighter.maxHp} HP",
                    color = Color.White.copy(alpha = 0.72f),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Shields
                    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        repeat(2) { i ->
                            Icon(
                                imageVector = Icons.Default.Shield,
                                contentDescription = null,
                                tint = if (i < shieldsLeft) Color(0xFF38BDF8) else Color.White.copy(alpha = 0.2f),
                                modifier = Modifier.size(13.dp)
                            )
                        }
                    }
                    // Squad dots
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        team.forEach { member ->
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (member.isFainted) Color(0xFFEF4444).copy(alpha = 0.4f)
                                        else if (isOpponent) Color(0xFFF59E0B) else VibrantAccentMint
                                    )
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MiniFighterPill(
    fighter: BattleFighter,
    sprite: Bitmap?,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = Color.Black.copy(alpha = 0.28f),
        border = BorderStroke(1.dp, fighter.type.badgeColor.copy(alpha = 0.4f)),
        modifier = modifier
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(8.dp)
        ) {
            FighterSpriteBox(
                fighter = fighter,
                sprite = sprite,
                modifier = Modifier.size(46.dp)
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = fighter.name,
                color = Color.White,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "CP ${fighter.cp}",
                color = fighter.type.badgeColor,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun FighterSpriteBox(
    fighter: BattleFighter,
    sprite: Bitmap?,
    modifier: Modifier = Modifier
) {
    if (sprite != null) {
        Image(
            bitmap = sprite.asImageBitmap(),
            contentDescription = fighter.name,
            filterQuality = FilterQuality.None,
            contentScale = ContentScale.Fit,
            modifier = modifier
        )
    } else {
        AsyncImage(
            model = fighter.imageUrl,
            contentDescription = fighter.name,
            contentScale = ContentScale.Crop,
            modifier = modifier.clip(CircleShape)
        )
    }
}

@Composable
private fun TypePill(type: BattleType) {
    Surface(
        shape = CircleShape,
        color = type.badgeColor.copy(alpha = 0.22f),
        border = BorderStroke(1.dp, type.badgeColor.copy(alpha = 0.65f))
    ) {
        Text(
            text = type.label.uppercase(),
            color = type.badgeColor,
            fontSize = 9.sp,
            fontWeight = FontWeight.Black,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}
