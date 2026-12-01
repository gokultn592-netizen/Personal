package com.example.battle

import androidx.compose.ui.graphics.Color
import com.example.data.CapturedCreature
import com.example.data.DefaultSpeciesList
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.random.Random

enum class BattleType(
    val label: String,
    val badgeColor: Color
) {
    BEAST("Beast", Color(0xFFE67E22)),
    AERIAL("Aerial", Color(0xFF38BDF8)),
    AQUA("Aqua", Color(0xFF2563EB)),
    SWARM("Swarm", Color(0xFF84CC16)),
    VENOM("Venom", Color(0xFFA855F7));

    companion object {
        fun isBattleEligibleCategory(category: String): Boolean {
            return !category.trim().lowercase().let { it == "plants" || it == "plant" || it == "fungi" }
        }

        fun fromCategory(category: String): BattleType {
            return when (category.trim().lowercase()) {
                "animals", "mammal", "mammals" -> BEAST
                "birds", "bird" -> AERIAL
                "fish", "marine", "aquatic" -> AQUA
                "insects", "insect", "bugs" -> SWARM
                "reptiles", "reptile", "amphibians" -> VENOM
                else -> BEAST
            }
        }
    }
}

enum class MoveKind {
    PHYSICAL,
    PRIORITY,
    HEAL,
    SIGNATURE
}

data class BattleMove(
    val name: String,
    val power: Int,
    val maxPp: Int,
    val currentPp: Int,
    val accuracy: Int,
    val type: BattleType,
    val kind: MoveKind
) {
    val hasPp: Boolean get() = currentPp > 0
}

data class BattleBagItem(
    val id: String,
    val name: String,
    val description: String,
    val healAmount: Int,
    val attackBoost: Float,
    val remaining: Int
)

data class BattleFighter(
    val uid: String,
    val speciesId: Int,
    val name: String,
    val scientificName: String,
    val category: String,
    val imageUrl: String,
    val rarity: String,
    val threatLevel: String,
    val type: BattleType,
    val level: Int,
    val maxHp: Int,
    val currentHp: Int,
    val attack: Int,
    val defense: Int,
    val speed: Int,
    val attackBoost: Float = 1.0f,
    val defenseBoost: Float = 1.0f,
    val moves: List<BattleMove>
) {
    val isFainted: Boolean get() = currentHp <= 0
    val hpFraction: Float get() = (currentHp.toFloat() / maxHp.coerceAtLeast(1)).coerceIn(0f, 1f)
}

data class AiTrainerProfile(
    val name: String,
    val title: String,
    val difficultyLabel: String,
    val preferredCategories: Set<String>,
    val potionCount: Int
)

sealed class AiTurnAction {
    data class UseMove(val move: BattleMove) : AiTurnAction()
    data class SwitchTo(val targetIndex: Int) : AiTurnAction()
    data object UsePotion : AiTurnAction()
}

data class DamageResult(
    val damage: Int,
    val multiplier: Float,
    val isCritical: Boolean,
    val missed: Boolean
)

object BattleEngine {

    fun bagItemsFromCounts(counts: Map<String, Int>): List<BattleBagItem> = listOf(
        BattleBagItem("potion", "Field Potion", "Restores 45 HP", healAmount = 45, attackBoost = 0f, remaining = counts["potion"] ?: 0),
        BattleBagItem("super_herb", "Super Herb", "Restores 90 HP", healAmount = 90, attackBoost = 0f, remaining = counts["super_herb"] ?: 0),
        BattleBagItem("focus_berry", "Focus Berry", "+25% Attack", healAmount = 0, attackBoost = 0.25f, remaining = counts["focus_berry"] ?: 0)
    )

    fun typeMultiplier(attacker: BattleType, defender: BattleType): Float {
        return when (attacker) {
            BattleType.BEAST -> when (defender) {
                BattleType.SWARM, BattleType.VENOM -> 1.75f
                BattleType.AQUA -> 0.58f
                else -> 1.0f
            }
            BattleType.AERIAL -> when (defender) {
                BattleType.SWARM, BattleType.AQUA -> 1.75f
                BattleType.VENOM -> 0.58f
                else -> 1.0f
            }
            BattleType.AQUA -> when (defender) {
                BattleType.BEAST, BattleType.VENOM -> 1.75f
                BattleType.AERIAL -> 0.58f
                else -> 1.0f
            }
            BattleType.SWARM -> when (defender) {
                BattleType.AQUA, BattleType.BEAST -> 1.75f
                BattleType.AERIAL -> 0.58f
                else -> 1.0f
            }
            BattleType.VENOM -> when (defender) {
                BattleType.AERIAL, BattleType.BEAST -> 1.75f
                BattleType.AQUA -> 0.58f
                else -> 1.0f
            }
        }
    }

    fun effectivenessText(multiplier: Float): String? {
        return when {
            multiplier >= 1.5f -> "It's super effective!"
            multiplier <= 0.7f -> "It's not very effective..."
            else -> null
        }
    }

    fun nextMoveUnlockHint(level: Int): String? {
        return when {
            level < 24 -> "Unlocks Guard/Heal at Lv.24"
            level < 30 -> "Unlocks Signature at Lv.30"
            level < 38 -> "Upgrades Signature at Lv.38"
            else -> null
        }
    }

    /**
     * Stat-driven damage formula:
     * Scales tightly off Level, Attack * attackBoost, Defense * defenseBoost,
     * STAB (1.25x), Type Effectiveness (1.75x / 0.58x), and Critical Hits (1.5x, ignores Defense buffs).
     */
    fun calculateTurnDamage(
        attacker: BattleFighter,
        defender: BattleFighter,
        move: BattleMove
    ): DamageResult {
        if (Random.nextInt(100) >= move.accuracy) {
            return DamageResult(damage = 0, multiplier = 1f, isCritical = false, missed = true)
        }
        val typeMult = typeMultiplier(move.type, defender.type)
        val stab = if (move.type == attacker.type) 1.25f else 1.0f
        val isCrit = Random.nextFloat() < 0.08f
        val critMult = if (isCrit) 1.5f else 1.0f

        val levelFactor = (2f * attacker.level / 5f + 2f)
        val effectiveAtk = attacker.attack * attacker.attackBoost
        // Critical hits pierce defensive boosts just like classic Pokémon
        val effectiveDef = if (isCrit) defender.defense.toFloat() else (defender.defense * defender.defenseBoost)
        val base = ((levelFactor * move.power * (effectiveAtk / effectiveDef.coerceAtLeast(10f))) / 38f) + 2f
        val variance = Random.nextFloat() * 0.14f + 0.88f
        val dmg = max(4, (base * typeMult * stab * critMult * variance).roundToInt())

        return DamageResult(
            damage = dmg,
            multiplier = typeMult,
            isCritical = isCrit,
            missed = false
        )
    }

    fun fromCapturedCreature(
        creature: CapturedCreature,
        bonusLevel: Int = 0
    ): BattleFighter {
        val cleanSpriteUrl = resolveCleanSpriteUrl(creature)
        return buildFighter(
            uid = "player_${creature.id}_${creature.speciesId}",
            speciesId = creature.speciesId,
            name = creature.name,
            scientificName = creature.scientificName,
            category = creature.category,
            imageUrl = cleanSpriteUrl,
            rarity = creature.rarity,
            threatLevel = creature.threatLevel,
            bonusLevel = bonusLevel
        )
    }

    private fun resolveCleanSpriteUrl(creature: CapturedCreature): String {
        val byId = DefaultSpeciesList.list.firstOrNull { it.id == creature.speciesId }
        if (byId != null && byId.imageUrl.isNotBlank()) return byId.imageUrl

        val nameLower = creature.name.trim().lowercase()
        val sciLower = creature.scientificName.trim().lowercase()
        val byName = DefaultSpeciesList.list.firstOrNull { sp ->
            sp.imageUrl.isNotBlank() && (
                sp.name.lowercase() == nameLower ||
                    (nameLower.length >= 4 && sp.name.lowercase().contains(nameLower)) ||
                    (sciLower.length >= 5 && sp.scientificName.lowercase().contains(sciLower))
                )
        }
        return byName?.imageUrl ?: creature.imageUrl
    }

    fun buildFighter(
        uid: String,
        speciesId: Int,
        name: String,
        scientificName: String,
        category: String,
        imageUrl: String,
        rarity: String,
        threatLevel: String,
        powerScale: Float = 1.0f,
        bonusLevel: Int = 0
    ): BattleFighter {
        val type = BattleType.fromCategory(category)
        val seed = abs(speciesId * 31 + name.hashCode())

        val rarityLevel = when (rarity.lowercase()) {
            "legendary" -> 34
            "rare" -> 27
            "uncommon" -> 21
            else -> 16
        }
        val level = (rarityLevel + (seed % 6) + bonusLevel).coerceIn(15, 65)

        val rarityMult = when (rarity.lowercase()) {
            "legendary" -> 1.38f
            "rare" -> 1.22f
            "uncommon" -> 1.10f
            else -> 1.0f
        }
        val threatMult = when (threatLevel.lowercase()) {
            "deadly" -> 1.32f
            "high" -> 1.18f
            "medium" -> 1.06f
            "low" -> 0.96f
            else -> 0.88f
        }
        val levelScale = 1.0f + (bonusLevel * 0.028f)

        val atk = ((20 + (seed % 8)) * rarityMult * threatMult * powerScale * levelScale).roundToInt().coerceIn(16, 68)
        val def = ((18 + ((seed / 7) % 8)) * rarityMult * powerScale * levelScale).roundToInt().coerceIn(14, 62)
        val spd = ((18 + ((seed / 11) % 12)) * rarityMult * powerScale * levelScale).roundToInt().coerceIn(14, 64)
        val maxHp = ((148 + ((seed / 13) % 36)) * rarityMult * powerScale * levelScale).roundToInt().coerceIn(135, 340)

        return BattleFighter(
            uid = uid,
            speciesId = speciesId,
            name = name,
            scientificName = scientificName,
            category = category,
            imageUrl = imageUrl,
            rarity = rarity,
            threatLevel = threatLevel,
            type = type,
            level = level,
            maxHp = maxHp,
            currentHp = maxHp,
            attack = atk,
            defense = def,
            speed = spd,
            moves = buildMovesForLevel(type, name, seed, level)
        )
    }

    /**
     * Real wildlife learn new attacks as they gain battle levels:
     * - Lv 15+: Priority + Physical attacks
     * - Lv 24+: Unlocks Heal + Defense Guard move
     * - Lv 30+: Unlocks Signature Finisher
     * - Lv 38+: Signature Finisher upgrades to Primal Tier (94 Power)
     */
    private fun buildMovesForLevel(type: BattleType, name: String, seed: Int, level: Int): List<BattleMove> {
        val (quickName, mainName, healName, sigName) = when (type) {
            BattleType.BEAST -> listOf("Quick Pounce", "Feral Slash", "Wild Brace", "Apex Crunch")
            BattleType.AERIAL -> listOf("Wing Dart", "Talon Dive", "Feather Guard", "Tempest Swoop")
            BattleType.AQUA -> listOf("Aqua Jet", "Hydro Tail", "Tide Mend", "Abyssal Surge")
            BattleType.SWARM -> listOf("Buzz Dash", "Mandible Bite", "Chitin Guard", "Venom Swarm")
            BattleType.VENOM -> listOf("Scale Snap", "Toxic Fang", "Shed Skin", "Viper Nova")
        }
        val shortName = name.split(" ").lastOrNull()?.takeIf { it.length in 3..9 }
        val baseSig = if (seed % 2 == 0 && shortName != null) "$shortName Strike" else sigName

        val moves = mutableListOf(
            BattleMove(quickName, power = 35, maxPp = 25, currentPp = 25, accuracy = 100, type = type, kind = MoveKind.PRIORITY),
            BattleMove(mainName, power = 58, maxPp = 15, currentPp = 15, accuracy = 95, type = type, kind = MoveKind.PHYSICAL)
        )
        if (level >= 24) {
            moves.add(BattleMove(healName, power = 0, maxPp = 5, currentPp = 5, accuracy = 100, type = type, kind = MoveKind.HEAL))
        }
        if (level >= 30) {
            val mastered = level >= 38
            moves.add(
                BattleMove(
                    name = if (mastered) "Primal $baseSig" else baseSig,
                    power = if (mastered) 94 else 78,
                    maxPp = 5,
                    currentPp = 5,
                    accuracy = if (mastered) 88 else 84,
                    type = type,
                    kind = MoveKind.SIGNATURE
                )
            )
        }
        return moves
    }

    fun generateLoanerPlayerTeam(): List<BattleFighter> {
        val verified = DefaultSpeciesList.list.filter {
            it.imageUrl.isNotBlank() && BattleType.isBattleEligibleCategory(it.category)
        }
        val picks = listOfNotNull(
            verified.firstOrNull { it.category == "Animals" },
            verified.firstOrNull { it.category == "Birds" },
            verified.firstOrNull { it.category == "Insects" || it.category == "Reptiles" }
        ).ifEmpty { verified.take(3) }

        return picks.mapIndexed { idx, sp ->
            buildFighter(
                uid = "loaner_${idx}_${sp.id}",
                speciesId = sp.id,
                name = sp.name,
                scientificName = sp.scientificName,
                category = sp.category,
                imageUrl = sp.imageUrl,
                rarity = sp.rarity,
                threatLevel = sp.threatLevel
            )
        }
    }

    private val aiTrainers = listOf(
        AiTrainerProfile("Ranger Aria", "Forest Warden", "Hard", setOf("Animals", "Birds"), potionCount = 1),
        AiTrainerProfile("Scout Kai", "Coastal Tracker", "Aggressive", setOf("Fish", "Birds"), potionCount = 1),
        AiTrainerProfile("Dr. Rowan", "Herpetology & Bug Ace", "Tactical", setOf("Reptiles", "Insects"), potionCount = 2),
        AiTrainerProfile("Champion Rex", "Apex Predator Master", "Elite", setOf("Animals", "Reptiles", "Birds"), potionCount = 2)
    )

    fun generateAiEncounter(teamSize: Int = 3): Pair<AiTrainerProfile, List<BattleFighter>> {
        val trainer = aiTrainers.random()
        val scale = when (trainer.difficultyLabel) {
            "Elite" -> 1.14f
            "Tactical" -> 1.07f
            "Aggressive" -> 1.03f
            else -> 0.99f
        }
        val thematicPool = DefaultSpeciesList.list.filter {
            it.imageUrl.isNotBlank() &&
                BattleType.isBattleEligibleCategory(it.category) &&
                it.category in trainer.preferredCategories
        }.let { matched ->
            if (trainer.difficultyLabel == "Elite") {
                matched.filter { it.rarity == "Rare" || it.rarity == "Legendary" || it.threatLevel == "High" || it.threatLevel == "Deadly" }
                    .ifEmpty { matched }
            } else {
                matched
            }
        }.shuffled()

        val team = thematicPool.take(teamSize.coerceIn(1, 3)).mapIndexed { idx, sp ->
            buildFighter(
                uid = "ai_${idx}_${sp.id}_${System.currentTimeMillis()}",
                speciesId = sp.id,
                name = sp.name,
                scientificName = sp.scientificName,
                category = sp.category,
                imageUrl = sp.imageUrl,
                rarity = sp.rarity,
                threatLevel = sp.threatLevel,
                powerScale = scale
            )
        }
        return trainer to team
    }

    /**
     * Hard-mode tactical AI decision:
     * 1) Uses a Potion if HP < 32% and potions remain.
     * 2) Switches to a counter-type bench fighter if current matchup is unfavorable.
     * 3) Otherwise picks the highest expected-value attack (or Heal/Guard when behind).
     */
    fun chooseAiAction(
        aiTeam: List<BattleFighter>,
        aiIndex: Int,
        playerActive: BattleFighter,
        aiPotionsLeft: Int
    ): AiTurnAction {
        val aiActive = aiTeam[aiIndex]

        // 1. Tactical Potion when low HP
        if (aiPotionsLeft > 0 && aiActive.hpFraction in 0.01f..0.32f && Random.nextFloat() < 0.78f) {
            return AiTurnAction.UsePotion
        }

        // 2. Tactical Switch if player has type advantage and AI has a healthy counter
        val playerOffMult = typeMultiplier(playerActive.type, aiActive.type)
        val aiOffMult = typeMultiplier(aiActive.type, playerActive.type)
        if (playerOffMult >= 1.5f && aiOffMult <= 1.0f && aiActive.hpFraction > 0.35f) {
            val counterIdx = aiTeam.indices.firstOrNull { idx ->
                idx != aiIndex &&
                    !aiTeam[idx].isFainted &&
                    typeMultiplier(aiTeam[idx].type, playerActive.type) >= 1.5f &&
                    typeMultiplier(playerActive.type, aiTeam[idx].type) <= 1.0f
            }
            if (counterIdx != null && Random.nextFloat() < 0.65f) {
                return AiTurnAction.SwitchTo(counterIdx)
            }
        }

        // 3. Choose best move
        val usable = aiActive.moves.filter { it.hasPp }
        if (usable.isEmpty()) return AiTurnAction.UseMove(aiActive.moves.first())

        val healMove = usable.firstOrNull { it.kind == MoveKind.HEAL }
        if (healMove != null && aiActive.hpFraction < 0.42f && Random.nextFloat() < 0.65f) {
            return AiTurnAction.UseMove(healMove)
        }

        val priorityMove = usable.firstOrNull { it.kind == MoveKind.PRIORITY }
        if (priorityMove != null && playerActive.hpFraction < 0.24f) {
            return AiTurnAction.UseMove(priorityMove)
        }

        val attacks = usable.filter { it.kind != MoveKind.HEAL }
        val bestAttack = attacks.maxByOrNull { move ->
            val expected = move.power * typeMultiplier(move.type, playerActive.type) * (move.accuracy / 100f)
            expected * (0.90f + Random.nextFloat() * 0.20f)
        } ?: usable.first()

        return AiTurnAction.UseMove(bestAttack)
    }
}
