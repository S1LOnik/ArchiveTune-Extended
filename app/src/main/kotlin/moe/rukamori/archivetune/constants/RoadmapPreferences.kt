/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.constants

import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey

const val DEFAULT_GITHUB_LYRICS_ENABLED = true
val GithubLyricsEnabledKey = booleanPreferencesKey("github_lyrics_enabled")
val GithubLyricsRepositoryKey = stringPreferencesKey("github_lyrics_repository")
val SmartDjPreAnalysisKey = booleanPreferencesKey("smart_dj_pre_analysis")

val Preferences.githubLyricsEnabled: Boolean
    get() = this[GithubLyricsEnabledKey] ?: DEFAULT_GITHUB_LYRICS_ENABLED
