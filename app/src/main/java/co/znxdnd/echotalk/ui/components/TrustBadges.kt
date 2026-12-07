package co.znxdnd.echotalk.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import co.znxdnd.echotalk.data.model.User
import co.znxdnd.echotalk.ui.theme.AuroraGlassTint
import co.znxdnd.echotalk.ui.theme.ThemeManager
import co.znxdnd.echotalk.ui.theme.echoAdaptiveSurfaceColor
import java.util.Locale

enum class TrustBadgeKind {
    BLUE_TICK,
    VERIFIED_COUNTRY,
    NEW_ACCOUNT
}

data class TrustBadge(
    val kind: TrustBadgeKind,
    val label: String,
    val flag: String = ""
)

data class CountryOption(
    val code: String,
    val name: String
) {
    val flag: String
        get() = countryFlagForCode(code)
}

const val NEW_ACCOUNT_MAX_AGE_MS: Long = 7L * 24L * 60L * 60L * 1000L

/**
 * Pure trust-badge resolver:
 * - Blue tick: only when user.isVerified is true.
 * - Verified country: flag + "Country verified" only when countryVerification != "none" and countryDeclared is true.
 * - "New" label: only when createdAt is less than 7 days before now.
 * - Never emits negative labels.
 */
fun badgesFor(user: User, now: Long = System.currentTimeMillis()): List<TrustBadge> {
    val badges = mutableListOf<TrustBadge>()
    if (user.isVerified) {
        badges += TrustBadge(
            kind = TrustBadgeKind.BLUE_TICK,
            label = "Verified"
        )
    }
    val verification = user.countryVerification.trim()
    if (user.countryDeclared &&
        verification.isNotBlank() &&
        !verification.equals("none", ignoreCase = true)
    ) {
        badges += TrustBadge(
            kind = TrustBadgeKind.VERIFIED_COUNTRY,
            label = "Country verified",
            flag = countryFlagForCode(user.countryCode)
        )
    }
    val createdAtMs = user.createdAt
    if (createdAtMs != null && (now - createdAtMs) < NEW_ACCOUNT_MAX_AGE_MS) {
        badges += TrustBadge(
            kind = TrustBadgeKind.NEW_ACCOUNT,
            label = "New"
        )
    }
    return badges
}

fun countryFlagForCode(countryCode: String?): String {
    val code = countryCode?.trim()?.uppercase(Locale.US).orEmpty()
    if (code.length != 2 || code == "GL" || code.any { it !in 'A'..'Z' }) return ""
    val first = Character.toChars(0x1F1E6 + (code[0] - 'A'))
    val second = Character.toChars(0x1F1E6 + (code[1] - 'A'))
    return String(first) + String(second)
}

fun countryNameForCode(countryCode: String?): String? {
    val code = countryCode?.trim()?.uppercase(Locale.US).orEmpty()
    if (code.length != 2 || code == "GL" || code.any { it !in 'A'..'Z' }) return null
    val match = COUNTRY_DIRECTORY.firstOrNull { it.code == code }
    if (match != null) return match.name
    val localeName = runCatching {
        Locale.Builder().setRegion(code).build().getDisplayCountry(Locale.ENGLISH)
    }.getOrNull()?.takeIf { it.isNotBlank() && !it.equals(code, ignoreCase = true) }
    return localeName
}

fun searchCountries(query: String): List<CountryOption> {
    val trimmed = query.trim()
    if (trimmed.isEmpty()) return COUNTRY_DIRECTORY
    return COUNTRY_DIRECTORY.filter { option ->
        option.name.contains(trimmed, ignoreCase = true) ||
            option.code.contains(trimmed, ignoreCase = true)
    }
}

fun visibleAgeText(user: User): String? {
    return if (user.ageDeclared && user.age in 18..120) user.age.toString() else null
}

fun visibleCountryName(user: User): String? {
    if (!user.countryDeclared) return null
    return countryNameForCode(user.countryCode)
        ?: user.country.takeIf { it.isNotBlank() && !it.equals("Global", ignoreCase = true) }
}

fun visibleCountryFlag(user: User): String {
    if (!user.countryDeclared) return ""
    return countryFlagForCode(user.countryCode)
}

@Composable
fun CountryVerifiedChip(
    flag: String,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    val isAuroraPulse = ThemeManager.colors.isAuroraPulse
    Surface(
        modifier = modifier.testTag("badge_country_verified"),
        shape = RoundedCornerShape(10.dp),
        color = echoAdaptiveSurfaceColor(AuroraGlassTint.CYAN, Color(0x1A10B981))
    ) {
        val text = if (flag.isNotBlank()) "$flag Country verified" else "Country verified"
        Text(
            text = text,
            fontSize = if (compact) 10.sp else 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (isAuroraPulse) Color(0xFF047857) else Color(0xFF10B981),
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(
                horizontal = if (compact) 6.dp else 8.dp,
                vertical = if (compact) 2.dp else 4.dp
            )
        )
    }
}

@Composable
fun NewAccountChip(
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    Surface(
        modifier = modifier.testTag("badge_new_account"),
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.85f)
    ) {
        Text(
            text = "New",
            fontSize = if (compact) 10.sp else 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(
                horizontal = if (compact) 6.dp else 8.dp,
                vertical = if (compact) 2.dp else 4.dp
            )
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TrustBadgesChipRow(
    user: User,
    now: Long = System.currentTimeMillis(),
    compact: Boolean = false,
    includeBlueTick: Boolean = false,
    blueTickSize: Dp = 14.dp,
    modifier: Modifier = Modifier
) {
    val badges = badgesFor(user, now).filter {
        includeBlueTick || it.kind != TrustBadgeKind.BLUE_TICK
    }
    if (badges.isEmpty()) return
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        badges.forEach { badge ->
            when (badge.kind) {
                TrustBadgeKind.BLUE_TICK -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BlueTickBadge(size = blueTickSize)
                    }
                }
                TrustBadgeKind.VERIFIED_COUNTRY -> {
                    CountryVerifiedChip(flag = badge.flag, compact = compact)
                }
                TrustBadgeKind.NEW_ACCOUNT -> {
                    NewAccountChip(compact = compact)
                }
            }
        }
    }
}

val COUNTRY_DIRECTORY: List<CountryOption> = listOf(
    CountryOption("AF", "Afghanistan"),
    CountryOption("AL", "Albania"),
    CountryOption("DZ", "Algeria"),
    CountryOption("AD", "Andorra"),
    CountryOption("AO", "Angola"),
    CountryOption("AG", "Antigua and Barbuda"),
    CountryOption("AR", "Argentina"),
    CountryOption("AM", "Armenia"),
    CountryOption("AU", "Australia"),
    CountryOption("AT", "Austria"),
    CountryOption("AZ", "Azerbaijan"),
    CountryOption("BS", "Bahamas"),
    CountryOption("BH", "Bahrain"),
    CountryOption("BD", "Bangladesh"),
    CountryOption("BB", "Barbados"),
    CountryOption("BY", "Belarus"),
    CountryOption("BE", "Belgium"),
    CountryOption("BZ", "Belize"),
    CountryOption("BJ", "Benin"),
    CountryOption("BT", "Bhutan"),
    CountryOption("BO", "Bolivia"),
    CountryOption("BA", "Bosnia and Herzegovina"),
    CountryOption("BW", "Botswana"),
    CountryOption("BR", "Brazil"),
    CountryOption("BN", "Brunei"),
    CountryOption("BG", "Bulgaria"),
    CountryOption("BF", "Burkina Faso"),
    CountryOption("BI", "Burundi"),
    CountryOption("CV", "Cabo Verde"),
    CountryOption("KH", "Cambodia"),
    CountryOption("CM", "Cameroon"),
    CountryOption("CA", "Canada"),
    CountryOption("CF", "Central African Republic"),
    CountryOption("TD", "Chad"),
    CountryOption("CL", "Chile"),
    CountryOption("CN", "China"),
    CountryOption("CO", "Colombia"),
    CountryOption("KM", "Comoros"),
    CountryOption("CG", "Congo"),
    CountryOption("CD", "Congo (DRC)"),
    CountryOption("CR", "Costa Rica"),
    CountryOption("CI", "Cote d'Ivoire"),
    CountryOption("HR", "Croatia"),
    CountryOption("CU", "Cuba"),
    CountryOption("CY", "Cyprus"),
    CountryOption("CZ", "Czechia"),
    CountryOption("DK", "Denmark"),
    CountryOption("DJ", "Djibouti"),
    CountryOption("DM", "Dominica"),
    CountryOption("DO", "Dominican Republic"),
    CountryOption("EC", "Ecuador"),
    CountryOption("EG", "Egypt"),
    CountryOption("SV", "El Salvador"),
    CountryOption("GQ", "Equatorial Guinea"),
    CountryOption("ER", "Eritrea"),
    CountryOption("EE", "Estonia"),
    CountryOption("SZ", "Eswatini"),
    CountryOption("ET", "Ethiopia"),
    CountryOption("FJ", "Fiji"),
    CountryOption("FI", "Finland"),
    CountryOption("FR", "France"),
    CountryOption("GA", "Gabon"),
    CountryOption("GM", "Gambia"),
    CountryOption("GE", "Georgia"),
    CountryOption("DE", "Germany"),
    CountryOption("GH", "Ghana"),
    CountryOption("GR", "Greece"),
    CountryOption("GD", "Grenada"),
    CountryOption("GT", "Guatemala"),
    CountryOption("GN", "Guinea"),
    CountryOption("GW", "Guinea-Bissau"),
    CountryOption("GY", "Guyana"),
    CountryOption("HT", "Haiti"),
    CountryOption("HN", "Honduras"),
    CountryOption("HK", "Hong Kong"),
    CountryOption("HU", "Hungary"),
    CountryOption("IS", "Iceland"),
    CountryOption("IN", "India"),
    CountryOption("ID", "Indonesia"),
    CountryOption("IR", "Iran"),
    CountryOption("IQ", "Iraq"),
    CountryOption("IE", "Ireland"),
    CountryOption("IL", "Israel"),
    CountryOption("IT", "Italy"),
    CountryOption("JM", "Jamaica"),
    CountryOption("JP", "Japan"),
    CountryOption("JO", "Jordan"),
    CountryOption("KZ", "Kazakhstan"),
    CountryOption("KE", "Kenya"),
    CountryOption("KI", "Kiribati"),
    CountryOption("KW", "Kuwait"),
    CountryOption("KG", "Kyrgyzstan"),
    CountryOption("LA", "Laos"),
    CountryOption("LV", "Latvia"),
    CountryOption("LB", "Lebanon"),
    CountryOption("LS", "Lesotho"),
    CountryOption("LR", "Liberia"),
    CountryOption("LY", "Libya"),
    CountryOption("LI", "Liechtenstein"),
    CountryOption("LT", "Lithuania"),
    CountryOption("LU", "Luxembourg"),
    CountryOption("MO", "Macao"),
    CountryOption("MG", "Madagascar"),
    CountryOption("MW", "Malawi"),
    CountryOption("MY", "Malaysia"),
    CountryOption("MV", "Maldives"),
    CountryOption("ML", "Mali"),
    CountryOption("MT", "Malta"),
    CountryOption("MH", "Marshall Islands"),
    CountryOption("MR", "Mauritania"),
    CountryOption("MU", "Mauritius"),
    CountryOption("MX", "Mexico"),
    CountryOption("FM", "Micronesia"),
    CountryOption("MD", "Moldova"),
    CountryOption("MC", "Monaco"),
    CountryOption("MN", "Mongolia"),
    CountryOption("ME", "Montenegro"),
    CountryOption("MA", "Morocco"),
    CountryOption("MZ", "Mozambique"),
    CountryOption("MM", "Myanmar"),
    CountryOption("NA", "Namibia"),
    CountryOption("NR", "Nauru"),
    CountryOption("NP", "Nepal"),
    CountryOption("NL", "Netherlands"),
    CountryOption("NZ", "New Zealand"),
    CountryOption("NI", "Nicaragua"),
    CountryOption("NE", "Niger"),
    CountryOption("NG", "Nigeria"),
    CountryOption("KP", "North Korea"),
    CountryOption("MK", "North Macedonia"),
    CountryOption("NO", "Norway"),
    CountryOption("OM", "Oman"),
    CountryOption("PK", "Pakistan"),
    CountryOption("PW", "Palau"),
    CountryOption("PS", "Palestine"),
    CountryOption("PA", "Panama"),
    CountryOption("PG", "Papua New Guinea"),
    CountryOption("PY", "Paraguay"),
    CountryOption("PE", "Peru"),
    CountryOption("PH", "Philippines"),
    CountryOption("PL", "Poland"),
    CountryOption("PT", "Portugal"),
    CountryOption("PR", "Puerto Rico"),
    CountryOption("QA", "Qatar"),
    CountryOption("RO", "Romania"),
    CountryOption("RU", "Russia"),
    CountryOption("RW", "Rwanda"),
    CountryOption("KN", "Saint Kitts and Nevis"),
    CountryOption("LC", "Saint Lucia"),
    CountryOption("VC", "Saint Vincent and the Grenadines"),
    CountryOption("WS", "Samoa"),
    CountryOption("SM", "San Marino"),
    CountryOption("ST", "Sao Tome and Principe"),
    CountryOption("SA", "Saudi Arabia"),
    CountryOption("SN", "Senegal"),
    CountryOption("RS", "Serbia"),
    CountryOption("SC", "Seychelles"),
    CountryOption("SL", "Sierra Leone"),
    CountryOption("SG", "Singapore"),
    CountryOption("SK", "Slovakia"),
    CountryOption("SI", "Slovenia"),
    CountryOption("SB", "Solomon Islands"),
    CountryOption("SO", "Somalia"),
    CountryOption("ZA", "South Africa"),
    CountryOption("KR", "South Korea"),
    CountryOption("SS", "South Sudan"),
    CountryOption("ES", "Spain"),
    CountryOption("LK", "Sri Lanka"),
    CountryOption("SD", "Sudan"),
    CountryOption("SR", "Suriname"),
    CountryOption("SE", "Sweden"),
    CountryOption("CH", "Switzerland"),
    CountryOption("SY", "Syria"),
    CountryOption("TW", "Taiwan"),
    CountryOption("TJ", "Tajikistan"),
    CountryOption("TZ", "Tanzania"),
    CountryOption("TH", "Thailand"),
    CountryOption("TL", "Timor-Leste"),
    CountryOption("TG", "Togo"),
    CountryOption("TO", "Tonga"),
    CountryOption("TT", "Trinidad and Tobago"),
    CountryOption("TN", "Tunisia"),
    CountryOption("TR", "Turkey"),
    CountryOption("TM", "Turkmenistan"),
    CountryOption("TV", "Tuvalu"),
    CountryOption("UG", "Uganda"),
    CountryOption("UA", "Ukraine"),
    CountryOption("AE", "United Arab Emirates"),
    CountryOption("GB", "United Kingdom"),
    CountryOption("US", "United States"),
    CountryOption("UY", "Uruguay"),
    CountryOption("UZ", "Uzbekistan"),
    CountryOption("VU", "Vanuatu"),
    CountryOption("VA", "Vatican City"),
    CountryOption("VE", "Venezuela"),
    CountryOption("VN", "Vietnam"),
    CountryOption("YE", "Yemen"),
    CountryOption("ZM", "Zambia"),
    CountryOption("ZW", "Zimbabwe")
)
