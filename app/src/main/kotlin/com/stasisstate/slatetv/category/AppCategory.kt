package com.stasisstate.slatetv.category

/** Home screen rows. Declaration order is row order, top to bottom; [OTHER] stays last. */
enum class AppCategory(val title: String) {
    ENTERTAINMENT("Entertainment"),
    VIDEO("Video players"),
    MUSIC("Music & audio"),
    SPORTS("Sports"),
    NEWS("News"),
    GAMES("Games"),
    PHOTOS("Photos"),
    EDUCATION("Education"),
    LIFESTYLE("Lifestyle"),
    TOOLS("Tools"),
    OTHER("Other"),
    ;

    companion object {
        fun fromName(name: String?): AppCategory? = entries.firstOrNull { it.name == name }

        /** Maps a Play Store `applicationCategory` value; null for one we don't know. */
        fun fromPlay(value: String): AppCategory? = when {
            value == "GAME" || value.startsWith("GAME_") -> GAMES
            else -> when (value) {
                "ENTERTAINMENT", "COMICS" -> ENTERTAINMENT
                "VIDEO_PLAYERS" -> VIDEO
                "MUSIC_AND_AUDIO" -> MUSIC
                "SPORTS" -> SPORTS
                "NEWS_AND_MAGAZINES", "WEATHER" -> NEWS
                "PHOTOGRAPHY", "ART_AND_DESIGN" -> PHOTOS
                "EDUCATION", "BOOKS_AND_REFERENCE", "PARENTING" -> EDUCATION
                "LIFESTYLE", "HEALTH_AND_FITNESS", "FOOD_AND_DRINK", "HOUSE_AND_HOME", "TRAVEL_AND_LOCAL",
                "SHOPPING", "BEAUTY", "DATING", "MEDICAL", "EVENTS", "AUTO_AND_VEHICLES", "FINANCE",
                "SOCIAL",
                -> LIFESTYLE
                "TOOLS", "PERSONALIZATION", "PRODUCTIVITY", "COMMUNICATION", "BUSINESS",
                "LIBRARIES_AND_DEMO", "MAPS_AND_NAVIGATION",
                -> TOOLS
                else -> null
            }
        }
    }
}
