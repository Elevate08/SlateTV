package com.stasisstate.slatetv.category

import com.stasisstate.slatetv.category.AppCategory.ENTERTAINMENT
import com.stasisstate.slatetv.category.AppCategory.GAMES
import com.stasisstate.slatetv.category.AppCategory.MUSIC
import com.stasisstate.slatetv.category.AppCategory.NEWS
import com.stasisstate.slatetv.category.AppCategory.PHOTOS
import com.stasisstate.slatetv.category.AppCategory.SPORTS
import com.stasisstate.slatetv.category.AppCategory.TOOLS
import com.stasisstate.slatetv.category.AppCategory.VIDEO

/**
 * Common TV apps, so they never need a lookup. Entries in the first block were read from each
 * app's public Play Store page on 2026-12-30.
 */
internal val BUILT_IN_CATEGORIES: Map<String, AppCategory> = buildMap {
    fun put(category: AppCategory, vararg packages: String) = packages.forEach { put(it, category) }

    put(
        ENTERTAINMENT,
        "com.netflix.ninja", "com.netflix.mediaclient", "com.google.android.youtube.tv",
        "com.google.android.youtube.tvunplugged", "com.plexapp.android", "com.disney.disneyplus",
        "com.amazon.amazonvideo.livingroom", "com.amazon.avod.thirdpartyclient", "com.wbd.stream",
        "com.hulu.livingroomplus", "com.hulu.plus", "com.apple.atve.androidtv.appletv",
        "com.peacocktv.peacockandroid", "com.cbs.ott", "com.cbs.app", "com.stremio.one",
        "tv.twitch.android.app", "tv.pluto.android", "com.tubitv", "com.sling",
        "com.crunchyroll.crunchyroid", "com.discovery.discoveryplus.mobile", "com.mubi",
        "com.curiosity.curiositystream", "com.philo.philo.google", "com.pbs.video", "com.roku.web.trc",
        "com.valvesoftware.steamlink", "com.limelight", "com.nvidia.geforcenow",
        "com.google.android.play.games",
    )
    put(
        VIDEO,
        "org.xbmc.kodi", "org.jellyfin.androidtv", "tv.emby.embyatv", "org.videolan.vlc",
        "com.plexapp.mediaserver.smb", "com.google.android.videos", "com.mxtech.videoplayer.ad",
        "ar.tvplayer.tv",
    )
    put(
        MUSIC,
        "com.spotify.tv.android", "com.google.android.youtube.tvmusic", "com.pandora.android.atv",
        "com.aspiro.tidal", "com.amazon.music.tv", "com.apple.android.music",
    )
    put(
        SPORTS,
        "com.espn.score_center", "com.fubo.firetv.screen", "com.nbaimd.gametime.nba2011",
        "com.bamnetworks.mobile.android.gameday.atbat",
    )
    put(NEWS, "com.haystack.android")
    put(GAMES, "com.retroarch")
    put(PHOTOS, "com.google.android.apps.photos")
    put(
        TOOLS,
        "com.esaba.downloader", "com.lonelycatgames.Xplore", "flar2.homebutton",
        "com.yablio.sendfilestotv", "org.zwanoo.android.speedtest", "com.tcl.browser",
        "com.phlox.tvwebbrowser", "com.brave.browser", "com.nordvpn.android", "com.expressvpn.vpn",
    )

    // No public Play page (sideloaded or system apps): assigned by hand.
    put(
        ENTERTAINMENT,
        "com.teamsmart.videomanager.tv", "app.smarttube", "app.smarttube.fdroid", "org.smarttube.stable",
        "org.smarttube.beta", // SmartTube's ids
    )
    put(TOOLS, "com.android.tv.settings")
}
