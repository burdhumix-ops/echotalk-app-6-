package co.znxdnd.echotalk

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import co.znxdnd.echotalk.data.experience.ExperienceCoordinator
import co.znxdnd.echotalk.data.experience.InterestCompatibilityEngine
import co.znxdnd.echotalk.data.experience.PeopleDiscoveryEngine
import co.znxdnd.echotalk.data.experience.RoomActivityState
import co.znxdnd.echotalk.data.experience.RoomRecommendationRepository
import co.znxdnd.echotalk.data.experience.RoomTopicManager
import co.znxdnd.echotalk.data.experience.SocialActivityAnalyzer
import co.znxdnd.echotalk.data.local.EchoSettings
import co.znxdnd.echotalk.data.model.ChatMessage
import co.znxdnd.echotalk.data.model.ChatRoom
import co.znxdnd.echotalk.data.model.User
import co.znxdnd.echotalk.data.personalization.PersonalizationConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExperienceIntelligenceTest {

    private lateinit var context: Context
    private lateinit var coordinator: ExperienceCoordinator

    private val currentUser = User(
        id = "u-me",
        name = "Zavier",
        handle = "@zavier",
        country = "Canada",
        countryCode = "CA",
        gender = "Male",
        bio = "Synth enthusiast and chess player"
    )

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        coordinator = ExperienceCoordinator.getInstance(context)
        coordinator.personalizationRepository.clearAllPersonalizationSignals()
        coordinator.personalizationManager.setPersonalizationEnabled(true)
    }

    @Test
    fun `people discovery excludes blocked and self, preserves online before offline, and balances diversity`() {
        val blocked = User(
            id = "u-blocked",
            name = "Blocked",
            handle = "@blk",
            country = "Canada",
            countryCode = "CA",
            gender = "Female",
            online = true,
            bio = "Loves Music and Tech"
        )
        val onlineMatchCanada = User(
            id = "u-1",
            name = "Maya",
            handle = "@maya",
            country = "Canada",
            countryCode = "CA",
            gender = "Female",
            online = true,
            isFriend = true,
            bio = "Produces ambient Music"
        )
        val onlineOtherCountry = User(
            id = "u-2",
            name = "Kenji",
            handle = "@kenji",
            country = "Japan",
            countryCode = "JP",
            gender = "Male",
            online = true,
            bio = "Design & Music"
        )
        val onlineSecondCanada = User(
            id = "u-3",
            name = "Liam",
            handle = "@liam",
            country = "Canada",
            countryCode = "CA",
            gender = "Male",
            online = true,
            bio = "Weekend Music jam"
        )
        val offlineMatch = User(
            id = "u-4",
            name = "Sofia",
            handle = "@sofia",
            country = "Spain",
            countryCode = "ES",
            gender = "Female",
            online = false,
            isFriend = true,
            bio = "Music and Travel"
        )

        val settings = EchoSettings(blockedUsers = setOf("u-blocked"))
        val config = PersonalizationConfig(
            personalizationEnabled = true,
            selectedInterests = listOf("Music"),
            recentConversationIds = listOf("u-1")
        )

        val ranked = PeopleDiscoveryEngine.discoverCrew(
            candidates = listOf(currentUser, blocked, offlineMatch, onlineSecondCanada, onlineOtherCountry, onlineMatchCanada),
            currentUser = currentUser,
            settings = settings,
            config = config
        )

        val ids = ranked.map { it.item.id }
        assertFalse(ids.contains("u-me"))
        assertFalse(ids.contains("u-blocked"))
        // Online users strictly precede offline users
        assertTrue(ranked.take(3).all { it.item.online })
        assertFalse(ranked.last().item.online)
        assertEquals("u-4", ranked.last().item.id)
        // Top match has subtle hint without any internal score/engine labels
        val topHint = ranked.first().subtleHint
        assertNotNull(topHint)
        assertFalse(topHint!!.contains("score", ignoreCase = true))
        assertFalse(topHint.contains("engine", ignoreCase = true))
        // Diversity interleaves Japan between two Canada entries when score gap allows
        assertEquals(listOf("u-1", "u-2", "u-3"), ranked.take(3).map { it.item.id })
    }

    @Test
    fun `people discovery honors personalization opt-out and suggestion dismissal cooldown`() {
        val u1 = User(id = "u-1", name = "Maya", handle = "@maya", country = "Canada", countryCode = "CA", gender = "Female", bio = "Music")
        val u2 = User(id = "u-2", name = "Kenji", handle = "@kenji", country = "Japan", countryCode = "JP", gender = "Male", bio = "Tech")
        val settings = EchoSettings()

        // Opted-out config yields no subtle hints
        val disabled = PeopleDiscoveryEngine.discoverCrew(
            candidates = listOf(u1, u2),
            currentUser = currentUser,
            settings = settings,
            config = PersonalizationConfig(personalizationEnabled = false, selectedInterests = listOf("Music"))
        )
        assertEquals(2, disabled.size)
        assertTrue(disabled.all { it.subtleHint == null })

        // Cooldown suppression pushes u-1 below u-2 while active, and restores once expired
        val now = 1_000_000L
        val enabled = PeopleDiscoveryEngine.discoverCrew(
            candidates = listOf(u2, u1),
            currentUser = currentUser,
            settings = settings,
            config = PersonalizationConfig(personalizationEnabled = true, selectedInterests = listOf("Music")),
            cooldownUntilMap = mapOf("user:u-1" to now + 60_000L),
            nowMillis = now
        )
        assertEquals("u-2", enabled.first().item.id)

        val afterExpiry = PeopleDiscoveryEngine.discoverCrew(
            candidates = listOf(u2, u1),
            currentUser = currentUser,
            settings = settings,
            config = PersonalizationConfig(personalizationEnabled = true, selectedInterests = listOf("Music")),
            cooldownUntilMap = mapOf("user:u-1" to now + 60_000L),
            nowMillis = now + 120_000L
        )
        assertEquals("u-1", afterExpiry.first().item.id)
    }

    @Test
    fun `room intelligence classifies activity states, extracts topics, and ranks matching spaces`() {
        val voiceLively = ChatRoom(
            id = "r-voice",
            name = "Late Night Synth Lounge",
            subtitle = "Ambient music & chill voice",
            description = "Live synth jam",
            type = "voice",
            badge = "Music",
            memberCount = 14,
            speakers = listOf("Zavier", "Maya")
        )
        val textActive = ChatRoom(
            id = "r-lang",
            name = "Spanish Practice",
            subtitle = "Daily conversation",
            description = "Practice languages together",
            type = "text",
            badge = "Languages",
            memberCount = 5,
            messages = listOf(ChatMessage(id = "m1", sender = "Sofia", text = "Hola!"))
        )
        val lockedRoom = ChatRoom(
            id = "r-vip",
            name = "VIP Lounge",
            subtitle = "Private",
            description = "Exclusive room",
            type = "vip",
            badge = "VIP",
            locked = true,
            memberCount = 30
        )

        assertEquals(RoomActivityState.LIVELY, SocialActivityAnalyzer.classifyRoomActivity(voiceLively))
        assertEquals(RoomActivityState.ACTIVE, SocialActivityAnalyzer.classifyRoomActivity(textActive))
        assertEquals(RoomActivityState.QUIET, SocialActivityAnalyzer.classifyRoomActivity(lockedRoom))

        assertTrue(SocialActivityAnalyzer.buildChapterHint(voiceLively).contains("2 speaking"))
        assertTrue(SocialActivityAnalyzer.buildChapterHint(textActive).contains("1 recent messages"))
        assertEquals("Invite or passkey required", SocialActivityAnalyzer.buildChapterHint(lockedRoom))

        val topics = RoomTopicManager.extractTopics(voiceLively)
        assertTrue(topics.contains("Music"))
        assertTrue(topics.contains("Voice"))

        val repo = RoomRecommendationRepository()
        val config = PersonalizationConfig(
            personalizationEnabled = true,
            selectedInterests = listOf("Languages"),
            recentRoomIds = listOf("r-lang"),
            roomVisitCounts = mapOf("r-lang" to 4)
        )
        val ranked = repo.getRankedRooms(listOf(voiceLively, lockedRoom, textActive), config)
        assertEquals("r-lang", ranked.first().item.id)

        val musicOnly = repo.getRankedRooms(listOf(voiceLively, textActive), config, topicFilter = "Music")
        assertEquals(listOf("r-voice"), musicOnly.map { it.item.id })
        assertTrue(repo.getAvailableTopics(listOf(voiceLively, textActive)).containsAll(listOf("All", "Music", "Languages")))
    }

    @Test
    fun `interest graph toggles opt-in topics, builds bridges, coordinates home highlights, and resets cleanly`() {
        val interests = coordinator.interestGraphRepository
        val afterAdd = interests.toggleInterest("Music")
        assertEquals(listOf("Music"), afterAdd)
        assertEquals(emptyList<String>(), interests.toggleInterest("Music"))
        interests.toggleInterest("Gaming")

        val u1 = User(id = "u-1", name = "Maya", handle = "@maya", country = "Canada", countryCode = "CA", gender = "Female", bio = "Gaming & Chess fan")
        val r1 = ChatRoom(id = "r-chess", name = "Chess Arena", subtitle = "Gaming room", description = "Matches all day", type = "text", badge = "Gaming", memberCount = 10)

        coordinator.feedbackManager.onRoomVisited("r-chess")
        coordinator.draftRecoveryManager.saveDmDraft("u-1", "Want a quick chess match?")

        val bridges = interests.buildInterestBridges(
            config = coordinator.personalizationManager.config.value,
            users = listOf(currentUser, u1),
            rooms = listOf(r1),
            currentUserId = currentUser.id
        )
        assertEquals(1, bridges.size)
        assertEquals("Gaming", bridges.first().interest)
        assertEquals(1, bridges.first().matchingUserCount)
        assertEquals(1, bridges.first().matchingRoomCount)

        assertTrue(InterestCompatibilityEngine.findSharedInterests(listOf("Gaming"), u1).contains("Gaming"))

        val snapshot = coordinator.homeCoordinator.getHomeHighlights(
            users = listOf(currentUser, u1),
            rooms = listOf(r1),
            currentUser = currentUser,
            settings = EchoSettings(),
            config = coordinator.personalizationManager.config.value,
            cooldownUntilMap = coordinator.personalizationRepository.cooldowns.value
        )
        assertEquals("r-chess", snapshot.recentRoomToResume?.id)
        assertEquals(listOf("u-1"), snapshot.draftPartnersToResume.map { it.id })
        assertEquals(1, snapshot.interestBridges.size)

        // Dismiss suggestion and verify stored cooldown
        coordinator.homeCoordinator.dismissPersonSuggestion("u-1")
        assertTrue(coordinator.personalizationRepository.cooldowns.value.containsKey("user:u-1"))

        // Clear all personalization signals wipes interests, drafts, room history, and cooldowns
        coordinator.personalizationRepository.clearAllPersonalizationSignals()
        assertTrue(coordinator.personalizationRepository.cooldowns.value.isEmpty())
        assertTrue(coordinator.personalizationManager.config.value.selectedInterests.isEmpty())
        assertTrue(coordinator.personalizationManager.config.value.recentRoomIds.isEmpty())
        assertTrue(coordinator.personalizationManager.config.value.dmDrafts.isEmpty())
        assertNull(
            coordinator.homeCoordinator.getHomeHighlights(
                users = listOf(u1),
                rooms = listOf(r1),
                currentUser = currentUser,
                settings = EchoSettings(),
                config = coordinator.personalizationManager.config.value,
                cooldownUntilMap = emptyMap()
            ).recentRoomToResume
        )
    }
}
