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
    val moves: List<BattleMove>
) {
    val isFainted: Boolean get() = currentHp <= 0
    val hpFraction: Float get() = (currentHp.toFloat() / maxHp.coerceAtLeast(1)).coerceIn(0f, 1f)
}

data class AiTrainerProfile(
    val name: String,
    val title: String,
    val difficultyLabel: String,
    val preferredCategories: Set<String>
)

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
                BattleType.SWARM, BattleType.VENOM -> 1.5f
                BattleType.AQUA -> 0.7f
                else -> 1.0f
            }
            BattleType.AERIAL -> when (defender) {
                BattleType.SWARM, BattleType.AQUA -> 1.5f
                BattleType.VENOM -> 0.7f
                else -> 1.0f
            }
            BattleType.AQUA -> when (defender) {
                BattleType.BEAST, BattleType.VENOM -> 1.5f
                BattleType.AERIAL -> 0.7f
                else -> 1.0f
            }
            BattleType.SWARM -> when (defender) {
                BattleType.AQUA, BattleType.BEAST -> 1.5f
                BattleType.AERIAL -> 0.7f
                else -> 1.0f
            }
            BattleType.VENOM -> when (defender) {
                BattleType.AERIAL, BattleType.BEAST -> 1.5f
                BattleType.AQUA -> 0.7f
                else -> 1.0f
            }
        }
    }

    fun effectivenessText(multiplier: Float): String? {
        return when {
            multiplier >= 1.4f -> "It's super effective!"
            multiplier <= 0.75f -> "It's not very effective..."
            else -> null
        }
    }

    fun nextMoveUnlockHint(level: Int): String? {
        return when {
            level < 24 -> "Unlocks Heal move at Lv.24"
            level < 30 -> "Unlocks Signature move at Lv.30"
            level < 38 -> "Upgrades Signature at Lv.38"
            else -> null
        }
    }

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
        val base = ((levelFactor * move.power * (effectiveAtk / defender.defense.coerceAtLeast(10))) / 26f) + 2f
        val variance = Random.nextFloat() * 0.14f + 0.88f
        val dmg = max(3, (base * typeMult * stab * critMult * variance).roundToInt())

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
            "legendary" -> 1.36f
            "rare" -> 1.20f
            "uncommon" -> 1.09f
            else -> 1.0f
        }
        val threatMult = when (threatLevel.lowercase()) {
            "deadly" -> 1.30f
            "high" -> 1.17f
            "medium" -> 1.06f
            "low" -> 0.96f
            else -> 0.88f
        }
        val levelScale = 1.0f + (bonusLevel * 0.025f)

        val atk = ((18 + (seed % 8)) * rarityMult * threatMult * powerScale * levelScale).roundToInt().coerceIn(14, 62)
        val def = ((16 + ((seed / 7) % 8)) * rarityMult * powerScale * levelScale).roundToInt().coerceIn(12, 54)
        val spd = ((16 + ((seed / 11) % 12)) * rarityMult * powerScale * levelScale).roundToInt().coerceIn(12, 60)
        val maxHp = ((105 + ((seed / 13) % 30)) * rarityMult * powerScale * levelScale).roundToInt().coerceIn(90, 260)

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
     * - Lv 24+: Unlocks Heal / Recovery move
     * - Lv 30+: Unlocks Signature Finisher
     * - Lv 38+: Signature Finisher upgrades to Master Tier (88 Power)
     */
    private fun buildMovesForLevel(type: BattleType, name: String, seed: Int, level: Int): List<BattleMove> {
        val (quickName, mainName, healName, sigName) = when (type) {
            BattleType.BEAST -> listOf("Quick Pounce", "Feral Slash", "Wild Rest", "Apex Crunch")
            BattleType.AERIAL -> listOf("Wing Dart", "Talon Dive", "Roost", "Tempest Swoop")
            BattleType.AQUA -> listOf("Aqua Jet", "Hydro Tail", "Tide Mend", "Abyssal Surge")
            BattleType.SWARM -> listOf("Buzz Dash", "Mandible Bite", "Chitin Guard", "Venom Swarm")
            BattleType.VENOM -> listOf("Scale Snap", "Toxic Fang", "Shed Skin", "Viper Nova")
        }
        val shortName = name.split(" ").lastOrNull()?.takeIf { it.length in 3..9 }
        val baseSig = if (seed % 2 == 0 && shortName != null) "$shortName Strike" else sigName

        val moves = mutableListOf(
            BattleMove(quickName, power = 32, maxPp = 25, currentPp = 25, accuracy = 100, type = type, kind = MoveKind.PRIORITY),
            BattleMove(mainName, power = 52, maxPp = 15, currentPp = 15, accuracy = 95, type = type, kind = MoveKind.PHYSICAL)
        )
        if (level >= 24) {
            moves.add(BattleMove(healName, power = 0, maxPp = 5, currentPp = 5, accuracy = 100, type = type, kind = MoveKind.HEAL))
        }
        if (level >= 30) {
            val mastered = level >= 38
            moves.add(
                BattleMove(
                    name = if (mastered) "Primal $baseSig" else baseSig,
                    power = if (mastered) 88 else 74,
                    maxPp = 5,
                    currentPp = 5,
                    accuracy = if (mastered) 92 else 88,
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
        AiTrainerProfile("Ranger Aria", "Forest Warden", "Balanced", setOf("Animals", "Birds")),
        AiTrainerProfile("Scout Kai", "Coastal Tracker", "Aggressive", setOf("Fish", "Birds")),
        AiTrainerProfile("Dr. Rowan", "Herpetology & Bug Ace", "Tactical", setOf("Reptiles", "Insects")),
        AiTrainerProfile("Champion Rex", "Apex Predator Master", "Elite", setOf("Animals", "Reptiles", "Birds"))
    )

    fun generateAiEncounter(teamSize: Int = 3): Pair<AiTrainerProfile, List<BattleFighter>> {
        val trainer = aiTrainers.random()
        val scale = when (trainer.difficultyLabel) {
            "Elite" -> 1.05f
            "Tactical" -> 0.99f
            "Aggressive" -> 0.95f
            else -> 0.91f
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

    fun chooseAiMove(aiActive: BattleFighter, playerActive: BattleFighter): BattleMove {
        val usable = aiActive.moves.filter { it.hasPp }
        if (usable.isEmpty()) return aiActive.moves.first()

        val healMove = usable.firstOrNull { it.kind == MoveKind.HEAL }
        if (healMove != null && aiActive.hpFraction < 0.36f && Random.nextFloat() < 0.65f) {
            return healMove
        }

        val priorityMove = usable.firstOrNull { it.kind == MoveKind.PRIORITY }
        if (priorityMove != null && playerActive.hpFraction < 0.25f) {
            return priorityMove
        }

        val attacks = usable.filter { it.kind != MoveKind.HEAL }
        if (attacks.isEmpty()) return usable.first()

        return attacks.maxByOrNull { move ->
            move.power * typeMultiplier(move.type, playerActive.type) * (0.85f + Random.nextFloat() * 0.3f)
        } ?: attacks.first()
    }
}
