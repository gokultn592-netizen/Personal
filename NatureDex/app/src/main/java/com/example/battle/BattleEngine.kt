package com.example.battle

import androidx.compose.ui.graphics.Color
import com.example.data.CapturedCreature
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
    VENOM("Venom", Color(0xFFA855F7)),
    FLORA("Flora", Color(0xFF10B981));

    companion object {
        fun fromCategory(category: String): BattleType {
            return when (category.trim().lowercase()) {
                "animals", "mammal", "mammals" -> BEAST
                "birds", "bird" -> AERIAL
                "fish", "marine", "aquatic" -> AQUA
                "insects", "insect", "bugs" -> SWARM
                "reptiles", "reptile", "amphibians" -> VENOM
                "plants", "plant", "fungi" -> FLORA
                else -> BEAST
            }
        }
    }
}

data class BattleMove(
    val name: String,
    val power: Int,
    val energyDelta: Int, // +gain for fast move, -100 for charged move
    val type: BattleType,
    val isCharged: Boolean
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
    val cp: Int,
    val maxHp: Int,
    val currentHp: Int,
    val attack: Int,
    val defense: Int,
    val fastMove: BattleMove,
    val chargedMove: BattleMove,
    val energy: Int = 0
) {
    val isFainted: Boolean get() = currentHp <= 0
    val hpFraction: Float get() = (currentHp.toFloat() / maxHp.coerceAtLeast(1)).coerceIn(0f, 1f)
}

data class AiTrainerProfile(
    val name: String,
    val title: String,
    val difficultyLabel: String
)

object BattleEngine {

    fun typeMultiplier(attacker: BattleType, defender: BattleType): Float {
        return when (attacker) {
            BattleType.BEAST -> when (defender) {
                BattleType.SWARM, BattleType.FLORA -> 1.5f
                BattleType.AQUA -> 0.72f
                else -> 1.0f
            }
            BattleType.AERIAL -> when (defender) {
                BattleType.SWARM, BattleType.AQUA -> 1.5f
                BattleType.VENOM -> 0.72f
                else -> 1.0f
            }
            BattleType.AQUA -> when (defender) {
                BattleType.BEAST, BattleType.VENOM -> 1.5f
                BattleType.FLORA -> 0.72f
                else -> 1.0f
            }
            BattleType.SWARM -> when (defender) {
                BattleType.FLORA, BattleType.BEAST -> 1.5f
                BattleType.AERIAL -> 0.72f
                else -> 1.0f
            }
            BattleType.VENOM -> when (defender) {
                BattleType.AERIAL, BattleType.BEAST -> 1.5f
                BattleType.AQUA -> 0.72f
                else -> 1.0f
            }
            BattleType.FLORA -> when (defender) {
                BattleType.AQUA, BattleType.VENOM -> 1.5f
                BattleType.BEAST -> 0.72f
                else -> 1.0f
            }
        }
    }

    fun effectivenessLabel(multiplier: Float): String? {
        return when {
            multiplier >= 1.4f -> "SUPER EFFECTIVE!"
            multiplier <= 0.8f -> "NOT VERY EFFECTIVE"
            else -> null
        }
    }

    fun calculateDamage(
        attacker: BattleFighter,
        defender: BattleFighter,
        move: BattleMove,
        isShielded: Boolean = false
    ): Pair<Int, Float> {
        if (isShielded) return 1 to 1.0f
        val mult = typeMultiplier(move.type, defender.type)
        val raw = (move.power * (attacker.attack.toFloat() / defender.defense.coerceAtLeast(8)) * 0.55f) * mult
        val variance = Random.nextFloat() * 0.14f + 0.93f // 0.93..1.07
        val dmg = max(2, (raw * variance).roundToInt())
        return dmg to mult
    }

    fun fromCapturedCreature(creature: CapturedCreature): BattleFighter {
        return buildFighter(
            uid = "player_${creature.id}_${creature.speciesId}",
            speciesId = creature.speciesId,
            name = creature.name,
            scientificName = creature.scientificName,
            category = creature.category,
            imageUrl = creature.imageUrl,
            rarity = creature.rarity,
            threatLevel = creature.threatLevel
        )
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
        powerScale: Float = 1.0f
    ): BattleFighter {
        val type = BattleType.fromCategory(category)
        val seed = abs(speciesId * 31 + name.hashCode())

        val rarityMult = when (rarity.lowercase()) {
            "legendary" -> 1.42f
            "rare" -> 1.24f
            "uncommon" -> 1.12f
            else -> 1.0f
        }
        val threatMult = when (threatLevel.lowercase()) {
            "deadly" -> 1.35f
            "high" -> 1.20f
            "medium" -> 1.08f
            "low" -> 0.96f
            else -> 0.88f
        }

        val atk = (((16 + (seed % 7)) * rarityMult * threatMult * powerScale)).roundToInt().coerceIn(12, 42)
        val def = (((14 + ((seed / 7) % 7)) * rarityMult * powerScale)).roundToInt().coerceIn(10, 36)
        val maxHp = (((125 + ((seed / 13) % 35)) * rarityMult * powerScale)).roundToInt().coerceIn(100, 240)
        val cp = (atk * 22 + def * 14 + maxHp * 5)

        val (fastName, chargedName) = pickMovesForSpecies(type, name, seed)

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
            cp = cp,
            maxHp = maxHp,
            currentHp = maxHp,
            attack = atk,
            defense = def,
            fastMove = BattleMove(
                name = fastName,
                power = 12,
                energyDelta = 20,
                type = type,
                isCharged = false
            ),
            chargedMove = BattleMove(
                name = chargedName,
                power = 52,
                energyDelta = -100,
                type = type,
                isCharged = true
            )
        )
    }

    private fun pickMovesForSpecies(type: BattleType, name: String, seed: Int): Pair<String, String> {
        val fastPool = when (type) {
            BattleType.BEAST -> listOf("Feral Claw", "Wild Bite", "Savage Dash")
            BattleType.AERIAL -> listOf("Wing Gust", "Talon Peck", "Sky Dart")
            BattleType.AQUA -> listOf("Aqua Snap", "Tail Splash", "Ripple Strike")
            BattleType.SWARM -> listOf("Mandible Bite", "Buzz Rush", "Sting Jab")
            BattleType.VENOM -> listOf("Scale Whip", "Fang Strike", "Viper Lunge")
            BattleType.FLORA -> listOf("Vine Lash", "Leaf Cutter", "Thorn Flick")
        }
        val chargedPool = when (type) {
            BattleType.BEAST -> listOf("Apex Pounce", "Primal Roar", "Predator Crush")
            BattleType.AERIAL -> listOf("Tempest Dive", "Cyclone Swoop", "Gale Barrage")
            BattleType.AQUA -> listOf("Tidal Surge", "Abyssal Crunch", "Riptide Slam")
            BattleType.SWARM -> listOf("Venom Swarm", "Carapace Blitz", "Acid Stinger")
            BattleType.VENOM -> listOf("Toxic Fang", "Serpent Coil", "Venom Nova")
            BattleType.FLORA -> listOf("Solar Bloom", "Briar Storm", "Spore Burst")
        }
        val shortName = name.split(" ").lastOrNull()?.takeIf { it.length in 3..9 }
        val fast = fastPool[seed % fastPool.size]
        val charged = if (seed % 3 == 0 && shortName != null) {
            "$shortName Strike"
        } else {
            chargedPool[(seed / 5) % chargedPool.size]
        }
        return fast to charged
    }

    fun generateLoanerPlayerTeam(): List<BattleFighter> {
        return listOf(
            buildFighter(
                uid = "loaner_1",
                speciesId = 41963,
                name = "Bengal Tiger",
                scientificName = "Panthera tigris",
                category = "Animals",
                imageUrl = "https://upload.wikimedia.org/wikipedia/commons/thumb/1/17/Tiger_in_Ranthambhore.jpg/640px-Tiger_in_Ranthambhore.jpg",
                rarity = "Rare",
                threatLevel = "High"
            ),
            buildFighter(
                uid = "loaner_2",
                speciesId = 5305,
                name = "Bald Eagle",
                scientificName = "Haliaeetus leucocephalus",
                category = "Birds",
                imageUrl = "https://upload.wikimedia.org/wikipedia/commons/thumb/1/1a/About_to_Launch_%2826075320352%29.jpg/640px-About_to_Launch_%2826075320352%29.jpg",
                rarity = "Rare",
                threatLevel = "Medium"
            ),
            buildFighter(
                uid = "loaner_3",
                speciesId = 47219,
                name = "Monarch Butterfly",
                scientificName = "Danaus plexippus",
                category = "Insects",
                imageUrl = "https://upload.wikimedia.org/wikipedia/commons/thumb/6/63/Monarch_In_May.jpg/640px-Monarch_In_May.jpg",
                rarity = "Uncommon",
                threatLevel = "None"
            )
        )
    }

    private val aiTrainers = listOf(
        AiTrainerProfile("Ranger Aria", "Forest Warden", "Balanced"),
        AiTrainerProfile("Scout Kai", "Coastal Tracker", "Aggressive"),
        AiTrainerProfile("Dr. Rowan", "Field Biologist", "Tactical"),
        AiTrainerProfile("Apex Hunter Rex", "Savanna Ace", "Elite")
    )

    private data class WildAiTemplate(
        val id: Int,
        val name: String,
        val sci: String,
        val cat: String,
        val url: String,
        val rarity: String,
        val threat: String
    )

    private val aiWildPool = listOf(
        WildAiTemplate(
            41963, "Bengal Tiger", "Panthera tigris", "Animals",
            "https://upload.wikimedia.org/wikipedia/commons/thumb/1/17/Tiger_in_Ranthambhore.jpg/640px-Tiger_in_Ranthambhore.jpg",
            "Rare", "Deadly"
        ),
        WildAiTemplate(
            42069, "Gray Wolf", "Canis lupus", "Animals",
            "https://upload.wikimedia.org/wikipedia/commons/thumb/5/5f/Kolm%C3%A5rden_Wolf.jpg/640px-Kolm%C3%A5rden_Wolf.jpg",
            "Uncommon", "High"
        ),
        WildAiTemplate(
            5212, "Peregrine Falcon", "Falco peregrinus", "Birds",
            "https://upload.wikimedia.org/wikipedia/commons/thumb/9/9a/Falco_peregrinus_good_-_Christopher_Watson.jpg/640px-Falco_peregrinus_good_-_Christopher_Watson.jpg",
            "Rare", "Medium"
        ),
        WildAiTemplate(
            2140, "King Cobra", "Ophiophagus hannah", "Reptiles",
            "https://upload.wikimedia.org/wikipedia/commons/thumb/4/4d/12_-_The_Mystical_King_Cobra_and_Coffee_Forests.jpg/640px-12_-_The_Mystical_King_Cobra_and_Coffee_Forests.jpg",
            "Rare", "Deadly"
        ),
        WildAiTemplate(
            47219, "Emperor Dragonfly", "Anax imperator", "Insects",
            "https://upload.wikimedia.org/wikipedia/commons/thumb/0/03/Anax_imperator_qtl1.jpg/640px-Anax_imperator_qtl1.jpg",
            "Uncommon", "Low"
        ),
        WildAiTemplate(
            49644, "Clownfish", "Amphiprion ocellaris", "Fish",
            "https://upload.wikimedia.org/wikipedia/commons/thumb/a/ad/Amphiprion_ocellaris_%28Clown_anemonefish%29_by_Nick_Hobgood.jpg/640px-Amphiprion_ocellaris_%28Clown_anemonefish%29_by_Nick_Hobgood.jpg",
            "Common", "None"
        ),
        WildAiTemplate(
            47794, "Venus Flytrap", "Dionaea muscipula", "Plants",
            "https://upload.wikimedia.org/wikipedia/commons/thumb/3/37/Venus_Flytrap_showing_trigger_hairs.jpg/640px-Venus_Flytrap_showing_trigger_hairs.jpg",
            "Rare", "Low"
        ),
        WildAiTemplate(
            43694, "African Lion", "Panthera leo", "Animals",
            "https://upload.wikimedia.org/wikipedia/commons/thumb/7/73/Lion_waiting_in_Namibia.jpg/640px-Lion_waiting_in_Namibia.jpg",
            "Rare", "Deadly"
        )
    )

    fun generateAiEncounter(teamSize: Int = 3): Pair<AiTrainerProfile, List<BattleFighter>> {
        val trainer = aiTrainers.random()
        val scale = when (trainer.difficultyLabel) {
            "Elite" -> 1.06f
            "Tactical" -> 1.00f
            "Aggressive" -> 0.96f
            else -> 0.92f
        }
        val team = aiWildPool.shuffled().take(teamSize.coerceIn(1, 3)).mapIndexed { idx, tpl ->
            buildFighter(
                uid = "ai_${idx}_${tpl.id}_${System.currentTimeMillis()}",
                speciesId = tpl.id,
                name = tpl.name,
                scientificName = tpl.sci,
                category = tpl.cat,
                imageUrl = tpl.url,
                rarity = tpl.rarity,
                threatLevel = tpl.threat,
                powerScale = scale
            )
        }
        return trainer to team
    }

    /**
     * Tactical AI decision: should the AI spend one of its remaining Protect Shields?
     */
    fun shouldAiUseShield(
        aiActive: BattleFighter,
        incomingMove: BattleMove,
        aiShieldsLeft: Int
    ): Boolean {
        if (aiShieldsLeft <= 0) return false
        val mult = typeMultiplier(incomingMove.type, aiActive.type)
        // Always shield super effective or when below 65% HP
        if (mult >= 1.4f) return true
        if (aiActive.hpFraction < 0.65f && mult >= 1.0f) return true
        return Random.nextFloat() < 0.35f
    }

    /**
     * Tactical AI decision: index of a better alive bench fighter if current matchup is bad.
     */
    fun pickBestSwitchIndex(
        aiTeam: List<BattleFighter>,
        currentIndex: Int,
        playerActive: BattleFighter
    ): Int? {
        val current = aiTeam.getOrNull(currentIndex) ?: return null
        val currentMult = typeMultiplier(current.type, playerActive.type)
        if (currentMult >= 1.0f && !current.isFainted) return null

        var bestIdx: Int? = null
        var bestScore = -1f
        aiTeam.forEachIndexed { idx, f ->
            if (idx != currentIndex && !f.isFainted) {
                val off = typeMultiplier(f.type, playerActive.type)
                val def = typeMultiplier(playerActive.type, f.type)
                val score = off / def.coerceAtLeast(0.5f)
                if (score > bestScore && score > 1.15f) {
                    bestScore = score
                    bestIdx = idx
                }
            }
        }
        return bestIdx
    }
}
