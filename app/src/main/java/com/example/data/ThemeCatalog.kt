package com.example.data

import android.content.Context
import com.example.R
import com.example.model.GameTheme
import com.example.model.GameThemeId
import com.example.model.ThemesPayloadJson
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory

object ThemeCatalog {
    private val moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
    private val adapter = moshi.adapter(ThemesPayloadJson::class.java)

    private var cachedThemes: List<GameTheme>? = null
    private var cachedRoasts: List<String>? = null

    fun loadFromContext(context: Context) {
        if (cachedThemes != null && cachedRoasts != null) return
        runCatching {
            val raw = context.resources.openRawResource(R.raw.themes)
                .bufferedReader()
                .use { it.readText() }
            val parsed = adapter.fromJson(raw)
            if (parsed != null) {
                cachedThemes = parsed.themes.map { entry ->
                    GameTheme(
                        id = GameThemeId.fromRaw(entry.id),
                        title = entry.title,
                        emoji = entry.emoji,
                        accentColorValue = parseHexColor(entry.accentHex),
                        accentDarkColorValue = parseHexColor(entry.accentDarkHex),
                        subtitle = entry.subtitle,
                        disclaimer = entry.disclaimer,
                        missionTemplates = entry.missions
                    )
                }
                cachedRoasts = parsed.roasts
            }
        }
    }

    fun themes(): List<GameTheme> = cachedThemes ?: defaultThemes

    fun themeById(id: GameThemeId): GameTheme =
        themes().firstOrNull { it.id == id } ?: themes().first()

    fun roasts(): List<String> = cachedRoasts ?: defaultRoasts

    fun randomRoast(playerName: String, isTimeout: Boolean, seed: Int = kotlin.random.Random.nextInt()): String {
        val pool = roasts()
        val template = pool[kotlin.math.abs(seed) % pool.size]
        val body = template.replace("{name}", playerName)
        return if (isTimeout) "⏱ Time's up! $body" else body
    }

    private fun parseHexColor(hex: String): Long {
        val clean = hex.removePrefix("#")
        val rgb = clean.toLong(16)
        return 0xFF000000L or rgb
    }

    private val defaultThemes: List<GameTheme> = listOf(
        GameTheme(
            id = GameThemeId.PARTY_NIGHT,
            title = "Party night",
            emoji = "🎉",
            accentColorValue = 0xFFC8F031,
            accentDarkColorValue = 0xFF8FB212,
            subtitle = "Sneaky house-party icebreakers",
            disclaimer = null,
            missionTemplates = listOf(
                "Get {target} to say the word \"pineapple\" out loud.",
                "Convince {target} to give you an unprompted high five.",
                "Get {target} to check the time on their phone or watch.",
                "Make {target} hum or sing along to a song you mention.",
                "Get {target} to recommend their favorite late-night snack.",
                "Get {target} to ask you what you're looking at across the room.",
                "Convince {target} to switch seats or move to another spot with you.",
                "Get {target} to say \"Wait, seriously?\" in response to a mild story.",
                "Make {target} spell out a word or name for you.",
                "Get {target} to hand you any object within arm's reach."
            )
        ),
        GameTheme(
            id = GameThemeId.WEDDING,
            title = "Wedding",
            emoji = "💍",
            accentColorValue = 0xFFFF5CA8,
            accentDarkColorValue = 0xFFC22A72,
            subtitle = "Reception intrigue & toast hijinks",
            disclaimer = null,
            missionTemplates = listOf(
                "Get {target} to compliment the centerpieces or table flowers.",
                "Convince {target} to tell you how they first met the couple.",
                "Get {target} to say \"open bar\" or \"cake\" naturally in conversation.",
                "Make {target} look over toward the DJ booth or band.",
                "Get {target} to clink glasses or raise a toast with you.",
                "Ask {target} for a photo tip and get them to strike a pose.",
                "Get {target} to rate the hors d'oeuvres or dinner on a 1-to-10 scale.",
                "Convince {target} to name the song they want played next.",
                "Get {target} to straighten their outfit, tie, or hair after a subtle cue.",
                "Make {target} guess how long the speeches will last."
            )
        ),
        GameTheme(
            id = GameThemeId.OFFICE,
            title = "Office",
            emoji = "💼",
            accentColorValue = 0xFF38BDF8,
            accentDarkColorValue = 0xFF0E87BE,
            subtitle = "Corporate buzzword espionage",
            disclaimer = null,
            missionTemplates = listOf(
                "Get {target} to say \"synergy\", \"bandwidth\", or \"circle back\".",
                "Convince {target} to defend their favorite keyboard shortcut.",
                "Get {target} to complain politely about a calendar invite.",
                "Make {target} show you something on their laptop or phone screen.",
                "Get {target} to offer you a sip, coffee, or snack from the kitchen.",
                "Convince {target} to say \"Let's take that offline\" or \"Ping me\".",
                "Get {target} to name their ideal Friday afternoon wrap-up time.",
                "Make {target} double-check whether a meeting starts on the hour.",
                "Get {target} to nod enthusiastically at a completely made-up metric.",
                "Get {target} to explain a spreadsheet or workflow in under 15 seconds."
            )
        ),
        GameTheme(
            id = GameThemeId.BRAAI,
            title = "Braai",
            emoji = "🔥",
            accentColorValue = 0xFFFF7A1A,
            accentDarkColorValue = 0xFFC55000,
            subtitle = "Tongs, coals & patio banter",
            disclaimer = null,
            missionTemplates = listOf(
                "Get {target} to click a pair of braai tongs twice.",
                "Convince {target} to debate wood versus charcoal for 30 seconds.",
                "Get {target} to inspect the coals or ask \"Are they ready yet?\"",
                "Make {target} praise someone's potato salad or garlic bread.",
                "Get {target} to say \"Now-now\" or \"Just now\" out loud.",
                "Convince {target} to fetch napkins, plates, or a cold drink.",
                "Get {target} to name their undisputed #1 braai meat cut.",
                "Make {target} step closer to check the smoke direction.",
                "Get {target} to agree that the weather is \"actually perfect for this\".",
                "Convince {target} to offer a secret marinade or spice tip."
            )
        ),
        GameTheme(
            id = GameThemeId.DARE_SQUAD,
            title = "Dare squad",
            emoji = "🃏",
            accentColorValue = 0xFFFF4242,
            accentDarkColorValue = 0xFFBD1818,
            subtitle = "Awkwardly harmless stunts & bits",
            disclaimer = null,
            missionTemplates = listOf(
                "Narrate what {target} is doing like a hushed nature documentary until they notice.",
                "Hold a completely serious, dramatic compliment with {target} for 10 seconds without laughing.",
                "Use a mildly exaggerated fake accent in two sentences with {target} and get them to reply normally.",
                "Invent a bizarrely specific rule for a snack and convince {target} to follow it.",
                "Give {target} a slow-motion fist bump and get them to match your speed.",
                "Whisper an utterly mundane fact to {target} as if it's top-secret intel and make them nod.",
                "Get {target} to repeat a ridiculous made-up nickname you give a household object.",
                "Maintain unbroken deadpan eye contact while asking {target} to pass the imaginary salt.",
                "Convince {target} to rate your dramatic reading of a food label.",
                "Ask {target} to settle a nonsensical debate (e.g., are stairs just vertical hallways?)."
            )
        ),
        GameTheme(
            id = GameThemeId.AFTER_DARK,
            title = "After dark",
            emoji = "🍹",
            accentColorValue = 0xFFA855F7,
            accentDarkColorValue = 0xFF7A25CC,
            subtitle = "Late-night confessions & hot takes",
            disclaimer = "Drinking is optional. Never pressure anyone.",
            missionTemplates = listOf(
                "Get {target} to say \"Okay, one more round\" (of drinks, snacks, or games).",
                "Convince {target} to deliver an overly dramatic, cinematic toast to the room.",
                "Get {target} to confess their absolute #1 guilty-pleasure song.",
                "Make {target} share an unapologetically spicy food or movie hot take.",
                "Get {target} to pick a mocktail or drink flavor for you based on your vibe.",
                "Convince {target} to reveal the weirdest rabbit hole they watched at 2 AM.",
                "Get {target} to declare an official house rule for the rest of the night.",
                "Make {target} rate everyone's current energy level from 1 to 10.",
                "Get {target} to admit a harmless petty pet peeve.",
                "Convince {target} to nominate the room's unofficial DJ for the next track."
            )
        )
    )

    private val defaultRoasts = listOf(
        "{name} tried. Nobody was fooled.",
        "{name} radiated suspicious energy and got caught immediately.",
        "{name} blinked twice and fumbled the entire operation.",
        "Agents everywhere are shaking their heads at {name}.",
        "{name} had one job. The vibes said no.",
        "{name} practically held up a neon sign saying 'IT'S A MISSION'.",
        "Stealth level: leaf blower. Tough break, {name}.",
        "{name} walked straight into their own plot twist.",
        "Mission debrief for {name}: overly eager, wildly obvious.",
        "{name} tried to play it cool and looked twice as sus."
    )
}
