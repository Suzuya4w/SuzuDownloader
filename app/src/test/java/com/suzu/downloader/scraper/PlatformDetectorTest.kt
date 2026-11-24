package com.suzu.downloader.scraper

import com.suzu.downloader.data.model.SupportedPlatform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlatformDetectorTest {

    @Test
    fun detectPlatform_instagramUrls_returnsInstagram() {
        val urls = listOf(
            "https://www.instagram.com/reel/C8Abc123/",
            "https://instagram.com/p/C-xyz789/?igsh=abc",
            "https://instagr.am/p/123456",
            "http://instagram.com/tv/C9def456/",
            "https://www.instagram.com/share/reel/C8Abc123",
        )

        urls.forEach { url ->
            assertEquals("URL harus terdeteksi sebagai INSTAGRAM: $url", SupportedPlatform.INSTAGRAM, PlatformDetector.detectPlatform(url))
            assertTrue(PlatformDetector.isSocialMedia(url))
        }
    }

    @Test
    fun detectPlatform_facebookUrls_returnsFacebook() {
        val urls = listOf(
            "https://www.facebook.com/reel/2324165538124881/",
            "https://www.facebook.com/share/v/1CfFnpoVQD/",
            "https://fb.watch/xyz123abc/",
            "https://m.facebook.com/watch/?v=123456789",
            "https://facebook.com/61588122567316/videos/2324165538124881/",
        )

        urls.forEach { url ->
            assertEquals("URL harus terdeteksi sebagai FACEBOOK: $url", SupportedPlatform.FACEBOOK, PlatformDetector.detectPlatform(url))
            assertTrue(PlatformDetector.isSocialMedia(url))
        }
    }

    @Test
    fun detectPlatform_tikTokUrls_returnsTikTok() {
        val urls = listOf(
            "https://vt.tiktok.com/ZS2Nxyz89/",
            "https://vm.tiktok.com/ZM8abcde/",
            "https://www.tiktok.com/@creator_name/video/7391234567890123456",
            "https://m.tiktok.com/v/7391234567890123456.html",
            "https://v.douyin.com/iJabcde/",
        )

        urls.forEach { url ->
            assertEquals("URL harus terdeteksi sebagai TIKTOK: $url", SupportedPlatform.TIKTOK, PlatformDetector.detectPlatform(url))
            assertTrue(PlatformDetector.isSocialMedia(url))
        }
    }

    @Test
    fun detectPlatform_xTwitterUrls_returnsX() {
        val urls = listOf(
            "https://twitter.com/OpenAI/status/1789123456789012345",
            "https://x.com/Google/status/1789123456789012345?s=20",
            "https://mobile.twitter.com/user/status/1234567890",
        )

        urls.forEach { url ->
            assertEquals("URL harus terdeteksi sebagai X: $url", SupportedPlatform.X, PlatformDetector.detectPlatform(url))
            assertTrue(PlatformDetector.isSocialMedia(url))
        }
    }

    @Test
    fun detectPlatform_youtubeUrls_returnsYouTube() {
        val urls = listOf(
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            "https://youtube.com/watch?v=dQw4w9WgXcQ&feature=share",
            "https://youtu.be/dQw4w9WgXcQ",
            "https://www.youtube.com/shorts/abcdefghijk",
            "https://youtube.com/embed/dQw4w9WgXcQ",
        )

        urls.forEach { url ->
            assertEquals("URL harus terdeteksi sebagai YOUTUBE: $url", SupportedPlatform.YOUTUBE, PlatformDetector.detectPlatform(url))
            assertTrue(PlatformDetector.isSocialMedia(url))
        }
    }

    @Test
    fun detectPlatform_redditUrls_returnsReddit() {
        val urls = listOf(
            "https://www.reddit.com/r/funny/comments/1abcde/funny_video/",
            "https://reddit.com/r/Android/s/uniqueShareCode",
            "https://redd.it/1abcde",
            "https://m.reddit.com/r/memes/comments/xyz123/",
        )

        urls.forEach { url ->
            assertEquals("URL harus terdeteksi sebagai REDDIT: $url", SupportedPlatform.REDDIT, PlatformDetector.detectPlatform(url))
            assertTrue(PlatformDetector.isSocialMedia(url))
        }
    }

    @Test
    fun detectPlatform_pinterestUrls_returnsPinterest() {
        val urls = listOf(
            "https://www.pinterest.com/pin/123456789012345678/",
            "https://pinterest.com/pin/987654321/",
            "https://pin.it/abc1234",
            "https://www.pinterest.co.uk/pin/123456789/",
        )

        urls.forEach { url ->
            assertEquals("URL harus terdeteksi sebagai PINTEREST: $url", SupportedPlatform.PINTEREST, PlatformDetector.detectPlatform(url))
            assertTrue(PlatformDetector.isSocialMedia(url))
        }
    }

    @Test
    fun detectPlatform_threadsUrls_returnsThreads() {
        val urls = listOf(
            "https://www.threads.net/@user/post/C_xyz123abc",
            "https://threads.net/t/C_xyz123abc",
            "https://threads.com/@user/post/C_xyz123abc",
            "https://www.threads.com/t/C_xyz123abc",
        )

        urls.forEach { url ->
            assertEquals("URL harus terdeteksi sebagai THREADS: $url", SupportedPlatform.THREADS, PlatformDetector.detectPlatform(url))
            assertTrue(PlatformDetector.isSocialMedia(url))
        }
    }

    @Test
    fun detectPlatform_blueskyUrls_returnsBluesky() {
        val urls = listOf(
            "https://bsky.app/profile/alice.bsky.social/post/3lb5dsvyzk22e",
            "https://bsky.social/profile/nytimes.com/post/3lb5dsvyzk22e",
            "https://staging.bsky.app/profile/user.bsky.social/post/12345",
        )

        urls.forEach { url ->
            assertEquals("URL harus terdeteksi sebagai BLUESKY: $url", SupportedPlatform.BLUESKY, PlatformDetector.detectPlatform(url))
            assertTrue(PlatformDetector.isSocialMedia(url))
        }
    }

    @Test
    fun detectPlatform_soundCloudUrls_returnsSoundCloud() {
        val urls = listOf(
            "https://soundcloud.com/artist/track-name",
            "https://m.soundcloud.com/artist/track-name",
            "https://on.soundcloud.com/abc1234",
            "https://snd.sc/xyz567",
        )

        urls.forEach { url ->
            assertEquals("URL harus terdeteksi sebagai SOUNDCLOUD: $url", SupportedPlatform.SOUNDCLOUD, PlatformDetector.detectPlatform(url))
            assertTrue(PlatformDetector.isSocialMedia(url))
        }
    }

    @Test
    fun detectPlatform_bandcampUrls_returnsBandcamp() {
        val urls = listOf(
            "https://artist.bandcamp.com/track/my-song",
            "https://bandcamp.com/track/popular-song",
            "https://label.bandcamp.com/album/great-album",
        )

        urls.forEach { url ->
            assertEquals("URL harus terdeteksi sebagai BANDCAMP: $url", SupportedPlatform.BANDCAMP, PlatformDetector.detectPlatform(url))
            assertTrue(PlatformDetector.isSocialMedia(url))
        }
    }

    @Test
    fun detectPlatform_twitchUrls_returnsTwitch() {
        val urls = listOf(
            "https://clips.twitch.tv/AwkwardHelplessWolverine",
            "https://www.twitch.tv/shroud/clip/FunnyMoments",
            "https://twitch.tv/tarik/clip/ClutchPlay",
        )

        urls.forEach { url ->
            assertEquals("URL harus terdeteksi sebagai TWITCH: $url", SupportedPlatform.TWITCH, PlatformDetector.detectPlatform(url))
            assertTrue(PlatformDetector.isSocialMedia(url))
        }
    }

    @Test
    fun detectPlatform_dailymotionUrls_returnsDailymotion() {
        val urls = listOf(
            "https://www.dailymotion.com/video/x8abcd",
            "https://dailymotion.com/video/x12345",
            "https://dai.ly/x8abcd",
        )

        urls.forEach { url ->
            assertEquals("URL harus terdeteksi sebagai DAILYMOTION: $url", SupportedPlatform.DAILYMOTION, PlatformDetector.detectPlatform(url))
            assertTrue(PlatformDetector.isSocialMedia(url))
        }
    }

    @Test
    fun detectPlatform_vimeoUrls_returnsVimeo() {
        val urls = listOf(
            "https://vimeo.com/76979871",
            "https://player.vimeo.com/video/76979871",
            "https://vimeo.com/channels/staffpicks/12345678",
            "https://vimeo.com/groups/motion/videos/98765432",
        )

        urls.forEach { url ->
            assertEquals("URL harus terdeteksi sebagai VIMEO: $url", SupportedPlatform.VIMEO, PlatformDetector.detectPlatform(url))
            assertTrue(PlatformDetector.isSocialMedia(url))
        }
    }

    @Test
    fun detectPlatform_directLinks_returnsDirectLink() {
        val urls = listOf(
            "https://example.com/files/installer.apk",
            "https://archive.org/download/sample_video.mp4",
            "https://cdn.mysite.org/archive.zip?token=123",
            "http://192.168.1.100:8080/data.pdf",
        )

        urls.forEach { url ->
            assertEquals("URL harus terdeteksi sebagai DIRECT_LINK: $url", SupportedPlatform.DIRECT_LINK, PlatformDetector.detectPlatform(url))
            assertFalse(PlatformDetector.isSocialMedia(url))
        }
    }

    @Test
    fun detectPlatform_invalidOrEmptyUrls_returnsUnknown() {
        val invalidUrls = listOf(
            "",
            "   ",
            "not_a_url",
            "ftp://files.example.com",
            "halo google",
        )

        invalidUrls.forEach { url ->
            assertEquals("Harus terdeteksi sebagai UNKNOWN: $url", SupportedPlatform.UNKNOWN, PlatformDetector.detectPlatform(url))
            assertFalse(PlatformDetector.isSocialMedia(url))
        }
    }

    @Test
    fun isSocialCdn_identifiesTargetCdnsAccurately() {
        val socialCdnUrls = listOf(
            "https://instagram.fsub1-1.fna.fbcdn.net/v/t51.2885-15/448123_n.mp4",
            "https://scontent.cdninstagram.com/v/t50.2886-16/123_n.mp4",
            "https://v16-webapp-prime.tiktokcdn.com/video/tos/useast2a/tos-useast2a-ve-0068c001/123.mp4",
            "https://video.twimg.com/ext_tw_video/1789/pu/vid/avc1/720x1280/abc.mp4",
            "https://rr1---sn-4g5ednss.googlevideo.com/videoplayback?expire=123",
            "https://i.ytimg.com/vi/dQw4w9WgXcQ/maxresdefault.jpg",
            "https://v.redd.it/abcdefg/DASH_720.mp4",
            "https://i.redd.it/abcdefg.jpg",
            "https://i.pinimg.com/originals/ab/cd/ef/abcdef.jpg",
            "https://video.bsky.app/watch/did%3Aplc%3A123/playlist.m3u8",
            "https://cdn.bsky.network/img/feed_fullsize/plain/did:plc:123/bafk.jpeg",
            "https://scontent.threads.net/v/t51.2885-15/123_n.mp4",
            "https://cf-media.sndcdn.com/stream/xyz123?token=abc",
            "https://m4.bcbits.com/stream/12345/mp3-128/abc.mp3",
            "https://production.assets.clips.twitchcdn.net/1080p.mp4",
            "https://video-edge-123.ttvnw.net/v1/segment.ts",
            "https://proxy-01.dailymotion.com/video/x8abcd.m3u8",
            "https://s1.dmcdn.net/v/poster.jpg",
            "https://skyfire.vimeocdn.com/playlist.m3u8",
            "https://vod-progressive.akamaized.net/1080p.mp4",
        )

        socialCdnUrls.forEach { url ->
            assertTrue("Harus dikenali sebagai Social CDN: $url", PlatformDetector.isSocialCdn(url))
        }

        val directHostingUrls = listOf(
            "https://example.com/downloads/bigfile.iso",
            "https://archive.org/download/public_video.mp4",
            "https://drive.google.com/uc?export=download&id=123",
        )

        directHostingUrls.forEach { url ->
            assertFalse("Bukan Social CDN: $url", PlatformDetector.isSocialCdn(url))
        }
    }

    @Test
    fun isLiveStreamUrl_detectsLiveUrlsCorrectly() {
        assertTrue(PlatformDetector.isLiveStreamUrl("https://www.youtube.com/live/abcdefghijk"))
        assertTrue(PlatformDetector.isLiveStreamUrl("https://youtube.com/user/live"))
        assertTrue(PlatformDetector.isLiveStreamUrl("https://www.tiktok.com/@user/live"))
        assertTrue(PlatformDetector.isLiveStreamUrl("https://www.instagram.com/channel/live/"))
        assertTrue(PlatformDetector.isLiveStreamUrl("https://twitch.tv/ninja"))

        assertFalse(PlatformDetector.isLiveStreamUrl("https://www.youtube.com/watch?v=abcdefghijk"))
        assertFalse(PlatformDetector.isLiveStreamUrl("https://www.tiktok.com/@user/video/1234567890"))
        assertFalse(PlatformDetector.isLiveStreamUrl("https://www.instagram.com/p/C0AbCdE/"))
        assertFalse(PlatformDetector.isLiveStreamUrl("https://example.com/video.mp4"))
    }
}
