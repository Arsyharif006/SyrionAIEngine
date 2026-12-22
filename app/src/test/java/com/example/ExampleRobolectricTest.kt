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
  fun `cookie vault defaults bubble menu to youtube facebook chatgpt claude`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val vault = CookieVaultManager(context)
    val bubbleIds = vault.sites.value.filter { it.showInBubble }.map { it.id }
    assertEquals(listOf("youtube", "facebook", "chatgpt", "claude"), bubbleIds)

    vault.toggleShowInBubble("instagram")
    assertTrue(vault.sites.value.first { it.id == "instagram" }.showInBubble)

    vault.addCustomSite("Perplexity", "https://perplexity.ai", showInBubble = true)
    assertTrue(vault.sites.value.any { it.name == "Perplexity" && it.showInBubble })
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
  fun `lyric bubble scale defaults compact and persists clamped bounds`() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val repo = AppPreferencesRepository(context)
    val initial = repo.preferencesFlow.first()
    assertEquals(BunnyPreferences.DEFAULT_LYRIC_SCALE, initial.lyricScale, 0.001f)
    assertTrue(initial.lyricScale < 1.0f)

    repo.setLyricScale(0.50f)
    assertEquals(BunnyPreferences.MIN_LYRIC_SCALE, repo.preferencesFlow.first().lyricScale, 0.001f)

    repo.setLyricScale(1.15f)
    assertEquals(1.15f, repo.preferencesFlow.first().lyricScale, 0.001f)
  }
}
