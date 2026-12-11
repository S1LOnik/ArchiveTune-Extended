/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.mascot

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlin.random.Random

enum class MascotState {
    IDLE,
    PLAYING,
    DANCE,
    GUITAR,
    NOTES,
    LIKE,
    FIRE,
    SEARCH,
    SLEEP,
    DIZZY,
    PARTY,
    COFFEE,
    WAVE,
    LOVE,
    LAUGH,
    THINK,
    JUMP,
    SURPRISED,
    ANNOYED,
    EAT,
    WALK,
}

sealed interface MascotEvent {
    data class TrackStarted(val title: String, val artist: String) : MascotEvent
    data object PlaybackPaused : MascotEvent
    data object PlaybackResumed : MascotEvent
    data object TrackLiked : MascotEvent
    data object TrackUnliked : MascotEvent
    data object TrackSkipped : MascotEvent
    data object TapMascot : MascotEvent
    data object RapidTapMascot : MascotEvent
    data object PetLongPress : MascotEvent
    data object DoubleTapMascot : MascotEvent
    data object LongPressMascot : MascotEvent
    data object DragStart : MascotEvent
    data object DragFast : MascotEvent
    data object WallBounce : MascotEvent
    data object PlatformLanded : MascotEvent
    data object SearchStarted : MascotEvent
    data object IdleLong : MascotEvent
    data object CoffeeTime : MascotEvent

    // UI Navigation events
    data object NavigatedHome : MascotEvent
    data object NavigatedSearch : MascotEvent
    data object NavigatedLibrary : MascotEvent
    data object NavigatedSettings : MascotEvent
    data object NavigatedHistory : MascotEvent

    // Library section events
    data object LibraryGeneral : MascotEvent
    data object LibrarySongs : MascotEvent
    data object LibraryArtists : MascotEvent
    data object LibraryAlbums : MascotEvent
    data object LibraryPlaylists : MascotEvent
    data object LibraryPodcasts : MascotEvent
    data object LibrarySpotify : MascotEvent
    data object LibrarySoundCloud : MascotEvent

    // Wandering & UI reaction events
    data object WanderWalk : MascotEvent
    data class VolumeChanged(val isUp: Boolean) : MascotEvent
    data object PlayerMenuOpened : MascotEvent
}

object MascotEventBus {
    private val _events = MutableSharedFlow<MascotEvent>(extraBufferCapacity = 32)
    val events: SharedFlow<MascotEvent> = _events.asSharedFlow()

    fun emit(event: MascotEvent) {
        _events.tryEmit(event)
    }
}

interface MascotCharacter {
    val id: String
    val displayName: String
    val description: String
    fun getAnimationAsset(state: MascotState): String
    fun getRandomLine(event: MascotEvent): String
}

object ClaudieMascot : MascotCharacter {
    override val id: String = "claudie"
    override val displayName: String = "Claudie"
    override val description: String = "A curious companion in an orange sweater"

    private val idleAssets = listOf(
        "mascots/claudie/idle.json",
        "mascots/claudie/001_AgADsqcAAob5WUo.json",
        "mascots/claudie/002_AgADx6MAAs_5UUo.json",
        "mascots/claudie/010_AgADqLAAAi1cUEo.json",
        "mascots/claudie/016_AgADOKoAApbMUUo.json",
        "mascots/claudie/021_AgADsqIAAqbJUEo.json",
    )

    private val waveAssets = listOf(
        "mascots/claudie/006_AgADGLQAAhThUEo.json",
        "mascots/claudie/013_AgADD6EAAoHRWUo.json",
        "mascots/claudie/024_AgADWKkAAjB4YEo.json",
        "mascots/claudie/040_AgAD1agAAp7zYEo.json",
    )

    private val loveAssets = listOf(
        "mascots/claudie/like.json",
        "mascots/claudie/003_AgADFbEAAkhSWUo.json",
        "mascots/claudie/011_AgADKq8AAmHuUUo.json",
        "mascots/claudie/027_AgAD-6IAAuc-YUo.json",
        "mascots/claudie/043_AgADA6oAAqJLYUo.json",
    )

    private val laughAssets = listOf(
        "mascots/claudie/005_AgADk6YAAn1LWEo.json",
        "mascots/claudie/018_AgAD6KMAAoTcUUo.json",
        "mascots/claudie/031_AgAD5KYAAlXvYUo.json",
        "mascots/claudie/047_AgADrKEAAtB00Uo.json",
    )

    private val annoyedAssets = listOf(
        "mascots/claudie/008_AgADvaYAAnSAUEo.json",
        "mascots/claudie/020_AgADc6oAAnNpUUo.json",
        "mascots/claudie/033_AgADtK4AAiuiWEo.json",
        "mascots/claudie/049_AgADI6gAAk6k0Uo.json",
    )

    private val eatAssets = listOf(
        "mascots/claudie/007_AgADFqkAAg16UEo.json",
        "mascots/claudie/028_AgADFKsAAgYXYUo.json",
        "mascots/claudie/044_AgAD3qoAAt-k0Uo.json",
    )

    private val coffeeAssets = listOf(
        "mascots/claudie/coffee.json",
        "mascots/claudie/007_AgADFqkAAg16UEo.json",
        "mascots/claudie/028_AgADFKsAAgYXYUo.json",
    )

    private val jumpAssets = listOf(
        "mascots/claudie/014_AgAD4a0AAqsaUEo.json",
        "mascots/claudie/025_AgADhJ8AAsaYYUo.json",
        "mascots/claudie/038_AgADIa8AAjEFYEo.json",
    )

    private val thinkAssets = listOf(
        "mascots/claudie/004_AgADxa0AAqlbWUo.json",
        "mascots/claudie/017_AgADeKwAAj5DWUo.json",
        "mascots/claudie/032_AgADJagAAh6VYEo.json",
    )

    private val danceAssets = listOf(
        "mascots/claudie/dance.json",
        "mascots/claudie/041_AgADtKMAAgkZWEo.json", // Crab Rave
        "mascots/claudie/074_AgADaawAAlp50Eo.json", // BreakDancing
        "mascots/claudie/004_AgADxa0AAqlbWUo.json", // Clawd-Dancing-native
        "mascots/claudie/015_AgADpqcAAqBVWUo.json",
    )

    private val guitarAssets = listOf(
        "mascots/claudie/guitar.json",
        "mascots/claudie/005_AgADk6YAAn1LWEo.json", // Clawd-Guitar-native
    )

    private val notesAssets = listOf(
        "mascots/claudie/notes.json",
        "mascots/claudie/058_AgADoKAAAkG20Eo.json", // Clawd-Swaying
    )

    private val fireAssets = listOf(
        "mascots/claudie/fire.json",
        "mascots/claudie/030_AgADVKwAAtUnWEo.json",
    )

    private val searchAssets = listOf(
        "mascots/claudie/search.json",
        "mascots/claudie/029_AgADqq0AAuOfWUo.json",
    )

    private val sleepAssets = listOf(
        "mascots/claudie/sleep.json",
        "mascots/claudie/012_AgAD3rMAAp-EUEo.json",
    )

    private val dizzyAssets = listOf(
        "mascots/claudie/dizzy.json",
        "mascots/claudie/019_AgADJ6IAAjpuWEo.json",
        "mascots/claudie/034_AgADtq8AAl_kWUo.json",
    )

    private val partyAssets = listOf(
        "mascots/claudie/party.json",
        "mascots/claudie/022_AgADKacAApX1WEo.json",
        "mascots/claudie/037_AgAD5aAAApFRWEo.json",
    )

    private val playingAssets = listOf(
        "mascots/claudie/playing.json",
        "mascots/claudie/068_AgADqakAAqIQ0Eo.json", // Clawd-Headphones
    )

    private val walkAssets = listOf(
        "mascots/claudie/020_AgADc6oAAnNpUUo.json", // Clawd-Walking
        "mascots/claudie/003_AgADFbEAAkhSWUo.json", // Clawd-CrabWalking
    )

    private val surprisedAssets = listOf(
        "mascots/claudie/009_AgADAqsAAkZQWEo.json",
        "mascots/claudie/021_AgADsqIAAqbJUEo.json",
    )

    override fun getAnimationAsset(state: MascotState): String =
        when (state) {
            MascotState.IDLE -> idleAssets.random()
            MascotState.PLAYING -> playingAssets.random()
            MascotState.DANCE -> danceAssets.random()
            MascotState.GUITAR -> guitarAssets.random()
            MascotState.NOTES -> notesAssets.random()
            MascotState.LIKE -> loveAssets.random()
            MascotState.FIRE -> fireAssets.random()
            MascotState.SEARCH -> searchAssets.random()
            MascotState.SLEEP -> sleepAssets.random()
            MascotState.DIZZY -> dizzyAssets.random()
            MascotState.PARTY -> partyAssets.random()
            MascotState.COFFEE -> coffeeAssets.random()
            MascotState.WAVE -> waveAssets.random()
            MascotState.LOVE -> loveAssets.random()
            MascotState.LAUGH -> laughAssets.random()
            MascotState.THINK -> thinkAssets.random()
            MascotState.JUMP -> jumpAssets.random()
            MascotState.SURPRISED -> surprisedAssets.random()
            MascotState.ANNOYED -> annoyedAssets.random()
            MascotState.EAT -> eatAssets.random()
            MascotState.WALK -> walkAssets.random()
        }

    // Rich phrases inspired by clawd_pet.plugin & Telegram Pet engine
    private val trackStartedLines = listOf(
        "This track grooves! 🎶",
        "Great pick! Turn it up! 🔊",
        "That beat has me dancing! 🕺",
        "This sounds incredible! ✨",
        "Fully charged by this track! 🔥",
        "My sensors picked up a masterpiece! 🎧",
        "What a drop! 💥",
        "That bass goes straight to the soul! 🚀",
        "Now that's the soundtrack of the day! ⚡",
        "Music! Let's dance! ♪♪♪",
        "This is my favorite track! 🎵",
        "Turn it up and the neighbors can join in! 🔈",
        "Here comes the good energy! 🌊",
        "My ears are in heaven! 🐾",
        "Code practically writes itself to this! 💻",
        "Let's make some noise! 🚀",
        "The bass is shaking the floor! 🎸",
    )

    private val resumedLines = listOf(
        "Music is back! Let's go! 🚀",
        "Back to shaking the speakers! 🔊",
        "The vibe is back! ✨",
        "Keep dancing! 🕺",
        "Bass at the ready! ⚡",
        "Pause is over. Time to listen! 🎧",
        "Welcome back to the rhythm! 🎶",
        "Keep it going! 🔥",
    )

    private val pausedLines = listOf(
        "Pausing? I'll get a coffee ☕",
        "Taking a break? I'll be here!",
        "A little quiet for now…",
        "Waiting for the next track 👀",
        "Giving my ears a break… ⏸️",
        "It's over already? More music! 🎶",
        "Good track! What's next?",
        "Headphones off until you need me 🎧",
        "Quiet mode activated… 🤫",
        "Right when it was getting good! 🐾",
    )

    private val likedLines = listOf(
        "Added to your likes! ❤️",
        "Excellent taste! 🌟",
        "Saved for the next repeat 🔁",
        "This one belongs in the hall of fame! ✨",
        "I'd give that track two likes! 💖",
        "Here's to good music! ♥♥♥",
        "A masterpiece for your favorites! 💎",
        "One more gem in the collection! 🏆",
    )

    private val unlikedLines = listOf(
        "Unliked? Tastes change 💔",
        "That leaves room for a new favorite! 🍃",
        "Off the list it goes ✍️",
        "It didn't stand the test of time? It happens! 🍂",
    )

    private val skippedLines = listOf(
        "Didn't land? On to the next! ⏩",
        "Skipping without regrets!",
        "Keep digging for playlist gems 🔎",
        "The next one's going to be great! 🚀",
        "Switching at the speed of sound! 💨",
        "Next track, take the stage! 🎙️",
    )

    private val tapLines = listOf(
        "Tap! I'm here! 🦀",
        "What can I do for you, music lover? 👋",
        "Oh! Hee-hee! 😊",
        "I'm here! Beep beep!",
        "Need a guitar solo? 🎸",
        "Great sound, great energy! ⚡",
        "I'm Claudie, your listening buddy!",
        "Code writes itself to this beat! 💻",
        "Time for some water or tea 🫖",
        "All good here. The music's playing! 🎶",
        "Hmm… What's on your mind? 🤔",
        "What are we waiting for? Let's play something! 🎧",
        "Warm paws and a cozy sweater 🧡",
        "Claudie is online and ready to go! 🚀",
    )

    private val annoyedLines = listOf(
        "Easy on the taps! That tickles! 😾",
        "Hey, take it easy! ⚡",
        "Give me a second between taps! 😤",
        "Sensor overload! Too many taps! 🛑",
        "Let me listen to this track! 🐾",
        "You're going to wear out the screen! 🛑",
        "I'm ticklish! 😾",
    )

    private val petLines = listOf(
        "Purr… That feels nice ♥",
        "More pets, please… 🥰",
        "Best day! This sweater is so soft 🧡",
        "Hee-hee, that tickles ✨",
        "Hugs? Count me in! 🤗",
        "You're the best! 💖",
        "So warm and quiet… I might start purring! 🐾",
        "The sweetest thing all day 🥰",
    )

    private val doubleTapLines = listOf(
        "Double tap! Here comes a switch! ⏯️",
        "Quick controls in action! ⚡",
        "Switching playback! 🎵",
        "Two taps did the trick ✨",
        "There! Switched in an instant! 💫",
    )

    private val dragLines = listOf(
        "Aah! Where are we going? 🚀",
        "Wheee! Zero gravity! 🛸",
        "Careful, hold on tight! 💫",
        "We're flying! Nice physics! 🌪️",
        "I could get used to flying!",
        "Can you put me on the shelf? 🐾",
        "Moving spots! Hold on! 🎢",
    )

    private val wallBounceLines = listOf(
        "Boom! Soft landing 🦘",
        "Found the wall! 🧱",
        "What a launch! Ten out of ten for physics! 🌪️",
        "Hold on to your headphones! 🚀",
        "Bounced right off the screen edge! 💨",
        "Ow, the edge! My sweater cushioned it 🛡️",
    )

    private val platformLandedLines = listOf(
        "Landed right on the platform! 🐾",
        "Surefooted on the interface! 📐",
        "Perfect landing on the panel! 🎯",
        "Great view of the buttons from here! ✨",
        "Platform tested. Feels solid! 🐾",
        "Paws balanced right on the panel 🧘",
    )

    private val idleLines = listOf(
        "Zzz… Wake me when you press Play 💤",
        "Just dozing on the speaker… 🥱",
        "Quiet time is coffee time ☕",
        "Can I sit here for a bit? 👀",
        "Working on the perfect sound algorithm… 🧠",
        "Dreaming up new soundtracks… ☁️",
        "The quiet has its own rhythm 🎧",
    )

    private val searchLines = listOf(
        "Looking for the latest bangers! 🔍",
        "Scanning the universe of sound… 🌐",
        "We'll find something good! 🕵️",
        "Type a title and we'll look for that rare remix! 🎧",
    )

    private val navHomeLines = listOf(
        "Main stage! Find something fresh here 🏠",
        "What shall we play from Quick Picks? ✨",
        "Recommendations are ready! 🚀",
    )

    private val navLibraryLines = listOf(
        "Oh, the library! Plenty of treasures here 📚",
        "Your music archive! What should we put on? 🎧",
        "Your whole collection lives here ✨",
        "Where do we start with all these choices? 👀",
    )

    private val navSearchLines = listOf(
        "Search radar is on! What are we looking for? 🔎",
        "Look up a track, artist, or playlist 🌐",
    )

    private val navSettingsLines = listOf(
        "Settings! Change the bass or try a new theme? ⚙️",
        "The sound and appearance workshop is open! 🛠️",
    )

    private val navHistoryLines = listOf(
        "Feeling nostalgic? See what you played! 🕰️",
        "A record of your listening adventures 📜",
        "Your play history remembers every good drop! 💾",
    )

    private val libSongsLines = listOf(
        "All your tracks in one place! 🔥",
        "Look how many hours of music you've saved! 🎶",
        "Shuffle or pick a favorite? 🎲",
        "This song collection is pure gold! 💎",
    )

    private val libArtistsLines = listOf(
        "Your personal artist hall of fame! 🎤",
        "Quite a range of artists you've got here 🌟",
        "Who gets the speakers today? 🎸",
        "Music legends on one shelf! 👑",
    )

    private val libAlbumsLines = listOf(
        "Time for an album from start to finish! 💿",
        "Concept albums, cover to cover 📖",
        "Which record should we spin today? 🎶",
    )

    private val libPlaylistsLines = listOf(
        "A playlist for every mood 📁",
        "For the gym, coding, or a late-night drive? 🚗",
        "Your playlists are looking organized! 👌",
        "You've made some great mixes ✨",
    )

    private val libPodcastsLines = listOf(
        "Podcasts? Let's learn something or hear a story 🎙️",
        "Press play and I'll listen too 🤓",
    )

    private val libSpotifyLines = listOf(
        "Synced with Spotify 🟢",
        "Your Spotify playlists are ready ⚡",
        "Spotify is connected 🎧",
    )

    private val libSoundCloudLines = listOf(
        "SoundCloud! Time for underground tracks and remixes 🟠",
        "Find fresh phonk, hardstyle, and deep cuts here 🔊",
        "Digging for rare SoundCloud drops 🔍",
    )

    private val wanderLines = listOf(
        "Taking a stroll around the screen 🐾",
        "Checking out the interface. Looks good! ✨",
        "It's cozy here. I'll go find the speakers 🎧",
        "A little jog to a great beat! 🏃",
        "Looking for the best listening spot 👀",
        "Patrolling the player. Good taste confirmed! 🛡️",
        "Stretching my paws to a favorite track 🐾",
        "Step left, step right, right on the beat 🎶",
        "Taking a stroll along the mini player 🌊",
    )

    private val volumeUpLines = listOf(
        "Oh yes, turn it up! 🔊",
        "That's a beat you can share! 💥",
        "More power to the speakers! 🚀",
        "Full volume, full energy! ⚡",
        "Now that's got some punch! 🔥",
    )

    private val volumeDownLines = listOf(
        "Quieter? Night mode it is 🤫",
        "Take care of those ears 🎧",
        "Music sounds good at a whisper too ✨",
        "A few fewer decibels for our ears 🐾",
    )

    private val playerMenuLines = listOf(
        "Track menu! Looking for versions or remixes? 📂",
        "The player keeps its shortcuts here ⚡",
        "A good track is worth a closer look 🔍",
    )

    override fun getRandomLine(event: MascotEvent): String =
        when (event) {
            is MascotEvent.TrackStarted -> {
                if (event.title.isNotBlank()) {
                    if (Random.nextBoolean()) {
                        "Now playing ${event.title} 🎵"
                    } else {
                        trackStartedLines.random()
                    }
                } else {
                    trackStartedLines.random()
                }
            }
            is MascotEvent.PlaybackPaused -> pausedLines.random()
            is MascotEvent.PlaybackResumed -> resumedLines.random()
            is MascotEvent.TrackLiked -> likedLines.random()
            is MascotEvent.TrackUnliked -> unlikedLines.random()
            is MascotEvent.TrackSkipped -> skippedLines.random()
            is MascotEvent.TapMascot -> tapLines.random()
            is MascotEvent.RapidTapMascot -> annoyedLines.random()
            is MascotEvent.PetLongPress -> petLines.random()
            is MascotEvent.DoubleTapMascot -> doubleTapLines.random()
            is MascotEvent.LongPressMascot -> petLines.random()
            is MascotEvent.DragStart, is MascotEvent.DragFast -> dragLines.random()
            is MascotEvent.WallBounce -> wallBounceLines.random()
            is MascotEvent.PlatformLanded -> platformLandedLines.random()
            is MascotEvent.IdleLong -> idleLines.random()
            is MascotEvent.CoffeeTime -> pausedLines.random()
            is MascotEvent.SearchStarted -> searchLines.random()
            is MascotEvent.NavigatedHome -> navHomeLines.random()
            is MascotEvent.NavigatedLibrary -> navLibraryLines.random()
            is MascotEvent.NavigatedSearch -> navSearchLines.random()
            is MascotEvent.NavigatedSettings -> navSettingsLines.random()
            is MascotEvent.NavigatedHistory -> navHistoryLines.random()
            is MascotEvent.LibraryGeneral -> navLibraryLines.random()
            is MascotEvent.LibrarySongs -> libSongsLines.random()
            is MascotEvent.LibraryArtists -> libArtistsLines.random()
            is MascotEvent.LibraryAlbums -> libAlbumsLines.random()
            is MascotEvent.LibraryPlaylists -> libPlaylistsLines.random()
            is MascotEvent.LibraryPodcasts -> libPodcastsLines.random()
            is MascotEvent.LibrarySpotify -> libSpotifyLines.random()
            is MascotEvent.LibrarySoundCloud -> libSoundCloudLines.random()
            is MascotEvent.WanderWalk -> wanderLines.random()
            is MascotEvent.VolumeChanged -> if (event.isUp) volumeUpLines.random() else volumeDownLines.random()
            is MascotEvent.PlayerMenuOpened -> playerMenuLines.random()
        }
}

object MascotRegistry {
    val characters: List<MascotCharacter> = listOf(ClaudieMascot)

    fun getCharacter(id: String): MascotCharacter =
        characters.firstOrNull { it.id == id } ?: ClaudieMascot
}
