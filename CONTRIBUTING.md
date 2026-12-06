# Contributing to Sus Mission

Thank you for helping make **Sus Mission** even more chaotic and fun! Everything in this project is open source under the MIT License.

## Adding Themes & Missions

All 6 built-in themes and roast templates live in `app/src/main/res/raw/themes.json` (with Kotlin fallback defaults in `ThemeCatalog.kt`).

### 1. Theme Schema
Each entry in the `"themes"` array in `themes.json` has:

```json
{
  "id": "road_trip",
  "title": "Road trip",
  "emoji": "🚗",
  "accentHex": "#22D3EE",
  "accentDarkHex": "#0891B2",
  "subtitle": "Highway banter & rest-stop espionage",
  "disclaimer": null,
  "missions": [
    "Get {target} to point out a weird license plate.",
    "... (at least 8 missions)"
  ]
}
```

### 2. Mission Writing Rules
- Include **at least 8–10 missions** per theme so 3-mission draws stay fresh across rounds.
- Always use the `{target}` placeholder for the assigned player's name (never target non-players outside the room).
- Keep every prompt **mild, social, harmless, and non-sexual**.
- If a theme involves optional adult beverages (like `after_dark`), include `"disclaimer": "Drinking is optional. Never pressure anyone."`.

### 3. Adding Roast Templates
Append entries to the `"roasts"` array in `themes.json` using the `{name}` placeholder:
```json
"{name} radiated suspicious energy and got caught immediately."
```
Timeouts automatically prepend `"⏱ Time's up! "` in `ThemeCatalog.randomRoast(...)`.

### 4. Registering a New Theme ID
If you add a brand-new theme ID:
1. Add its enum constant to `GameThemeId` in `GameModels.kt`.
2. Add the matching JSON block to `app/src/main/res/raw/themes.json` and `ThemeCatalog.defaultThemes`.
3. Run `gradle :app:testDebugUnitTest` to verify mission generation and compilation.
