package com.example.ui.screens

import android.graphics.Bitmap
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.battle.*
import com.example.ui.audio.SoundEffectsManager
import com.example.ui.theme.VibrantAccentMint
import com.example.ui.viewmodel.NatureDexViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class BattlePhase {
    LOBBY,
    FIGHTING,
    FINISHED
}

private enum class RetroMenuMode {
    MAIN,
    FIGHT,
    BAG,
    SQUAD
}

private val RetroCream = Color(0xFFF7F4E4)
private val RetroBorder = Color(0xFF28303D)
private val RetroInk = Color(0xFF1F242D)

@Composable
fun BattleScreen(viewModel: NatureDexViewModel) {
    val capturedList by viewModel.capturedList.collectAsState()
    val bonusLevels by viewModel.creatureBonusLevels.collectAsState()
    val battleBagCounts by viewModel.battleBagCounts.collectAsState()
    val context = LocalContext.current

    val availableFighters = remember(capturedList, bonusLevels) {
        val fauna = capturedList.filter { BattleType.isBattleEligibleCategory(it.category) }
        if (fauna.isNotEmpty()) {
            fauna.map { creature ->
                BattleEngine.fromCapturedCreature(
                    creature = creature,
                    bonusLevel = bonusLevels[creature.speciesId] ?: 0
                )
            }.sortedByDescending { it.level }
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
    var coinsAwarded by remember { mutableIntStateOf(0) }

    val playerSquad = remember(availableFighters, selectedIds) {
        val chosen = selectedIds.mapNotNull { id -> availableFighters.find { it.uid == id } }
        if (chosen.isNotEmpty()) chosen else availableFighters.take(3)
    }

    val (aiTrainer, initialAiTeam) = remember(encounterSeed, playerSquad.size) {
        BattleEngine.generateAiEncounter(teamSize = playerSquad.size.coerceIn(1, 3))
    }

    // Generate crisp retro pixel sprites in background for both squads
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
            RetroBattleLobby(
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
            RetroTurnBattleArena(
                playerInitialTeam = playerSquad,
                aiTrainer = aiTrainer,
                aiInitialTeam = initialAiTeam,
                initialBagItems = BattleEngine.bagItemsFromCounts(battleBagCounts),
                spriteCache = spriteCache,
                isFinished = phase == BattlePhase.FINISHED,
                battleResultWon = battleResultWon,
                xpAwarded = xpAwarded,
                coinsAwarded = coinsAwarded,
                onConsumeBagItem = { itemId -> viewModel.consumeBattleBagItem(itemId) },
                onBattleFinished = { won ->
                    if (phase != BattlePhase.FINISHED) {
                        battleResultWon = won
                        val oppMaxLvl = initialAiTeam.maxOfOrNull { it.level } ?: 25
                        val (xp, coins) = viewModel.awardBattleRewards(
                            won = won,
                            opponentMaxLevel = oppMaxLvl,
                            participatingSpeciesIds = playerSquad.map { it.speciesId }
                        )
                        xpAwarded = xp
                        coinsAwarded = coins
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
                    coinsAwarded = 0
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
private fun RetroBattleLobby(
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
                    colors = listOf(Color(0xFF101D2C), Color(0xFF162C22), MaterialTheme.colorScheme.background)
                )
            )
            .statusBarsPadding()
            .padding(horizontal = 16.dp)
    ) {
        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(
                    text = "RETRO ARENA",
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Black,
                    fontFamily = FontFamily.Monospace,
                    color = Color.White
                )
                Text(
                    text = "Classic turn-based 3v3 vs AI Trainer",
                    fontSize = 12.sp,
                    color = Color.White.copy(alpha = 0.72f)
                )
            }
            Surface(
                shape = CircleShape,
                color = VibrantAccentMint.copy(alpha = 0.18f),
                border = BorderStroke(1.dp, VibrantAccentMint.copy(alpha = 0.5f))
            ) {
                Text(
                    text = "TURN-BASED",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    color = VibrantAccentMint,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Opponent Preview Card
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = Color(0xFF1A2639),
            border = BorderStroke(1.5.dp, Color.White.copy(alpha = 0.14f)),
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
                            fontFamily = FontFamily.Monospace,
                            color = Color(0xFFF59E0B)
                        )
                        Text(
                            text = "${aiTrainer.name} (${aiTrainer.title})",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }
                    TextButton(onClick = onRerollOpponent) {
                        Icon(Icons.Default.Refresh, contentDescription = null, tint = VibrantAccentMint, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Reroll", color = VibrantAccentMint, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    aiTeam.forEach { fighter ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Color.Black.copy(alpha = 0.28f),
                            border = BorderStroke(1.dp, fighter.type.badgeColor.copy(alpha = 0.45f)),
                            modifier = Modifier.weight(1f)
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.padding(8.dp)
                            ) {
                                FighterSpriteBox(
                                    fighter = fighter,
                                    sprite = spriteCache[fighter.imageUrl],
                                    modifier = Modifier.size(50.dp)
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
                                    text = "Lv.${fighter.level}",
                                    color = fighter.type.badgeColor,
                                    fontSize = 9.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = if (usingLoanerTeam) "STARTER SQUAD (${selectedIds.size}/3)" else "YOUR SQUAD (${selectedIds.size}/3)",
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                color = Color.White.copy(alpha = 0.85f)
            )
            Text(
                text = "Tap to pick up to 3",
                fontSize = 11.sp,
                color = Color.White.copy(alpha = 0.55f)
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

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
                    shape = RoundedCornerShape(14.dp),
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
                                .size(52.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color.Black.copy(alpha = 0.22f))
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
                            val unlockHint = BattleEngine.nextMoveUnlockHint(fighter.level)
                            Text(
                                text = buildString {
                                    append("Lv.${fighter.level} · HP ${fighter.maxHp} · ${fighter.moves.size} Moves")
                                    if (unlockHint != null) append(" · $unlockHint")
                                },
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

        Button(
            onClick = onStartBattle,
            colors = ButtonDefaults.buttonColors(containerColor = VibrantAccentMint),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
        ) {
            Icon(Icons.Default.Bolt, contentDescription = null, tint = Color(0xFF062016), modifier = Modifier.size(20.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "START BATTLE",
                color = Color(0xFF062016),
                fontWeight = FontWeight.Black,
                fontFamily = FontFamily.Monospace,
                fontSize = 15.sp
            )
        }

        Spacer(modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars))
        Spacer(modifier = Modifier.height(82.dp))
    }
}

@Composable
private fun RetroTurnBattleArena(
    playerInitialTeam: List<BattleFighter>,
    aiTrainer: AiTrainerProfile,
    aiInitialTeam: List<BattleFighter>,
    initialBagItems: List<BattleBagItem>,
    spriteCache: Map<String, Bitmap?>,
    isFinished: Boolean,
    battleResultWon: Boolean?,
    xpAwarded: Int,
    coinsAwarded: Int,
    onConsumeBagItem: (String) -> Unit,
    onBattleFinished: (Boolean) -> Unit,
    onRematch: () -> Unit,
    onBackToLobby: () -> Unit
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    var playerTeam by remember(playerInitialTeam) { mutableStateOf(playerInitialTeam) }
    var aiTeam by remember(aiInitialTeam) { mutableStateOf(aiInitialTeam) }
    var bagItems by remember(playerInitialTeam) { mutableStateOf(initialBagItems) }
    var aiPotionsLeft by remember(aiInitialTeam) { mutableIntStateOf(aiTrainer.potionCount) }

    var playerIdx by remember(playerInitialTeam) { mutableIntStateOf(0) }
    var aiIdx by remember(aiInitialTeam) { mutableIntStateOf(0) }

    var menuMode by remember { mutableStateOf(RetroMenuMode.MAIN) }
    var isTurnBusy by remember { mutableStateOf(false) }
    var battleLog by remember(playerInitialTeam, aiInitialTeam) {
        mutableStateOf("${aiTrainer.name} sent out ${aiInitialTeam.first().name}!")
    }

    var playerHitShake by remember { mutableStateOf(false) }
    var aiHitShake by remember { mutableStateOf(false) }

    val playerActive = playerTeam.getOrNull(playerIdx)
    val aiActive = aiTeam.getOrNull(aiIdx)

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

    suspend fun executeSingleMove(
        isPlayerAttacking: Boolean,
        move: BattleMove
    ): Boolean {
        val atk = if (isPlayerAttacking) playerTeam[playerIdx] else aiTeam[aiIdx]
        val def = if (isPlayerAttacking) aiTeam[aiIdx] else playerTeam[playerIdx]
        if (atk.isFainted || def.isFainted) return false

        // Deduct PP
        val updatedMoves = atk.moves.map {
            if (it.name == move.name && it.currentPp > 0) it.copy(currentPp = it.currentPp - 1) else it
        }
        if (isPlayerAttacking) {
            playerTeam = playerTeam.toMutableList().also { it[playerIdx] = atk.copy(moves = updatedMoves) }
        } else {
            aiTeam = aiTeam.toMutableList().also { it[aiIdx] = atk.copy(moves = updatedMoves) }
        }

        battleLog = "${atk.name} used ${move.name.uppercase()}!"
        delay(650)

        if (move.kind == MoveKind.HEAL) {
            val healAmt = (atk.maxHp * 0.26f).toInt().coerceAtLeast(20)
            if (isPlayerAttacking) {
                playerTeam = playerTeam.toMutableList().also {
                    val cur = it[playerIdx]
                    it[playerIdx] = cur.copy(
                        currentHp = (cur.currentHp + healAmt).coerceAtMost(atk.maxHp),
                        defenseBoost = (cur.defenseBoost + 0.15f).coerceAtMost(1.6f)
                    )
                }
            } else {
                aiTeam = aiTeam.toMutableList().also {
                    val cur = it[aiIdx]
                    it[aiIdx] = cur.copy(
                        currentHp = (cur.currentHp + healAmt).coerceAtMost(atk.maxHp),
                        defenseBoost = (cur.defenseBoost + 0.15f).coerceAtMost(1.6f)
                    )
                }
            }
            SoundEffectsManager.playSound(context, SoundEffectsManager.SoundType.WOBBLE)
            battleLog = "${atk.name} healed $healAmt HP & raised Defense!"
            delay(750)
            return false
        }

        val res = BattleEngine.calculateTurnDamage(atk, def, move)
        if (res.missed) {
            battleLog = "${atk.name}'s attack missed!"
            delay(700)
            return false
        }

        SoundEffectsManager.playSound(
            context,
            if (move.kind == MoveKind.SIGNATURE) SoundEffectsManager.SoundType.THROW else SoundEffectsManager.SoundType.HIT
        )
        if (isPlayerAttacking) {
            aiHitShake = true
            aiTeam = aiTeam.toMutableList().also {
                it[aiIdx] = def.copy(currentHp = (def.currentHp - res.damage).coerceAtLeast(0))
            }
            delay(180)
            aiHitShake = false
        } else {
            playerHitShake = true
            playerTeam = playerTeam.toMutableList().also {
                it[playerIdx] = def.copy(currentHp = (def.currentHp - res.damage).coerceAtLeast(0))
            }
            delay(180)
            playerHitShake = false
        }

        val eff = BattleEngine.effectivenessText(res.multiplier)
        if (res.isCritical || eff != null) {
            battleLog = buildString {
                if (res.isCritical) append("A critical hit! ")
                if (eff != null) append(eff)
            }.trim()
            delay(750)
        } else {
            delay(450)
        }

        // Check if defender fainted
        val latestDef = if (isPlayerAttacking) aiTeam[aiIdx] else playerTeam[playerIdx]
        if (latestDef.isFainted) {
            battleLog = "${latestDef.name} fainted!"
            delay(850)
            return true
        }
        return false
    }

    suspend fun handlePostTurnFaints(): Boolean {
        val aiAlive = aiTeam.indexOfFirst { !it.isFainted }
        if (aiAlive == -1) {
            onBattleFinished(true)
            return true
        }
        if (aiTeam[aiIdx].isFainted) {
            aiIdx = aiAlive
            battleLog = "${aiTrainer.name} sent out ${aiTeam[aiAlive].name}!"
            delay(800)
        }

        val pAlive = playerTeam.indexOfFirst { !it.isFainted }
        if (pAlive == -1) {
            onBattleFinished(false)
            return true
        }
        if (playerTeam[playerIdx].isFainted) {
            playerIdx = pAlive
            battleLog = "Go! ${playerTeam[pAlive].name}!"
            delay(800)
        }
        return false
    }

    fun runPlayerMoveTurn(move: BattleMove) {
        if (isTurnBusy || isFinished) return
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        menuMode = RetroMenuMode.MAIN
        isTurnBusy = true

        scope.launch {
            val pCur = playerTeam[playerIdx]
            val aiAction = BattleEngine.chooseAiAction(aiTeam, aiIdx, pCur, aiPotionsLeft)

            when (aiAction) {
                is AiTurnAction.UsePotion -> {
                    aiPotionsLeft = (aiPotionsLeft - 1).coerceAtLeast(0)
                    val curAi = aiTeam[aiIdx]
                    aiTeam = aiTeam.toMutableList().also {
                        it[aiIdx] = curAi.copy(currentHp = (curAi.currentHp + 60).coerceAtMost(curAi.maxHp))
                    }
                    SoundEffectsManager.playSound(context, SoundEffectsManager.SoundType.WOBBLE)
                    battleLog = "${aiTrainer.name} used a Potion on ${curAi.name}!"
                    delay(750)
                    executeSingleMove(isPlayerAttacking = true, move = move)
                    handlePostTurnFaints()
                }

                is AiTurnAction.SwitchTo -> {
                    aiIdx = aiAction.targetIndex
                    battleLog = "${aiTrainer.name} withdrew and sent out ${aiTeam[aiIdx].name}!"
                    delay(750)
                    executeSingleMove(isPlayerAttacking = true, move = move)
                    handlePostTurnFaints()
                }

                is AiTurnAction.UseMove -> {
                    val aCur = aiTeam[aiIdx]
                    val aiMove = aiAction.move
                    val pPriority = if (move.kind == MoveKind.PRIORITY) 1 else 0
                    val aPriority = if (aiMove.kind == MoveKind.PRIORITY) 1 else 0
                    val playerFirst = when {
                        pPriority != aPriority -> pPriority > aPriority
                        else -> pCur.speed >= aCur.speed
                    }

                    if (playerFirst) {
                        val fainted = executeSingleMove(isPlayerAttacking = true, move = move)
                        if (!handlePostTurnFaints() && !fainted) {
                            executeSingleMove(isPlayerAttacking = false, move = aiMove)
                            handlePostTurnFaints()
                        }
                    } else {
                        val fainted = executeSingleMove(isPlayerAttacking = false, move = aiMove)
                        if (!handlePostTurnFaints() && !fainted) {
                            executeSingleMove(isPlayerAttacking = true, move = move)
                            handlePostTurnFaints()
                        }
                    }
                }
            }

            if (!isFinished) {
                battleLog = "What will ${playerTeam[playerIdx].name} do?"
            }
            isTurnBusy = false
        }
    }

    fun runPlayerItemTurn(item: BattleBagItem) {
        if (isTurnBusy || isFinished || item.remaining <= 0) return
        menuMode = RetroMenuMode.MAIN
        isTurnBusy = true

        scope.launch {
            bagItems = bagItems.map { if (it.id == item.id) it.copy(remaining = it.remaining - 1) else it }
            onConsumeBagItem(item.id)
            val pCur = playerTeam[playerIdx]
            if (item.healAmount > 0) {
                playerTeam = playerTeam.toMutableList().also {
                    it[playerIdx] = pCur.copy(currentHp = (pCur.currentHp + item.healAmount).coerceAtMost(pCur.maxHp))
                }
                battleLog = "Used ${item.name}! ${pCur.name} recovered HP!"
            } else if (item.attackBoost > 0f) {
                playerTeam = playerTeam.toMutableList().also {
                    it[playerIdx] = pCur.copy(attackBoost = pCur.attackBoost + item.attackBoost)
                }
                battleLog = "Used ${item.name}! ${pCur.name}'s Attack rose!"
            }
            SoundEffectsManager.playSound(context, SoundEffectsManager.SoundType.WOBBLE)
            delay(800)

            val aiAction = BattleEngine.chooseAiAction(aiTeam, aiIdx, playerTeam[playerIdx], aiPotionsLeft)
            when (aiAction) {
                is AiTurnAction.UseMove -> executeSingleMove(isPlayerAttacking = false, move = aiAction.move)
                is AiTurnAction.SwitchTo -> {
                    aiIdx = aiAction.targetIndex
                    battleLog = "${aiTrainer.name} sent out ${aiTeam[aiIdx].name}!"
                    delay(750)
                }
                is AiTurnAction.UsePotion -> {
                    aiPotionsLeft = (aiPotionsLeft - 1).coerceAtLeast(0)
                    val curAi = aiTeam[aiIdx]
                    aiTeam = aiTeam.toMutableList().also {
                        it[aiIdx] = curAi.copy(currentHp = (curAi.currentHp + 60).coerceAtMost(curAi.maxHp))
                    }
                    battleLog = "${aiTrainer.name} used a Potion on ${curAi.name}!"
                    delay(750)
                }
            }
            handlePostTurnFaints()
            if (!isFinished) {
                battleLog = "What will ${playerTeam[playerIdx].name} do?"
            }
            isTurnBusy = false
        }
    }

    fun runPlayerSwitchTurn(targetIndex: Int) {
        if (isTurnBusy || isFinished || targetIndex == playerIdx || playerTeam[targetIndex].isFainted) return
        menuMode = RetroMenuMode.MAIN
        isTurnBusy = true

        scope.launch {
            playerIdx = targetIndex
            battleLog = "Go! ${playerTeam[targetIndex].name}!"
            delay(800)

            val aiAction = BattleEngine.chooseAiAction(aiTeam, aiIdx, playerTeam[playerIdx], aiPotionsLeft)
            when (aiAction) {
                is AiTurnAction.UseMove -> executeSingleMove(isPlayerAttacking = false, move = aiAction.move)
                is AiTurnAction.SwitchTo -> {
                    aiIdx = aiAction.targetIndex
                    battleLog = "${aiTrainer.name} sent out ${aiTeam[aiIdx].name}!"
                    delay(750)
                }
                is AiTurnAction.UsePotion -> {
                    aiPotionsLeft = (aiPotionsLeft - 1).coerceAtLeast(0)
                    val curAi = aiTeam[aiIdx]
                    aiTeam = aiTeam.toMutableList().also {
                        it[aiIdx] = curAi.copy(currentHp = (curAi.currentHp + 60).coerceAtMost(curAi.maxHp))
                    }
                    battleLog = "${aiTrainer.name} used a Potion on ${curAi.name}!"
                    delay(750)
                }
            }
            handlePostTurnFaints()
            if (!isFinished) {
                battleLog = "What will ${playerTeam[playerIdx].name} do?"
            }
            isTurnBusy = false
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF1A222D))
            .statusBarsPadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // --- TOP ~56%: CLASSIC GBA-STYLE BATTLEFIELD ---
            Box(
                modifier = Modifier
                    .weight(0.56f)
                    .fillMaxWidth()
            ) {
                // Retro 16-bit Sky + Horizon + Striped Grass Field
                RetroBattlefieldBackdrop(modifier = Modifier.fillMaxSize())

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    // Top-Left: Enemy Status Card (No exact enemy HP numbers, authentic Gen 1-3!)
                    if (aiActive != null) {
                        RetroStatusBox(
                            fighter = aiActive,
                            team = aiTeam,
                            showExactHp = false,
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .widthIn(max = 195.dp)
                        )
                    }

                    // Top-Right: Enemy Sprite on Grass Pad (positioned inside upper field)
                    if (aiActive != null) {
                        Box(
                            contentAlignment = Alignment.BottomCenter,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(top = 48.dp, end = 10.dp)
                                .offset { IntOffset(aiOffsetX, 0) }
                        ) {
                            GrassPad(modifier = Modifier.size(width = 132.dp, height = 38.dp))
                            FighterSpriteBox(
                                fighter = aiActive,
                                sprite = spriteCache[aiActive.imageUrl],
                                modifier = Modifier
                                    .padding(bottom = 12.dp)
                                    .size(112.dp)
                            )
                        }
                    }

                    // Bottom-Left: Player Sprite on Grass Pad
                    if (playerActive != null) {
                        Box(
                            contentAlignment = Alignment.BottomCenter,
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(start = 4.dp, bottom = 4.dp)
                                .offset { IntOffset(playerOffsetX, 0) }
                        ) {
                            GrassPad(modifier = Modifier.size(width = 134.dp, height = 40.dp))
                            FighterSpriteBox(
                                fighter = playerActive,
                                sprite = spriteCache[playerActive.imageUrl],
                                modifier = Modifier
                                    .padding(bottom = 12.dp)
                                    .size(116.dp)
                            )
                        }
                    }

                    // Bottom-Right: Player Status Card (Exact HP + EXP bar!)
                    if (playerActive != null) {
                        RetroStatusBox(
                            fighter = playerActive,
                            team = playerTeam,
                            showExactHp = true,
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .widthIn(max = 190.dp)
                        )
                    }
                }
            }

            // --- BOTTOM ~44%: CLASSIC GBA TEAL-FRAMED DIALOG & 2x2 COMMAND MENU ---
            Column(
                modifier = Modifier
                    .weight(0.44f)
                    .fillMaxWidth()
                    .background(Color(0xFF283444))
                    .padding(horizontal = 10.dp, vertical = 8.dp)
            ) {
                // GBA-style Teal/White Double-Framed Dialog Box
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Color(0xFF2B6B7C),
                    border = BorderStroke(3.dp, Color(0xFF18222E)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 58.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(7.dp),
                        color = Color(0xFF29566B),
                        border = BorderStroke(2.dp, Color(0xFFE8EEF2)),
                        modifier = Modifier.padding(4.dp)
                    ) {
                        Box(
                            contentAlignment = Alignment.CenterStart,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                        ) {
                            Text(
                                text = battleLog,
                                color = Color.White,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Command Window
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = RetroCream,
                    border = BorderStroke(3.dp, RetroBorder),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    when {
                        isTurnBusy -> {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.5.dp,
                                        color = RetroBorder
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Text(
                                        text = "BATTLE IN PROGRESS...",
                                        color = RetroInk,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        }

                        menuMode == RetroMenuMode.MAIN -> {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(10.dp)
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    RetroActionTile(
                                        label = "FIGHT",
                                        accent = Color(0xFFDC2626),
                                        onClick = { menuMode = RetroMenuMode.FIGHT },
                                        modifier = Modifier.weight(1f).fillMaxHeight()
                                    )
                                    RetroActionTile(
                                        label = "BAG",
                                        accent = Color(0xFFD97706),
                                        onClick = { menuMode = RetroMenuMode.BAG },
                                        modifier = Modifier.weight(1f).fillMaxHeight()
                                    )
                                }
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    RetroActionTile(
                                        label = "SQUAD",
                                        accent = Color(0xFF16A34A),
                                        onClick = { menuMode = RetroMenuMode.SQUAD },
                                        modifier = Modifier.weight(1f).fillMaxHeight()
                                    )
                                    RetroActionTile(
                                        label = "RUN",
                                        accent = Color(0xFF2563EB),
                                        onClick = { onBattleFinished(false) },
                                        modifier = Modifier.weight(1f).fillMaxHeight()
                                    )
                                }
                            }
                        }

                        menuMode == RetroMenuMode.FIGHT && playerActive != null -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(8.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    IconButton(
                                        onClick = { menuMode = RetroMenuMode.MAIN },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = RetroInk)
                                    }
                                    Text(
                                        text = "SELECT MOVE",
                                        color = RetroInk,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Black,
                                        fontSize = 11.sp
                                    )
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                val moves = playerActive.moves
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    for (rowIdx in 0..1) {
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            for (colIdx in 0..1) {
                                                val move = moves.getOrNull(rowIdx * 2 + colIdx)
                                                if (move != null) {
                                                    RetroMoveButton(
                                                        move = move,
                                                        onClick = { runPlayerMoveTurn(move) },
                                                        modifier = Modifier.weight(1f).fillMaxHeight()
                                                    )
                                                } else {
                                                    Spacer(modifier = Modifier.weight(1f))
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        menuMode == RetroMenuMode.BAG -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(8.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(
                                        onClick = { menuMode = RetroMenuMode.MAIN },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = RetroInk)
                                    }
                                    Text(
                                        text = "FIELD BAG",
                                        color = RetroInk,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Black,
                                        fontSize = 11.sp
                                    )
                                }
                                LazyColumn(
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    items(bagItems, key = { it.id }) { item ->
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = Color.White,
                                            border = BorderStroke(1.5.dp, RetroBorder),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .alpha(if (item.remaining > 0) 1f else 0.45f)
                                                .clickable(enabled = item.remaining > 0) { runPlayerItemTurn(item) }
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                                            ) {
                                                Column {
                                                    Text(item.name, color = RetroInk, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                                    Text(item.description, color = Color(0xFF526072), fontSize = 10.sp)
                                                }
                                                Text(
                                                    text = "x${item.remaining}",
                                                    color = RetroInk,
                                                    fontFamily = FontFamily.Monospace,
                                                    fontWeight = FontWeight.Black,
                                                    fontSize = 12.sp
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        menuMode == RetroMenuMode.SQUAD -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(8.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(
                                        onClick = { menuMode = RetroMenuMode.MAIN },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = RetroInk)
                                    }
                                    Text(
                                        text = "SWITCH CREATURE",
                                        color = RetroInk,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Black,
                                        fontSize = 11.sp
                                    )
                                }
                                LazyColumn(
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    items(playerTeam.indices.toList()) { idx ->
                                        val member = playerTeam[idx]
                                        val isActive = idx == playerIdx
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = if (isActive) Color(0xFFDCFCE7) else Color.White,
                                            border = BorderStroke(1.5.dp, RetroBorder),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .alpha(if (member.isFainted) 0.45f else 1f)
                                                .clickable(enabled = !member.isFainted && !isActive) {
                                                    runPlayerSwitchTurn(idx)
                                                }
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                                            ) {
                                                Text(
                                                    text = "${member.name} (Lv.${member.level})",
                                                    color = RetroInk,
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 12.sp
                                                )
                                                Text(
                                                    text = if (member.isFainted) "FNT" else "${member.currentHp}/${member.maxHp} HP",
                                                    color = if (member.isFainted) Color(0xFFDC2626) else Color(0xFF15803D),
                                                    fontFamily = FontFamily.Monospace,
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 11.sp
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars))
                Spacer(modifier = Modifier.height(78.dp))
            }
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
                    shape = RoundedCornerShape(22.dp),
                    color = RetroCream,
                    border = BorderStroke(3.dp, RetroBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp)
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(22.dp)
                    ) {
                        Icon(
                            imageVector = if (battleResultWon) Icons.Default.EmojiEvents else Icons.Default.Shield,
                            contentDescription = null,
                            tint = if (battleResultWon) Color(0xFFD97706) else Color(0xFFDC2626),
                            modifier = Modifier.size(48.dp)
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = if (battleResultWon) "VICTORY!" else "DEFEAT",
                            color = RetroInk,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Black
                        )
                        Text(
                            text = if (battleResultWon) {
                                "You defeated ${aiTrainer.name}!"
                            } else {
                                "${aiTrainer.name} won this match."
                            },
                            color = Color(0xFF475569),
                            fontSize = 13.sp,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Surface(
                                shape = CircleShape,
                                color = Color(0xFFDCFCE7),
                                border = BorderStroke(1.5.dp, Color(0xFF16A34A))
                            ) {
                                Text(
                                    text = "+$xpAwarded XP",
                                    color = Color(0xFF15803D),
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Black,
                                    fontSize = 12.sp,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                                )
                            }
                            Surface(
                                shape = CircleShape,
                                color = Color(0xFFFEF3C7),
                                border = BorderStroke(1.5.dp, Color(0xFFD97706))
                            ) {
                                Text(
                                    text = "+$coinsAwarded COINS",
                                    color = Color(0xFFB45309),
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Black,
                                    fontSize = 12.sp,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(16.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            OutlinedButton(
                                onClick = onBackToLobby,
                                border = BorderStroke(2.dp, RetroBorder),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Squad", color = RetroInk, fontWeight = FontWeight.Bold)
                            }
                            Button(
                                onClick = onRematch,
                                colors = ButtonDefaults.buttonColors(containerColor = VibrantAccentMint),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Rematch", color = Color(0xFF062016), fontWeight = FontWeight.Black)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RetroStatusBox(
    fighter: BattleFighter,
    team: List<BattleFighter>,
    showExactHp: Boolean,
    modifier: Modifier = Modifier
) {
    val animatedHp by animateFloatAsState(
        targetValue = fighter.hpFraction,
        animationSpec = tween(350),
        label = "hpBar"
    )
    val hpColor = when {
        animatedHp > 0.5f -> Color(0xFF22C55E)
        animatedHp > 0.22f -> Color(0xFFEAB308)
        else -> Color(0xFFEF4444)
    }

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = RetroCream,
        border = BorderStroke(2.5.dp, RetroBorder),
        shadowElevation = 4.dp,
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = fighter.name.uppercase(),
                    color = RetroInk,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Black,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Lv${fighter.level}",
                    color = RetroInk,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp
                )
            }

            Spacer(modifier = Modifier.height(4.dp))

            // HP Bar with "HP" tag
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "HP",
                    color = Color(0xFFD97706),
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Black,
                    fontSize = 9.sp
                )
                Spacer(modifier = Modifier.width(5.dp))
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(8.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFCBD5E1))
                        .border(1.dp, RetroBorder, CircleShape)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(animatedHp)
                            .fillMaxHeight()
                            .background(hpColor)
                    )
                }
            }

            Spacer(modifier = Modifier.height(3.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (showExactHp) {
                    Text(
                        text = "${fighter.currentHp}/${fighter.maxHp}",
                        color = RetroInk,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp
                    )
                } else {
                    TypePill(fighter.type)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    team.forEach { member ->
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(if (member.isFainted) Color(0xFF94A3B8) else Color(0xFFDC2626))
                                .border(1.dp, RetroBorder, CircleShape)
                        )
                    }
                }
            }

            if (showExactHp) {
                Spacer(modifier = Modifier.height(3.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "EXP",
                        color = Color(0xFF0284C7),
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Black,
                        fontSize = 8.sp
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF334155))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.68f)
                                .fillMaxHeight()
                                .background(Color(0xFF38BDF8))
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RetroActionTile(
    label: String,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = Color.White,
        border = BorderStroke(2.dp, RetroBorder),
        modifier = modifier.clickable { onClick() }
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.fillMaxSize()
        ) {
            Text(
                text = "▶",
                color = accent,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Black,
                fontSize = 13.sp
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                color = RetroInk,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Black,
                fontSize = 14.sp
            )
        }
    }
}

@Composable
private fun RetroMoveButton(
    move: BattleMove,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = Color.White,
        border = BorderStroke(2.dp, if (move.hasPp) RetroBorder else Color(0xFF94A3B8)),
        modifier = modifier
            .alpha(if (move.hasPp) 1f else 0.45f)
            .clickable(enabled = move.hasPp) { onClick() }
    ) {
        Column(
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp, vertical = 4.dp)
        ) {
            Text(
                text = move.name.uppercase(),
                color = RetroInk,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Black,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                TypePill(move.type)
                Text(
                    text = "PP ${move.currentPp}/${move.maxPp}",
                    color = RetroInk,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 9.sp
                )
            }
        }
    }
}

@Composable
private fun RetroBattlefieldBackdrop(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val horizonY = h * 0.34f

        // Crisp 16-bit sky bands
        val skyColors = listOf(
            Color(0xFF9CD8F8),
            Color(0xFFB4E4FA),
            Color(0xFFCCEEFB),
            Color(0xFFE2F5FC)
        )
        val skyBandH = horizonY / skyColors.size
        skyColors.forEachIndexed { idx, col ->
            drawRect(
                color = col,
                topLeft = Offset(0f, idx * skyBandH),
                size = Size(w, skyBandH + 1f)
            )
        }

        // Distant pixel treeline silhouette along the horizon
        val treePath = Path().apply {
            moveTo(0f, horizonY)
            var x = 0f
            val step = w / 16f
            var up = true
            while (x <= w + step) {
                val peakY = if (up) horizonY - h * 0.055f else horizonY - h * 0.022f
                lineTo(x, peakY)
                x += step
                up = !up
            }
            lineTo(w, horizonY)
            close()
        }
        drawPath(treePath, color = Color(0xFF7BB874))

        // Striped GBA grass field below horizon
        val fieldH = h - horizonY
        val stripeCount = 7
        val stripeH = fieldH / stripeCount
        for (i in 0 until stripeCount) {
            drawRect(
                color = if (i % 2 == 0) Color(0xFFC8E89E) else Color(0xFFB8DC8C),
                topLeft = Offset(0f, horizonY + i * stripeH),
                size = Size(w, stripeH + 1f)
            )
        }
    }
}

@Composable
private fun GrassPad(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        // Outer shadow rim
        drawOval(
            color = Color(0xFF6B9E4E),
            topLeft = Offset(0f, size.height * 0.08f),
            size = Size(size.width, size.height * 0.92f)
        )
        // Main turf oval
        drawOval(
            color = Color(0xFF9ED478),
            topLeft = Offset(size.width * 0.03f, 0f),
            size = Size(size.width * 0.94f, size.height * 0.86f)
        )
        // Inner bright highlight ring
        drawOval(
            color = Color(0xFFB8E694),
            topLeft = Offset(size.width * 0.14f, size.height * 0.12f),
            size = Size(size.width * 0.72f, size.height * 0.56f)
        )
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
            modifier = modifier
                .clip(CircleShape)
                .border(2.dp, Color.White.copy(alpha = 0.7f), CircleShape)
        )
    }
}

@Composable
private fun TypePill(type: BattleType) {
    Surface(
        shape = CircleShape,
        color = type.badgeColor.copy(alpha = 0.22f),
        border = BorderStroke(1.dp, type.badgeColor.copy(alpha = 0.75f))
    ) {
        Text(
            text = type.label.uppercase(),
            color = type.badgeColor,
            fontSize = 8.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Black,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
        )
    }
}
