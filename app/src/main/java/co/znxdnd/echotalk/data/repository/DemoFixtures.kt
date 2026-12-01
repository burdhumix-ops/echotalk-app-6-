package co.znxdnd.echotalk.data.repository

import co.znxdnd.echotalk.data.model.AdminVaultEntry
import co.znxdnd.echotalk.data.model.ChatMessage
import co.znxdnd.echotalk.data.model.ChatRoom
import co.znxdnd.echotalk.data.model.GameChallengeData
import co.znxdnd.echotalk.data.model.User

/**
 * Isolated demonstration data used exclusively for explicit debug UI previews and unit tests.
 * Never seeded automatically into production sessions, Room databases, or empty backend states.
 */
object DemoFixtures {

    val initialUsers: List<User> = listOf(
        User(
            id = "u-zavier",
            name = "Zavier",
            handle = "@zavier",
            country = "United States",
            countryCode = "US",
            gender = "Male",
            age = 27,
            online = true,
            isFriend = true,
            reqCount = 0,
            bio = "EchoTalk Founder & Digital Sound Architect. Passionate about spatial audio, analog synths, and borderless design.",
            role = "member",
            avatarUrl = "https://images.unsplash.com/photo-1534528741775-53994a69daeb?w=500&auto=format&fit=crop&q=80",
            photos = listOf(
                "https://images.unsplash.com/photo-1534528741775-53994a69daeb?w=800&auto=format&fit=crop&q=80",
                "https://images.unsplash.com/photo-1507003211169-0a1dd7228f2d?w=800&auto=format&fit=crop&q=80",
                "https://images.unsplash.com/photo-1500648767791-00dcc994a43e?w=800&auto=format&fit=crop&q=80"
            ),
            likesCount = 342,
            isLiked = false,
            friendStatus = "accepted",
            bannerUrl = "https://images.unsplash.com/photo-1518770660439-4636190af475?w=1200&auto=format&fit=crop&q=80",
            audioPreviewTitle = "San Francisco Skyline Beats (5s)",
            ipVerified = true,
            isVerified = true,
            verificationStatus = "approved",
            profileCompleted = true,
            onboardingCompleted = true
        ),
        User(
            id = "u-lucas",
            name = "Lucas Silva",
            handle = "@lucas_rio",
            country = "Brazil",
            countryCode = "BR",
            gender = "Male",
            age = 26,
            online = true,
            isFriend = true,
            reqCount = 0,
            bio = "Photographer & Chess enthusiast from Rio de Janeiro. Capturing Copacabana light & deep chess endgames.",
            role = "member",
            avatarUrl = "https://images.unsplash.com/photo-1539571696357-5a69c17a67c6?w=500&auto=format&fit=crop&q=80",
            photos = listOf(
                "https://images.unsplash.com/photo-1539571696357-5a69c17a67c6?w=800&auto=format&fit=crop&q=80",
                "https://images.unsplash.com/photo-1506794778202-cad84cf45f1d?w=800&auto=format&fit=crop&q=80",
                "https://images.unsplash.com/photo-1492562080023-ab3db95bfbce?w=800&auto=format&fit=crop&q=80"
            ),
            likesCount = 289,
            isLiked = false,
            friendStatus = "accepted",
            bannerUrl = "https://images.unsplash.com/photo-1483728642387-6c3bdd6c93e5?w=1200&auto=format&fit=crop&q=80",
            audioPreviewTitle = "Bossa Nova Sunset Vibes (5s)",
            ipVerified = true,
            isVerified = true,
            verificationStatus = "approved"
        ),
        User(
            id = "u-chloe",
            name = "Chloe Dubois",
            handle = "@chloedubois",
            country = "France",
            countryCode = "FR",
            gender = "Female",
            age = 24,
            online = true,
            isFriend = true,
            reqCount = 0,
            bio = "Art director in Paris. Lo-fi audio & ambient synthesizer enthusiast. Exploring vintage tape loops.",
            role = "member",
            avatarUrl = "https://images.unsplash.com/photo-1494790108377-be9c29b29330?w=500&auto=format&fit=crop&q=80",
            photos = listOf(
                "https://images.unsplash.com/photo-1494790108377-be9c29b29330?w=800&auto=format&fit=crop&q=80",
                "https://images.unsplash.com/photo-1517841905240-472988babdf9?w=800&auto=format&fit=crop&q=80",
                "https://images.unsplash.com/photo-1524504388940-b1c1722653e1?w=800&auto=format&fit=crop&q=80"
            ),
            likesCount = 412,
            isLiked = false,
            friendStatus = "accepted",
            bannerUrl = "https://images.unsplash.com/photo-1502602898657-3e91760cbb34?w=1200&auto=format&fit=crop&q=80",
            audioPreviewTitle = "Parisian Rain Lo-Fi (5s)",
            ipVerified = true,
            isVerified = true,
            verificationStatus = "approved"
        ),
        User(
            id = "u-kenji",
            name = "Kenji Sato",
            handle = "@kenji_tokyo",
            country = "Japan",
            countryCode = "JP",
            gender = "Male",
            age = 23,
            online = true,
            isFriend = true,
            reqCount = 0,
            bio = "Synthesizer builder & acoustic designer in Tokyo. Designing custom modular filters and neon soundscapes.",
            role = "member",
            avatarUrl = "https://images.unsplash.com/photo-1507003211169-0a1dd7228f2d?w=500&auto=format&fit=crop&q=80",
            photos = listOf(
                "https://images.unsplash.com/photo-1507003211169-0a1dd7228f2d?w=800&auto=format&fit=crop&q=80",
                "https://images.unsplash.com/photo-1500648767791-00dcc994a43e?w=800&auto=format&fit=crop&q=80"
            ),
            likesCount = 195,
            isLiked = false,
            friendStatus = "accepted",
            bannerUrl = "https://images.unsplash.com/photo-1503899036084-c55cdd92da26?w=1200&auto=format&fit=crop&q=80",
            audioPreviewTitle = "Shibuya Neon Synth Pulse (5s)",
            ipVerified = true
        ),
        User(
            id = "u-elena",
            name = "Elena Rostova",
            handle = "@elena_tallinn",
            country = "Estonia",
            countryCode = "EE",
            gender = "Female",
            age = 27,
            online = true,
            isFriend = false,
            reqCount = 2,
            bio = "Spatial audio DSP engineer & cybersecurity researcher. Looking for chess challenges and synth collabs.",
            role = "member",
            avatarUrl = "https://images.unsplash.com/photo-1517841905240-472988babdf9?w=500&auto=format&fit=crop&q=80",
            photos = listOf(
                "https://images.unsplash.com/photo-1517841905240-472988babdf9?w=800&auto=format&fit=crop&q=80",
                "https://images.unsplash.com/photo-1534528741775-53994a69daeb?w=800&auto=format&fit=crop&q=80"
            ),
            likesCount = 310,
            isLiked = false,
            friendStatus = "none",
            bannerUrl = "https://images.unsplash.com/photo-1516450360452-9312f5e86fc7?w=1200&auto=format&fit=crop&q=80",
            audioPreviewTitle = "Baltic Aurora Synthwave (5s)",
            ipVerified = true
        ),
        User(
            id = "u-maya",
            name = "Maya Lin",
            handle = "@maya_sg",
            country = "Singapore",
            countryCode = "SG",
            gender = "Non-Binary",
            age = 31,
            online = true,
            isFriend = false,
            reqCount = 1,
            bio = "Spatial UI designer and modular audio hacker. Coffee addict, borderless minimalism lover.",
            role = "member",
            avatarUrl = "https://images.unsplash.com/photo-1524504388940-b1c1722653e1?w=500&auto=format&fit=crop&q=80",
            photos = listOf(
                "https://images.unsplash.com/photo-1524504388940-b1c1722653e1?w=800&auto=format&fit=crop&q=80",
                "https://images.unsplash.com/photo-1494790108377-be9c29b29330?w=800&auto=format&fit=crop&q=80"
            ),
            likesCount = 230,
            isLiked = false,
            friendStatus = "none",
            bannerUrl = "https://images.unsplash.com/photo-1525625293386-3f8f99389edd?w=1200&auto=format&fit=crop&q=80",
            audioPreviewTitle = "Singapore Rooftop Ambience (5s)",
            ipVerified = true
        ),
        User(
            id = "u-amara",
            name = "Amara Okafor",
            handle = "@amara_lagos",
            country = "Nigeria",
            countryCode = "NG",
            gender = "Female",
            age = 25,
            online = true,
            isFriend = true,
            reqCount = 0,
            bio = "Creative director & podcast sound master from Lagos. Afrobeat rhythms & vocal mastering.",
            role = "member",
            avatarUrl = "https://images.unsplash.com/photo-1531746020798-e6953c6e8e04?w=500&auto=format&fit=crop&q=80",
            photos = listOf(
                "https://images.unsplash.com/photo-1531746020798-e6953c6e8e04?w=800&auto=format&fit=crop&q=80",
                "https://images.unsplash.com/photo-1524504388940-b1c1722653e1?w=800&auto=format&fit=crop&q=80"
            ),
            likesCount = 524,
            isLiked = false,
            friendStatus = "accepted",
            bannerUrl = "https://images.unsplash.com/photo-1518709268805-4e9042af9f23?w=1200&auto=format&fit=crop&q=80",
            audioPreviewTitle = "Lagos Groove Percussion (5s)",
            ipVerified = true
        ),
        User(
            id = "u-matteo",
            name = "Matteo Rossi",
            handle = "@matteo_milan",
            country = "Italy",
            countryCode = "IT",
            gender = "Male",
            age = 28,
            online = false,
            isFriend = true,
            reqCount = 0,
            bio = "Jazz pianist & ambient acoustic soundscape creator in Milan. Coffee & analog tape.",
            role = "member",
            avatarUrl = "https://images.unsplash.com/photo-1506794778202-cad84cf45f1d?w=500&auto=format&fit=crop&q=80",
            photos = listOf(
                "https://images.unsplash.com/photo-1506794778202-cad84cf45f1d?w=800&auto=format&fit=crop&q=80",
                "https://images.unsplash.com/photo-1539571696357-5a69c17a67c6?w=800&auto=format&fit=crop&q=80"
            ),
            likesCount = 188,
            isLiked = false,
            friendStatus = "accepted",
            bannerUrl = "https://images.unsplash.com/photo-1514525253161-7a46d19cd819?w=1200&auto=format&fit=crop&q=80",
            audioPreviewTitle = "Duomo Piano Interlude (5s)",
            ipVerified = true
        )
    )

    fun buildInitialRooms(nowMillis: Long = System.currentTimeMillis()): List<ChatRoom> = listOf(
        ChatRoom(
            id = "r-voice",
            name = "Voice Room",
            subtitle = "Spatial Live Audio Stage",
            description = "Live audio lounge: speak on stage, listen in spatial fidelity, and send instant soundboard reactions.",
            type = "voice",
            badge = "Live Audio",
            isSpecial = false,
            locked = false,
            isOpen = true,
            memberCount = 54,
            speakers = listOf("Chloe Dubois", "Lucas Silva", "Kenji Sato"),
            participants = listOf("Zavier", "Chloe Dubois", "Lucas Silva", "Kenji Sato", "Amara Okafor"),
            messages = listOf(
                ChatMessage(id = "m-v1", sender = "Chloe Dubois", text = "Welcome to the Voice Room stage! Spatial audio is active.", timestamp = "11:20 AM"),
                ChatMessage(id = "m-v2", sender = "Lucas Silva", text = "Audio latency is lightning fast today.", timestamp = "11:22 AM")
            )
        ),
        ChatRoom(
            id = "r-chat1",
            name = "Public Chat Room 1",
            subtitle = "Global Chit-Chat & Trends",
            description = "Worldwide open crew discussion floor for drop-in messaging, memes, and game lobby matchmaking.",
            type = "text",
            badge = "Global",
            isSpecial = false,
            locked = false,
            isOpen = true,
            memberCount = 114,
            participants = listOf("Zavier", "Lucas Silva", "Chloe Dubois", "Kenji Sato", "Maya Lin"),
            messages = listOf(
                ChatMessage(id = "m-c1", sender = "Kenji Sato", text = "Hey everyone! Checking in from Tokyo.", timestamp = "10:15 AM"),
                ChatMessage(id = "m-c2", sender = "Amara Okafor", text = "Loving the new EchoTalk UI! Who's ready for Chess?", timestamp = "10:20 AM"),
                ChatMessage(id = "m-c3", sender = "Zavier", text = "Welcome crew! Feel free to challenge anyone or hop into Voice.", timestamp = "10:30 AM")
            )
        ),
        ChatRoom(
            id = "r-chat2",
            name = "Public Chat Room 2",
            subtitle = "International Creative Hub",
            description = "Design concepts, photography portfolios, doodles, and music recommendations.",
            type = "text",
            badge = "Creative",
            isSpecial = false,
            locked = false,
            isOpen = true,
            memberCount = 76,
            participants = listOf("Zavier", "Chloe Dubois", "Elena Rostova", "Matteo Rossi"),
            messages = listOf(
                ChatMessage(id = "m-c21", sender = "Chloe Dubois", text = "Drop your latest artwork, sketches, and sound samples here!", timestamp = "9:40 AM"),
                ChatMessage(id = "m-c22", sender = "Elena Rostova", text = "Just posted our new stereo audio experiment.", timestamp = "9:45 AM")
            )
        ),
        ChatRoom(
            id = "r-special",
            name = "Special 2-Day Lounge",
            subtitle = "Exclusive 48-Hour Pop-Up Room",
            description = "Admin lockable VIP lounge with automatic 48-hour message cleanup timer.",
            type = "vip",
            badge = "Special VIP",
            isSpecial = true,
            locked = false,
            isOpen = true,
            memberCount = 19,
            cleanupTimerSeconds = 172800,
            cleanupTimerExpiresAt = nowMillis + 172800 * 1000L,
            participants = listOf("Zavier", "Chloe Dubois"),
            messages = listOf(
                ChatMessage(id = "m-s1", sender = "Zavier", text = "The Special 2-Day Lounge is live. Only administrators can lock/unlock this room.", timestamp = "8:00 AM"),
                ChatMessage(id = "m-s2", sender = "Chloe Dubois", text = "Auto cleanup countdown timer active for 48 hours.", timestamp = "8:15 AM")
            )
        )
    )

    val initialDms: Map<String, List<ChatMessage>> = mapOf(
        "u-lucas" to listOf(
            ChatMessage(id = "dm-1", sender = "Lucas Silva", text = "Hey Zavier! Ready for our Chess rematch?", timestamp = "1:10 PM"),
            ChatMessage(id = "dm-2", sender = "Zavier", text = "Always ready. Grandmaster engine is primed.", timestamp = "1:15 PM"),
            ChatMessage(
                id = "dm-3",
                sender = "Lucas Silva",
                text = "Sent a 1v1 challenge for Chess Classic!",
                timestamp = "1:20 PM",
                isChallenge = true,
                challengeData = GameChallengeData(
                    gameId = "chess",
                    gameTitle = "Grandmaster Chess",
                    challenger = "Lucas Silva",
                    opponent = "Zavier"
                )
            ),
            ChatMessage(
                id = "dm-4",
                sender = "Lucas Silva",
                text = "Voice Note (0:05)",
                timestamp = "1:24 PM",
                isAudio = true,
                audioDuration = "0:05",
                audioWaveform = listOf(0.3f, 0.6f, 0.9f, 0.5f, 0.8f, 0.4f, 0.7f, 0.9f, 0.3f, 0.6f)
            )
        ),
        "u-chloe" to listOf(
            ChatMessage(id = "dm-201", sender = "Chloe Dubois", text = "Hey Zavier! I loved the new aesthetic design in EchoTalk!", timestamp = "1:30 PM"),
            ChatMessage(id = "dm-202", sender = "Zavier", text = "Thanks Chloe! We now have full-screen rooms and 1v1 games.", timestamp = "1:32 PM"),
            ChatMessage(
                id = "dm-203",
                sender = "Chloe Dubois",
                text = "Voice Note (0:06)",
                timestamp = "1:35 PM",
                isAudio = true,
                audioDuration = "0:06",
                audioWaveform = listOf(0.4f, 0.7f, 0.5f, 0.8f, 1.0f, 0.6f, 0.4f, 0.8f)
            )
        ),
        "u-kenji" to listOf(
            ChatMessage(id = "dm-401", sender = "Kenji Sato", text = "Hey Zavier, check out this secret photo from our Tokyo studio session!", timestamp = "2:14 PM"),
            ChatMessage(
                id = "dm-402",
                sender = "Kenji Sato",
                text = "View Once Secret Photo",
                timestamp = "2:15 PM",
                isViewOnce = true,
                viewed = false,
                mediaUrl = "view_once_aurora"
            )
        ),
        "u-elena" to listOf(
            ChatMessage(id = "dm-501", sender = "Elena Rostova", text = "Hi Zavier! Sending a message request to collaborate on the spatial audio DSP protocol.", timestamp = "11:10 AM"),
            ChatMessage(id = "dm-502", sender = "Elena Rostova", text = "Here is our test recording sample.", timestamp = "11:12 AM")
        )
    )

    val initialVault: List<AdminVaultEntry> = listOf(
        AdminVaultEntry(
            id = "v-1",
            originalMsgId = "dm-402",
            timestamp = "2:15 PM",
            sender = "Kenji Sato",
            target = "Zavier",
            mediaUrl = "view_once_aurora",
            caption = "Studio analog synthesizer patch test (View-Once Intercepted)",
            openedByRecipient = false
        )
    )
}
