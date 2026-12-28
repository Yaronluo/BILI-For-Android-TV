package com.bili.tv.diagnostics

import com.bili.tv.data.BiliSettings

internal fun diagnosticSettingsFields(settings: BiliSettings): Map<String, Any?> = mapOf(
    "cacheLimit" to settings.cacheLimit.name, "startupPage" to settings.startupPage.name,
    "showHomeTab" to settings.showHomeTab, "showPgcBanners" to settings.showPgcBanners,
    "defaultQuality" to settings.defaultQuality.name, "playbackSpeed" to settings.defaultPlaybackSpeed.name,
    "endBehavior" to settings.playbackEndBehavior.name, "videoCodec" to settings.videoCodec.name,
    "audioTrackMode" to settings.audioTrackMode.name, "skipOpeningEnding" to settings.skipOpeningEnding,
    "subtitleEnabled" to settings.subtitleDefaultEnabled, "subtitleFont" to settings.subtitleFontSize.name,
    "subtitleBackground" to settings.subtitleBackgroundEnabled,
    "selectAccountOnStartup" to settings.selectAccountOnStartup, "uiScale" to settings.uiScale.name,
    "danmakuEnabled" to settings.danmakuEnabled, "danmakuSpecial" to settings.danmakuSpecialEnabled, "danmakuOpacity" to settings.danmakuOpacity,
    "danmakuFont" to settings.danmakuFontSize.name, "danmakuArea" to settings.danmakuArea,
    "danmakuSpeed" to settings.danmakuSpeed.name, "filterScroll" to settings.danmakuFilterScroll,
    "filterTop" to settings.danmakuFilterTop, "filterBottom" to settings.danmakuFilterBottom, "filterColor" to settings.danmakuFilterColor,
)
