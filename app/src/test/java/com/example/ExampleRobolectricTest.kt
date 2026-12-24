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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.example.assistant.VoiceAssistantUiState
import com.example.data.MusicStreamProviders
import com.example.ui.components.SyrionDynamicIsland
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @get:Rule
  val composeTestRule = createComposeRule()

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
    assertEquals(listOf("youtube", "chatgpt", "claude", "github", "reddit"), vault.sites.value.map { it.id })
    val bubbleIds = vault.sites.value.filter { it.showInBubble }.map { it.id }
    assertEquals(listOf("youtube", "chatgpt", "claude", "github"), bubbleIds)
    assertTrue(vault.sites.value.all { it.sessions.isEmpty() && it.activeSessionId == null })

    vault.toggleShowInBubble("reddit")
    assertTrue(vault.sites.value.first { it.id == "reddit" }.showInBubble)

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
  fun `default library starts empty and supports user additions`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val repo = OnlineMusicRepository(context)
    assertTrue(repo.libraryTracks.value.isEmpty())
    assertTrue(repo.playlists.value.isEmpty())

    val customTrack = com.example.model.MusicTrack(
      id = "sv_custom_1",
      title = "Another Life",
      artist = "Motionless In White",
      album = "Disguise",
      durationMs = 205_394L,
      artworkUrl = "https://i.scdn.co/image/test"
    )
    repo.addOrUpdateTrack(customTrack)
    assertEquals(1, repo.libraryTracks.value.size)
    assertEquals("Another Life", repo.libraryTracks.value.first { it.id == customTrack.id }.title)

    repo.toggleLikeOrAddTrack(customTrack)
    assertTrue(repo.libraryTracks.value.first { it.id == customTrack.id }.isLiked)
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

    val wakeSiriOn = com.example.assistant.VoiceCommandParser.parseWakeWordTrigger("hai Siri on")
    assertTrue(wakeSiriOn.triggered)
    assertEquals("", wakeSiriOn.trailingCommand)

    val wakeClippedSiriOn = com.example.assistant.VoiceCommandParser.parseWakeWordTrigger("Siri on putar lagu Satu Bulan")
    assertTrue(wakeClippedSiriOn.triggered)
    assertEquals("putar lagu Satu Bulan", wakeClippedSiriOn.trailingCommand)

    val wakeSiriOm = com.example.assistant.VoiceCommandParser.parseWakeWordTrigger("hay siri om buka youtube")
    assertTrue(wakeSiriOm.triggered)
    assertEquals("buka youtube", wakeSiriOm.trailingCommand)

    assertTrue(!com.example.assistant.VoiceCommandParser.parseWakeWordTrigger("polisi bunyi siren keras").triggered)

    // Verify circular PCM ring buffer preserves wrapped tail in chronological order
    val ring = shortArrayOf(10, 20, 30, 40, 50)
    val bytes = com.example.assistant.SyrionVoiceAssistant.copyRingTailToPcmLeBytes(
      ring = ring,
      writeIdx = 2, // newest two elements are index 0 (10) and index 1 (20); oldest is index 2 (30)
      sampleCount = 4 // expect 40, 50, 10, 20
    )
    val bb = java.nio.ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN)
    assertEquals(40.toShort(), bb.short)
    assertEquals(50.toShort(), bb.short)
    assertEquals(10.toShort(), bb.short)
    assertEquals(20.toShort(), bb.short)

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
  fun `extended voice commands, voice wake modes, and safe assistant lifecycle work accurately`() = runBlocking {
    // 1. Hello Siri & Sirian wake prefix tests
    val wakeSiri = com.example.assistant.VoiceCommandParser.parseWakeWordTrigger("hello siri, close semua tab")
    assertTrue(wakeSiri.triggered)
    assertEquals("close semua tab", wakeSiri.trailingCommand)

    val wakeSirian = com.example.assistant.VoiceCommandParser.parseWakeWordTrigger("Hello Sirian, ketikkan Halo Bro, apa kabar?")
    assertTrue(wakeSirian.triggered)
    assertEquals("ketikkan Halo Bro, apa kabar?", wakeSirian.trailingCommand)

    // Bare "siri" alone without wake prefix should NOT trigger accidentally
    assertTrue(!com.example.assistant.VoiceCommandParser.parseWakeWordTrigger("siri lagi apa").triggered)

    // 2. Close all tabs (ID & EN)
    val closeTabsId = com.example.assistant.VoiceCommandParser.parseHeuristicDeviceCommand("close semua tab")
    assertEquals(com.example.assistant.DeviceActionType.CLOSE_ALL_TABS, closeTabsId?.actionType)
    val closeTabsEn = com.example.assistant.VoiceCommandParser.parseHeuristicDeviceCommand("close all tabs")
    assertEquals(com.example.assistant.DeviceActionType.CLOSE_ALL_TABS, closeTabsEn?.actionType)

    // 3. Close app (active & named)
    val closeActive = com.example.assistant.VoiceCommandParser.parseHeuristicDeviceCommand("tutup aplikasi")
    assertEquals(com.example.assistant.DeviceActionType.CLOSE_APP, closeActive?.actionType)
    assertEquals("", closeActive?.appQuery)

    val closeEn = com.example.assistant.VoiceCommandParser.parseHeuristicDeviceCommand("close app")
    assertEquals(com.example.assistant.DeviceActionType.CLOSE_APP, closeEn?.actionType)

    val closeWa = com.example.assistant.VoiceCommandParser.parseHeuristicDeviceCommand("tutup whatsapp")
    assertEquals(com.example.assistant.DeviceActionType.CLOSE_APP, closeWa?.actionType)
    assertEquals("whatsapp", closeWa?.appQuery)

    // 4. WhatsApp chat dictation
    val dictDirect = com.example.assistant.VoiceCommandParser.parseHeuristicDeviceCommand("ketikkan Halo Bro, apa kabar?")
    assertEquals(com.example.assistant.DeviceActionType.TYPE_IN_CHAT, dictDirect?.actionType)
    assertEquals("Halo Bro, apa kabar?", dictDirect?.typeText)
    assertTrue(dictDirect?.awaitDictationPrompt == false)

    val dictSingleK = com.example.assistant.VoiceCommandParser.parseHeuristicDeviceCommand("ketikan Halo")
    assertEquals(com.example.assistant.DeviceActionType.TYPE_IN_CHAT, dictSingleK?.actionType)
    assertEquals("Halo", dictSingleK?.typeText)
    assertTrue(dictSingleK?.awaitDictationPrompt == false)

    val wakeShirianKetikan = com.example.assistant.VoiceCommandParser.parseWakeWordTrigger("Hello Shirian ketikan test pesan")
    assertTrue(wakeShirianKetikan.triggered)
    assertEquals("ketikan test pesan", wakeShirianKetikan.trailingCommand)

    val dictPrompt = com.example.assistant.VoiceCommandParser.parseHeuristicDeviceCommand("ketikan ini")
    assertEquals(com.example.assistant.DeviceActionType.TYPE_IN_CHAT, dictPrompt?.actionType)
    assertTrue(dictPrompt?.awaitDictationPrompt == true)

    val dictChained = com.example.assistant.VoiceCommandParser.parseHeuristicDeviceCommand("buka WhatsApp chat Ibu lalu ketikkan Halo Bu")
    assertEquals(com.example.assistant.DeviceActionType.LAUNCH_OR_NAVIGATE, dictChained?.actionType)
    assertEquals("WhatsApp", dictChained?.appQuery)
    assertEquals("Ibu", dictChained?.chatTarget)
    assertEquals("Halo Bu", dictChained?.typeText)

    // 5. Standalone Reels / Shorts switch & scroll (excluding YouTube Home/Beranda)
    val openReels = com.example.assistant.VoiceCommandParser.parseHeuristicDeviceCommand("buka reels")
    assertEquals(com.example.assistant.DeviceActionType.OPEN_REELS, openReels?.actionType)
    assertEquals("reels", openReels?.tabTarget)

    val scrollReels = com.example.assistant.VoiceCommandParser.parseHeuristicDeviceCommand("scroll reels")
    assertEquals(com.example.assistant.DeviceActionType.SCROLL_SHORT_VIDEO, scrollReels?.actionType)
    assertEquals(1, scrollReels?.scrollDirection)
    assertEquals("reels", scrollReels?.tabTarget)

    val scrollUp = com.example.assistant.VoiceCommandParser.parseHeuristicDeviceCommand("scroll ke atas")
    assertEquals(com.example.assistant.DeviceActionType.SCROLL_SHORT_VIDEO, scrollUp?.actionType)
    assertEquals(-1, scrollUp?.scrollDirection)

    val scrollYtHome = com.example.assistant.VoiceCommandParser.parseHeuristicDeviceCommand("scroll beranda youtube")
    assertEquals("youtube_home", scrollYtHome?.tabTarget)

    // 6. VoiceWakeMode persistence, legacy key migration, & SyrionVoiceAssistant safe transitions
    val context = ApplicationProvider.getApplicationContext<Context>()
    val prefsRepo = AppPreferencesRepository(context)
    assertEquals(com.example.data.VoiceWakeMode.SMART_MEDIA_SAFE, prefsRepo.preferencesFlow.first().voiceWakeMode)
    assertEquals(com.example.data.VoiceWakeMode.SMART_MEDIA_SAFE, com.example.data.VoiceWakeMode.fromKey("push_to_talk"))
    prefsRepo.setVoiceWakeMode(com.example.data.VoiceWakeMode.ALWAYS_HANDS_FREE)
    assertEquals(com.example.data.VoiceWakeMode.ALWAYS_HANDS_FREE, prefsRepo.preferencesFlow.first().voiceWakeMode)
    prefsRepo.setVoiceWakeMode(com.example.data.VoiceWakeMode.SMART_MEDIA_SAFE)
    assertEquals(com.example.data.VoiceWakeMode.SMART_MEDIA_SAFE, prefsRepo.preferencesFlow.first().voiceWakeMode)

    val assistant = com.example.assistant.SyrionVoiceAssistant(context)
    assistant.setVoiceWakeMode(com.example.data.VoiceWakeMode.SMART_MEDIA_SAFE)
    assistant.pauseForExternalMic()
    assistant.resumeAfterExternalMic()
    assistant.release()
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

    // Idle gestures: 1x menu, 2x Home screen, 3x Online Music, long press voice speech (falls back to Settings when mic permission denied)
    vm.navigateTo(com.example.model.AppTab.CHAT_AI)
    vm.onBubbleDoubleTap()
    assertEquals(com.example.model.AppTab.HOME, vm.currentTab.value)
    vm.onBubbleLongPress()
    assertEquals(com.example.model.AppTab.SETTINGS, vm.currentTab.value)
    assertEquals(com.example.model.OverlayMode.HIDDEN, vm.overlayMode.value)

    // Active music gestures: 1x toggle play/pause, 2x lyric pill, 3x menu rail, long press voice speech
    vm.audioPlayer.setQueueAndPlay(sample, listOf(sample), awaitExternalResolve = true)
    vm.navigateTo(com.example.model.AppTab.HOME)
    assertEquals(com.example.model.OverlayMode.HIDDEN, vm.overlayMode.value)

    vm.onBubbleTapped()
    assertEquals(com.example.model.OverlayMode.HIDDEN, vm.overlayMode.value)

    vm.onBubbleTripleTap()
    assertEquals(com.example.model.OverlayMode.MENU_RAIL, vm.overlayMode.value)

    vm.onBubbleLongPress()
    assertEquals(com.example.model.OverlayMode.HIDDEN, vm.overlayMode.value)
    assertEquals(com.example.model.AppTab.SETTINGS, vm.currentTab.value)

    // Stop music resets track and pops NOW_PLAYING back to previous screen
    vm.navigateTo(com.example.model.AppTab.HOME)
    vm.navigateTo(com.example.model.AppTab.NOW_PLAYING)
    assertEquals(com.example.model.AppTab.NOW_PLAYING, vm.currentTab.value)
    vm.stopMusicPlayback()
    assertEquals(null, vm.playbackState.value.currentTrack)
    assertEquals(com.example.model.AppTab.HOME, vm.currentTab.value)
  }

  @Test
  fun `spotify charts, spotify embed html, apple rss, kuwo, and diacritic matching parse accurately`() {
    val spChartsJson = """
      {"chartEntryViewResponses":[
        {"displayChart":{"chartMetadata":{"entityType":"TRACK"}},"entries":[
          {"trackMetadata":{"trackUri":"spotify:track:7so0lgd0zP2Sbgs2d7a1SZ","trackName":"Die With A Smile","artists":[{"name":"Lady Gaga"},{"name":"Bruno Mars"}],"displayImageUri":"https://i.scdn.co/image/test1"}},
          {"trackMetadata":{"trackUri":"spotify:track:5vNRhkKd0yEAg8suGBpjeY","trackName":"APT.","artists":[{"name":"ROSÉ"},{"name":"Bruno Mars"}],"displayImageUri":"https://i.scdn.co/image/test2"}}
        ]}
      ]}
    """.trimIndent()
    val chartTracks = OnlineMusicRepository.parseSpotifyChartsResponse(spChartsJson)
    assertEquals(2, chartTracks.size)
    assertEquals("sp_7so0lgd0zP2Sbgs2d7a1SZ", chartTracks[0].id)
    assertEquals("Lady Gaga, Bruno Mars", chartTracks[0].artist)

    val embedHtml = """
      <html><head></head><body>
      <script id="__NEXT_DATA__" type="application/json">{"props":{"pageProps":{"state":{"data":{"entity":{
        "name":"Die With A Smile","title":"Die With A Smile","duration":251667,
        "artists":[{"name":"Lady Gaga"},{"name":"Bruno Mars"}],
        "visualIdentity":{"image":[
          {"url":"https://image-cdn-ak.spotifycdn.com/image/small","maxWidth":64},
          {"url":"https://image-cdn-ak.spotifycdn.com/image/large","maxWidth":640}
        ]}
      }}}}}}</script></body></html>
    """.trimIndent()
    val embedTrack = OnlineMusicRepository.parseSpotifyEmbedTrackHtml(embedHtml, "7so0lgd0zP2Sbgs2d7a1SZ")
    assertEquals("sp_7so0lgd0zP2Sbgs2d7a1SZ", embedTrack?.id)
    assertEquals("Die With A Smile", embedTrack?.title)
    assertEquals("Lady Gaga, Bruno Mars", embedTrack?.artist)
    assertEquals(251_667L, embedTrack?.durationMs)
    assertEquals("https://image-cdn-ak.spotifycdn.com/image/large", embedTrack?.artworkUrl)

    val appleRssJson = """
      {"feed":{"results":[
        {"id":"1828560360","name":"Stuck","artistName":"LANY","artworkUrl100":"https://is1-ssl.mzstatic.com/image/thumb/x/100x100bb.jpg"},
        {"id":"9999","name":"Stuck (Karaoke Version)","artistName":"Karaoke Band","artworkUrl100":"https://is1-ssl.mzstatic.com/image/thumb/y/100x100bb.jpg"}
      ]}}
    """.trimIndent()
    val appleTracks = OnlineMusicRepository.parseAppleRssChartResponse(appleRssJson, genreLabel = "Indonesia Top", limit = 20)
    assertEquals(1, appleTracks.size)
    assertEquals("am_1828560360", appleTracks[0].id)
    assertEquals("https://is1-ssl.mzstatic.com/image/thumb/x/600x600bb.jpg", appleTracks[0].artworkUrl)

    val kuwoJson = """
      {"abslist":[
        {"MUSICRID":"MUSIC_79134500","SONGNAME":"Blinding Lights","ARTIST":"The Weeknd","ALBUM":"After Hours","DURATION":"200","web_albumpic_short":"120/test.jpg","MINFO":"level:ff,bitrate:2000,format:flac,size:20.0Mb"},
        {"MUSICRID":"MUSIC_99999999","SONGNAME":"Blinding Lights (Live Acoustic Cover)","ARTIST":"Cover Act","DURATION":"210","web_albumpic_short":""}
      ]}
    """.trimIndent()
    val kuwoTracks = com.example.data.MusicStreamProviders.parseKuwoSearchResults(kuwoJson, allowVariants = false)
    assertEquals(1, kuwoTracks.size)
    assertEquals("kw_79134500", kuwoTracks[0].id)
    assertEquals(200_000L, kuwoTracks[0].durationMs)

    val biliRoseJson = """
      {"data":{"result":[
        {"bvid":"BV1oVUxzuEcV","title":"ROSE Bruno Mars - APT. (Official Audio)","author":"ROSE_Official","duration":"02:54","pic":"//i0.hdslb.com/rose.jpg"}
      ]}}
    """.trimIndent()
    val biliRose = OnlineMusicRepository.parseAndScoreBilibiliSearch(
      jsonBody = biliRoseJson,
      targetTitle = "APT.",
      targetArtist = "ROSÉ, Bruno Mars",
      expectedDurationMs = 169_917L
    )
    assertEquals(1, biliRose.size)
    assertEquals("bili_BV1oVUxzuEcV", biliRose.first().id)

    val scRoseJson = """
      {"collection":[
        {"id":55501,"title":"APT. - ROSE & Bruno Mars","policy":"ALLOW","duration":170500,"artwork_url":"https://i1.sndcdn.com/rose-large.jpg","user":{"username":"Bruno Mars"},"media":{"transcodings":[{"url":"https://api-v2.soundcloud.com/media/55501/stream/hls","format":{"protocol":"hls","mime_type":"audio/mp4"}}]}}
      ]}
    """.trimIndent()
    val scRose = OnlineMusicRepository.parseAndScoreSoundCloudSearch(
      jsonBody = scRoseJson,
      targetTitle = "APT.",
      targetArtist = "ROSÉ, Bruno Mars",
      expectedDurationMs = 169_917L
    )
    assertEquals(1, scRose.size)
    assertEquals("sc_55501", scRose.first().id)
  }

  @Test
  fun `cookie vault handles __Host- and __Secure- prefixes, auth subdomains, and session downgrade guards`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val vault = CookieVaultManager(context)

    // 1. Auth subdomain routing maps OpenAI auth -> ChatGPT and Anthropic auth -> Claude
    assertEquals("chatgpt", vault.findSiteForUrl("https://auth.openai.com/u/login/identifier")?.id)
    assertEquals("chatgpt", vault.findSiteForUrl("https://chatgpt.com/api/auth/session")?.id)
    assertEquals("claude", vault.findSiteForUrl("https://accounts.anthropic.com/oauth/authorize")?.id)
    assertEquals("claude", vault.findSiteForUrl("https://claude.ai/new")?.id)
    assertEquals(null, vault.findSiteForUrl("https://notchatgpt.com/"))

    // 2. Cookie parsing preserves '=' padding inside JWT/Base64 token values
    val parsed = CookieVaultManager.parseCookiePairs(
      "__Host-next-auth.csrf-token=tok==; __Secure-next-auth.session-token=jwt.abc==; sessionKey=sk-ant-sid01-xyz=="
    )
    assertEquals("tok==", parsed["__Host-next-auth.csrf-token"])
    assertEquals("jwt.abc==", parsed["__Secure-next-auth.session-token"])
    assertEquals("sk-ant-sid01-xyz==", parsed["sessionKey"])

    // 3. RFC 6265bis Set-Cookie formatting: __Host- MUST NOT have Domain=, __Secure- MUST have Secure
    val hostCookies = CookieVaultManager.buildSetCookieStrings(
      originUrl = "https://chatgpt.com",
      apexDomain = "chatgpt.com",
      name = "__Host-next-auth.csrf-token",
      value = "csrf123",
      allowDomainScope = true
    )
    assertEquals(listOf("__Host-next-auth.csrf-token=csrf123; Path=/; Secure"), hostCookies)
    assertTrue(hostCookies.none { it.contains("Domain=", ignoreCase = true) })

    val secureCookies = CookieVaultManager.buildSetCookieStrings(
      originUrl = "https://chatgpt.com",
      apexDomain = "chatgpt.com",
      name = "__Secure-next-auth.session-token",
      value = "sess_tok",
      allowDomainScope = true
    )
    assertEquals(
      listOf("__Secure-next-auth.session-token=sess_tok; Domain=.chatgpt.com; Path=/; Secure"),
      secureCookies
    )

    // 4. Clear strings include Secure & expiry, and omit Domain= for __Host-
    val clearHost = CookieVaultManager.buildClearCookieStrings(
      name = "__Host-next-auth.csrf-token",
      domains = listOf("chatgpt.com"),
      isHttps = true
    )
    assertTrue(clearHost.any { it.contains("Max-Age=0") && it.contains("; Secure") })
    assertTrue(clearHost.none { it.contains("Domain=", ignoreCase = true) })

    val clearSecure = CookieVaultManager.buildClearCookieStrings(
      name = "__Secure-next-auth.session-token",
      domains = listOf("chatgpt.com", "openai.com"),
      isHttps = true
    )
    assertTrue(clearSecure.any { it.contains("Domain=.chatgpt.com") && it.contains("; Secure") })

    // 5. Strong auth cookie detection ignores Cloudflare/CSRF pre-login noise
    assertTrue(!CookieVaultManager.hasStrongSessionCookie("claude", "__cf_bm=abc; cf_clearance=xyz"))
    assertTrue(CookieVaultManager.hasStrongSessionCookie("claude", "__cf_bm=abc; sessionKey=sk-ant-demo"))
    assertTrue(!CookieVaultManager.hasStrongSessionCookie("chatgpt", "__Host-next-auth.csrf-token=abc; oai-did=123"))
    assertTrue(
      CookieVaultManager.hasStrongSessionCookie(
        siteId = "chatgpt",
        combinedHeader = "__Secure-next-auth.session-token.0=part0",
        originCookies = mapOf("https://chatgpt.com" to "__Secure-next-auth.session-token.0=part0")
      )
    )
  }

  @Test
  fun `document studio builds valid rotated PDF and DOCX and removes solid backdrop cleanly`() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val repo = com.example.data.DocumentStudioRepository(context)

    // Create sample 120x80 landscape image (solid white border + red center rectangle)
    val bmp = android.graphics.Bitmap.createBitmap(120, 80, android.graphics.Bitmap.Config.ARGB_8888)
    bmp.eraseColor(android.graphics.Color.WHITE)
    for (y in 20 until 60) {
      for (x in 30 until 90) {
        bmp.setPixel(x, y, android.graphics.Color.RED)
      }
    }
    val imgFile = java.io.File(context.cacheDir, "sample_task_photo.png")
    java.io.FileOutputStream(imgFile).use { fos ->
      bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, fos)
    }

    // Add to draft & rotate +90 deg so landscape 120x80 becomes portrait 80x120
    val added = repo.appendLocalImageFile(imgFile.absolutePath, caption = "Lampiran Tugas")
    assertTrue(added != null)
    repo.updateDraftTitle("Tugas Algoritma")
    repo.updateDraftDescription("Nama: Syrion\nNPM: 2401001")
    repo.rotateDraftPage(added!!.id, 90)
    assertEquals(90, repo.draft.value.pages.first().rotationDegrees)

    // Generate PDF
    val pdfRes = repo.generateDocument(
      title = repo.draft.value.title,
      description = repo.draft.value.description,
      pages = repo.draft.value.pages,
      format = com.example.model.DocumentOutputFormat.PDF
    )
    assertTrue("PDF failed: ${pdfRes.exceptionOrNull()?.stackTraceToString()}", pdfRes.isSuccess)
    val pdfFile = java.io.File(pdfRes.getOrThrow().filePath)
    assertTrue("PDF file empty: ${pdfFile.length()}", pdfFile.exists() && pdfFile.length() > 500L)
    assertEquals("%PDF", pdfFile.readBytes().take(4).toByteArray().toString(Charsets.US_ASCII))

    // Generate DOCX and verify OOXML zip structure & pre-rotated embedded image
    val docRes = repo.generateDocument(
      title = repo.draft.value.title,
      description = repo.draft.value.description,
      pages = repo.draft.value.pages,
      format = com.example.model.DocumentOutputFormat.DOCX
    )
    assertTrue("DOCX failed: ${docRes.exceptionOrNull()?.stackTraceToString()}", docRes.isSuccess)
    val docxFile = java.io.File(docRes.getOrThrow().filePath)
    assertTrue(docxFile.exists() && docxFile.length() > 500L)

    java.util.zip.ZipFile(docxFile).use { zip ->
      val docXml = zip.getInputStream(zip.getEntry("word/document.xml")).bufferedReader().readText()
      assertTrue(docXml.contains("Tugas Algoritma"))
      assertTrue(docXml.contains("NPM: 2401001"))
      val imgBytes = zip.getInputStream(zip.getEntry("word/media/image1.jpg")).readBytes()
      val embeddedBmp = android.graphics.BitmapFactory.decodeByteArray(imgBytes, 0, imgBytes.size)
      // Rotated 90 deg from 120x80 -> portrait 80x120
      assertEquals(80, embeddedBmp.width)
      assertEquals(120, embeddedBmp.height)
    }

    // Background removal preserves center subject pixel alpha=255 and clears corner pixel alpha=0
    val cutout = com.example.data.ImageBackgroundRemover.applyBorderColorBackdropRemoval(bmp, 0.55f)
    assertEquals(0, android.graphics.Color.alpha(cutout.getPixel(2, 2)))
    assertEquals(255, android.graphics.Color.alpha(cutout.getPixel(60, 40)))
  }

  @Test
  fun `deezer and itunes parsers ignore 30s preview urls and rank with fast consensus`() {
    val deezerJson = """
      {"data":[
        {"id":9001,"title":"Die With A Smile","duration":251,"preview":"https://cdns-preview.dzcdn.net/30s.mp3",
         "artist":{"name":"Lady Gaga"},"album":{"title":"Mayhem","cover_xl":"https://e-cdns-images.dzcdn.net/images/cover/1000x1000.jpg"}},
        {"id":9002,"title":"Short Intro","duration":28,"preview":"https://cdns-preview.dzcdn.net/short.mp3",
         "artist":{"name":"Lady Gaga"},"album":{"title":"Intro"}}
      ]}
    """.trimIndent()
    val dzTracks = OnlineMusicRepository.parseDeezerTracksResponse(deezerJson, limit = 10)
    assertEquals(1, dzTracks.size)
    assertEquals("dz_9001", dzTracks[0].id)
    assertEquals("", dzTracks[0].streamUrl)
    assertEquals(251_000L, dzTracks[0].durationMs)

    val itunesJson = """
      {"results":[
        {"wrapperType":"track","trackId":7788,"trackName":"Die With A Smile","artistName":"Lady Gaga & Bruno Mars",
         "collectionName":"Die With A Smile - Single","trackTimeMillis":251667,"previewUrl":"https://audio-ssl.itunes.apple.com/30s.m4a",
         "artworkUrl100":"https://is1-ssl.mzstatic.com/image/thumb/x/100x100bb.jpg","primaryGenreName":"Pop"}
      ]}
    """.trimIndent()
    val itTracks = OnlineMusicRepository.parseItunesSearchResponse(itunesJson, limit = 10)
    assertEquals(1, itTracks.size)
    assertEquals("am_7788", itTracks[0].id)
    assertEquals("", itTracks[0].streamUrl)
    assertEquals("https://is1-ssl.mzstatic.com/image/thumb/x/600x600bb.jpg", itTracks[0].artworkUrl)

    val ranked = OnlineMusicRepository.rankOnlineSearchResults(
      query = "Die With A Smile",
      deezerTracks = dzTracks,
      itunesTracks = itTracks
    )
    assertTrue(ranked.isNotEmpty())
    assertEquals("Die With A Smile", ranked.first().title)
    assertTrue(CookieVaultManager.hasStrongSessionCookie("claude", "lastActiveOrg=org_abc123"))
  }

  @Test
  fun `cookie vault assigns distinct email and account names instead of static webview placeholder`() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val vault = CookieVaultManager(context)

    // 1. Generic placeholder detection catches legacy "ChatGPT Sesi" / "Sesi WebView Aktif"
    assertTrue(CookieVaultManager.isGenericSessionPlaceholder("ChatGPT Sesi", "Sesi WebView Aktif", "ChatGPT"))
    assertTrue(!CookieVaultManager.isGenericSessionPlaceholder("ruangsintaks@gmail.com", "ChatGPT · Akun Terhubung", "ChatGPT"))

    // 2. Cookie identity extractor decodes JWT payloads and GitHub dotcom_user
    val jwtPayload = android.util.Base64.encodeToString(
      """{"email":"ruangsintaks@gmail.com","sub":"user_123"}""".toByteArray(Charsets.UTF_8),
      android.util.Base64.URL_SAFE or android.util.Base64.NO_PADDING or android.util.Base64.NO_WRAP
    )
    val fakeJwt = "eyJhbGciOiJIUzI1NiJ9.$jwtPayload.sig"
    assertEquals(
      "ruangsintaks@gmail.com",
      CookieVaultManager.extractIdentityFromCookies("__Secure-next-auth.session-token=$fakeJwt")
    )
    assertEquals(
      "@Arsyharif006",
      CookieVaultManager.extractIdentityFromCookies("dotcom_user=Arsyharif006; logged_in=yes")
    )
    assertEquals(null, CookieVaultManager.extractIdentityFromCookies("oai-did=abc; email=noreply@example.com"))

    // 3. Different cookie tokens generate distinct 4-char fingerprints
    val fp1 = CookieVaultManager.shortCookieFingerprint("__Secure-next-auth.session-token=token_alpha_1")
    val fp2 = CookieVaultManager.shortCookieFingerprint("__Secure-next-auth.session-token=token_beta_2")
    assertTrue(fp1.length == 4 && fp2.length == 4 && fp1 != fp2)

    // 4. Live account identity detection updates active placeholder session to email and supports rename
    val cm = android.webkit.CookieManager.getInstance()
    cm.setCookie("https://chatgpt.com", "__Secure-next-auth.session-token=tok_account_1; Path=/; Secure")
    cm.flush()
    vault.captureCurrentWebViewCookies("chatgpt", "https://chatgpt.com/")
    val initialSession = vault.sites.value.first { it.id == "chatgpt" }.sessions.first()
    assertTrue(initialSession.displayName != "ChatGPT Sesi")
    assertTrue(initialSession.accountEmail != "Sesi WebView Aktif")

    vault.recordLiveAccountIdentity("chatgpt", "ruangsintaks@gmail.com", "Ruang Sintaks", fromTypedHint = false)
    val updatedSession = vault.sites.value.first { it.id == "chatgpt" }.sessions.first()
    assertEquals("ruangsintaks@gmail.com", updatedSession.displayName)
    assertEquals("Ruang Sintaks · ChatGPT", updatedSession.accountEmail)

    vault.renameSession("chatgpt", updatedSession.id, "GPT Utama", "ruangsintaks@gmail.com")
    val renamedSession = vault.sites.value.first { it.id == "chatgpt" }.sessions.first()
    assertEquals("GPT Utama", renamedSession.displayName)
    assertEquals("ruangsintaks@gmail.com", renamedSession.accountEmail)
  }

  @Test
  fun `music youtube html parsers extract config player stream and search songs without login`() {
    val homeHtml = """
      <html><head><script>
      ytcfg.set({"VISITOR_DATA":"Cgt1234567890abcd","INNERTUBE_API_KEY":"AIzaSyDummyApiKey1234567","INNERTUBE_CLIENT_VERSION":"1.20250601.01.00","STS":20155});
      </script></head></html>
    """.trimIndent()
    val cfg = OnlineMusicRepository.parseYtmConfigFromHtml(homeHtml)
    assertEquals("Cgt1234567890abcd", cfg.visitorData)
    assertEquals("AIzaSyDummyApiKey1234567", cfg.apiKey)
    assertEquals("1.20250601.01.00", cfg.clientVersion)
    assertEquals(20155, cfg.sts)

    // 1) Standard ytInitialPlayerResponse JSON
    val watchHtml = """
      <script>var ytInitialPlayerResponse = {"playabilityStatus":{"status":"OK"},"streamingData":{"adaptiveFormats":[{"mimeType":"audio/mp4; codecs=\"mp4a.40.2\"","bitrate":131072,"url":"https://rr1---sn-abc.googlevideo.com/videoplayback?itag=140"}]}};</script>
    """.trimIndent()
    val watchPlayer = OnlineMusicRepository.parseYoutubePlayerResponseFromHtml(watchHtml)
    assertTrue(watchPlayer != null)
    assertEquals(
      "https://rr1---sn-abc.googlevideo.com/videoplayback?itag=140",
      watchPlayer?.optJSONObject("streamingData")?.optJSONArray("adaptiveFormats")?.optJSONObject(0)?.optString("url")
    )

    // 2) YouTube Music initialData.push('/player', ...) with hex-escaped JS string
    val ytmPushWatchHtml = """
      <script>initialData.push({path: '/player', params: {}, data: '\x7b\x22playabilityStatus\x22:\x7b\x22status\x22:\x22OK\x22\x7d,\x22streamingData\x22:\x7b\x22adaptiveFormats\x22:[\x7b\x22mimeType\x22:\x22audio/webm; codecs=\\\x22opus\\\x22\x22,\x22bitrate\x22:160000,\x22url\x22:\x22https://rr2---sn-xyz.googlevideo.com/videoplayback?itag=251\x22\x7d]\x7d\x7d'});</script>
    """.trimIndent()
    val ytmPushPlayer = OnlineMusicRepository.parseYoutubePlayerResponseFromHtml(ytmPushWatchHtml)
    assertTrue(ytmPushPlayer != null)
    assertEquals(
      "https://rr2---sn-xyz.googlevideo.com/videoplayback?itag=251",
      ytmPushPlayer?.optJSONObject("streamingData")?.optJSONArray("adaptiveFormats")?.optJSONObject(0)?.optString("url")
    )

    // 3) YouTube Music initialData.push('/search', ...) with hex-escaped song list
    val rawSearchJson = """
      {"contents":{"musicResponsiveListItemRenderer":{"playlistItemData":{"videoId":"kPa7bsKwL-c"},"flexColumns":[{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Die With A Smile"}]}}},{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Lady Gaga & Bruno Mars"},{"text":" • "},{"text":"4:11"}]}}}]}}}
    """.trim().replace("\"", "\\x22").replace("{", "\\x7b").replace("}", "\\x7d")
    val searchHtml = """<script>initialData.push({path: '/search', params: {}, data: '$rawSearchJson'});</script>"""
    val parsedSongs = OnlineMusicRepository.parseYoutubeMusicSearchHtml(searchHtml, limit = 10)
    assertEquals(1, parsedSongs.size)
    assertEquals("ytm_kPa7bsKwL-c", parsedSongs[0].id)
    assertEquals("Die With A Smile", parsedSongs[0].title)
    assertEquals("Lady Gaga & Bruno Mars", parsedSongs[0].artist)
    assertEquals(251_000L, parsedSongs[0].durationMs)
  }

  @Test
  fun `kuwo apostrophe parser and bilibili nfkc unicode parenthetical matcher work accurately`() {
    val kuwoApostropheSingle = """
      {'abslist':[
        {'MUSICRID':'MUSIC_405112','SONGNAME':'That\'s So True','ARTIST':'Gracie Abrams','ALBUM':'The Secret of Us','DURATION':'166'}
      ]}
    """.trimIndent()
    val kuwoSingleTracks = com.example.data.MusicStreamProviders.parseKuwoSearchResults(kuwoApostropheSingle)
    assertEquals(1, kuwoSingleTracks.size)
    assertEquals("kw_405112", kuwoSingleTracks[0].id)
    assertEquals("That's So True", kuwoSingleTracks[0].title)

    val kuwoApostropheDouble = """
      {"abslist":[
        {"MUSICRID":"MUSIC_799001","SONGNAME":"As It Was","ARTIST":"Harry Styles","ALBUM":"Harry's House","DURATION":"167"}
      ]}
    """.trimIndent()
    val kuwoDoubleTracks = com.example.data.MusicStreamProviders.parseKuwoSearchResults(kuwoApostropheDouble)
    assertEquals(1, kuwoDoubleTracks.size)
    assertEquals("Harry's House", kuwoDoubleTracks[0].album)

    val biliBoldLutherJson = """
      {"data":{"result":[
        {"bvid":"BV1MAoaYnENF","title":"【𝐇𝐢-𝐑𝐞𝐬】Kendrick Lamar & SZA 《luther》","author":"MusicStudio","duration":"02:59","pic":"//i0.hdslb.com/luther.jpg"}
      ]}}
    """.trimIndent()
    val lutherHits = OnlineMusicRepository.parseAndScoreBilibiliSearch(
      jsonBody = biliBoldLutherJson,
      targetTitle = "luther (with sza)",
      targetArtist = "Kendrick Lamar, SZA",
      expectedDurationMs = 177_598L
    )
    assertEquals(1, lutherHits.size)
    assertEquals("bili_BV1MAoaYnENF", lutherHits.first().id)
  }

  @Test
  fun `bilibili stream request injects range header and deprioritizes akamai mirror`() {
    val biliReq = okhttp3.Request.Builder()
      .url("https://upos-sz-mirrorcosov.bilivideo.com/upgcxcode/demo.m4s?deadline=9999999999")
      .build()
    val enhancedBili = com.example.audio.enhanceStreamRequest(biliReq)
    assertEquals("bytes=0-", enhancedBili.header("Range"))
    assertEquals("https://www.bilibili.com/", enhancedBili.header("Referer"))
    assertEquals("https://www.bilibili.com", enhancedBili.header("Origin"))

    val seekReq = okhttp3.Request.Builder()
      .url("https://upos-sz-mirrorcosov.bilivideo.com/upgcxcode/demo.m4s")
      .header("Range", "bytes=65536-")
      .build()
    val enhancedSeek = com.example.audio.enhanceStreamRequest(seekReq)
    assertEquals("bytes=65536-", enhancedSeek.header("Range"))

    val audiusReq = okhttp3.Request.Builder()
      .url("https://api.audius.co/v1/tracks/7ePby/stream?app_name=Syrion")
      .build()
    val enhancedAudius = com.example.audio.enhanceStreamRequest(audiusReq)
    assertEquals(null, enhancedAudius.header("Range"))

    val ordered = OnlineMusicRepository.prioritizeBilibiliMirrorUrls(
      listOf(
        "https://upos-hz-mirrorakam.akamaized.net/upgcxcode/a.m4s",
        "https://upos-sz-mirrorcosov.bilivideo.com/upgcxcode/a.m4s",
        "https://upos-sz-mirrorhw.bilivideo.com/upgcxcode/a.m4s"
      )
    )
    assertEquals("https://upos-sz-mirrorcosov.bilivideo.com/upgcxcode/a.m4s", ordered.first())
    assertEquals("https://upos-hz-mirrorakam.akamaized.net/upgcxcode/a.m4s", ordered.last())
  }

  @Test
  fun `files hub tab, browser tab switching, and chat contextual prompt work accurately`() {
    val app = ApplicationProvider.getApplicationContext<android.app.Application>()
    val vm = com.example.viewmodel.BunnyViewModel(app)

    // 1. File hub navigation
    vm.navigateTo(com.example.model.AppTab.FILES)
    assertEquals(com.example.model.AppTab.FILES, vm.currentTab.value)
    vm.navigateBack()
    assertEquals(com.example.model.AppTab.HOME, vm.currentTab.value)

    // 2. Multi-tab switching keeps previous site tab intact
    val chatGpt = vm.sites.value.first { it.id == "chatgpt" }
    vm.openSiteInBrowser(chatGpt)
    val tab1Id = vm.activeBrowserTabId.value
    vm.openNewBrowserTab()
    val tab2Id = vm.activeBrowserTabId.value
    assertTrue(tab1Id != tab2Id)
    assertEquals(3, vm.browserTabs.value.size)
    vm.switchBrowserTab(tab1Id)
    assertEquals(tab1Id, vm.activeBrowserTabId.value)
    assertEquals("chatgpt", vm.activeSite.value?.id)

    // 3. Text-only contextual prompt includes browser page & music context cleanly
    val aiRepo = com.example.ai.ChatAiRepository()
    val builtPrompt = aiRepo.buildContextualPrompt(
      userPrompt = "Carikan lagu chill yang mirip",
      libraryTracks = listOf(
        com.example.model.MusicTrack(
          id = "lib_1",
          title = "Mangu",
          artist = "Fourtwnty",
          genre = "Indie"
        )
      ),
      playlists = emptyList(),
      currentTrack = null,
      pageContext = com.example.model.BrowserPageContext(
        title = "Syrion Docs",
        url = "https://syrion.id/docs",
        textSnippet = "Dokumentasi resmi aplikasi Syrion."
      )
    )
    assertTrue(builtPrompt.contains("Syrion Docs"))
    assertTrue(builtPrompt.contains("Mangu - Fourtwnty"))
    assertTrue(builtPrompt.contains("Carikan lagu chill yang mirip"))
  }

  @Test
  fun `document studio reorderDraftPage rearranges shared photo order cleanly`() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val repo = com.example.data.DocumentStudioRepository(context)
    val bmp = android.graphics.Bitmap.createBitmap(40, 40, android.graphics.Bitmap.Config.ARGB_8888)
    bmp.eraseColor(android.graphics.Color.BLUE)

    val img1 = java.io.File(context.cacheDir, "order_1.png")
    val img2 = java.io.File(context.cacheDir, "order_2.png")
    val img3 = java.io.File(context.cacheDir, "order_3.png")
    listOf(img1, img2, img3).forEach { f ->
      java.io.FileOutputStream(f).use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 90, it) }
    }

    val p1 = repo.appendLocalImageFile(img1.absolutePath, "Satu")!!
    val p2 = repo.appendLocalImageFile(img2.absolutePath, "Dua")!!
    val p3 = repo.appendLocalImageFile(img3.absolutePath, "Tiga")!!
    assertEquals(listOf(p1.id, p2.id, p3.id), repo.draft.value.pages.map { it.id })

    // Move photo #3 (index 2) into position #1 (index 0)
    repo.reorderDraftPage(2, 0)
    assertEquals(listOf(p3.id, p1.id, p2.id), repo.draft.value.pages.map { it.id })

    // Out-of-bounds reorder is safely ignored
    repo.reorderDraftPage(-1, 2)
    repo.reorderDraftPage(0, 99)
    assertEquals(listOf(p3.id, p1.id, p2.id), repo.draft.value.pages.map { it.id })
  }

  @Test
  fun `expanded music platform parsers handle tidal hosts kuwo mobi vip filter archive audio and ranking`() {
    // 1. Tidal dynamic instances JSON parser
    val instancesJson = """
      {
        "api": ["https://triton.squid.wtf/", "https://wolf.qqdl.site", "http://insecure.example.com"],
        "streaming": ["https://wolf.qqdl.site/", "https://eu-central.monochrome.tf/"]
      }
    """.trimIndent()
    val tidalHosts = MusicStreamProviders.parseTidalInstancesJson(instancesJson)
    assertEquals(
      listOf("https://triton.squid.wtf", "https://wolf.qqdl.site", "https://eu-central.monochrome.tf"),
      tidalHosts
    )

    // 2. Kuwo mobi play parser accepts full songs and rejects <= 44s VIP snippets
    val kuwoFullJson = """{"code":200,"data":{"duration":205,"url":"https://sycdn.kuwo.cn/full_track.mp3"}}"""
    val kuwoVipSnippetJson = """{"code":200,"data":{"duration":11,"url":"https://sycdn.kuwo.cn/vip_preview.mp3"}}"""
    assertEquals("https://sycdn.kuwo.cn/full_track.mp3", MusicStreamProviders.parseKuwoMobiPlayUrl(kuwoFullJson))
    assertNull(MusicStreamProviders.parseKuwoMobiPlayUrl(kuwoVipSnippetJson))

    // 3. Internet Archive search & files parser filters non-originals, short previews, and encodes URLs
    val archiveSearchJson = """
      {"response":{"docs":[
        {"identifier":"blinding-lights-session","title":"Blinding Lights","creator":["The Weeknd"]},
        {"identifier":"blinding-lights-karaoke","title":"Blinding Lights (Karaoke Version)","creator":"Cover Band"}
      ]}}
    """.trimIndent()
    val archiveTracks = MusicStreamProviders.parseArchiveOrgSearchResponse(archiveSearchJson, allowVariants = false)
    assertEquals(1, archiveTracks.size)
    assertEquals("ia_blinding-lights-session", archiveTracks.first().id)
    assertEquals("The Weeknd", archiveTracks.first().artist)

    val archiveFilesJson = """
      {"result":[
        {"name":"preview_clip.mp3","size":"200000","length":"28.0"},
        {"name":"mix_hour.mp3","size":"40000000","length":"3600.0"},
        {"name":"Blinding Lights Official.m4a","size":"5400000","length":"200.5"}
      ]}
    """.trimIndent()
    val resolvedArchive = MusicStreamProviders.parseArchiveOrgFilesResponse(
      jsonBody = archiveFilesJson,
      identifier = "blinding-lights-session",
      targetTitle = "Blinding Lights",
      expectedDurationMs = 200_000L
    )
    assertEquals(
      "https://archive.org/download/blinding-lights-session/Blinding%20Lights%20Official.m4a",
      resolvedArchive?.first
    )
    assertEquals(200_500L, resolvedArchive?.second)

    // 4. Multi-platform ranking surfaces archiveTracks and deduplicates same-song hits in favor of Kuwo
    val archiveOnlyRanked = OnlineMusicRepository.rankOnlineSearchResults(
      query = "Blinding Lights",
      archiveTracks = archiveTracks
    )
    assertTrue(archiveOnlyRanked.any { it.id == "ia_blinding-lights-session" })

    val kuwoTrack = com.example.model.MusicTrack(
      id = "kw_9988",
      title = "Blinding Lights",
      artist = "The Weeknd",
      durationMs = 200_000L
    )
    val rankedMerged = OnlineMusicRepository.rankOnlineSearchResults(
      query = "Blinding Lights",
      kuwoTracks = listOf(kuwoTrack),
      archiveTracks = archiveTracks
    )
    assertEquals(1, rankedMerged.size)
    assertEquals("kw_9988", rankedMerged.first().id)
  }

  @Test
  fun `syrion dynamic island renders top capsule with wake badge and transcript`() {
    composeTestRule.mainClock.autoAdvance = false
    composeTestRule.setContent {
      SyrionDynamicIsland(
        voiceState = VoiceAssistantUiState(
          isAwaitingCommand = true,
          statusBadge = "Syrion siap · Mendengarkan...",
          lastHeardText = "putar lagu satu bulan"
        )
      )
    }
    composeTestRule.mainClock.advanceTimeBy(120L)
    composeTestRule.onNodeWithTag("syrion_dynamic_island").assertIsDisplayed()
    composeTestRule.onNodeWithText("Syrion siap · Mendengarkan...").assertIsDisplayed()
    composeTestRule.onNodeWithText("putar lagu satu bulan").assertIsDisplayed()
  }

  @Test
  fun `watch repository exposes lk21 nontondrama samehadaku komiku plugins and parses catalogs`() {
    val repo = com.example.data.WatchDiscoveryRepository()
    assertEquals(listOf("lk21", "nontondrama", "samehadaku", "komiku"), repo.plugins.map { it.id })
    assertEquals("https://tv14.lk21official.cc/", repo.plugins[0].baseUrl)
    assertEquals("https://tv1.nontondrama.vip/", repo.plugins[1].baseUrl)
    assertEquals("https://samehadaku.li/", repo.plugins[2].baseUrl)
    assertEquals("https://komiku.org/", repo.plugins[3].baseUrl)
    assertEquals(
      "https://samehadaku.li/?s=naruto",
      repo.plugins[2].browseUrl("Terbaru", "naruto")
    )

    val samehadakuHtml = """
      <article class="bs">
        <div class="bsx">
          <a href="https://samehadaku.li/solo-leveling-ep-12/" title="Solo Leveling Episode 12 Sub Indo">
            <div class="typez TV">TV</div>
            <span class="epx">Ep 12</span>
            <img src="https://i0.wp.com/samehadaku.li/poster.jpg" />
          </a>
        </div>
      </article>
    """.trimIndent()
    val shItems = com.example.data.WatchDiscoveryRepository.parseSamehadakuHtml(samehadakuHtml)
    assertEquals(1, shItems.size)
    assertEquals("Solo Leveling Episode 12 Sub Indo", shItems[0].title)
    assertEquals("TV · Ep 12", shItems[0].subtitle)
    assertEquals("https://samehadaku.li/solo-leveling-ep-12/", shItems[0].detailUrl)

    val komikuHtml = """
      <article class="ls4">
        <div class="ls4v">
          <a href="/manga/ao-ashi/">
            <img class="lazy" src="/asset/img/lazy.jpg" data-src="https://thumbnail.komiku.to/ao-ashi.jpg">
          </a>
        </div>
        <div class="ls4j">
          <h4><a href="/manga/ao-ashi/">Ao Ashi</a></h4>
          <span class="ls4s">Drama · 41,237 views</span>
        </div>
      </article>
    """.trimIndent()
    val komikuItems = com.example.data.WatchDiscoveryRepository.parseKomikuHtml(komikuHtml)
    assertEquals(1, komikuItems.size)
    assertEquals("Ao Ashi", komikuItems[0].title)
    assertEquals("https://komiku.org/manga/ao-ashi/", komikuItems[0].detailUrl)
    assertEquals("https://thumbnail.komiku.to/ao-ashi.jpg", komikuItems[0].posterUrl)
  }

  @Test
  fun `music repository and library screen support multi-select deletion and playlist cleanup`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val musicRepo = OnlineMusicRepository(context)
    val t1 = com.example.model.MusicTrack(id = "del_1", title = "Satu", artist = "Artis A")
    val t2 = com.example.model.MusicTrack(id = "del_2", title = "Dua", artist = "Artis B")
    val t3 = com.example.model.MusicTrack(id = "keep_3", title = "Tiga", artist = "Artis C")
    musicRepo.addOrUpdateTrack(t3)
    musicRepo.addOrUpdateTrack(t2)
    musicRepo.addOrUpdateTrack(t1)
    musicRepo.createPlaylist("Mix")
    val plId = musicRepo.playlists.value.first().id
    musicRepo.toggleTrackInPlaylist(plId, "del_1")
    musicRepo.toggleTrackInPlaylist(plId, "keep_3")

    val removedCount = musicRepo.removeTracksFromLibrary(setOf("del_1", "del_2"))
    assertEquals(2, removedCount)
    assertEquals(listOf("keep_3"), musicRepo.libraryTracks.value.map { it.id })
    assertEquals(listOf("keep_3"), musicRepo.playlists.value.first().trackIds)

    val reloaded = OnlineMusicRepository(context)
    assertEquals(listOf("keep_3"), reloaded.libraryTracks.value.map { it.id })
  }

  @Test
  fun `chat repository extracts readable text from docx pptx and txt attachments`() {
    val context = ApplicationProvider.getApplicationContext<Context>()

    // 1. Create valid DOCX zip with word/document.xml
    val docxFile = java.io.File(context.cacheDir, "materi_kuliah.docx")
    java.util.zip.ZipOutputStream(java.io.FileOutputStream(docxFile)).use { zos ->
      zos.putNextEntry(java.util.zip.ZipEntry("word/document.xml"))
      val xml = """
        <w:document><w:body>
          <w:p><w:r><w:t>Ringkasan Algoritma</w:t></w:r></w:p>
          <w:p><w:r><w:t>Kompleksitas O(n log n)</w:t></w:r></w:p>
        </w:body></w:document>
      """.trimIndent()
      zos.write(xml.toByteArray(Charsets.UTF_8))
      zos.closeEntry()
    }
    val docxText = com.example.ai.ChatAiRepository.extractDocumentText(
      file = docxFile,
      mimeType = "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
      displayName = "materi_kuliah.docx"
    )
    assertTrue(docxText.contains("Ringkasan Algoritma"))
    assertTrue(docxText.contains("Kompleksitas O(n log n)"))

    // 2. Create valid PPTX zip with slide1.xml & slide2.xml
    val pptxFile = java.io.File(context.cacheDir, "presentasi.pptx")
    java.util.zip.ZipOutputStream(java.io.FileOutputStream(pptxFile)).use { zos ->
      zos.putNextEntry(java.util.zip.ZipEntry("ppt/slides/slide1.xml"))
      zos.write("""<p:sld><a:p><a:t>Judul Presentasi Syrion</a:t></a:p></p:sld>""".toByteArray(Charsets.UTF_8))
      zos.closeEntry()
      zos.putNextEntry(java.util.zip.ZipEntry("ppt/slides/slide2.xml"))
      zos.write("""<p:sld><a:p><a:t>Poin Kedua Analisis</a:t></a:p></p:sld>""".toByteArray(Charsets.UTF_8))
      zos.closeEntry()
    }
    val pptxText = com.example.ai.ChatAiRepository.extractDocumentText(
      file = pptxFile,
      mimeType = "application/vnd.openxmlformats-officedocument.presentationml.presentation",
      displayName = "presentasi.pptx"
    )
    assertTrue(pptxText.contains("[Slide 1]"))
    assertTrue(pptxText.contains("Judul Presentasi Syrion"))
    assertTrue(pptxText.contains("[Slide 2]"))
    assertTrue(pptxText.contains("Poin Kedua Analisis"))

    // 3. Verify ChatAiRepository contextual prompt handles text prompt cleanly
    val aiRepo = com.example.ai.ChatAiRepository()
    val prompt = aiRepo.buildContextualPrompt(
      userPrompt = "Ringkas materi algoritma",
      libraryTracks = emptyList(),
      playlists = emptyList(),
      currentTrack = null,
      pageContext = com.example.model.BrowserPageContext(
        title = "materi_kuliah.docx",
        url = "https://local/materi",
        textSnippet = docxText
      )
    )
    assertTrue(prompt.contains("materi_kuliah.docx"))
    assertTrue(prompt.contains("Ringkas materi algoritma"))
  }

  @Test
  fun `unified syrion offline models, gemma4 gemma3 formats, personalization, music search, toggle off, and markdown tables work accurately`(): Unit = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()

    // 1. Unified 6 Syrion offline models replace all legacy model IDs cleanly
    assertEquals(6, com.example.ai.SUPPORTED_AI_MODELS.size)
    assertEquals(
      listOf(
        "syrion-q-3.5-0.8b",
        "syrion-g-3-1b",
        "syrion-l-3.2-1b",
        "syrion-l-3.2-3b",
        "syrion-q-3.5-4b",
        "syrion-g-4-e2b"
      ),
      com.example.ai.SUPPORTED_AI_MODELS.map { it.modelId }
    )
    assertTrue(com.example.ai.SUPPORTED_AI_MODELS.all { it.label.startsWith("Syrion ") && !it.label.contains("Instruct", ignoreCase = true) })

    assertEquals(com.example.ai.DEFAULT_OFFLINE_QWEN_MODEL_ID, com.example.ai.normalizeAiModelId("gemini-4-hydrogen"))
    assertEquals(com.example.ai.DEFAULT_OFFLINE_QWEN_MODEL_ID, com.example.ai.normalizeAiModelId("qwen2.5-0.5b-instruct-q4_k_m"))
    assertEquals(com.example.ai.DEFAULT_OFFLINE_QWEN_MODEL_ID, com.example.ai.normalizeAiModelId(null))
    assertEquals("syrion-g-4-e2b", com.example.ai.normalizeAiModelId("syrion-g-4-e2b"))

    val prefsRepo = AppPreferencesRepository(context)
    prefsRepo.setSelectedAiModel("gemini-3.5-flash-lite")
    assertEquals(com.example.ai.DEFAULT_OFFLINE_QWEN_MODEL_ID, prefsRepo.preferencesFlow.first().selectedAiModelId)

    // 2. OfflineModelManager validates GGUF magic header & deletes cleanly
    val manager = com.example.ai.OfflineModelManager(context)
    val modelFile = manager.modelFileFor("syrion-q-3.5-0.8b")
    modelFile.parentFile?.mkdirs()
    modelFile.writeText("NOT_A_GGUF_FILE_JUST_HTML_404_PAGE_PADDING_FOR_LENGTH_CHECK_1234567890")
    assertTrue(!com.example.ai.OfflineModelManager.isValidGgufFile(modelFile))
    assertNull(manager.resolveReadyModelFile("syrion-q-3.5-0.8b"))

    com.example.ai.OfflineModelManager.writeMockGgufHeaderForTest(modelFile)
    assertTrue(com.example.ai.OfflineModelManager.isValidGgufFile(modelFile))
    manager.refreshStates()
    assertEquals(
      com.example.model.OfflineModelStatus.READY,
      manager.modelStates.value["syrion-q-3.5-0.8b"]?.status
    )

    assertTrue(manager.deleteModel("syrion-q-3.5-0.8b"))
    assertNull(manager.resolveReadyModelFile("syrion-q-3.5-0.8b"))

    // 3. Prompt formats: Qwen 3.5, Llama 3.2, Gemma 3, and Gemma 4 + special token stripping
    val llamaCfg = org.codeshipping.llamakotlin.LlamaConfig(contextSize = 3072, maxTokens = 512)
    assertEquals(3072, llamaCfg.contextSize)
    val repo = com.example.ai.ChatAiRepository(manager)

    val qwen35Spec = com.example.ai.findAiModelSpec("syrion-q-3.5-0.8b")
    val qwenPrompt = com.example.ai.ChatAiRepository.buildPromptForSpec(
      spec = qwen35Spec,
      systemPrompt = repo.systemPromptForModel(qwen35Spec.modelId),
      history = listOf(com.example.model.ChatMessage(id = "u1", isUser = true, text = "Halo")),
      currentUserTurn = "Rekomen lagu chill"
    )
    assertTrue(qwenPrompt.contains("<|im_start|>system"))
    assertTrue(qwenPrompt.contains("<|im_start|>user\nRekomen lagu chill /no_think"))
    assertTrue(qwenPrompt.endsWith("<|im_start|>assistant\n<think>\n\n</think>\n\n"))

    val llamaSpec = com.example.ai.findAiModelSpec("syrion-l-3.2-3b")
    val llamaPrompt = com.example.ai.ChatAiRepository.buildPromptForSpec(
      spec = llamaSpec,
      systemPrompt = repo.systemPromptForModel(llamaSpec.modelId),
      history = listOf(com.example.model.ChatMessage(id = "u1", isUser = true, text = "Halo")),
      currentUserTurn = "Jelaskan AI"
    )
    assertTrue(llamaPrompt.startsWith("<|start_header_id|>system<|end_header_id|>"))
    assertTrue(llamaPrompt.contains("<|start_header_id|>user<|end_header_id|>\n\nJelaskan AI<|eot_id|>"))
    assertTrue(llamaPrompt.endsWith("<|start_header_id|>assistant<|end_header_id|>\n\n"))

    val gemma3Spec = com.example.ai.findAiModelSpec("syrion-g-3-1b")
    val gemma3Prompt = com.example.ai.ChatAiRepository.buildPromptForSpec(
      spec = gemma3Spec,
      systemPrompt = repo.systemPromptForModel(gemma3Spec.modelId),
      history = emptyList(),
      currentUserTurn = "Apa kabar?"
    )
    assertTrue(gemma3Prompt.startsWith("<start_of_turn>user\n[Instruksi Sistem]"))
    assertTrue(gemma3Prompt.contains("Apa kabar?<end_of_turn>"))
    assertTrue(gemma3Prompt.endsWith("<start_of_turn>model\n"))

    val gemma4Spec = com.example.ai.findAiModelSpec("syrion-g-4-e2b")
    val gemma4Prompt = com.example.ai.ChatAiRepository.buildPromptForSpec(
      spec = gemma4Spec,
      systemPrompt = repo.systemPromptForModel(gemma4Spec.modelId),
      history = emptyList(),
      currentUserTurn = "Siapa pengembangnya?"
    )
    assertTrue(gemma4Prompt.startsWith("<|turn>user\n[Instruksi Sistem]"))
    assertTrue(gemma4Prompt.contains("Siapa pengembangnya?<turn|>"))
    assertTrue(gemma4Prompt.endsWith("<|turn>model\n"))

    // 4. Personalization identity & developer attribution
    val sysPrompt = repo.systemPromptForModel("syrion-g-3-1b")
    assertTrue(sysPrompt.contains("Syrion G 3-1B"))
    assertTrue(sysPrompt.contains("Muhammad Arya Ramadhan"))
    assertTrue(sysPrompt.contains("RuangSintaks Indonesia"))

    val cleanedReply = repo.stripSongTagsForDisplay(
      rawText = "<|channel>thought\ncek dulu<channel|><think>berpikir...</think>\nHalo dari Syrion!<|eot_id|><end_of_turn><turn|>\n[[SONG: Another Life | Motionless In White]]",
      isStreaming = false
    )
    assertEquals("Halo dari Syrion!", cleanedReply)

    // 5. Voice & chat music search heuristic
    val onlineSearch = com.example.assistant.VoiceCommandParser.parseHeuristicMusicSearchCommand("carikan lagu Another Life")
    assertNotNull(onlineSearch)
    assertEquals("Another Life", onlineSearch!!.query)
    assertFalse(onlineSearch.preferLibraryOnly)

    val libSearch = com.example.assistant.VoiceCommandParser.parseHeuristicMusicSearchCommand("cari lagu Mangu di library")
    assertNotNull(libSearch)
    assertEquals("Mangu", libSearch!!.query)
    assertTrue(libSearch.preferLibraryOnly)

    // 6. Markdown table & stray symbol formatting
    val rawMd = """
      ### Daftar Model
      Berikut perbandingannya // silakan cek:
      | Model | RAM |
      | --- | --- |
      | **Syrion Q 3.5-0.8B** | 2GB+ |
      | Syrion G 4-E2B | 8GB+ |
      - Cepat & `offline`
    """.trimIndent()
    val blocks = com.example.ui.components.AiMarkdownFormatter.parseBlocks(rawMd)
    assertTrue(blocks.any { it is com.example.ui.components.AiChatBlock.Heading && it.text == "Daftar Model" })
    val tableBlock = blocks.filterIsInstance<com.example.ui.components.AiChatBlock.Table>().firstOrNull()
    assertNotNull(tableBlock)
    assertEquals(listOf("Model", "RAM"), tableBlock!!.headers)
    assertEquals(2, tableBlock.rows.size)
    assertEquals("Syrion Q 3.5-0.8B", tableBlock.rows[0][0].replace("**", ""))

    // 7. ChatAiScreen renders disabled banner when aiEngineEnabled = false
    composeTestRule.setContent {
      com.example.ui.screens.ChatAiScreen(
        messages = emptyList(),
        activeModelId = "syrion-q-3.5-0.8b",
        activeModelState = com.example.model.OfflineModelState(
          modelId = "syrion-q-3.5-0.8b",
          status = com.example.model.OfflineModelStatus.READY,
          totalBytes = 560_988_160L
        ),
        aiEngineEnabled = false,
        isGenerating = false,
        errorMessage = null,
        activePageContext = null,
        playback = com.example.audio.AudioPlaybackState(),
        libraryCount = 0,
        wakeWordEnabled = false,
        onBack = {},
        onSendMessage = {},
        onClearChat = {},
        onClearPageContext = {},
        onOpenModelPicker = {},
        onEnableAiEngine = {},
        onPauseWakeWordForStt = {},
        onPlayAiTrack = { _, _ -> },
        onPlayAllAiTracks = {},
        onAddAiTrackToLibrary = {},
        onOpenNowPlaying = {},
        onTogglePlayPause = {},
        onPreviousTrack = {},
        onNextTrack = {}
      )
    }
    composeTestRule.onNodeWithTag("chat_ai_disabled_banner").assertIsDisplayed()
    composeTestRule.onNodeWithTag("chat_enable_ai_button").assertIsDisplayed()

    // 8. BunnyViewModel blocks chat prompts when aiEngineEnabled is turned OFF
    val app = ApplicationProvider.getApplicationContext<android.app.Application>()
    val vm = com.example.viewmodel.BunnyViewModel(app)
    vm.setAiEngineEnabled(false)
    var tries = 0
    while (vm.preferences.value.aiEngineEnabled && tries < 60) {
      org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
      Thread.sleep(25)
      tries++
    }
    org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
    assertFalse(vm.preferences.value.aiEngineEnabled)
    val initialMsgCount = vm.chatMessages.value.size
    vm.sendChatMessage("Halo tes offline")
    assertEquals(initialMsgCount, vm.chatMessages.value.size)
    assertFalse(vm.isChatGenerating.value)
  }

  @Test
  fun `alarm, timer, maps, active screen context, element click, and screenshot commands parse accurately`() {
    // 1. Set Alarm
    val sahurAlarm = com.example.assistant.VoiceCommandParser.parseHeuristicDeviceCommand(
      "Set alarm jam 5 pagi besok label Sahur"
    )
    assertEquals(com.example.assistant.DeviceActionType.SET_ALARM, sahurAlarm?.actionType)
    assertEquals(5, sahurAlarm?.alarmHour)
    assertEquals(0, sahurAlarm?.alarmMinutes)
    assertEquals("Sahur", sahurAlarm?.alarmLabel)
    assertTrue(sahurAlarm?.alarmDays?.isEmpty() == true)

    val sleepAlarm = com.example.assistant.VoiceCommandParser.parseHeuristicDeviceCommand(
      "Pasang alarm tidur jam 22.30 tiap hari kerja"
    )
    assertEquals(com.example.assistant.DeviceActionType.SET_ALARM, sleepAlarm?.actionType)
    assertEquals(22, sleepAlarm?.alarmHour)
    assertEquals(30, sleepAlarm?.alarmMinutes)
    assertEquals("Tidur", sleepAlarm?.alarmLabel)
    assertEquals(
      listOf(
        java.util.Calendar.MONDAY,
        java.util.Calendar.TUESDAY,
        java.util.Calendar.WEDNESDAY,
        java.util.Calendar.THURSDAY,
        java.util.Calendar.FRIDAY
      ),
      sleepAlarm?.alarmDays
    )

    // 2. Quick Timer
    val noodleTimer = com.example.assistant.VoiceCommandParser.parseHeuristicDeviceCommand(
      "Set timer 15 menit buat masak mie"
    )
    assertEquals(com.example.assistant.DeviceActionType.SET_TIMER, noodleTimer?.actionType)
    assertEquals(900, noodleTimer?.timerSeconds)
    assertEquals("Masak mie", noodleTimer?.alarmLabel)

    val studyTimer = com.example.assistant.VoiceCommandParser.parseHeuristicDeviceCommand(
      "Hitung mundur 25 menit buat belajar"
    )
    assertEquals(com.example.assistant.DeviceActionType.SET_TIMER, studyTimer?.actionType)
    assertEquals(1500, studyTimer?.timerSeconds)
    assertEquals("Belajar", studyTimer?.alarmLabel)

    // 3. Show / Dismiss Alarm
    val showAlarms = com.example.assistant.VoiceCommandParser.parseHeuristicDeviceCommand("Buka daftar alarm")
    assertEquals(com.example.assistant.DeviceActionType.SHOW_ALARMS, showAlarms?.actionType)

    val dismissAlarm = com.example.assistant.VoiceCommandParser.parseHeuristicDeviceCommand("Matikan alarm terdekat")
    assertEquals(com.example.assistant.DeviceActionType.DISMISS_ALARM, dismissAlarm?.actionType)
    assertEquals("", dismissAlarm?.alarmLabel)

    // 4. Google Maps navigation & nearby search
    val navCampus = com.example.assistant.VoiceCommandParser.parseHeuristicDeviceCommand("Arahkan ke kampus")
    assertEquals(com.example.assistant.DeviceActionType.NAVIGATE_MAPS, navCampus?.actionType)
    assertFalse(navCampus!!.mapsSearchOnly)
    assertEquals("kampus", navCampus.searchQuery)

    val searchSpbu = com.example.assistant.VoiceCommandParser.parseHeuristicDeviceCommand("Cari SPBU terdekat di Maps")
    assertEquals(com.example.assistant.DeviceActionType.NAVIGATE_MAPS, searchSpbu?.actionType)
    assertTrue(searchSpbu!!.mapsSearchOnly)
    assertEquals("SPBU terdekat", searchSpbu.searchQuery)

    val routeHome = com.example.assistant.VoiceCommandParser.parseHeuristicDeviceCommand("Buka rute pulang ke rumah")
    assertEquals(com.example.assistant.DeviceActionType.NAVIGATE_MAPS, routeHome?.actionType)
    assertFalse(routeHome!!.mapsSearchOnly)
    assertEquals("rumah", routeHome.searchQuery)

    // 5. Contextual active screen reading / summarizing / translating + clicking buttons
    val readScreen = com.example.assistant.VoiceCommandParser.parseHeuristicDeviceCommand(
      "Baca chat/artikel yang lagi kubuka lalu ringkas"
    )
    assertEquals(com.example.assistant.DeviceActionType.CAPTURE_SCREEN_CONTEXT, readScreen?.actionType)

    val translatePost = com.example.assistant.VoiceCommandParser.parseHeuristicDeviceCommand(
      "Terjemahkan postingan di layar ini"
    )
    assertEquals(com.example.assistant.DeviceActionType.CAPTURE_SCREEN_CONTEXT, translatePost?.actionType)

    val clickCheckout = com.example.assistant.VoiceCommandParser.parseHeuristicDeviceCommand("Klik tombol Checkout")
    assertEquals(com.example.assistant.DeviceActionType.CLICK_SCREEN_ELEMENT, clickCheckout?.actionType)
    assertEquals("Checkout", clickCheckout?.screenTargetText)

    val clickDownload = com.example.assistant.VoiceCommandParser.parseHeuristicDeviceCommand("Klik Download")
    assertEquals(com.example.assistant.DeviceActionType.CLICK_SCREEN_ELEMENT, clickDownload?.actionType)
    assertEquals("Download", clickDownload?.screenTargetText)

    // 6. System Screenshot
    val takeScreenshot = com.example.assistant.VoiceCommandParser.parseHeuristicDeviceCommand("Ambil screenshot layar ini")
    assertEquals(com.example.assistant.DeviceActionType.TAKE_SCREENSHOT, takeScreenshot?.actionType)

    // 7. AI [[ACTION:...]] extraction for new action types
    val aiActionsRaw = """
      Siap!
      [[ACTION: {"action":"set_alarm","hour":5,"minutes":30,"label":"Olahraga"}]]
      [[ACTION: {"action":"set_timer","seconds":600,"label":"Kopi"}]]
      [[ACTION: {"action":"maps_navigate","search":"Stasiun Gambir","searchOnly":false}]]
      [[ACTION: {"action":"take_screenshot"}]]
    """.trimIndent()
    val extracted = com.example.assistant.VoiceCommandParser.extractDeviceActionsFromAi(aiActionsRaw)
    assertEquals(4, extracted.size)
    assertEquals(com.example.assistant.DeviceActionType.SET_ALARM, extracted[0].actionType)
    assertEquals(5, extracted[0].alarmHour)
    assertEquals(30, extracted[0].alarmMinutes)
    assertEquals("Olahraga", extracted[0].alarmLabel)
    assertEquals(com.example.assistant.DeviceActionType.SET_TIMER, extracted[1].actionType)
    assertEquals(600, extracted[1].timerSeconds)
    assertEquals(com.example.assistant.DeviceActionType.NAVIGATE_MAPS, extracted[2].actionType)
    assertEquals("Stasiun Gambir", extracted[2].searchQuery)
    assertEquals(com.example.assistant.DeviceActionType.TAKE_SCREENSHOT, extracted[3].actionType)

    // 8. DeviceAppLauncher cleanly requests Accessibility setup for screenshot/click when service inactive
    val context = ApplicationProvider.getApplicationContext<Context>()
    val ssResult = com.example.assistant.DeviceAppLauncher.executeDeviceCommand(context, takeScreenshot!!)
    assertFalse(ssResult.launched)
    assertTrue(ssResult.needsAccessibilitySetup)
  }

  @Test
  fun `app control categories, daily limits, next-day locks, launcher blocking, and UI work accurately`() {
    val openControl = com.example.assistant.VoiceCommandParser.parseHeuristicDeviceCommand("Buka kontrol aplikasi")
    assertEquals(com.example.assistant.DeviceActionType.OPEN_APP_CONTROL, openControl?.actionType)

    val lockTomorrow = com.example.assistant.VoiceCommandParser.parseHeuristicDeviceCommand(
      "Kunci WhatsApp sampai besok jam 8"
    )
    assertEquals(com.example.assistant.DeviceActionType.LOCK_APP, lockTomorrow?.actionType)
    assertEquals("WhatsApp", lockTomorrow?.appQuery)
    assertEquals(8, lockTomorrow?.alarmHour)
    assertEquals(0, lockTomorrow?.alarmMinutes)

    val lockHours = com.example.assistant.VoiceCommandParser.parseHeuristicDeviceCommand("Kunci TikTok 3 jam")
    assertEquals(com.example.assistant.DeviceActionType.LOCK_APP, lockHours?.actionType)
    assertEquals("TikTok", lockHours?.appQuery)
    assertEquals(3 * 3600, lockHours?.timerSeconds)

    val unlockWa = com.example.assistant.VoiceCommandParser.parseHeuristicDeviceCommand("Buka kunci WhatsApp")
    assertEquals(com.example.assistant.DeviceActionType.UNLOCK_APP, unlockWa?.actionType)
    assertEquals("WhatsApp", unlockWa?.appQuery)

    val context = ApplicationProvider.getApplicationContext<Context>()
    // Register a mock launcher entry for WhatsApp in Robolectric PackageManager
    val waIntent = android.content.Intent(android.content.Intent.ACTION_MAIN).apply {
      addCategory(android.content.Intent.CATEGORY_LAUNCHER)
    }
    val waResolve = android.content.pm.ResolveInfo().apply {
      activityInfo = android.content.pm.ActivityInfo().apply {
        packageName = "com.whatsapp"
        name = "com.whatsapp.Main"
        nonLocalizedLabel = "WhatsApp"
      }
      nonLocalizedLabel = "WhatsApp"
    }
    org.robolectric.Shadows.shadowOf(context.packageManager).addResolveInfoForIntent(waIntent, waResolve)

    val repo = com.example.data.AppControlRepository.get(context)
    repo.assignAppCategory("com.whatsapp", "WhatsApp", com.example.model.AppControlCategory.SOCIAL)
    repo.assignAppCategory("com.instagram.android", "Instagram", com.example.model.AppControlCategory.SOCIAL)

    val now = java.util.Calendar.getInstance().apply {
      set(2026, java.util.Calendar.MARCH, 10, 14, 0, 0)
      set(java.util.Calendar.MILLISECOND, 0)
    }.timeInMillis

    // Category SOCIAL daily limit = 60 minutes, unlocks tomorrow at 07:00
    repo.setCategoryRule(com.example.model.AppControlCategory.SOCIAL, dailyLimitMinutes = 60, unlockHour = 7, unlockMinute = 0, nowMillis = now)
    repo.recordUsageDurationForTest("com.whatsapp", 40 * 60_000L, nowMillis = now)
    repo.recordUsageDurationForTest("com.instagram.android", 25 * 60_000L, nowMillis = now)

    val catBlocked = repo.checkPackageBlocked("com.whatsapp", nowMillis = now)
    assertTrue(catBlocked.blocked)
    assertTrue(catBlocked.reason.contains("Media Sosial"))
    assertEquals(
      com.example.data.AppControlRepository.computeTomorrowAtMillis(7, 0, now),
      catBlocked.unlockAtMillis
    )

    // After unlock time tomorrow, lock clears; verify manual lock until 08:30 next day works and blocks launcher
    repo.unlockCategory(com.example.model.AppControlCategory.SOCIAL)
    repo.recordUsageDurationForTest("com.whatsapp", 0L, nowMillis = now)
    val unlockAt830 = repo.lockAppUntilTomorrow("com.whatsapp", "WhatsApp", unlockHour = 8, unlockMinute = 30, nowMillis = now)
    assertEquals(com.example.data.AppControlRepository.computeTomorrowAtMillis(8, 30, now), unlockAt830)
    assertTrue(repo.checkPackageBlocked("com.whatsapp", nowMillis = now).blocked)

    // Even if user asks Syrion to open WhatsApp right now, launcher refuses while locked
    repo.lockAppUntilTomorrow("com.whatsapp", "WhatsApp", unlockHour = 8, unlockMinute = 30)
    val launchBlocked = com.example.assistant.DeviceAppLauncher.executeDeviceCommand(
      context,
      com.example.assistant.DeviceCommandPlan(appQuery = "WhatsApp")
    )
    assertFalse(launchBlocked.launched)
    assertTrue(launchBlocked.message.contains("dikunci", ignoreCase = true))

    repo.unlockApp("com.whatsapp")
    assertFalse(repo.checkPackageBlocked("com.whatsapp").blocked)

    // Compose UI smoke check for AppControlScreen
    composeTestRule.setContent {
      com.example.ui.screens.AppControlScreen(
        appSummaries = listOf(
          com.example.model.AppUsageSummary(
            packageName = "com.whatsapp",
            appLabel = "WhatsApp",
            category = com.example.model.AppControlCategory.SOCIAL,
            todayUsageMillis = 45 * 60_000L,
            dailyLimitMinutes = 60,
            categoryLimitMinutes = 90,
            unlockHour = 7,
            unlockMinute = 0,
            isLocked = false,
            isManualLock = false,
            lockReason = "",
            lockedUntilMillis = 0L
          )
        ),
        categorySummaries = listOf(
          com.example.model.CategoryUsageSummary(
            category = com.example.model.AppControlCategory.SOCIAL,
            appCount = 1,
            todayUsageMillis = 45 * 60_000L,
            dailyLimitMinutes = 90,
            unlockHour = 7,
            unlockMinute = 0,
            isLocked = false,
            lockedUntilMillis = 0L
          )
        ),
        weeklyUsageBars = listOf(
          com.example.model.DailyUsageBar("Hari Ini", now, 45 * 60_000L)
        ),
        totalTodayUsageMillis = 45 * 60_000L,
        defaultUnlockTime = 7 to 0,
        hasUsagePermission = true,
        isAccessibilityEnabled = true,
        onBack = {},
        onRefresh = {},
        onOpenAccessibilitySettings = {},
        onSetGlobalUnlockTime = { _, _ -> },
        onAssignAppCategory = { _, _, _ -> },
        onSetAppDailyLimit = { _, _, _, _, _ -> },
        onLockAppUntilTomorrow = { _, _, _, _ -> },
        onLockAppForHours = { _, _, _, _ -> },
        onUnlockApp = {},
        onSetCategoryRule = { _, _, _, _ -> },
        onLockCategoryUntilTomorrow = { _, _, _ -> },
        onUnlockCategory = {}
      )
    }
    composeTestRule.onNodeWithText("Kontrol Aplikasi").assertIsDisplayed()
    composeTestRule.onNodeWithTag("app_control_tab_analisis").assertIsDisplayed()
    composeTestRule.onNodeWithTag("app_control_tab_kontrol").assertIsDisplayed()
    composeTestRule.onNodeWithText("Pemakaian Hari Ini").assertIsDisplayed()
    composeTestRule.onNodeWithTag("app_control_tab_kontrol").performClick()
    composeTestRule.onNodeWithText("Kategori & Batas Harian").assertIsDisplayed()
  }

  @Test
  fun `watch parsers, watch screen empty state, and android app icon resolver work accurately`() {
    // 1. Komiku <article class="ls4"> parser
    val komikuMainHtml = """
      <article class="ls4">
        <a href="/manga/solo-leveling-ragnarok/">
          <img data-src="https://thumbnail.komiku.org/uploads/manga/solo.jpg" alt="Solo Leveling"/>
        </a>
        <h4><a href="/manga/solo-leveling-ragnarok/">Solo Leveling: Ragnarok</a></h4>
        <span class="ls4s">Manhwa · Ch 45</span>
      </article>
    """.trimIndent()
    val komikuMainItems = com.example.data.WatchDiscoveryRepository.parseKomikuHtml(komikuMainHtml)
    assertEquals(1, komikuMainItems.size)
    assertEquals("Solo Leveling: Ragnarok", komikuMainItems[0].title)
    assertEquals("https://komiku.org/manga/solo-leveling-ragnarok/", komikuMainItems[0].detailUrl)
    assertEquals("https://thumbnail.komiku.org/uploads/manga/solo.jpg", komikuMainItems[0].posterUrl)

    // 2. Komiku api.komiku.org <div class="bge"> parser
    val komikuApiHtml = """
      <div class="bge">
        <div class="bgei"><a href="https://komiku.org/manga/one-piece/"><img src="https://thumbnail.komiku.org/op.jpg"/></a></div>
        <div class="kan"><a href="https://komiku.org/manga/one-piece/"><h3>One Piece</h3></a><div class="tpe1_inf"><b>Manga</b> Fantasi</div></div>
      </div>
    """.trimIndent()
    val komikuApiItems = com.example.data.WatchDiscoveryRepository.parseKomikuHtml(komikuApiHtml)
    assertEquals(1, komikuApiItems.size)
    assertEquals("One Piece", komikuApiItems[0].title)
    assertEquals("https://thumbnail.komiku.org/op.jpg", komikuApiItems[0].posterUrl)

    // 3. LK21 & NontonDrama parser supports <article>, <figure>, card divs, and poster anchors
    val lk21Html = """
      <div class="grid-item">
        <a href="/dune-part-two-2024/" title="Dune: Part Two (2024)">
          <img data-src="//poster.lk21.test/dune2.jpg" alt="Dune Part Two"/>
        </a>
        <h3>Dune: Part Two</h3>
        <span>8.8</span>
      </div>
      <figure>
        <a href="/queen-of-tears-2024/">
          <img src="/assets/qot.jpg" alt="Queen of Tears"/>
        </a>
        <figcaption>Queen of Tears</figcaption>
      </figure>
    """.trimIndent()
    val lk21Items = com.example.data.WatchDiscoveryRepository.parseLk21StyleHtml(
      html = lk21Html,
      baseUrl = "https://tv14.lk21official.cc/",
      pluginId = "lk21",
      category = "Terbaru"
    )
    assertEquals(2, lk21Items.size)
    val dune = lk21Items.first { it.title == "Dune: Part Two" }
    assertEquals("https://poster.lk21.test/dune2.jpg", dune.posterUrl)
    assertEquals("8.8", dune.score)
    assertTrue(lk21Items.any { it.title == "Queen of Tears" })

    val nontonDramaHtml = """
      <figure>
        <a href="/lovely-runner-2024/">
          <img src="https://cdn.drama.test/lovely.jpg" alt="Lovely Runner"/>
        </a>
        <figcaption>Lovely Runner</figcaption>
      </figure>
    """.trimIndent()
    val dramaItems = com.example.data.WatchDiscoveryRepository.parseLk21StyleHtml(
      html = nontonDramaHtml,
      baseUrl = "https://tv1.nontondrama.vip/",
      pluginId = "nontondrama",
      category = "Terbaru"
    )
    assertEquals(1, dramaItems.size)
    assertEquals("Lovely Runner", dramaItems[0].title)

    // 4. AndroidAppIconLoader resolves installed Android app package for matching SiteShortcut
    val context = ApplicationProvider.getApplicationContext<Context>()
    val ytPkg = android.content.pm.PackageInfo().apply {
      packageName = "com.google.android.youtube"
      applicationInfo = android.content.pm.ApplicationInfo().apply {
        packageName = "com.google.android.youtube"
        nonLocalizedLabel = "YouTube"
      }
    }
    org.robolectric.Shadows.shadowOf(context.packageManager).installPackage(ytPkg)
    val ytSite = com.example.model.SiteShortcut(
      id = "youtube",
      name = "YouTube",
      url = "https://youtube.com",
      domain = "youtube.com",
      badgeChar = "Y"
    )
    assertEquals(
      "com.google.android.youtube",
      com.example.ui.components.AndroidAppIconLoader.resolveInstalledPackageForSite(context, ytSite)
    )
    val unknownSite = com.example.model.SiteShortcut(
      id = "unknown",
      name = "Situs Unik",
      url = "https://situsunik.example.org",
      domain = "situsunik.example.org",
      badgeChar = "S"
    )
    assertNull(com.example.ui.components.AndroidAppIconLoader.resolveInstalledPackageForSite(context, unknownSite))

    // 5. WatchScreen empty state does not mention "proteksi browser"
    val repo = com.example.data.WatchDiscoveryRepository(context)
    composeTestRule.setContent {
      com.example.ui.screens.WatchScreen(
        plugins = repo.plugins,
        selectedPlugin = repo.plugins.first(),
        items = emptyList(),
        isLoading = false,
        onBack = {},
        onSelectPlugin = { _, _, _ -> },
        onOpenDetailUrl = { _, _ -> }
      )
    }
    composeTestRule.onNodeWithText("Katalog LK21 belum dimuat").assertIsDisplayed()
    composeTestRule.onNodeWithTag("tonton_reload_button").performScrollTo().assertIsDisplayed()
  }

  @Test
  fun `hands-free screen navigation and general article scroll commands parse accurately without conflicts`() {
    // 1. Kembali / NAVIGATE_BACK
    listOf("Kembali", "back", "kembali ke halaman sebelumnya", "tekan tombol kembali", "halaman sebelumnya").forEach { cmd ->
      val plan = com.example.assistant.VoiceCommandParser.parseHeuristicDeviceCommand(cmd)
      assertEquals("Failed on '$cmd'", com.example.assistant.DeviceActionType.NAVIGATE_BACK, plan?.actionType)
    }

    // 2. Ke beranda / NAVIGATE_HOME (must override NAVIGATE_BACK on "kembali ke beranda" and keep Maps "pulang ke rumah" intact)
    listOf("Ke beranda", "kembali ke beranda", "ke home", "layar utama", "tekan tombol home", "buka beranda").forEach { cmd ->
      val plan = com.example.assistant.VoiceCommandParser.parseHeuristicDeviceCommand(cmd)
      assertEquals("Failed on '$cmd'", com.example.assistant.DeviceActionType.NAVIGATE_HOME, plan?.actionType)
    }
    val mapsHome = com.example.assistant.VoiceCommandParser.parseHeuristicDeviceCommand("pulang ke rumah")
    assertEquals(com.example.assistant.DeviceActionType.NAVIGATE_MAPS, mapsHome?.actionType)

    // 3. Kunci layar / LOCK_SCREEN (must NOT conflict with LOCK_APP like "kunci WhatsApp")
    listOf("Kunci layar", "kunci layar hp", "matikan layar", "lock screen").forEach { cmd ->
      val plan = com.example.assistant.VoiceCommandParser.parseHeuristicDeviceCommand(cmd)
      assertEquals("Failed on '$cmd'", com.example.assistant.DeviceActionType.LOCK_SCREEN, plan?.actionType)
    }
    val lockWa = com.example.assistant.VoiceCommandParser.parseHeuristicDeviceCommand("kunci WhatsApp")
    assertEquals(com.example.assistant.DeviceActionType.LOCK_APP, lockWa?.actionType)

    // 4. General article & recipe scroll (supports reading pages while preserving Reels/Shorts & youtube_home exclusion)
    val scrollDown = com.example.assistant.VoiceCommandParser.parseHeuristicDeviceCommand("Scroll ke bawah")
    assertEquals(com.example.assistant.DeviceActionType.SCROLL_SHORT_VIDEO, scrollDown?.actionType)
    assertEquals(1, scrollDown?.scrollDirection)
    assertEquals("", scrollDown?.tabTarget)

    val scrollArticleDown = com.example.assistant.VoiceCommandParser.parseHeuristicDeviceCommand("scroll artikel ke bawah")
    assertEquals(com.example.assistant.DeviceActionType.SCROLL_SHORT_VIDEO, scrollArticleDown?.actionType)
    assertEquals(1, scrollArticleDown?.scrollDirection)
    assertEquals("", scrollArticleDown?.tabTarget)

    val scrollRecipeUp = com.example.assistant.VoiceCommandParser.parseHeuristicDeviceCommand("gulir resep ke atas")
    assertEquals(com.example.assistant.DeviceActionType.SCROLL_SHORT_VIDEO, scrollRecipeUp?.actionType)
    assertEquals(-1, scrollRecipeUp?.scrollDirection)
    assertEquals("", scrollRecipeUp?.tabTarget)

    // 5. AI [[ACTION:...]] tag extraction for navigation actions
    val aiReply = """
      Baik!
      [[ACTION: {"action":"navigate_back"}]]
      [[ACTION: {"action":"navigate_home"}]]
      [[ACTION: {"action":"lock_screen"}]]
    """.trimIndent()
    val extracted = com.example.assistant.VoiceCommandParser.extractDeviceActionsFromAi(aiReply)
    assertEquals(3, extracted.size)
    assertEquals(com.example.assistant.DeviceActionType.NAVIGATE_BACK, extracted[0].actionType)
    assertEquals(com.example.assistant.DeviceActionType.NAVIGATE_HOME, extracted[1].actionType)
    assertEquals(com.example.assistant.DeviceActionType.LOCK_SCREEN, extracted[2].actionType)

    // 6. Quick command catalog includes the new hands-free navigation commands
    val ids = com.example.assistant.SyrionCommandCatalog.allCommands.map { it.id }.toSet()
    assertTrue(ids.containsAll(listOf("ctrl_nav_back", "ctrl_nav_home", "ctrl_lock_screen", "ctrl_scroll_down", "ctrl_scroll_up")))
  }

  @Test
  fun `SettingsScreen renders without TTS controls and SyrionVoiceAssistant manages lifecycle without TTS`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val assistant = com.example.assistant.SyrionVoiceAssistant(context)
    assistant.setVoiceWakeMode(com.example.data.VoiceWakeMode.SMART_MEDIA_SAFE)
    assistant.release()

    composeTestRule.setContent {
      com.example.ui.screens.SettingsScreen(
        prefs = BunnyPreferences(),
        isAccessibilityEnabled = true,
        onBack = {},
        onToggleOverlay = {},
        onToggleSystemOverlay = {},
        onToggleLyricBubble = {},
        onChangeLyricScale = {},
        onChangeBubbleScale = {},
        onToggleWakeWord = {},
        onOpenAccessibilitySettings = {},
        onToggleAiEngine = {},
        onToggleDesktopUa = {},
        onToggleAdBlock = {},
        onOpenAiPicker = {}
      )
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("settings_voice_mode_card").performScrollTo().assertIsDisplayed()
    composeTestRule.onNodeWithTag("settings_voice_tts_toggle").assertDoesNotExist()
    composeTestRule.onNodeWithTag("settings_voice_tts_card").assertDoesNotExist()
  }

  @Test
  fun `kaldi fbank extractor produces zero-mean 80-dim features and trims active speech`() {
    val sampleRate = com.example.assistant.KaldiFbankExtractor.SAMPLE_RATE
    // 0.3s silence + 0.8s 440Hz tone + 0.3s silence
    val totalSamples = (sampleRate * 1.4).toInt()
    val silenceStart = (sampleRate * 0.3).toInt()
    val speechEnd = (sampleRate * 1.1).toInt()
    val pcm = ShortArray(totalSamples) { i ->
      if (i in silenceStart until speechEnd) {
        (kotlin.math.sin(2.0 * Math.PI * 440.0 * i / sampleRate) * 7500.0).toInt().toShort()
      } else {
        0
      }
    }

    val trimmed = com.example.assistant.KaldiFbankExtractor.extractActiveSpeech(pcm)
    assertTrue("Expected active duration >= 550ms, was ${trimmed.activeDurationMs}", trimmed.activeDurationMs >= 550)
    assertTrue("Expected peak RMS > 1000, was ${trimmed.peakRms}", trimmed.peakRms > 1000.0)
    assertTrue("Expected silence trimmed", trimmed.activeSamples.size < pcm.size)

    val (frames, fbank) = com.example.assistant.KaldiFbankExtractor.computeNormalizedFbank(
      pcm = trimmed.activeSamples,
      subtractMean = true
    )
    val bins = com.example.assistant.KaldiFbankExtractor.NUM_MEL_BINS
    assertEquals(80, bins)
    assertTrue("Expected >= 40 frames, was $frames", frames >= 40)
    assertEquals(frames * bins, fbank.size)

    // Verify utterance-level CMN zero mean on every mel bin
    for (m in 0 until bins) {
      var sum = 0.0
      for (t in 0 until frames) {
        val v = fbank[t * bins + m]
        assertTrue("Non-finite fbank value at ($t,$m)", v.isFinite())
        sum += v
      }
      val mean = sum / frames.toDouble()
      assertTrue("Expected CMN mean near 0 at bin $m, was $mean", kotlin.math.abs(mean) < 1e-4)
    }

    val leBytes = com.example.assistant.KaldiFbankExtractor.pcmShortsToLittleEndianBytes(shortArrayOf(0x0102.toShort()))
    assertEquals(2, leBytes.size)
    assertEquals(0x02.toByte(), leBytes[0])
    assertEquals(0x01.toByte(), leBytes[1])
  }

  @Test
  fun `speaker verification scoring, persistence, ring tail, and voice lock prefs work end-to-end`() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val engine = com.example.assistant.SpeakerVerificationEngine(context)
    engine.deleteEnrolledProfile()

    val ownerVec1 = FloatArray(512) { idx -> if (idx < 256) 1f else 0.1f }
    val ownerVec2 = FloatArray(512) { idx -> if (idx < 256) 0.96f else 0.14f }
    val strangerVec = FloatArray(512) { idx -> if (idx >= 256) 1f else -0.15f }

    val savedRes = engine.saveEnrolledProfile(listOf(ownerVec1, ownerVec2), "Pemilik Uji")
    assertTrue(savedRes.isSuccess)
    val profile = savedRes.getOrThrow()
    assertTrue(profile.isValid)
    assertEquals(2, profile.sampleCount)

    val ownerScore = com.example.assistant.SpeakerVerificationEngine.scoreAgainstProfile(ownerVec1, profile)
    val strangerScore = com.example.assistant.SpeakerVerificationEngine.scoreAgainstProfile(strangerVec, profile)
    assertTrue("Owner score too low: $ownerScore", ownerScore >= 0.95f)
    assertTrue("Stranger score too high: $strangerScore", strangerScore < 0.35f)
    assertTrue(ownerScore >= com.example.assistant.VoiceLockStrictness.BALANCED.threshold)
    assertEquals(0.60f, com.example.assistant.VoiceLockStrictness.BALANCED.threshold)
    assertEquals(5, com.example.assistant.SpeakerVerificationEngine.REQUIRED_ENROLL_SAMPLES)
    assertFalse(strangerScore >= com.example.assistant.VoiceLockStrictness.BALANCED.threshold)

    // Verify Hello Shirian / Siri an distance wake variants
    val wakeShirian = com.example.assistant.VoiceCommandParser.parseWakeWordTrigger("Hello Shirian")
    assertTrue(wakeShirian.triggered)
    assertEquals("", wakeShirian.trailingCommand)
    val wakeSiriAnCmd = com.example.assistant.VoiceCommandParser.parseWakeWordTrigger("halo siri an buka youtube")
    assertTrue(wakeSiriAnCmd.triggered)
    assertEquals("buka youtube", wakeSiriAnCmd.trailingCommand)

    // Verify acoustic Fbank DTW wake template matching
    val sampleRate = com.example.assistant.KaldiFbankExtractor.SAMPLE_RATE
    val phrasePcm = ShortArray((sampleRate * 1.1).toInt()) { idx ->
      val t = idx.toDouble() / sampleRate
      val freq = if (idx < sampleRate * 0.5) 380.0 else 660.0
      (kotlin.math.sin(2.0 * Math.PI * freq * t) * 7000.0).toInt().toShort()
    }
    val wakeTmpl = com.example.assistant.SpeakerVerificationEngine.extractWakeFbankTemplate(phrasePcm)
    assertTrue("Expected non-empty wake Fbank template", wakeTmpl.isNotEmpty())
    val profileWithWake = com.example.assistant.SpeakerVerificationEngine.buildOwnerProfile(
      sampleEmbeddings = listOf(ownerVec1, ownerVec2),
      profileName = "Pemilik Uji",
      wakeTemplates = listOf(wakeTmpl)
    )
    val sameWakeSim = com.example.assistant.SpeakerVerificationEngine.matchEnrolledWakePhrase(phrasePcm, profileWithWake)
    assertTrue("Expected matching wake template >= threshold, was $sameWakeSim", sameWakeSim >= com.example.assistant.SpeakerVerificationEngine.WAKE_DTW_THRESHOLD)

    val otherSeq = List(wakeTmpl.size) { frameIdx ->
      val orig = wakeTmpl[frameIdx]
      FloatArray(orig.size) { bin -> -orig[bin] }
    }
    val diffSim = com.example.assistant.SpeakerVerificationEngine.subsequenceDtwCosineSimilarity(wakeTmpl, otherSeq)
    assertTrue("Expected inverse spectral pattern to score low, was $diffSim", diffSim < 0.2f)

    // Verify persistence reload from disk
    val reloadedEngine = com.example.assistant.SpeakerVerificationEngine(context)
    val reloaded = reloadedEngine.ownerProfile.value
    assertNotNull(reloaded)
    assertEquals("Pemilik Uji", reloaded?.profileName)
    assertEquals(2, reloaded?.sampleCount)
    reloadedEngine.deleteEnrolledProfile()

    // Guard against HTML/small invalid ONNX file
    val badModel = java.io.File(context.cacheDir, "bad_campplus.onnx").apply {
      writeText("<html>404 Not Found</html>")
    }
    assertFalse(com.example.assistant.SpeakerVerificationEngine.isValidOnnxFile(badModel))
    badModel.delete()

    // Ring buffer wrap-around tail copy
    val ring = shortArrayOf(10, 20, 30, 40, 50)
    val tail = com.example.assistant.LockedVoiceGuard.copyRingTailShorts(ring, writeIdx = 2, sampleCount = 4)
    assertEquals(listOf<Short>(40, 50, 10, 20), tail.toList())

    // Preferences persistence for Voice Lock defaults to BALANCED (60%)
    val prefsRepo = AppPreferencesRepository(context)
    val initialPrefs = prefsRepo.preferencesFlow.first()
    assertEquals(com.example.assistant.VoiceLockStrictness.BALANCED, initialPrefs.voiceLockStrictness)
    prefsRepo.setVoiceLockEnabled(true)
    val latest = prefsRepo.preferencesFlow.first()
    assertTrue(latest.voiceLockEnabled)

    // Voice assistant must NOT report Voice Lock enforced unless both model AND profile are ready
    val assistant = com.example.assistant.SyrionVoiceAssistant(context, engine)
    assistant.setVoiceLockConfig(true, com.example.assistant.VoiceLockStrictness.BALANCED)
    assertFalse(assistant.isVoiceLockEnforced())
    assistant.setVoiceWakeMode(com.example.data.VoiceWakeMode.SMART_MEDIA_SAFE)
    assistant.setVoiceWakeMode(com.example.data.VoiceWakeMode.ALWAYS_HANDS_FREE)

    // Casual speech & unconfirmed partial ASR hypotheses must NEVER open isAwaitingCommand (Dynamic Island)
    assertFalse(assistant.processTranscriptForTest(listOf("eh siren lagi bunyi di luar"), isFinal = true))
    assertFalse(assistant.state.value.isAwaitingCommand)
    assertFalse(assistant.processTranscriptForTest(listOf("halo siri"), isFinal = false))
    assertFalse("Partial wake must not flash Dynamic Island before final confirmation", assistant.state.value.isAwaitingCommand)
    assertFalse(assistant.processTranscriptForTest(listOf("hari ini seri banget mainnya"), isFinal = true))
    assertFalse(assistant.state.value.isAwaitingCommand)

    // Confirmed final "Halo Siri" DOES open awaiting state cleanly
    assertFalse(assistant.processTranscriptForTest(listOf("halo siri"), isFinal = true))
    assertTrue(assistant.state.value.isAwaitingCommand)
    assistant.release()
  }

  @Test
  fun `SettingsScreen renders Voice Lock controls in both setup and operational states`() {
    val profile = com.example.assistant.OwnerVoiceProfile(
      profileName = "Pemilik Utama",
      enrolledAtMs = 1_700_000_000_000L,
      sampleCount = 5,
      centroid = FloatArray(512) { 0.05f },
      sampleEmbeddings = listOf(FloatArray(512) { 0.05f })
    )
    val readyModel = com.example.assistant.SpeakerModelState(
      status = com.example.assistant.SpeakerModelStatus.READY,
      downloadedBytes = 29_596_978L,
      totalBytes = 29_596_978L
    )

    composeTestRule.setContent {
      com.example.ui.screens.SettingsScreen(
        prefs = BunnyPreferences(
          voiceLockEnabled = true,
          voiceLockStrictness = com.example.assistant.VoiceLockStrictness.BALANCED,
          voiceLockApplyToChatMic = true
        ),
        isAccessibilityEnabled = true,
        speakerModelState = readyModel,
        ownerVoiceProfile = profile,
        onBack = {},
        onToggleOverlay = {},
        onToggleSystemOverlay = {},
        onToggleLyricBubble = {},
        onChangeLyricScale = {},
        onChangeBubbleScale = {},
        onToggleWakeWord = {},
        onOpenAccessibilitySettings = {},
        onToggleAiEngine = {},
        onToggleDesktopUa = {},
        onToggleAdBlock = {},
        onOpenAiPicker = {}
      )
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("settings_voice_lock_card").performScrollTo().assertIsDisplayed()
    composeTestRule.onNodeWithTag("voice_lock_master_switch").assertIsDisplayed()
    composeTestRule.onNodeWithTag("voice_lock_manage_button").performScrollTo().assertIsDisplayed()
    composeTestRule.onNodeWithTag("voice_lock_strictness_strict").assertDoesNotExist()
    composeTestRule.onNodeWithTag("voice_lock_chat_mic_toggle").assertDoesNotExist()
  }

  @Test
  fun `voice guard soft AGC, trailing silence, prefixed wake variants, and DTW threshold work reliably`() {
    val sampleRate = com.example.assistant.KaldiFbankExtractor.SAMPLE_RATE
    val quietSpeech = ShortArray(sampleRate) { idx ->
      val t = idx.toDouble() / sampleRate
      (kotlin.math.sin(2.0 * Math.PI * 320.0 * t) * 115.0).toInt().toShort()
    }
    val boosted = com.example.assistant.LockedVoiceGuard.applySoftAgcForSpeech(quietSpeech)
    val origPeak = quietSpeech.maxOf { kotlin.math.abs(it.toInt()) }
    val boostedPeak = boosted.maxOf { kotlin.math.abs(it.toInt()) }
    assertTrue("Expected quiet far-field speech ($origPeak) to be boosted, got $boostedPeak", boostedPeak > origPeak * 3)

    val pureSilence = ShortArray(sampleRate) { idx -> if (idx % 2 == 0) 6 else -6 }
    val untouchedSilence = com.example.assistant.LockedVoiceGuard.applySoftAgcForSpeech(pureSilence)
    assertEquals(6, untouchedSilence.maxOf { kotlin.math.abs(it.toInt()) })

    val padded = com.example.assistant.LockedVoiceGuard.appendTrailingSilence(shortArrayOf(100, -100), silenceMs = 650)
    assertEquals(2 + (sampleRate * 650) / 1000, padded.size)
    assertEquals(100.toShort(), padded[0])
    assertEquals(0.toShort(), padded.last())

    // Offline STT wake variants strictly require a wake prefix so casual conversation never triggers
    assertTrue(com.example.assistant.VoiceCommandParser.parseWakeWordTrigger("Hello Shirian").triggered)
    assertTrue(com.example.assistant.VoiceCommandParser.parseWakeWordTrigger("hello sharon").triggered)
    assertTrue(com.example.assistant.VoiceCommandParser.parseWakeWordTrigger("halo silian").triggered)
    assertTrue(com.example.assistant.VoiceCommandParser.parseWakeWordTrigger("hello sir ian").triggered)
    assertTrue(com.example.assistant.VoiceCommandParser.parseWakeWordTrigger("hello serene").triggered)
    assertTrue(com.example.assistant.VoiceCommandParser.parseWakeWordTrigger("hey sirin buka kamera").triggered)
    assertEquals("buka kamera", com.example.assistant.VoiceCommandParser.parseWakeWordTrigger("hey sirin buka kamera").trailingCommand)

    assertFalse(com.example.assistant.VoiceCommandParser.parseWakeWordTrigger("serial ini bagus banget").triggered)
    assertFalse(com.example.assistant.VoiceCommandParser.parseWakeWordTrigger("sharon lagi pergi").triggered)
    assertFalse(com.example.assistant.VoiceCommandParser.parseWakeWordTrigger("suasana malam ini serene banget").triggered)

    // Calibrated wake DTW threshold (after CAM++ 60% owner match)
    assertEquals(0.48f, com.example.assistant.SpeakerVerificationEngine.WAKE_DTW_THRESHOLD)

    // Leading + trailing silence padding for clean on-device ASR onset lock
    val paddedAsr = com.example.assistant.LockedVoiceGuard.padPcmForAsr(
      samples = shortArrayOf(300, -300),
      leadingSilenceMs = 180,
      trailingSilenceMs = 600
    )
    val expectedLead = (sampleRate * 180) / 1000
    val expectedTrail = (sampleRate * 600) / 1000
    assertEquals(expectedLead + 2 + expectedTrail, paddedAsr.size)
    assertEquals(0.toShort(), paddedAsr[0])
    assertEquals(300.toShort(), paddedAsr[expectedLead])
    assertEquals((-300).toShort(), paddedAsr[expectedLead + 1])
    assertEquals(0.toShort(), paddedAsr.last())

    // On-device locale fallback list is always populated cleanly
    val locales = com.example.assistant.LockedVoiceGuard.selectOnDeviceLocales()
    assertTrue(locales.containsAll(listOf("id-ID", "en-US")))

    // Expanded prefixed homophones trigger reliably while casual usage stays silent
    assertTrue(com.example.assistant.VoiceCommandParser.parseWakeWordTrigger("hello siryon").triggered)
    assertTrue(com.example.assistant.VoiceCommandParser.parseWakeWordTrigger("hello sharian buka galeri").triggered)
    assertEquals("buka galeri", com.example.assistant.VoiceCommandParser.parseWakeWordTrigger("hello sharian buka galeri").trailingCommand)
    assertTrue(com.example.assistant.VoiceCommandParser.parseWakeWordTrigger("halo cirrus").triggered)
    assertFalse(com.example.assistant.VoiceCommandParser.parseWakeWordTrigger("dia serius banget ngomongnya").triggered)
    assertFalse(com.example.assistant.VoiceCommandParser.parseWakeWordTrigger("awan cirrus di langit cerah").triggered)

    // Wake template matcher skips overly long multi-word command sentences so short standalone "Hello Shirian" isn't penalized
    val wakeShort = ShortArray((sampleRate * 0.9).toInt()) { idx ->
      val t = idx.toDouble() / sampleRate
      (kotlin.math.sin(2.0 * Math.PI * 520.0 * t) * 6500.0).toInt().toShort()
    }
    val wakeTmplShort = com.example.assistant.SpeakerVerificationEngine.extractWakeFbankTemplate(wakeShort)
    val longSentenceSeq = List(wakeTmplShort.size * 3) { FloatArray(wakeTmplShort.first().size) { 0f } }
    val dummyVec = FloatArray(512) { 0.1f }
    val filteredProfile = com.example.assistant.SpeakerVerificationEngine.buildOwnerProfile(
      sampleEmbeddings = listOf(dummyVec),
      profileName = "Pemilik",
      wakeTemplates = listOf(wakeTmplShort, longSentenceSeq)
    )
    val filteredSim = com.example.assistant.SpeakerVerificationEngine.matchEnrolledWakePhrase(wakeShort, filteredProfile)
    assertTrue("Expected short wake template to match strongly even alongside long template, got $filteredSim", filteredSim >= com.example.assistant.SpeakerVerificationEngine.WAKE_DTW_THRESHOLD)

    // Tiny short burst (< 52% of template length) is rejected by DTW temporal-span gating
    val tinyQuery = wakeTmplShort.take(10)
    assertEquals(0f, com.example.assistant.SpeakerVerificationEngine.subsequenceDtwCosineSimilarity(wakeTmplShort, tinyQuery), 0.001f)

    // Legacy profile auto-hydrates wake templates from verified wake utterances (up to 3)
    val context = ApplicationProvider.getApplicationContext<Context>()
    val hydrateEngine = com.example.assistant.SpeakerVerificationEngine(context)
    hydrateEngine.deleteEnrolledProfile()
    assertTrue(hydrateEngine.saveEnrolledProfile(listOf(dummyVec), "Pemilik Legacy").isSuccess)
    assertEquals(0, hydrateEngine.ownerProfile.value?.wakeTemplates?.size)
    assertTrue(hydrateEngine.maybeAppendWakeTemplate(wakeShort))
    assertEquals(1, hydrateEngine.ownerProfile.value?.wakeTemplates?.size)
    hydrateEngine.deleteEnrolledProfile()
  }

  @Test
  fun `SyrionDynamicIsland displays authenticating and rejected verification states clearly`() {
    composeTestRule.setContent {
      androidx.compose.foundation.layout.Column {
        com.example.ui.components.SyrionDynamicIsland(
          voiceState = com.example.assistant.VoiceAssistantUiState(
            wakeWordEnabled = true,
            voiceLockActive = true,
            isVerifyingSpeaker = true,
            isAwaitingCommand = false,
            lastHeardText = "Ucapkan \"Halo\" untuk verifikasi...",
            statusBadge = "Memverifikasi suara pemilik..."
          )
        )
        com.example.ui.components.SyrionDynamicIsland(
          voiceState = com.example.assistant.VoiceAssistantUiState(
            wakeWordEnabled = true,
            voiceLockActive = true,
            isVerifyingSpeaker = true,
            isAwaitingCommand = false,
            lastHeardText = "Bukan suara pemilik · Menutup...",
            statusBadge = "Suara asing ditolak (42%)"
          )
        )
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Memverifikasi suara pemilik...").assertIsDisplayed()
    composeTestRule.onNodeWithText("Suara asing ditolak (42%)").assertIsDisplayed()
  }
}
