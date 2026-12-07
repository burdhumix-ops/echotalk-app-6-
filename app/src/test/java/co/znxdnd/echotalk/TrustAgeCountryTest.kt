package co.znxdnd.echotalk

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import co.znxdnd.echotalk.auth.OnboardingManager
import co.znxdnd.echotalk.data.model.User
import co.znxdnd.echotalk.data.remote.ProfileDto
import co.znxdnd.echotalk.data.remote.ProfileIdentityLimits
import co.znxdnd.echotalk.data.remote.SupabaseMappers.toDomain
import co.znxdnd.echotalk.data.remote.SupabaseSocialRepository
import co.znxdnd.echotalk.data.repository.EchoTalkRepository
import co.znxdnd.echotalk.ui.components.NEW_ACCOUNT_MAX_AGE_MS
import co.znxdnd.echotalk.ui.components.TrustBadgeKind
import co.znxdnd.echotalk.ui.components.badgesFor
import co.znxdnd.echotalk.ui.components.countryFlagForCode
import co.znxdnd.echotalk.ui.components.countryNameForCode
import co.znxdnd.echotalk.ui.components.visibleAgeText
import co.znxdnd.echotalk.ui.components.visibleCountryFlag
import co.znxdnd.echotalk.ui.components.visibleCountryName
import co.znxdnd.echotalk.ui.screens.OnboardingFlowStep
import co.znxdnd.echotalk.ui.screens.OnboardingViewModel
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TrustAgeCountryTest {

    @After
    fun tearDown() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        OnboardingManager.getInstance(context).clearAllForAccountDeletion()
        EchoTalkRepository.getInstance().clearSessionOnLogout()
    }

    @Test
    fun badgesFor_showsBlueTickWhenVerified() {
        val now = 2_000_000_000_000L
        val user = User(
            id = "u-1",
            name = "Alice",
            handle = "@alice",
            isVerified = true,
            countryDeclared = false,
            countryVerification = "none",
            createdAt = now - (30L * 24L * 60L * 60L * 1000L)
        )
        val badges = badgesFor(user, now)
        assertEquals(listOf(TrustBadgeKind.BLUE_TICK), badges.map { it.kind })
    }

    @Test
    fun badgesFor_showsVerifiedCountryOnlyWhenDeclaredAndVerified() {
        val now = 2_000_000_000_000L
        val oldAccount = now - (30L * 24L * 60L * 60L * 1000L)

        listOf("ip_checked", "phone_matched", "id_verified").forEach { method ->
            val user = User(
                id = "u-country-$method",
                name = "Marco",
                handle = "@marco",
                isVerified = false,
                country = "Italy",
                countryCode = "IT",
                countryDeclared = true,
                countryVerification = method,
                createdAt = oldAccount
            )
            val badges = badgesFor(user, now)
            assertEquals(1, badges.size)
            assertEquals(TrustBadgeKind.VERIFIED_COUNTRY, badges.first().kind)
            assertEquals("Country verified", badges.first().label)
            assertEquals(countryFlagForCode("IT"), badges.first().flag)
        }
    }

    @Test
    fun badgesFor_hidesCountryAndAgeWhenUndeclaredEvenIfCodeOrVerificationPresent() {
        val now = 2_000_000_000_000L
        val user = User(
            id = "u-undeclared",
            name = "Taylor",
            handle = "@taylor",
            age = 27,
            ageDeclared = false,
            country = "United States",
            countryCode = "US",
            countryDeclared = false,
            countryVerification = "id_verified",
            isVerified = false,
            createdAt = now - (30L * 24L * 60L * 60L * 1000L)
        )
        val badges = badgesFor(user, now)
        assertTrue(badges.none { it.kind == TrustBadgeKind.VERIFIED_COUNTRY })
        assertNull(visibleAgeText(user))
        assertNull(visibleCountryName(user))
        assertEquals("", visibleCountryFlag(user))
    }

    @Test
    fun badgesFor_showsNewForAccountsUnder7DaysAndHidesAfter7Days() {
        val now = 2_000_000_000_000L
        val newUser = User(
            id = "u-new",
            name = "Sam",
            handle = "@sam",
            isVerified = false,
            countryDeclared = false,
            countryVerification = "none",
            createdAt = now - (NEW_ACCOUNT_MAX_AGE_MS - 60_000L)
        )
        val exact7DayUser = newUser.copy(
            id = "u-exact7",
            createdAt = now - NEW_ACCOUNT_MAX_AGE_MS
        )
        val olderUser = newUser.copy(
            id = "u-older",
            createdAt = now - (30L * 24L * 60L * 60L * 1000L)
        )

        val newBadges = badgesFor(newUser, now)
        assertEquals(1, newBadges.size)
        assertEquals(TrustBadgeKind.NEW_ACCOUNT, newBadges.first().kind)
        assertEquals("New", newBadges.first().label)

        assertTrue(badgesFor(exact7DayUser, now).isEmpty())
        assertTrue(badgesFor(olderUser, now).isEmpty())
    }

    @Test
    fun badgesFor_unverifiedOldAccountReturnsEmptyListWithNoNegativeLabels() {
        val now = 2_000_000_000_000L
        val unverified = User(
            id = "u-unverified",
            name = "Chris",
            handle = "@chris",
            isVerified = false,
            countryDeclared = true,
            countryCode = "CA",
            country = "Canada",
            countryVerification = "none",
            createdAt = now - (14L * 24L * 60L * 60L * 1000L)
        )
        assertTrue(badgesFor(unverified, now).isEmpty())
    }

    @Test
    fun profileDtoMapper_mapsDeclaredFlagsVerificationAndCreatedAtWithoutFakeIpBadge() {
        val dto = ProfileDto(
            id = "u-dto",
            username = "nina",
            displayName = "Nina",
            age = 24,
            ageDeclared = true,
            country = "Japan",
            countryCode = "JP",
            countryDeclared = true,
            countryVerification = "phone_matched",
            isVerified = false,
            createdAt = "2026-12-01T12:00:00Z"
        )
        val mapped = dto.toDomain()
        assertTrue(mapped.ageDeclared)
        assertTrue(mapped.countryDeclared)
        assertEquals("phone_matched", mapped.countryVerification)
        assertTrue((mapped.createdAt ?: 0L) > 0L)
    }

    @Test
    fun changeLimitAndValidationErrorMessages_matchServerSpecification() {
        assertEquals(
            "You've used your 2 age changes. Contact support to correct it.",
            SupabaseSocialRepository.mapIdentitySaveErrorMessage("AGE_CHANGE_LIMIT_REACHED")
        )
        assertEquals(
            "You've used your 2 country changes. Contact support to correct it.",
            SupabaseSocialRepository.mapIdentitySaveErrorMessage("COUNTRY_CHANGE_LIMIT_REACHED")
        )
        assertEquals(
            "You must be 18 or older to use EchoTalks.",
            SupabaseSocialRepository.mapIdentitySaveErrorMessage("ERROR: Age must be between 18 and 120")
        )
        assertEquals(
            "Pick a country from the list.",
            SupabaseSocialRepository.mapIdentitySaveErrorMessage("Country code must be two letters")
        )

        val freshLimits = ProfileIdentityLimits()
        assertFalse(freshLimits.isAgeSet)
        assertFalse(freshLimits.isCountrySet)
        assertEquals(2, freshLimits.remainingAgeChanges)
        assertEquals(2, freshLimits.remainingCountryChanges)

        val exhaustedLimits = ProfileIdentityLimits(
            ageSetAt = "2026-01-01T00:00:00Z",
            ageChangeCount = 2,
            countrySetAt = "2026-01-01T00:00:00Z",
            countryChangeCount = 1
        )
        assertTrue(exhaustedLimits.isAgeSet)
        assertEquals(0, exhaustedLimits.remainingAgeChanges)
        assertEquals(1, exhaustedLimits.remainingCountryChanges)
    }

    @Test
    fun buildProfileSavePayload_sendsAgeAndCountryOnlyWhenChangedAndExcludesServerFields() {
        val user = User(
            id = "u-save",
            name = "Jordan",
            handle = "@jordan",
            age = 29,
            ageDeclared = true,
            country = "Stale Mismatched Name",
            countryCode = "US",
            countryDeclared = true,
            countryVerification = "id_verified",
            isVerified = true,
            verificationStatus = "verified",
            role = "owner",
            likesCount = 99
        )

        // Unchanged identity: age, country, and country_code must all be omitted
        val noIdentityChange = SupabaseSocialRepository.buildProfileSavePayload(
            uid = "u-save",
            user = user,
            changedAge = null,
            changedCountryCode = null
        )
        assertFalse(noIdentityChange.containsKey("age"))
        assertFalse(noIdentityChange.containsKey("country"))
        assertFalse(noIdentityChange.containsKey("country_code"))
        SupabaseSocialRepository.FORBIDDEN_CLIENT_PROFILE_FIELDS.forEach { forbidden ->
            assertFalse("Forbidden field $forbidden leaked", noIdentityChange.containsKey(forbidden))
        }

        // Age changed only: sends age, omits country and country_code
        val ageOnly = SupabaseSocialRepository.buildProfileSavePayload(
            uid = "u-save",
            user = user,
            changedAge = 31,
            changedCountryCode = null
        )
        assertEquals(31, ageOnly["age"]?.jsonPrimitive?.int)
        assertFalse(ageOnly.containsKey("country"))
        assertFalse(ageOnly.containsKey("country_code"))

        // Country changed only: omits age, derives country name strictly from country_code
        val countryOnly = SupabaseSocialRepository.buildProfileSavePayload(
            uid = "u-save",
            user = user,
            changedAge = null,
            changedCountryCode = "jp"
        )
        assertFalse(countryOnly.containsKey("age"))
        assertEquals("JP", countryOnly["country_code"]?.jsonPrimitive?.content)
        assertEquals(countryNameForCode("JP"), countryOnly["country"]?.jsonPrimitive?.content)
        assertEquals("Japan", countryOnly["country"]?.jsonPrimitive?.content)
        SupabaseSocialRepository.FORBIDDEN_CLIENT_PROFILE_FIELDS.forEach { forbidden ->
            assertFalse("Forbidden field $forbidden leaked", countryOnly.containsKey(forbidden))
        }
    }

    @Test
    fun onboardingViewModel_blocksUnder18WithMessageAndAllows18PlusAndCountrySelection() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        OnboardingManager.getInstance(app).clearAllForAccountDeletion()
        val vm = OnboardingViewModel(app)

        vm.setStep(OnboardingFlowStep.AGE)
        vm.selectUnder18()
        assertTrue(vm.uiState.value.isUnder18Selected)
        assertEquals("EchoTalks is for adults 18 and over.", vm.uiState.value.ageError)
        assertFalse(vm.canContinueCurrentStep())

        // Attempting to advance stays on AGE step
        vm.nextStep()
        assertEquals(OnboardingFlowStep.AGE, vm.uiState.value.currentStep)

        // Back clears under-18 block and returns to BASIC_PROFILE
        vm.prevStep()
        assertEquals(OnboardingFlowStep.BASIC_PROFILE, vm.uiState.value.currentStep)
        assertFalse(vm.uiState.value.isUnder18Selected)

        // Valid 18+ age lets user advance to COUNTRY step
        vm.setStep(OnboardingFlowStep.AGE)
        vm.selectAge(25)
        assertNull(vm.uiState.value.ageError)
        assertTrue(vm.canContinueCurrentStep())
        vm.nextStep()
        assertEquals(OnboardingFlowStep.COUNTRY, vm.uiState.value.currentStep)
        assertFalse(vm.canContinueCurrentStep())

        // Selecting country derives name from country_code and enables continue
        vm.selectCountry("de")
        assertEquals("DE", vm.uiState.value.countryCode)
        assertEquals("Germany", vm.uiState.value.country)
        assertTrue(vm.canContinueCurrentStep())
    }
}
