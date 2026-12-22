package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppPreferencesRepository
import com.example.data.BunnyPreferences
import com.example.data.CookieVaultManager
import com.example.data.MediaExtractorRepository
import com.example.data.OnlineMusicRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("Syrion", appName)
  }

  @Test
  fun `extract youtube shorts id for test url`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val musicRepo = OnlineMusicRepository(context)
    val extractor = MediaExtractorRepository(context, musicRepo)
    assertEquals("SRiKoYj12HI", extractor.extractYoutubeVideoId("https://youtube.com/shorts/SRiKoYj12HI"))
  }

  @Test
  fun `cookie vault defaults bubble menu cleanly with zero pre-seeded sessions`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val vault = CookieVaultManager(context)
    val bubbleIds = vault.sites.value.filter { it.showInBubble }.map { it.id }
    assertEquals(listOf("youtube", "facebook", "chatgpt", "claude"), bubbleIds)
    assertTrue(vault.sites.value.all { it.sessions.isEmpty() && it.activeSessionId == null })

    vault.toggleShowInBubble("instagram")
    assertTrue(vault.sites.value.first { it.id == "instagram" }.showInBubble)

    vault.addCustomSite("Perplexity", "https://perplexity.ai", showInBubble = true)
    val added = vault.sites.value.first { it.name == "Perplexity" }
    assertTrue(added.showInBubble)
    assertTrue(added.sessions.isEmpty())
    assertEquals(null, added.activeSessionId)
  }

  @Test
  fun `spotify pathfinder and youtube music parse original another life tracks`() {
    val spotifyJson = """
      {"data":{"searchV2":{"tracksV2":{"items":[
        {"item":{"data":{
          "id":"0YZEYxd1oiqZRFhnnmTKKi",
          "name":"Another Life",
          "artists":{"items":[{"profile":{"name":"Motionless In White"}}]},
          "albumOfTrack":{"name":"Disguise","coverArt":{"sources":[{"url":"https://i.scdn.co/image/test640"}]}},
          "duration":{"totalMilliseconds":205394}
        }}}
      ]}}}}
    """.trimIndent()
    val spTracks = OnlineMusicRepository.parseSpotifyPathfinderTracks(spotifyJson)
    assertEquals(1, spTracks.size)
    assertEquals("sp_0YZEYxd1oiqZRFhnnmTKKi", spTracks.first().id)
    assertEquals("Another Life", spTracks.first().title)
    assertEquals("Motionless In White", spTracks.first().artist)
    assertEquals(205394L, spTracks.first().durationMs)

    val ytmJson = """
      {"contents":{"tabbedSearchResultsRenderer":{"tabs":[{"tabRenderer":{"content":{"sectionListRenderer":{"contents":[{"musicShelfRenderer":{"contents":[
        {"musicResponsiveListItemRenderer":{
          "playlistItemData":{"videoId":"d0cN19NIl-M"},
          "flexColumns":[
            {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Another Life"}]}}},
            {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Motionless In White"},{"text":" • "},{"text":"Disguise"},{"text":" • "},{"text":"3:26"}]}}}
          ]
        }}
      ]}}]}}}}]}}}
    """.trimIndent()
    val ytmTracks = OnlineMusicRepository.parseYoutubeMusicSongsSearch(ytmJson, 5)
    assertEquals(1, ytmTracks.size)
    assertEquals("ytm_d0cN19NIl-M", ytmTracks.first().id)
    assertEquals("Motionless In White", ytmTracks.first().artist)
    assertEquals(206_000L, ytmTracks.first().durationMs)

    assertTrue(OnlineMusicRepository.isLikelyNonOriginalVariant("Another Life AI Cover"))
    assertTrue(!OnlineMusicRepository.isLikelyNonOriginalVariant("Another Life Motionless In White"))
  }

  @Test
  fun `default library starts empty and supports manual additions`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val repo = OnlineMusicRepository(context)
    assertTrue(repo.libraryTracks.value.isEmpty())
    assertTrue(repo.playlists.value.isEmpty())

    val customTrack = com.example.model.MusicTrack(
      id = "sp_0YZEYxd1oiqZRFhnnmTKKi",
      title = "Another Life",
      artist = "Motionless In White",
      album = "Disguise",
      durationMs = 205_394L,
      artworkUrl = "https://i.scdn.co/image/test"
    )
    repo.addOrUpdateTrack(customTrack)
    assertEquals(1, repo.libraryTracks.value.size)
    assertEquals("Another Life", repo.libraryTracks.value.first().title)

    repo.toggleLikeOrAddTrack(customTrack)
    assertTrue(repo.libraryTracks.value.first().isLiked)
  }

  @Test
  fun `openspot config, bilibili studio scoring, and soundcloud hls parsers work accurately`() {
    val openspotJson = """
      {"ytmusic_extra_apis":[
        {"name":"Primary","url":"https://inv.example.com/"},
        {"name":"Secondary","url":"https://piped.example.org"}
      ]}
    """.trimIndent()
    assertEquals(
      listOf("https://inv.example.com", "https://piped.example.org"),
      OnlineMusicRepository.parseOpenspotConfigUrls(openspotJson)
    )

    val biliJson = """
      {"data":{"result":[
        {"bvid":"BV1remix001","title":"Another Life Remix Slowed","author":"UserA","duration":"03:26","pic":"//img.test/1.jpg"},
        {"bvid":"BV1short02","title":"Another Life - Motionless In White","author":"UserB","duration":"00:30","pic":"//img.test/2.jpg"},
        {"bvid":"BV1Th411D7MT","title":"Motionless In White - <em class=\"keyword\">Another Life</em> (Audio)","author":"Uploader","duration":"03:27","pic":"//i0.hdslb.com/cover.jpg"}
      ]}}
    """.trimIndent()
    val biliMatches = OnlineMusicRepository.parseAndScoreBilibiliSearch(
      jsonBody = biliJson,
      targetTitle = "Another Life",
      targetArtist = "Motionless In White",
      expectedDurationMs = 205_394L
    )
    assertEquals(1, biliMatches.size)
    assertEquals("bili_BV1Th411D7MT", biliMatches.first().id)
    assertEquals(207_000L, biliMatches.first().durationMs)
    assertEquals("https://i0.hdslb.com/cover.jpg", biliMatches.first().artworkUrl)

    val biliPunctJson = """
      {"data":{"result":[
        {"bvid":"BV1tulus01","title":"TULUS - Hati Hati Di Jalan (Official Audio)","author":"Tulus","duration":"04:02","pic":"//i0.hdslb.com/tulus.jpg"},
        {"bvid":"BV1tulus02","title":"TULUS - Hati-Hati di Jalan Acoustic Cover","author":"CoverUser","duration":"04:00","pic":"//i0.hdslb.com/cov.jpg"}
      ]}}
    """.trimIndent()
    val biliPunctMatches = OnlineMusicRepository.parseAndScoreBilibiliSearch(
      jsonBody = biliPunctJson,
      targetTitle = "Hati-Hati di Jalan",
      targetArtist = "TULUS",
      expectedDurationMs = 242_000L
    )
    assertEquals(1, biliPunctMatches.size)
    assertEquals("bili_BV1tulus01", biliPunctMatches.first().id)

    val scJson = """
      {"collection":[
        {"id":1001,"title":"Another Life (Remix)","policy":"ALLOW","duration":205000,"user":{"username":"DJ"},"media":{"transcodings":[{"url":"https://api-v2.soundcloud.com/media/1/stream/hls","format":{"protocol":"hls","mime_type":"audio/mpeg"}}]}},
        {"id":1002,"title":"Another Life (Preview)","policy":"SNIP","duration":30000,"user":{"username":"Official"},"media":{"transcodings":[{"url":"https://api-v2.soundcloud.com/media/2/stream/hls","format":{"protocol":"hls","mime_type":"audio/mp4"}}]}},
        {"id":1003,"title":"Motionless In White - Another Life","policy":"ALLOW","duration":205500,"artwork_url":"https://i1.sndcdn.com/art-large.jpg","user":{"username":"Motionless In White"},"media":{"transcodings":[{"url":"https://api-v2.soundcloud.com/media/3/stream/hls","format":{"protocol":"hls","mime_type":"audio/mp4; codecs=\"mp4a.40.2\""}}]}}
      ]}
    """.trimIndent()
    val scMatches = OnlineMusicRepository.parseAndScoreSoundCloudSearch(
      jsonBody = scJson,
      targetTitle = "Another Life",
      targetArtist = "Motionless In White",
      expectedDurationMs = 205_394L
    )
    assertEquals(1, scMatches.size)
    assertEquals("sc_1003", scMatches.first().id)
    assertTrue(scMatches.first().streamUrl.startsWith("sc_hls://1003"))
    assertEquals("https://i1.sndcdn.com/art-t500x500.jpg", scMatches.first().artworkUrl)
  }

  @Test
  fun `lyric and bubble scales persist within clamped bounds`() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val repo = AppPreferencesRepository(context)
    val initial = repo.preferencesFlow.first()
    assertEquals(BunnyPreferences.DEFAULT_LYRIC_SCALE, initial.lyricScale, 0.001f)
    assertTrue(initial.lyricScale < 1.0f)
    assertEquals(BunnyPreferences.DEFAULT_BUBBLE_SCALE, initial.bubbleScale, 0.001f)

    repo.setLyricScale(0.50f)
    assertEquals(BunnyPreferences.MIN_LYRIC_SCALE, repo.preferencesFlow.first().lyricScale, 0.001f)

    repo.setLyricScale(1.15f)
    assertEquals(1.15f, repo.preferencesFlow.first().lyricScale, 0.001f)

    repo.setBubbleScale(0.40f)
    assertEquals(BunnyPreferences.MIN_BUBBLE_SCALE, repo.preferencesFlow.first().bubbleScale, 0.001f)

    repo.setBubbleScale(1.20f)
    assertEquals(1.20f, repo.preferencesFlow.first().bubbleScale, 0.001f)
  }

  @Test
  fun `lrc parser serializer and jiosaavn official parser work accurately`() {
    val rawLrc = """
      [00:12.50] Still right before your eyes
      [00:16.20] A perfect compromise
    """.trimIndent()
    val parsed = OnlineMusicRepository.parseLrc(rawLrc)
    assertEquals(2, parsed.size)
    assertEquals(12_500L, parsed[0].timeMs)
    assertEquals("Still right before your eyes", parsed[0].text)
    assertEquals("[00:12.50] Still right before your eyes\n[00:16.20] A perfect compromise", OnlineMusicRepository.serializeLrc(parsed))

    val saavnJson = """
      {"data":{"results":[
        {"id":"short1","name":"Snippet","duration":30,"artists":{"primary":[{"name":"Artist"}]},"album":{"name":"Single"},"image":[{"url":"https://img/a.jpg"}],"downloadUrl":[{"quality":"320kbps","url":"https://cdn/short.mp4"}]},
        {"id":"orig1","name":"Another Life","duration":205,"artists":{"primary":[{"name":"Motionless In White"}]},"album":{"name":"Disguise"},"image":[{"url":"https://img/full.jpg"}],"downloadUrl":[{"quality":"160kbps","url":"https://cdn/160.mp4"},{"quality":"320kbps","url":"https://cdn/320.mp4"}]}
      ]}}
    """.trimIndent()
    val saavnTracks = OnlineMusicRepository.parseJioSaavnSongs(saavnJson, allowVariants = false)
    assertEquals(1, saavnTracks.size)
    assertEquals("sv_orig1", saavnTracks[0].id)
    assertEquals("https://cdn/320.mp4", saavnTracks[0].streamUrl)
    assertEquals(205_000L, saavnTracks[0].durationMs)
  }

  @Test
  fun `direct jiosaavn des decryptor, tidal hifi manifest, and audius parsers work accurately`() {
    // Encrypt a sample https://aac.saavncdn.com/test_96.mp4 string with DES/ECB/PKCS5Padding key 38346591
    val keySpec = javax.crypto.spec.SecretKeySpec("38346591".toByteArray(Charsets.UTF_8), "DES")
    val cipher = javax.crypto.Cipher.getInstance("DES/ECB/PKCS5Padding")
    cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, keySpec)
    val encryptedB64 = android.util.Base64.encodeToString(
      cipher.doFinal("http://aac.saavncdn.com/demo/song_96.mp4".toByteArray(Charsets.UTF_8)),
      android.util.Base64.NO_WRAP
    )
    assertEquals(
      "https://aac.saavncdn.com/demo/song_320.mp4",
      com.example.data.MusicStreamProviders.decryptJioSaavnMediaUrl(encryptedB64)
    )
    assertEquals(
      "https://aac.saavncdn.com/demo/song_160.mp4",
      com.example.data.MusicStreamProviders.decryptJioSaavnMediaUrl(encryptedB64, prefer320 = false)
    )
    assertEquals(
      listOf(
        "https://aac.saavncdn.com/demo/song_320.mp4",
        "https://aac.saavncdn.com/demo/song_160.mp4",
        "https://aac.saavncdn.com/demo/song_96.mp4"
      ),
      com.example.data.MusicStreamProviders.jioSaavnFallbackUrls("https://aac.saavncdn.com/demo/song_320.mp4")
    )

    val directSaavnJson = """
      {"results":[
        {"id":"js_99","title":"Blinding Lights","subtitle":"The Weeknd","image":"https://c.saavncdn.com/1/cover-150x150.jpg",
         "more_info":{"duration":"200","album":"After Hours","320kbps":"true","encrypted_media_url":"$encryptedB64",
         "artistMap":{"primary_artists":[{"name":"The Weeknd"}]}}}
      ]}
    """.trimIndent()
    val jsTracks = com.example.data.MusicStreamProviders.parseJioSaavnDirectResults(directSaavnJson, allowVariants = false)
    assertEquals(1, jsTracks.size)
    assertEquals("sv_js_99", jsTracks[0].id)
    assertEquals("https://aac.saavncdn.com/demo/song_320.mp4", jsTracks[0].streamUrl)
    assertEquals("https://c.saavncdn.com/1/cover-500x500.jpg", jsTracks[0].artworkUrl)

    val tidalSearchJson = """
      {"items":[
        {"id":48717877,"title":"Another Life","duration":205,"allowStreaming":true,"audioQuality":"LOSSLESS",
         "artists":[{"name":"Motionless In White"}],
         "album":{"title":"Disguise","cover":"ae714a47-be3b-490f-b6a6-5688fa58263b"}}
      ]}
    """.trimIndent()
    val tidalTracks = com.example.data.MusicStreamProviders.parseTidalSearchResults(tidalSearchJson, allowVariants = false)
    assertEquals(1, tidalTracks.size)
    assertEquals("td_48717877", tidalTracks[0].id)
    assertTrue(tidalTracks[0].artworkUrl.contains("ae714a47/be3b/490f/b6a6/5688fa58263b"))

    val manifestJson = """{"mimeType":"audio/mp4","codecs":"mp4a.40.2","urls":["https://sp-cf-audio.tidal.com/demo.m4a"]}"""
    val manifestB64 = android.util.Base64.encodeToString(manifestJson.toByteArray(Charsets.UTF_8), android.util.Base64.NO_WRAP)
    val tidalTrackResp = """{"version":"2.0","data":{"trackId":48717877,"manifest":"$manifestB64"}}"""
    assertEquals(
      "https://sp-cf-audio.tidal.com/demo.m4a",
      com.example.data.MusicStreamProviders.parseTidalTrackManifest(tidalTrackResp)
    )

    val audiusJson = """
      {"data":[
        {"id":"7ePby","title":"Midnight City","duration":243,"is_streamable":true,"user":{"name":"M83"},"artwork":{"480x480":"https://audius.co/art.jpg"}}
      ]}
    """.trimIndent()
    val audiusTracks = com.example.data.MusicStreamProviders.parseAudiusTracks(audiusJson, allowVariants = false)
    assertEquals(1, audiusTracks.size)
    assertEquals("aud_7ePby", audiusTracks[0].id)
    assertEquals("https://api.audius.co/v1/tracks/7ePby/stream?app_name=Syrion", audiusTracks[0].streamUrl)
  }

  @Test
  fun `voice wake word and multi-step device command parser work accurately`() {
    val wakeFull = com.example.assistant.VoiceCommandParser.parseWakeWordTrigger(
      "Hai Syrion, buka WhatsApp lalu buka chat dari Ibu"
    )
    assertTrue(wakeFull.triggered)
    assertEquals("buka WhatsApp lalu buka chat dari Ibu", wakeFull.trailingCommand)

    val wakeOnly = com.example.assistant.VoiceCommandParser.parseWakeWordTrigger("hey sirion")
    assertTrue(wakeOnly.triggered)
    assertEquals("", wakeOnly.trailingCommand)

    val notWake = com.example.assistant.VoiceCommandParser.parseWakeWordTrigger("buka youtube saja")
    assertTrue(!notWake.triggered)

    val ytPlan = com.example.assistant.VoiceCommandParser.parseHeuristicDeviceCommand(
      "buka youtube lalu search channel droomp"
    )
    assertEquals("youtube", ytPlan?.appQuery)
    assertEquals("droomp", ytPlan?.searchQuery)
    assertTrue(ytPlan?.preferChannel == true)

    val igPlan = com.example.assistant.VoiceCommandParser.parseHeuristicDeviceCommand(
      "buka instagram buka tab reels"
    )
    assertEquals("instagram", igPlan?.appQuery)
    assertEquals("reels", igPlan?.tabTarget)

    val waChatPlan = com.example.assistant.VoiceCommandParser.parseHeuristicDeviceCommand(
      wakeFull.trailingCommand
    )
    assertEquals("WhatsApp", waChatPlan?.appQuery)
    assertEquals("Ibu", waChatPlan?.chatTarget)

    val waGroupPlan = com.example.assistant.VoiceCommandParser.parseHeuristicDeviceCommand(
      "buka whatsapp lalu buka grup FBI"
    )
    assertEquals("whatsapp", waGroupPlan?.appQuery)
    assertEquals("FBI", waGroupPlan?.chatTarget)

    val wakeShirien = com.example.assistant.VoiceCommandParser.parseWakeWordTrigger(
      "Hello Shirien tolong buka WhatsApp dan buka chat dari Ibu"
    )
    assertTrue(wakeShirien.triggered)
    assertEquals("tolong buka WhatsApp dan buka chat dari Ibu", wakeShirien.trailingCommand)

    val waDanPlan = com.example.assistant.VoiceCommandParser.parseHeuristicDeviceCommand(
      wakeShirien.trailingCommand
    )
    assertEquals("WhatsApp", waDanPlan?.appQuery)
    assertEquals("Ibu", waDanPlan?.chatTarget)

    val igDanPlan = com.example.assistant.VoiceCommandParser.parseHeuristicDeviceCommand(
      "buka Instagram dan buka tab Reels"
    )
    assertEquals("Instagram", igDanPlan?.appQuery)
    assertEquals("Reels", igDanPlan?.tabTarget)

    val mlPlan = com.example.assistant.VoiceCommandParser.parseHeuristicDeviceCommand(
      "tolong bukakan game Mobile Legends"
    )
    assertEquals("Mobile Legends", mlPlan?.appQuery)

    val musicPlan = com.example.assistant.VoiceCommandParser.parseHeuristicMusicCommand(
      "tolong setelkan lagu In Another Life"
    )
    assertEquals("In Another Life", musicPlan?.query)
    assertTrue(com.example.assistant.VoiceCommandParser.parseHeuristicMusicCommand("mainkan game Mobile Legends") == null)

    val aiRaw = """
      Baik, saya buka Instagram ke tab Reels untukmu.
      [[ACTION: {"app":"Instagram","search":"","tab":"Reels","chat":""}]]
    """.trimIndent()
    val extracted = com.example.assistant.VoiceCommandParser.extractDeviceActionsFromAi(aiRaw)
    assertEquals(1, extracted.size)
    assertEquals("Instagram", extracted.first().appQuery)
    assertEquals("Reels", extracted.first().tabTarget)
    assertEquals(
      "Baik, saya buka Instagram ke tab Reels untukmu.",
      com.example.assistant.VoiceCommandParser.stripActionTags(aiRaw, isStreaming = false)
    )
  }

  @Test
  fun `soundcloud catalog parser expands playable tracks and filters snippets`() {
    val scCatalogJson = """
      {"collection":[
        {"id":2001,"title":"Metamorphosis Phonk","policy":"ALLOW","duration":142000,"artwork_url":"https://i1.sndcdn.com/art-large.jpg","user":{"username":"INTERWORLD"},"media":{"transcodings":[{"url":"https://api-v2.soundcloud.com/media/2001/stream/hls","format":{"protocol":"hls","mime_type":"audio/mp4"}}]}},
        {"id":2002,"title":"Preview Clip","policy":"SNIP","duration":30000,"user":{"username":"Artist"},"media":{"transcodings":[{"url":"https://api-v2.soundcloud.com/media/2002/stream/hls","format":{"protocol":"hls","mime_type":"audio/mpeg"}}]}}
      ]}
    """.trimIndent()
    val tracks = OnlineMusicRepository.parseSoundCloudCatalogTracks(scCatalogJson, allowVariants = true, limit = 25)
    assertEquals(1, tracks.size)
    assertEquals("sc_2001", tracks.first().id)
    assertEquals("Metamorphosis Phonk", tracks.first().title)
    assertEquals("INTERWORLD", tracks.first().artist)
  }

  @Test
  fun `rankOnlineSearchResults puts original primary artist #1 for title and lyric searches`() {
    val katyYtm = com.example.model.MusicTrack(
      id = "ytm_katy",
      title = "The One That Got Away",
      artist = "Katy Perry",
      album = "Teenage Dream",
      durationMs = 227_000L
    )
    val katySp = com.example.model.MusicTrack(
      id = "sp_katy",
      title = "The One That Got Away",
      artist = "Katy Perry",
      album = "Teenage Dream",
      artworkUrl = "https://i.scdn.co/image/katy",
      durationMs = 227_000L
    )
    val coverInd = com.example.model.MusicTrack(
      id = "aud_cover",
      title = "The One That Got Away (Acoustic Cover)",
      artist = "Random Cover Artist",
      durationMs = 210_000L
    )
    val saavnOther = com.example.model.MusicTrack(
      id = "sv_other",
      title = "The One",
      artist = "Some Indie Act",
      durationMs = 200_000L
    )
    val lrcKaty = com.example.model.MusicTrack(
      id = "lrc_katy",
      title = "The One That Got Away",
      artist = "Katy Perry",
      matchedLyricSnippet = "Summer after high school when we first met",
      plainLyrics = "Summer after high school when we first met\nWe'd make out in your Mustang to Radiohead",
      durationMs = 227_000L
    )

    val titleRanked = OnlineMusicRepository.rankOnlineSearchResults(
      query = "The One That Got Away",
      lyricsOnly = false,
      ytmTracks = listOf(katyYtm),
      spotifyTracks = listOf(katySp),
      saavnTracks = listOf(saavnOther),
      audiusTracks = listOf(coverInd)
    )
    assertTrue(titleRanked.isNotEmpty())
    assertEquals("Katy Perry", titleRanked.first().artist)
    assertEquals("The One That Got Away", titleRanked.first().title)
    assertEquals("https://i.scdn.co/image/katy", titleRanked.first().artworkUrl)

    val lyricRanked = OnlineMusicRepository.rankOnlineSearchResults(
      query = "summer after high school when we first met",
      lyricsOnly = true,
      lyricTracks = listOf(lrcKaty),
      saavnTracks = listOf(saavnOther),
      audiusTracks = listOf(coverInd)
    )
    assertTrue(lyricRanked.isNotEmpty())
    assertEquals("Katy Perry", lyricRanked.first().artist)
    assertEquals("The One That Got Away", lyricRanked.first().title)
  }

  @Test
  fun `audio player stopPlayback clears active track so bubble returns to idle logo`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val player = com.example.audio.BunnyAudioPlayer(context)
    val sample = com.example.model.MusicTrack(
      id = "sp_test",
      title = "The One That Got Away",
      artist = "Katy Perry",
      durationMs = 227_000L
    )
    player.toggleShuffle()
    player.setQueueAndPlay(sample, listOf(sample), awaitExternalResolve = true)
    assertEquals("sp_test", player.state.value.currentTrack?.id)

    player.stopPlayback()
    assertEquals(null, player.state.value.currentTrack)
    assertTrue(player.state.value.queue.isEmpty())
    assertTrue(!player.state.value.isPlaying)
    assertTrue(!player.state.value.isBuffering)
    assertTrue(player.state.value.shuffleEnabled)
  }

  @Test
  fun `music bubble gestures control play, lyrics, menu, now playing, and stop returns idle`() {
    val app = ApplicationProvider.getApplicationContext<android.app.Application>()
    val vm = com.example.viewmodel.BunnyViewModel(app)
    val sample = com.example.model.MusicTrack(
      id = "sp_bubble_test",
      title = "Another Life",
      artist = "Motionless In White",
      durationMs = 205_000L
    )

    // Idle gestures: 1x menu, 2x Chat AI, 3x Online Music, long press Settings
    vm.onBubbleDoubleTap()
    assertEquals(com.example.model.AppTab.CHAT_AI, vm.currentTab.value)
    vm.onBubbleLongPress()
    assertEquals(com.example.model.AppTab.SETTINGS, vm.currentTab.value)

    // Active music gestures: 1x toggle play/pause, 2x lyric pill, 3x menu rail, long press Now Playing
    vm.audioPlayer.setQueueAndPlay(sample, listOf(sample), awaitExternalResolve = true)
    vm.navigateTo(com.example.model.AppTab.HOME)
    assertEquals(com.example.model.OverlayMode.HIDDEN, vm.overlayMode.value)

    vm.onBubbleTapped()
    assertEquals(com.example.model.OverlayMode.HIDDEN, vm.overlayMode.value)

    vm.onBubbleTripleTap()
    assertEquals(com.example.model.OverlayMode.MENU_RAIL, vm.overlayMode.value)

    vm.onBubbleLongPress()
    assertEquals(com.example.model.AppTab.NOW_PLAYING, vm.currentTab.value)
    assertEquals(com.example.model.OverlayMode.HIDDEN, vm.overlayMode.value)

    // Stop music resets track and pops NOW_PLAYING back to previous screen
    vm.stopMusicPlayback()
    assertEquals(null, vm.playbackState.value.currentTrack)
    assertEquals(com.example.model.AppTab.HOME, vm.currentTab.value)
  }
}
