package co.znxdnd.echotalk

import co.znxdnd.echotalk.auth.UsernameValidator
import co.znxdnd.echotalk.data.model.User
import co.znxdnd.echotalk.data.repository.AppTheme
import co.znxdnd.echotalk.data.repository.EchoTalkRepository
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OwnerZavierPreviewTest {

    private val repo = EchoTalkRepository.getInstance()

    private val zavierOwner = User(
        id = "u-zavier-owner-id",
        name = "Zavier",
        handle = "@zavier",
        role = "owner",
        isOfficialOwner = true,
        isVerified = true
    )

    private val regularMember = User(
        id = "u-regular-alex",
        name = "Alex Morgan",
        handle = "@alex",
        role = "member",
        isOfficialOwner = false
    )

    private val adminUser = User(
        id = "u-admin-sarah",
        name = "Sarah Connor",
        handle = "@sarah_admin",
        role = "admin",
        isOfficialOwner = false
    )

    @Before
    fun setUp() {
        repo.exitOwnerPreview()
        repo.clearSessionOnLogout()
    }

    @After
    fun tearDown() {
        repo.exitOwnerPreview()
        repo.clearSessionOnLogout()
    }

    @Test
    fun `zavier username is permanently reserved and blocked for ordinary users`() {
        assertTrue(UsernameValidator.isReserved("zavier"))
        assertTrue(UsernameValidator.isReserved("@zavier"))
        assertTrue(UsernameValidator.isReserved("ZAVIER"))
        assertTrue(UsernameValidator.isReserved("  @Zavier  "))

        val error = UsernameValidator.validationErrorOrNull("zavier", allowReservedOwner = false)
        assertEquals(UsernameValidator.RESERVED_OWNER_ERROR, error)

        assertTrue(UsernameValidator.isAllowedForCurrentUser("zavier", isCurrentOfficialOwner = true))
        assertFalse(UsernameValidator.isAllowedForCurrentUser("zavier", isCurrentOfficialOwner = false))

        val alternatives = UsernameValidator.suggestAlternatives("zavier")
        assertFalse(alternatives.any { UsernameValidator.isReserved(it) })
    }

    @Test
    fun `non owner cannot start user preview or modify official owner`() {
        repo.setServerVerifiedUserForTesting(adminUser)
        repo.unlockRoleGatewayForTesting()
        repo.setUsersForTesting(listOf(zavierOwner, regularMember, adminUser))

        // Ordinary admin cannot preview as another user
        val result = repo.startOwnerPreviewAsUser(regularMember)
        assertTrue(result.isFailure)
        assertFalse(repo.isOwnerPreviewActive())

        // Ordinary admin cannot remove/unverify the official owner
        val unverifyOwner = repo.adminSetVerification(adminUser.id, zavierOwner.id, approve = false)
        assertFalse(unverifyOwner)
        assertTrue(repo.users.value.first { it.id == zavierOwner.id }.isVerified)
    }

    @Test
    fun `owner can preview as user and preview operates strictly in read-only mode`() {
        repo.setServerVerifiedUserForTesting(zavierOwner)
        repo.setUsersForTesting(listOf(zavierOwner, regularMember, adminUser))
        val originalTheme = repo.theme.value

        val startResult = repo.startOwnerPreviewAsUser(regularMember, AppTheme.MIDNIGHT_SLATE)
        assertTrue(startResult.isSuccess)
        assertTrue(repo.isOwnerPreviewActive())
        assertEquals(AppTheme.MIDNIGHT_SLATE, repo.theme.value)

        // Previewed user is downgraded to read-only member
        val activePreviewUser = repo.currentUser.value
        assertEquals("Alex Morgan", activePreviewUser.name)
        assertEquals("@alex", activePreviewUser.handle)
        assertEquals("member", activePreviewUser.role)
        assertFalse(activePreviewUser.isOfficialOwner)

        // Mutating operations must be strictly blocked by guardWritable
        val (dmSent, dmError) = repo.sendDM(adminUser.id, "Attempted write during preview")
        assertFalse(dmSent)
        assertNotNull(dmError)

        val roomSent = repo.sendRoomMessage("room-1", "Room message in preview")
        assertFalse(roomSent)

        val liked = repo.toggleLikeUser(adminUser.id)
        assertFalse(liked)

        // Exiting restores full owner identity and original theme
        repo.exitOwnerPreview()
        assertFalse(repo.isOwnerPreviewActive())
        assertEquals("@zavier", repo.currentUser.value.handle)
        assertEquals("owner", repo.currentUser.value.role)
        assertTrue(repo.currentUser.value.isOfficialOwner)
        assertEquals(originalTheme, repo.theme.value)
    }

    @Test
    fun `logout clears any active owner preview session cleanly`() {
        repo.setServerVerifiedUserForTesting(zavierOwner)
        repo.startOwnerPreviewAsUser(regularMember)
        assertTrue(repo.isOwnerPreviewActive())

        repo.clearSessionOnLogout()
        assertFalse(repo.isOwnerPreviewActive())
        assertNull(repo.ownerPreviewSession.value)
    }
}
