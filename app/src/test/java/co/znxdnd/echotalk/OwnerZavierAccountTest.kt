package co.znxdnd.echotalk

import co.znxdnd.echotalk.auth.UsernameValidator
import co.znxdnd.echotalk.data.model.User
import co.znxdnd.echotalk.data.repository.EchoTalkRepository
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OwnerZavierAccountTest {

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
        repo.clearSessionOnLogout()
    }

    @After
    fun tearDown() {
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
    fun `non owner admin cannot modify official owner verification status`() {
        repo.setServerVerifiedUserForTesting(adminUser)
        repo.unlockRoleGatewayForTesting()
        repo.setUsersForTesting(listOf(zavierOwner, regularMember, adminUser))

        // Ordinary admin cannot remove/unverify the official owner
        val unverifyOwner = repo.adminSetVerification(adminUser.id, zavierOwner.id, approve = false)
        assertFalse(unverifyOwner)
        assertTrue(repo.users.value.first { it.id == zavierOwner.id }.isVerified)
    }

    @Test
    fun `official owner retains verified owner privileges and can manage member verification`() {
        repo.setServerVerifiedUserForTesting(zavierOwner)
        repo.unlockRoleGatewayForTesting(reviewerRole = "senior_reviewer")
        repo.setUsersForTesting(listOf(zavierOwner, regularMember, adminUser))

        assertTrue(repo.currentUser.value.isOfficialOwner)
        assertEquals("owner", repo.currentUser.value.role)
        assertEquals("@zavier", repo.currentUser.value.handle)

        val approved = repo.adminSetVerification(zavierOwner.id, regularMember.id, approve = true)
        assertTrue(approved)
        assertTrue(repo.users.value.first { it.id == regularMember.id }.isVerified)
    }

    @Test
    fun `profile dto mapper never assigns reserved zavier handle fallback to non owner accounts`() {
        val imposterDto = co.znxdnd.echotalk.data.remote.ProfileDto(
            id = "u-imposter-1234",
            username = null,
            displayName = "Zavier",
            role = "member",
            isOfficialOwner = false
        )
        val imposterUser = with(co.znxdnd.echotalk.data.remote.SupabaseMappers) {
            imposterDto.toDomain()
        }
        assertFalse(UsernameValidator.isReserved(imposterUser.handle))
        assertTrue(imposterUser.handle.startsWith("@user_"))

        val ownerDto = co.znxdnd.echotalk.data.remote.ProfileDto(
            id = "u-owner-9999",
            username = null,
            displayName = "Zavier",
            role = "owner",
            isOfficialOwner = true
        )
        val ownerUser = with(co.znxdnd.echotalk.data.remote.SupabaseMappers) {
            ownerDto.toDomain()
        }
        assertEquals("@zavier", ownerUser.handle)
    }

    @Test
    fun `official owner account activates in APK with verified badge, safety vault access, and role gateway authorization`() {
        repo.activateAuthenticatedSession(
            canonicalUid = zavierOwner.id,
            initialUser = zavierOwner
        )

        assertEquals("u-zavier-owner-id", repo.resolveCanonicalAccountId())
        val current = repo.currentUser.value
        assertTrue("isOfficialOwner must be true for official owner", current.isOfficialOwner)
        assertEquals("owner", current.role)
        assertEquals("@zavier", current.handle)
        assertEquals("Zavier", current.name)
        assertTrue("Official owner must be verified", current.isVerified)

        // Gateway unlocks for official owner
        repo.unlockRoleGatewayForTesting(reviewerRole = "senior_reviewer")
        assertTrue(repo.isRoleGatewayUnlocked.value)
        assertTrue(repo.isOwnerUnlocked())
        assertTrue(repo.isAdminOrOwnerUnlocked())

        // Safety Vault access check (same expression as MainActivity)
        val ownerPreviewSession = repo.ownerPreviewSession.value
        val safetyReviewerRole = repo.safetyReviewerRole.value
        val isRoleGatewayUnlocked = repo.isRoleGatewayUnlocked.value
        val canAccessSafetyVault = ownerPreviewSession == null &&
            (!safetyReviewerRole.isNullOrBlank() ||
                current.isOfficialOwner ||
                (isRoleGatewayUnlocked && current.role == "owner"))
        assertTrue("Official owner must have Safety Vault access", canAccessSafetyVault)
    }
}
