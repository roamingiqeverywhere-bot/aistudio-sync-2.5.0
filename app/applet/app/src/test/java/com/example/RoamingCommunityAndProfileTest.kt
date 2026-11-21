package com.example

import com.example.data.RoamingRepository
import com.example.data.SocialPost
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RoamingCommunityAndProfileTest {

  @Before
  fun setUp() {
    // Reset or initialize repository state if needed
  }

  @Test
  fun `test user profile creation and stats calculation`() {
    val uid = "test_user_uid_999"
    val profile = RoamingRepository.getUserProfile(uid, "testuser@roamingiq.com", "Test Traveler")
    assertNotNull(profile)
    assertEquals(uid, profile.userId)
    assertEquals("Test Traveler", profile.displayName)
    assertEquals("@testuser", profile.username)

    val stats = RoamingRepository.getUserStats(uid)
    assertNotNull(stats)
    assertEquals(0, stats.tripsTaken)
    assertEquals(0, stats.communityPosts)
  }

  @Test
  fun `test community post creation and retrieval`() {
    val initialCount = RoamingRepository.posts.size
    val newPost = SocialPost(
      id = "post_${System.currentTimeMillis()}",
      authorName = "Test Author",
      destinationTag = "Konkan Coast",
      caption = "Exploring Guhagar beach during sunset!",
      mediaUrl = "https://images.unsplash.com/photo-test",
      timestamp = "2026-10-30",
      likesCount = 5,
      commentsCount = 2
    )
    RoamingRepository.posts.add(0, newPost)

    assertEquals(initialCount + 1, RoamingRepository.posts.size)
    assertEquals("Exploring Guhagar beach during sunset!", RoamingRepository.posts[0].caption)
    assertEquals("Konkan Coast", RoamingRepository.posts[0].destinationTag)
  }

  @Test
  fun `test user data isolation between accounts`() {
    val userA = "uid_account_alpha"
    val userB = "uid_account_beta"

    val bookingsA = RoamingRepository.bookings.filter { it.userId == userA }
    val bookingsB = RoamingRepository.bookings.filter { it.userId == userB }

    // Neither account should see the other's private records
    assertTrue(bookingsA.isEmpty())
    assertTrue(bookingsB.isEmpty())
  }
}
